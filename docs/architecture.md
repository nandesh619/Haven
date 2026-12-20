# Haven architecture

## Product boundary

Haven is a native Android application hosting personal-server capabilities on one Realme Pad. It is not a Linux distribution or Linux compatibility layer. It has no dependency on Termux, chroot/proot, Docker or a separately installed Linux root filesystem.

## Layers

1. Presentation: dashboard, setup, service controls and diagnostics.
2. Application/core: configuration, service registry, events and orchestration.
3. Domain engines: release parsing, quality evaluation, metadata matching and library rules. Keep these pure Kotlin where practical.
4. Adapters: Torznab HTTP/XML, metadata providers, storage access and download transport.
5. Platform integration: Android lifecycle, foreground services, notifications, boot receiver, network and storage APIs.
6. Native integration: JNI/C/C++ only when a measured requirement or audited ARM64 library justifies it.

## Lifecycle and reliability

Android is not a general-purpose init system. A foreground service with a user-visible notification can improve long-running work but cannot guarantee permanent process survival. Haven must persist recoverable state, expose explicit lifecycle and health status, use WorkManager for deferrable work, use foreground services only for eligible user-noticeable ongoing work, recover after process death and reboot without restart loops, and report battery, permission and storage restrictions.

Torrent recovery must persist the .torrent metadata, save path and user control state. Re-adding a torrent is not equivalent to validated fast-resume data: verify libtorrent's file recheck and fast-resume alert handling before claiming reliable crash recovery. The session currently belongs to the Activity; move it to a foreground service before claiming dependable background downloads.

Do not add a boot receiver until recovery behaviour and user consent are defined.

## Storage

Use app-private storage for configuration, databases, logs and internal state. Use the Storage Access Framework for user-selected media/download locations. Persist URI permissions and handle removable-volume disconnection. Avoid broad storage permissions without a demonstrated need.

## Network and security

- Bind local administration endpoints to loopback by default.
- Remote access must be explicit opt-in with authentication and a documented threat model.
- Never ship default credentials, API keys or tracker credentials.
- Store secrets using Android Keystore-backed encryption.
- Validate remote XML, JSON and metadata input; enforce response-size and timeout limits.
- Do not expose admin or download endpoints to the LAN by default.

## Upstream research and licensing

Sonarr, Radarr and Prowlarr may be studied as behavioural references for parsing, quality decisions and Torznab interoperability. Haven independently implements its own code and tests. Do not copy source, Cardigann definitions, artwork or assets without checking the exact license and compatibility. Record every third-party dependency, license and version before adding it.
