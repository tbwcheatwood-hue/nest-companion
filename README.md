# N.E.S.T. — Networked Expressive Smart Terminal

A native, local-first Android desk companion powered by your own computer. A warm animated character lives on the phone while LM Studio, Ollama or Temu Borg handles model inference. No subscriptions, mandatory accounts, analytics, or cloud fallback. **Version 0.2.0 — Personality Studio**.

## What changed in 0.2

- An original animated visor with expressive irises, blinks, gaze following taps, eyebrows, cheek glows, a smile, and distinct thinking/listening/voicing/speaking/error states. Four face styles (Visor, Owl, Fox, Cat) in **Voice / style**. Four palettes (Aurora, Ember, Moonstone, Orchid), reduced motion, and a full-screen Focus mode (long-press the face again to exit).
- Local neural Kokoro speech via the included authenticated desktop server; seven character voice choices, preview, adjustable speaking pace. Offline Android TTS remains selectable, with installed English voices and pitch control. No silent fallback if the selected speech service fails.
- Less robotic model instructions, while preserving the three existing provider profiles, model discovery, chat streaming, stop, offline speech recognition, and review-before-send.
- Updated APK preserves `com.nest.companion`, prior profile settings and signing identity when upgrading from the original personal preview. Source builds using a different signature cannot update that preview in place.

## Quick start on Android

1. Install the APK on Android 8+ (Android 12+ required for the on-device speech recognizer), allowing sideloading for this install if necessary. For a personal-preview update, install over the previous version. Do not uninstall if you want to retain your saved settings.
2. Connect the phone to the same trusted network or Tailscale network as your desktop. In **Connect**, choose a provider and enter its actual local server address, not `localhost`. Example values below are placeholders.
3. **Find models** lists real model IDs. Select a locally hosted model, **Test chat** sends an actual inference request. Save & select. Tap **Talk** to dictate and review the text before sending, or type it directly.

| Provider | Example base URL | Authentication |
| --- | --- | --- |
| LM Studio | `http://192.168.x.x:1234/v1` | configured LM Studio API token; otherwise blank |
| Ollama | `http://192.168.x.x:11434/v1` | blank for a local unproxied server; token if a protected proxy expects it |
| Temu Borg | `http://192.168.x.x:8080/v1` | normal gateway key, not admin key |

Enable LM Studio's **Serve on Local Network** and load a model. Ollama needs to listen on an address reachable from the phone; restrict it to trusted private devices. Temu Borg routes through its gateway; verify actual routing and select local models. Tailscale encrypts between peers; ordinary HTTP on Wi-Fi is not encrypted. TLS certificates are validated for HTTPS. HTTP destinations must be private IPv4 literals (including Tailscale), never public endpoints. No public port forwarding. N.E.S.T. does not change server configuration. The caller must ensure actual models stay local within the selected server, including any upstream routing used by Temu Borg or Ollama.

## Natural speech: NEST Voice on Linux

Kokoro is an independent compact neural text-to-speech model, not an LM Studio chat model. One-time setup downloads the pinned ONNX model (311 MiB), voice bank (27 MiB) and Python dependencies. Subsequent synthesis uses local files and CPU; no cloud API key or model downloads per response. Requires Linux, Python 3.10–3.13 with venv and pip, curl, and sha256sum. On a Debian-family system missing venv install the appropriate `python3-venv` package first.

From the extracted project folder:

```bash
bash voice-server/setup.sh
bash voice-server/run.sh
```

The second command defaults to the desktop's Tailscale IPv4. If you are using Wi-Fi without Tailscale, supply the desktop's private LAN IP:

```bash
bash voice-server/run.sh 192.168.x.x
```

The script prints the base URL and a random private speech token. Keep the terminal open while using neural voice. To keep it running without a terminal, install the systemd user service instead:

```bash
bash voice-server/install-service.sh 192.168.x.x
```

Without an argument the script uses the desktop's Tailscale IPv4. It writes `~/.local/share/nest-voice/voice.env`, installs `nest-voice.service` under `~/.config/systemd/user/`, starts it, and prints the URL and token. Check it with `systemctl --user status nest-voice` and read logs with `journalctl --user -u nest-voice`. The server handles concurrent requests with a fixed worker pool (default 2, set `--workers 1` to `8`). A busy synthesis does not block `/health` or a second request.

On the phone tap **Voice / style**, choose **Neural LAN**, enter the displayed URL and token, select a voice (`af_heart` is a warm feminine voice, `am_michael` a masculine voice), adjust the pace, and tap **Preview selected voice**. Save. For offline Android voice, choose **Android**, select an installed offline voice, and preview.

The server binds only the exact private IPv4 selected, requires a separate bearer token, limits request length and allowed voices, does not log prompt text, and does not retain generated files. It uses an explicit local `/v1/audio/speech` request with WAV output. Android temporarily caches audio in private storage and removes it after playback/cancel and at next app start. On ordinary Wi-Fi use only a trusted network or a properly configured HTTPS reverse proxy; Tailscale is recommended. Do not expose the server to the internet. The included server has no speech recognition endpoint, admin operations, or tools. The app has no background microphone listening.

## Architecture

