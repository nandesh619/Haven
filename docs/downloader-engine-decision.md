# Haven downloader engine decision

Date: 2026-12-20
Branch: feature/libretorrent-integration
Target: Android ARM64; personal-use build

## Decision

Keep the existing FrostWire jlibtorrent Android AAR as Haven's downloader engine for this integration stage. Do not embed LibreTorrent's application source and do not replace the engine solely to imitate LibreTorrent.

Current Haven dependency:
- `com.frostwire:jlibtorrent-android:2.1.3.4@aar`
- ARM64-only native ABI filter
- Existing Haven repository and foreground-service integration already use this API.

LibreTorrent is a mature Android torrent client and a useful reference implementation. Its current source uses `org.libtorrent4j:libtorrent4j:2.1.0-38` and has a substantial application architecture (Room, RxJava, WorkManager, UI and other libraries). It is not a small drop-in dependency. Porting the whole app would add unnecessary code and lifecycle complexity; changing the engine now would also invalidate Haven's existing FrostWire API integration and require a full re-test.

## Lightweight architecture

1. Keep one process-wide native torrent session. Never create one session per torrent.
2. Keep the engine behind a small Haven-owned interface so the implementation can be replaced later without rewriting the UI.
3. Keep only compact torrent metadata in the persistent store. Do not persist high-frequency status snapshots.
4. Use libtorrent fast-resume data for restart recovery; save it on pause, removal and orderly shutdown, and validate it before reuse. A torrent metadata file alone is not fast-resume data.
5. Restore torrents serially on a worker thread and avoid racing Activity and Service restore calls.
6. Keep the foreground service as the sole owner of long-running session lifecycle. The Activity observes and controls it; it must not start a second session.
7. Use one bounded status sampler for the list and notification. Avoid per-torrent timers, repeated full-list rebuilds and aggressive polling.
8. Keep ARM64 native libraries only for Haven's supported devices. Do not bundle unused ABIs or import LibreTorrent's unrelated UI/features.
9. Use conservative connection, active-download and upload limits as defaults. Expose advanced limits later rather than allowing an unbounded number of peers or active torrents.

## Memory policy

The main RAM consumers are native libtorrent peer connections, piece/block caches, queued disk I/O and concurrent active torrents—not the Kotlin torrent list. The first profile should therefore cap:
- global peer connections;
- per-torrent peer connections;
- active downloads and active seeds;
- queued disk operations and cache size, where supported by the pinned engine API.

Do not guess setting names or values. Confirm the exact FrostWire/jlibtorrent API and defaults, then measure on a real device with a repeatable test torrent before selecting defaults. The current app has not yet been benchmarked for peak RSS, so no RAM-saving claim is made.

## Required reliability work before calling the downloader mature

- Replace SharedPreferences JSON as the authoritative torrent database with a small durable store (Room or SQLite).
- Persist and restore native fast-resume data.
- Make restore idempotent and serialize all session mutations.
- Make duplicate detection correct for v1, v2 and hybrid torrents.
- Handle missing/corrupt resume data by falling back to metadata recheck.
- Test app process death, device reboot, network loss, storage unmount/remount, pause/resume and removal.
- Run a legal test torrent through completion and verify the payload hash.
- Measure memory with one, three and five active torrents, recording peak process RSS and native heap where available.

## Acceptance rule

A candidate engine is only better if it demonstrates lower measured memory or better reliability on the target device without losing required features. Until that evidence exists, keeping the already-integrated engine is the lower-risk choice.
