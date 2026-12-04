<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/mobilerun-dark.png" />
    <source media="(prefers-color-scheme: light)" srcset="assets/mobilerun.png" />
    <img src="assets/mobilerun.png" alt="Mobilerun" height="44" />
  </picture>
</p>

<h1 align="center">mobilerun-android</h1>

<p align="center">
  <strong>Kotlin library for embedding Mobilerun device streams in Android apps.</strong><br />
  Live WebRTC video, remote input and task approvals, with optional Compose UI.
</p>

<div align="center">

<a href="https://docs.mobilerun.ai/partners">🤝 Partner guide</a>
·
<a href="https://docs.mobilerun.ai">📕 Documentation</a>
·
<a href="https://cloud.mobilerun.ai">☁️ Mobilerun Cloud</a>

[![Version](https://img.shields.io/badge/version-0.1.0-blue.svg)](#install)
[![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84.svg)](#install)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Discord](https://img.shields.io/discord/1360219330318696488?color=white&label=Discord&logo=discord&logoColor=white)](https://discord.gg/ZZbKEZZkwK)

[React](https://github.com/droidrun/mobilerun-react) · **Android** · [iOS](https://github.com/droidrun/mobilerun-swift) · [Flutter](https://github.com/droidrun/mobilerun-flutter)

</div>

## Install

Configure Maven Central in `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

Add the Compose SDK to your app module with group `ai.mobilerun` and version `0.1.0`:

```kotlin
dependencies {
    implementation("ai.mobilerun:mobilerun-stream-compose:0.1.0")
}
```

For a View host, use `ai.mobilerun:mobilerun-stream-android:0.1.0` instead.
See [package and artifacts](docs/package.md) for module details and headless JVM use.

> **Building Mobilerun phones into your platform?** Start with the [Partner guide](https://docs.mobilerun.ai/partners). It walks through the API key, one phone per user, stream keys and live viewing step by step.

<table>
<tr>
<td width="280" align="center">
<img src="assets/preview.png" alt="Live device video with Android navigation controls" width="260" />
</td>
<td>
<strong>In this package</strong>
<ul>
<li><code>DeviceStreamSession</code> — connection, recovery and stream state.</li>
<li><code>StreamCredentials</code> — target URL and per-connection token provider.</li>
<li><code>DeviceStreamView</code> — interactive video for View hosts.</li>
<li><code>DeviceStream</code> — Compose video, default navigation and a stopped-device view with Play.</li>
<li><code>StreamTheme</code> — colors, typography and white-label tokens.</li>
<li><code>TaskApprovalController</code> — approval polling and decisions.</li>
<li><code>TaskApproval</code> — Compose approval card.</li>
</ul>
<strong>Requirements</strong>
<ul>
<li>Android 7.0+ (API 24); Android SDK 36 to build.</li>
<li>JDK 17 and Kotlin 2.4.21.</li>
<li>A Mobilerun API key on your server.</li>
</ul>
</td>
</tr>
</table>

## Quick start

1. Your server mints a short-lived stream key for one device with your API key
   using `client.streamTokens.create`. Follow the [Partner guide](https://docs.mobilerun.ai/partners).
2. Your app's `tokenProvider` asks your server for a key before each connection.
3. The SDK opens the stream with that key, one key per connection, and reconnects with a fresh one.

On your Node server, install `@mobilerun/sdk@6.3.0` and keep `MOBILERUN_API_KEY` in the server environment.
Return a fresh key to the authorized app for every connection:

```js
import { MobilerunSDK } from '@mobilerun/sdk';

// Node server only. Authenticate the user and authorize this device before minting.
const client = new MobilerunSDK({
  apiKey: process.env.MOBILERUN_API_KEY,
  maxRetries: 0,
});
const allowedOrigins = ['https://app.example.com']; // optional browser origin policy
const { key, keyId, expiresAt } = await client.streamTokens.create({
  deviceId,
  ttlSeconds: 120,
  allowedOrigins,
});
res.writeHead(201, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
res.end(JSON.stringify({ key, keyId, expiresAt }));
```

REST fallback: `POST /v1/identity/stream-keys` with bearer API-key authentication on the server.

In your app, `backend` below is your own client for that server:

```kotlin
val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
val session = DeviceStreamSession(context, credentials = {
    StreamCredentials(url = streamUrl, tokenProvider = { backend.mintStreamKey(deviceId) })
}, scope = scope)
session.start()
// Inside your composable:
StreamTheme { DeviceStream(session, Modifier.fillMaxSize()) }
// On screen disposal:
session.close(); scope.cancel()
```

To react to failures, collect `session.errors`: each failed attempt reports a `reason`
(`CredentialsUnavailable`, `TokenRejected`, `ConnectionRefused`, `Disconnected`, …), its `attempt`
and `final` once retries stop. See [Stream keys](docs/stream-keys.md#errors).
Every user-visible string comes from `StreamLabels`. The static `StreamCredentials(url, token)` form is legacy and deprecated: it reuses the same token on reconnect, so single-use keys need `tokenProvider`.

Never ship an API key in the app. Never cache keys or automatically retry mint requests.
For the runnable sample, see [TESTING.md](TESTING.md).

## Guides

Coding agents: use the [Mobilerun device stream skill](skills/mobilerun-device-stream/SKILL.md) for Kotlin integration.

| Guide | Covers |
|---|---|
| [Stream keys](docs/stream-keys.md) | Token provider, deadlines, secure URLs and legacy credentials |
| [Package](docs/package.md) | Modules, supported API, configuration and Maven Central artifacts |
| [Video and input](docs/video-and-input.md) | View and Compose hosts, touch, keyboard, IME and navigation |
| [Default UI](docs/default-ui.md) | Chrome, labels, themes and white-label slots |
| [Task approvals](docs/task-approvals.md) | Backend callbacks, polling, decisions and approval cards |
| [Lifecycle](docs/lifecycle.md) | Session ownership, visibility, network recovery and credentials |
| [Statistics](docs/stats.md) | Stream stats, benchmark and hardening checks |

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for builds, tests, conformance fixtures and release guidance.
Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md).

## License

[Apache-2.0](LICENSE). App distributors must also retain applicable dependency licenses and notices;
see [third-party notices](THIRD_PARTY_NOTICES.md).

### Microphone and camera

Supply per-device `StreamConfig(publishCapabilities = …)` from your backend to enable optional local
microphone/camera injection. After host runtime permission and viewer connection,
`session.startPublish(PublishOptions(audio = true, video = true))` returns when active;
`session.stopPublish()` releases capture without stopping viewing. Observe `session.publishState`
and publish errors through `session.errors` (`operation == "publish"`). Reconnect never resumes
capture. The default Compose UI includes a hideable, labelled microphone/camera pill.
See [Publishing](docs/publishing.md) for permissions, capabilities, errors and UI options.