- `app/src/main/java/com/nest/companion/MainActivity.java`: native UI, Canvas face, voice/style preferences and review-before-send on-device recognition, conversation and playback lifecycle.
- `ApiClient.java`: actual OpenAI-compatible private network models/chat and speech endpoints; SSE, cancellation, bounded reads, error handling, no redirects to cloud.
- `SecretStore.java`: Android Keystore-backed encryption for provider and speech tokens.
- `app/src/main/res/xml/network_security_config.xml`: cleartext HTTP allowlist. HTTPS works for every host; unencrypted HTTP works only for the IP addresses listed in this file.
- `voice-server/server.py`: standalone authenticated Kokoro ONNX speech adapter with a limited worker pool, `setup.sh` verifies SHA-256 of model files, `run.sh` binds private address, `install-service.sh` and `nest-voice.service` run it as a systemd user service.

No embedded web UI, automatic shell execution, camera streams, or manipulative autonomous actions. Session transcript is currently in memory only; settings and secured credentials persist. Changing provider clears chat context. Camera vision, memory, reminders, and independently approved Tim's MCP Bridge / optional dock workflows remain planned, not implemented.

## Build and tests

This is a standard Gradle Android project. Use JDK 17 and an Android SDK with platform 35 (set `ANDROID_HOME` or `ANDROID_SDK_ROOT`).

```bash
./gradlew :app:assembleDebug          # debug APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # signed release APK: app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest      # ApiClient tests
```

**Download the installable APK:** open the latest green CI run on GitHub under **Actions**, then download the artifact **`nest-release-apk`**. The zip contains `app-release.apk`. Install it over the existing app to keep settings and data. A release build upgrades an existing install only when it uses the same preview signing key (same certificate) and the same or higher `versionCode`.

**Signing and repository secrets:** the preview signing key is not included in the repository. CI signs `app-release.apk` with the real preview key from these repository secrets (Settings → Secrets and variables → Actions):

- `NEST_KEYSTORE_BASE64` (required): `base64 -w0 nest-preview.jks` of the preview keystore, whose key alias is `nest`.
- `NEST_KEYSTORE_PASSWORD` (required): the keystore password.
- `NEST_KEY_PASSWORD` (optional): the key password; defaults to `NEST_KEYSTORE_PASSWORD`.
- `NEST_CERT_SHA256` (optional): the expected signer certificate SHA-256. When set, CI fails if the APK signer does not match.

CI fails, and uploads no APK, if a required secret is missing, the keystore has no alias `nest`, the password is wrong, or the APK has no valid signature. Never commit keys or credentials.

For a local signed release, set `NEST_KEYSTORE` (path to the keystore, alias `nest`), `NEST_KEYSTORE_PASSWORD` and optionally `NEST_KEY_PASSWORD`, then run `./gradlew :app:assembleRelease`. The output is `app/build/outputs/apk/release/app-release.apk`.

GitHub Actions (`.github/workflows/ci.yml`) builds and signs the release APK, runs the Android unit tests and the voice server tests on every push and pull request, and uploads the signed APK as `nest-release-apk`.

**Cleartext HTTP allowlist:** Android's network security config cannot match IP ranges, so the app denies unencrypted HTTP by default and permits it only for the hosts listed in `app/src/main/res/xml/network_security_config.xml`. The file ships with the example address `192.168.1.100`. Before you build, add your desktop's private LAN IPv4 or Tailscale IPv4 address there (for example `192.168.4.20` or `100.64.0.10`), or use an `https://` URL. Otherwise the system blocks the request and the app shows a message that names this file.

- `app/src/test/java/com/nest/companion/ApiTest.java` verifies model lists, actual expected chat and speech request paths/payloads, bearer headers, streaming boundaries, failures, cancellation, and private endpoint validation using JVM-controlled HTTP fixtures (external org.json 20240303 tested). 65 assertions passed. It runs as a JUnit test on the JVM (`./gradlew :app:testDebugUnitTest`).
- Run `cd voice-server && python3 -m unittest -v test_server.py` for local HTTP/auth, validation, concurrency and worker-limit fixture tests. `setup.sh` runs actual neural synthesis as a separate self-test. Real Kokoro 0.7.0 HTTP synthesis on CPU also produced a valid 24 kHz WAV in the development environment; this is not a measurement on the TCL or your PC.
- APK compiled against Android 34, v2/v3 signature verified, same certificate as the first preview. Version 0.1 was user-confirmed working on TCL; 0.2 physical device UI, voice playback, discovery and model inference have not yet been manually retested on the phone or desktop network.

## Credits and references

Original N.E.S.T. Java/Canvas implementation. The earlier [Super-LOOI](https://github.com/GrinZero/super-looi) inspired the idea; its source and artwork were not incorporated. [Kokoro-ONNX](https://github.com/thewh1teagle/kokoro-onnx) is MIT, [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) model and voices Apache-2.0; referenced dependency licenses apply. Weights are downloaded from upstream and not redistributed in this repository. [LM Studio API](https://lmstudio.ai/docs/developer/openai-compat), [Ollama API](https://docs.ollama.com/api/openai-compatibility), [Temu Borg](https://github.com/tbwcheatwood-hue/Temu_Borg).
