# Changelog

## 0.2.0 — 2026-12-04

- Compose `DeviceStream` now shows a dark Back / Home / Recent row directly under the video. The video is fitted to the device's aspect ratio and the row matches its width, in portrait and landscape. Keys share the row on narrow widths and are enabled only while the stream is connected, control is allowed and the control channel is open.
- Stopped devices: new `deviceState` and `onResume` parameters show a "Device stopped" view with a Play button. A tap runs `onResume`, shows "Starting" until it returns, and shows Play again if the device is still stopped. The session stays owned by the app; the docs explain how to restart streaming once the device leaves `stopped`.
- New flags `showNavigation` and `showResumeButton` (both default `true`) turn the navigation row and the Play button off. An empty `navigationBar` slot still works.
- `StreamLabels` gains `resume`, `stopped` and `starting`, appended after existing parameters so positional calls keep their meaning.
- Breaking: the new `DeviceStream` parameters sit before the slot lambdas and `StreamLabels` gains parameters, so their JVM signatures change. Code compiled against 0.1.0 must be recompiled, and calls that pass the slot lambdas positionally must name them.
- `StreamNavigationBar` uses the new dark look; its signature and labels are unchanged.
- README: the install step now comes first.

## 0.1.0 — 2026-11-24

- Device streaming with automatic reconnection and codec selection.
- Remote touch, mouse, keyboard, clipboard and Android navigation input.
- Optional default Compose UI, theme tokens, labels and custom slots.
- Task approvals with subscription updates, polling and decision handling.
- Inbound video and connection statistics.
- Visibility and network lifecycle recovery.
- Device screenshots with typed failure and timeout errors.
- Per-connect `tokenProvider` with single-use keys, `errors` flow with failure reasons, and a deprecation warning for the legacy static token (still reused on reconnect until the legacy hard cut).
- Microphone and camera publish: startPublish / stopPublish with publish state and reasons, and a built-in control over the stream when the device supports it.
- Agent skill skills/mobilerun-device-stream for integrating the SDK.
