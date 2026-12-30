#!/usr/bin/env python3
"""NEST private Kokoro voice service. No inference network requests or transcript logs."""
import argparse
import hmac
import io
import ipaddress
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

VOICES = ("af_heart", "af_bella", "af_sarah", "am_michael", "am_adam", "bf_emma", "bm_george")
NETWORKS = tuple(ipaddress.ip_network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "100.64.0.0/10", "127.0.0.0/8"))


def private_bind(host):
    address = ipaddress.IPv4Address(host)
    return any(address in net for net in NETWORKS)


def validate(payload):
    if not isinstance(payload, dict):
        raise ValueError("Expected a JSON object")
    text, voice, speed = payload.get("input"), payload.get("voice", "af_heart"), payload.get("speed", 1.0)
    if not isinstance(text, str) or not text.strip() or len(text) > 4000:
        raise ValueError("Input must be 1–4000 characters")
    if voice not in VOICES:
        raise ValueError("Unsupported voice")
    if isinstance(speed, bool) or not isinstance(speed, (float, int)) or not 0.7 <= speed <= 1.3:
        raise ValueError("Speed must be between 0.7 and 1.3")
    if payload.get("model", "kokoro") != "kokoro" or payload.get("response_format", "wav") != "wav":
        raise ValueError("Only kokoro WAV synthesis is supported")
    return text, voice, float(speed)


def load_engine(models):
    import onnxruntime as ort
    import soundfile as sf
    from kokoro_onnx import Kokoro
    # All model weights are local. Explicitly disable optional ONNX telemetry.
    if hasattr(ort, "disable_telemetry_events"):
        ort.disable_telemetry_events()
    model_dir = Path(models)
    k = Kokoro(str(model_dir / "kokoro-v1.0.onnx"), str(model_dir / "voices-v1.0.bin"))
    def synthesize(text, voice, speed):
        audio, rate = k.create(text, voice=voice, speed=speed, lang="en-gb" if voice.startswith("b") else "en-us")
        result = io.BytesIO()
        sf.write(result, audio, rate, format="WAV", subtype="PCM_16")
        return result.getvalue()
    return synthesize


class VoiceServer(ThreadingHTTPServer):
    """Threaded server with a fixed number of concurrent synthesis workers."""
    daemon_threads = True
    allow_reuse_address = True
    request_queue_size = 32

    def __init__(self, address, handler, workers=2):
        if workers < 1:
            raise ValueError("workers must be at least 1")
        self._slots = threading.BoundedSemaphore(workers)
        super().__init__(address, handler)

    def process_request(self, request, client_address):
        # Wait for a free worker slot before starting a handler thread. While all
        # workers are busy, extra connections wait in the kernel accept queue.
        self._slots.acquire()
        try:
            super().process_request(request, client_address)
        except BaseException:
            self._slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._slots.release()


def handler_for(synthesize, token):
    class Handler(BaseHTTPRequestHandler):
        server_version = "NESTVoice/0.2"
        def setup(self):
            super().setup()
            self.connection.settimeout(15)
        def log_message(self, fmt, *args):
            # Deliberately never log URLs, keys, text, or IP addresses.
            return
        def respond(self, code, content, mime):
            self.send_response(code)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(content)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(content)
        def error(self, code, msg):
            self.respond(code, json.dumps({"error": msg}).encode(), "application/json")
        def do_GET(self):
            if self.path == "/health":
                self.respond(200, b'{"status":"ready","engine":"kokoro-local"}', "application/json")
            else:
                self.error(404, "Not found")
        def do_POST(self):
            if self.path != "/v1/audio/speech":
                self.error(404, "Not found"); return
            auth = self.headers.get("Authorization", "")
            if not hmac.compare_digest(auth, "Bearer " + token):
                self.error(401, "Speech token required"); return
            if self.headers.get("Transfer-Encoding") is not None:
                self.error(400, "Chunked request not supported"); return
            try:
                n = int(self.headers.get("Content-Length", "0"))
                if not 0 < n <= 32768: raise ValueError("Invalid request size")
                raw = self.rfile.read(n)
                if len(raw) != n: raise ValueError("Incomplete request")
                text, voice, speed = validate(json.loads(raw))
            except (ValueError, UnicodeError, TimeoutError):
                self.error(400, "Invalid speech request"); return
            try:
                wav = synthesize(text, voice, speed)
                if len(wav) > 16 * 1024 * 1024: raise ValueError("Response too large")
            except Exception:
                self.error(500, "Local synthesis failed"); return
            try:
                self.respond(200, wav, "audio/wav")
            except (BrokenPipeError, ConnectionResetError):
                return
    return Handler


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--models", required=True)
    p.add_argument("--bind", default="127.0.0.1")
    p.add_argument("--port", default=8880, type=int)
    p.add_argument("--workers", default=2, type=int, help="Concurrent requests to handle at once (1-8)")
    p.add_argument("--self-test", type=Path, help="Synthesize a short local WAV and exit")
    args = p.parse_args()
    if not private_bind(args.bind): p.error("Bind only to private LAN/Tailscale or loopback IPv4")
    if not 1024 <= args.port <= 65535: p.error("Port must be 1024–65535")
    if not 1 <= args.workers <= 8: p.error("Workers must be 1–8")
    token = os.environ.get("NEST_VOICE_TOKEN", "")
    if not args.self_test and (len(token) < 24 or not token.isascii()): p.error("Set NEST_VOICE_TOKEN to a long random ASCII token")
    engine = load_engine(args.models)
    if args.self_test:
        args.self_test.write_bytes(engine("Hey there! It's good to see you. I'm Nest, your local AI companion.", "af_heart", 1.0))
        print("Local voice WAV generated:", args.self_test); return
    http = VoiceServer((args.bind, args.port), handler_for(engine, token), workers=args.workers)
    print(f"NEST voice ready: http://{args.bind}:{args.port}/v1 (token required, {args.workers} workers)", flush=True)
    try: http.serve_forever()
    except KeyboardInterrupt: pass
    finally: http.server_close()

if __name__ == "__main__": main()
