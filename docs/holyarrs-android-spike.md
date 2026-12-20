# HolyArrs Android host spike

## Decision

Use HolyArrs as a transitional working management engine inside Haven, presented through Android WebView, while keeping Haven's long-term direction as a native Kotlin application. This spike is not a commitment to keep the WebView UI permanently and does not replace the native Kotlin roadmap.

## Why this is a spike

HolyArrs is a Go application with a bundled web UI and local HTTP/JSON API. Its pure-Go dependency stack appears promising for ARM64, but a Linux ARM64 executable is not automatically an Android executable. Validate an Android-targeted build and process launch on-device before investing in UI integration.

## Proposed runtime

1. Build HolyArrs for Android ARM64 using a supported Go Android target and `CGO_ENABLED=0`, after verifying the project's Go version and build instructions.
2. Package the resulting executable as an Android native payload under the ARM64 JNI library directory, using a packaging mode that makes the file available in the installed app's native library directory.
3. From a user-initiated start action, launch the process from a foreground service and pass an app-private config directory and explicit environment.
4. Bind the HTTP server to loopback only and expose the UI at `http://127.0.0.1:6262`.
5. Load that local origin in a WebView with JavaScript enabled only for this trusted local app content. Deny arbitrary external navigation and file/content access unless a tested feature requires it.
6. Keep Transmission as a separate download engine through its RPC interface. Jellyfin remains a separate service/integration.

## Android-specific validation gates

Do not assume any of these work until verified on the target Realme Pad (Android 13, ARM64):

- Go Android-target binary starts under the app UID and SELinux enforcing.
- Executable packaging and permissions work on supported Android versions.
- DNS resolution, TLS trust roots, timezone data, temporary directory and writable config paths are correct.
- The process is stopped cleanly when the user stops the service; stale processes and port conflicts are handled.
- The foreground-service type and notification comply with the target SDK and Android background-execution rules.
- Process death, user force-stop, reboot and battery restrictions are reported honestly; no permanent-survival promise.
- WebView can reach loopback and cannot navigate to untrusted origins.
- Config, SQLite databases and logs remain in app-private storage.
- Media/download paths use Android-supported storage access and persistable URI permissions where appropriate.

## Implementation sequence

### H0 — Build and launch proof

- Pin and record the upstream HolyArrs release/commit and Go toolchain.
- Build an Android ARM64 binary in CI.
- Inspect ELF architecture and dependencies.
- Package it in a minimal debug APK.
- Add a minimal process-start/stop test screen and diagnostic log output.
- Verify start, health endpoint, stop and restart on the Realme Pad.

### H1 — WebView host

- Add the foreground service with a user-visible notification and explicit start/stop controls.
- Add loopback-only WebView with loading, offline, retry and service-stopped states.
- Restrict navigation to the local HolyArrs origin.
- Persist config and database under app-private storage.

### H2 — Usable integration

- Validate HolyArrs setup, metadata configuration and indexer connectivity.
- Connect an independently running Transmission instance.
- Test downloads and library imports using a single shared parent directory where possible.
- Measure idle RAM, CPU, battery and storage behaviour on the tablet.

## Exit criteria

The spike is successful only when the APK installs and launches HolyArrs on the target device without root-dependent execution, the local UI loads, data survives app restarts, the service can be stopped cleanly, and a real Transmission-backed test download completes.

If Android execution or lifecycle restrictions make this unreliable, stop and reassess rather than weakening SELinux or silently adding a Linux userspace dependency.

## Long-term direction

Haven's Kotlin core and native modules remain the destination. The spike should expose useful contracts and operational lessons (configuration, health, indexer behaviour, download integration) that can inform the native implementation. Do not copy HolyArrs source code or assets without a separate license and compatibility review.
