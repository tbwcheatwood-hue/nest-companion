"""No model download required for protocol tests; use server.py --self-test for real synthesis."""
import http.client
import json
import threading
import unittest
import server

class Tests(unittest.TestCase):
    def test_validation(self):
        self.assertEqual(server.validate({'input':'test'}), ('test','af_heart',1.0))
        for value in ({'input':''},{'input':'test','voice':'missing'},{'input':'test','speed':True},{'input':'test','speed':float('nan')},{'input':'test','response_format':'mp3'}):
            with self.assertRaises(ValueError): server.validate(value)
        self.assertTrue(server.private_bind('100.64.0.10'))
        self.assertFalse(server.private_bind('0.0.0.0'))
        self.assertFalse(server.private_bind('8.8.8.8'))
    def test_http(self):
        token='a-random-test-token-for-fixtures';wav=b'RIFF'+b'\x00'*4+b'WAVE'+b'\x00'*40
        svc=server.HTTPServer(('127.0.0.1',0),server.handler_for(lambda *_:wav,token))
        t=threading.Thread(target=svc.serve_forever,daemon=True);t.start()
        def req(method,path,body=None,secret=None):
            c=http.client.HTTPConnection('127.0.0.1',svc.server_address[1],timeout=5)
            headers={'Content-Type':'application/json'}
            if secret: headers['Authorization']='Bearer '+secret
            c.request(method,path,body=body,headers=headers);r=c.getresponse();result=(r.status,r.read());c.close();return result
        try:
            self.assertEqual(req('GET','/health')[0],200)
            body=json.dumps({'input':'hello','voice':'af_heart'})
            self.assertEqual(req('POST','/v1/audio/speech',body)[0],401)
            self.assertEqual(req('POST','/v1/audio/speech',body,token),(200,wav))
            self.assertEqual(req('POST','/v1/audio/speech',json.dumps({'input':'test','voice':'bad'}),token)[0],400)
            self.assertEqual(req('POST','/unknown',body,token)[0],404)
        finally:
            svc.shutdown();svc.server_close();t.join(timeout=2)
if __name__=='__main__': unittest.main()
