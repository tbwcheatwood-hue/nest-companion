"""No model download required for protocol tests; use server.py --self-test for real synthesis."""
import http.client
import json
import threading
import time
import unittest
import server

TOKEN = "a-random-test-token-for-fixtures"
WAV = b"RIFF" + b"\x00" * 4 + b"WAVE" + b"\x00" * 40


def request(port, method, path, body=None, secret=None):
    c = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
    headers = {"Content-Type": "application/json"}
    if secret:
        headers["Authorization"] = "Bearer " + secret
    c.request(method, path, body=body, headers=headers)
    r = c.getresponse()
    result = (r.status, r.read())
    c.close()
    return result


class Tests(unittest.TestCase):
    def test_validation(self):
        self.assertEqual(server.validate({'input': 'test'}), ('test', 'af_heart', 1.0))
        for value in ({'input': ''}, {'input': 'test', 'voice': 'missing'}, {'input': 'test', 'speed': True}, {'input': 'test', 'speed': float('nan')}, {'input': 'test', 'response_format': 'mp3'}):
            with self.assertRaises(ValueError): server.validate(value)
        self.assertTrue(server.private_bind('100.64.0.10'))
        self.assertFalse(server.private_bind('0.0.0.0'))
        self.assertFalse(server.private_bind('8.8.8.8'))

    def start(self, synth, workers=2):
        svc = server.VoiceServer(('127.0.0.1', 0), server.handler_for(synth, TOKEN), workers=workers)
        t = threading.Thread(target=svc.serve_forever, daemon=True)
        t.start()
        self.addCleanup(t.join, 2)
        self.addCleanup(svc.server_close)
        self.addCleanup(svc.shutdown)
        return svc.server_address[1]

    def test_http(self):
        port = self.start(lambda *_: WAV)
        self.assertEqual(request(port, 'GET', '/health')[0], 200)
        body = json.dumps({'input': 'hello', 'voice': 'af_heart'})
        self.assertEqual(request(port, 'POST', '/v1/audio/speech', body)[0], 401)
        self.assertEqual(request(port, 'POST', '/v1/audio/speech', body, TOKEN), (200, WAV))
        self.assertEqual(request(port, 'POST', '/v1/audio/speech', json.dumps({'input': 'test', 'voice': 'bad'}), TOKEN)[0], 400)
        self.assertEqual(request(port, 'POST', '/unknown', body, TOKEN)[0], 404)

    def test_bad_worker_count(self):
        with self.assertRaises(ValueError):
            server.VoiceServer(('127.0.0.1', 0), server.handler_for(lambda *_: WAV, TOKEN), workers=0)

    def test_concurrent_requests(self):
        # The first synthesis blocks until released. While it is busy, /health must
        # still answer and a second speech request must finish in parallel.
        started = threading.Event()
        release = threading.Event()
        lock = threading.Lock()
        state = {'active': 0, 'peak': 0}

        def synth(text, voice, speed):
            with lock:
                state['active'] += 1
                state['peak'] = max(state['peak'], state['active'])
            if text == 'slow':
                started.set()
                release.wait(5)
            with lock:
                state['active'] -= 1
            return WAV

        port = self.start(synth, workers=2)
        self.addCleanup(release.set)
        slow_result = {}
        slow = threading.Thread(target=lambda: slow_result.update(
            result=request(port, 'POST', '/v1/audio/speech', json.dumps({'input': 'slow'}), TOKEN)))
        slow.start()
        self.assertTrue(started.wait(5), 'slow synthesis did not start')

        begin = time.monotonic()
        self.assertEqual(request(port, 'GET', '/health')[0], 200)
        self.assertLess(time.monotonic() - begin, 1.0, '/health blocked behind synthesis')

        body = json.dumps({'input': 'fast'})
        self.assertEqual(request(port, 'POST', '/v1/audio/speech', body, TOKEN), (200, WAV))
        self.assertEqual(state['peak'], 2, 'second synthesis did not run in parallel')

        release.set()
        slow.join(5)
        self.assertEqual(slow_result.get('result'), (200, WAV))

    def test_worker_limit(self):
        # With one worker, a second request waits but both finish.
        gate = threading.Event()
        entered = threading.Event()

        def synth(text, voice, speed):
            if text == 'hold':
                entered.set()
                gate.wait(5)
            return WAV

        port = self.start(synth, workers=1)
        self.addCleanup(gate.set)
        first = {}
        t = threading.Thread(target=lambda: first.update(
            result=request(port, 'POST', '/v1/audio/speech', json.dumps({'input': 'hold'}), TOKEN)))
        t.start()
        self.assertTrue(entered.wait(5))
        second = {}
        t2 = threading.Thread(target=lambda: second.update(
            result=request(port, 'POST', '/v1/audio/speech', json.dumps({'input': 'next'}), TOKEN)))
        t2.start()
        time.sleep(0.3)
        self.assertNotIn('result', second, 'worker limit was not enforced')
        gate.set()
        t.join(5)
        t2.join(5)
        self.assertEqual(first.get('result'), (200, WAV))
        self.assertEqual(second.get('result'), (200, WAV))


if __name__ == '__main__':
    unittest.main()
