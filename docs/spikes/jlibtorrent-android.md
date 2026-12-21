# jlibtorrent Android feasibility spike

## Purpose

Prove that FrostWire jlibtorrent can load and initialize its native libtorrent session inside Haven on the target Realme Pad before building the download manager or media automation.

This spike is isolated on `spike/jlibtorrent-android`. It must not destabilize the main branch.

## Candidate

- Artifact: `com.frostwire:jlibtorrent-android:2.1.3.4@aar`
- Repository: `https://dl.frostwire.com/maven`
- Target ABI: `arm64-v8a`
- Minimum Android API: 26
- Target device: Realme Pad (2021), Android 13, ARM64

The AAR includes Java bindings and Android native libraries. Keep the version pinned during the experiment.

## Current spike scope

The first build performs a native engine smoke test:

1. Load jlibtorrent JNI.
2. Read jlibtorrent and libtorrent version/revision.
3. Start a `SessionManager`.
4. Stop the session cleanly on a worker thread.
5. Enumerate Android app-specific external storage directories.
6. Probe write/delete access to each returned directory.

This first test does **not** yet download a torrent.

## Storage strategy

Test app-specific external storage returned by `Context.getExternalFilesDirs(null)` first. Android may expose an app-specific directory on portable microSD, which provides a normal filesystem path suitable for a native library.

Do not assume that a Storage Access Framework URI can be passed directly to libtorrent as a filesystem path. Arbitrary user-selected SAF locations require a separate compatibility design and test.

## Next test after engine smoke test

Use a legally distributable test torrent, such as a Linux distribution image, and verify:

- Torrent metadata can be loaded.
- Session can discover peers and connect.
- Download writes to the selected app-specific microSD directory.
- File contents pass the torrent's hash verification.
- Pause and resume work.
- Resume data can be saved and restored after process restart.
- Screen-off operation is tested separately with an appropriately declared foreground service.

## Acceptance criteria

### Gate A — Native compatibility

- [ ] APK builds with ARM64 native library.
- [ ] App installs and launches on the Realme Pad.
- [ ] JNI library loads without `UnsatisfiedLinkError`.
- [ ] Version and revision are reported.
- [ ] Session starts and stops without crash.
- [ ] SELinux remains enforcing.
- [ ] No Termux, proot, chroot, Docker or external Linux userspace.

### Gate B — Removable storage

- [ ] microSD is enumerated.
- [ ] App-specific directory on microSD is identified as removable.
- [ ] Native library can create and write files there.
- [ ] Storage remains accessible after app restart.
- [ ] Behaviour after safe card removal/reinsertion is documented.

### Gate C — Actual download

- [ ] Legal test torrent metadata is accepted.
- [ ] Peers are discovered.
- [ ] Payload is downloaded to microSD.
- [ ] Hash verification succeeds.
- [ ] Pause/resume works.
- [ ] Resume after app restart works.

### Gate D — Background execution

- [ ] Active download uses an appropriate Android foreground service.
- [ ] Notification is visible and actionable.
- [ ] Screen-off download continues under tested conditions.
- [ ] Stop/restart behaviour is predictable.
- [ ] Android 13 and target-SDK 35 foreground-service requirements are met.

## Important restrictions

- Do not add a foreground service until the actual download workload and service type are implemented and justified.
- Do not request broad storage permissions as a shortcut.
- Do not disable SELinux.
- Do not add root requirements to the spike.
- Do not merge the dependency into main until device testing is complete.
- Do not claim Android background execution is guaranteed.

## Decision

- **Pass:** Continue with jlibtorrent behind a Haven download-engine interface.
- **Partial pass:** Investigate storage or lifecycle limitations before expanding scope.
- **Fail:** Capture logcat, native crash details and device conditions; evaluate an alternative engine before proceeding.
