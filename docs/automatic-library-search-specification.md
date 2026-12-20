# Automatic library search specification

## Goal

Haven should monitor a user's own media library, identify wanted movies and missing TV episodes, search configured indexers, rank candidate releases, and either request approval or queue an eligible release through Haven's own download subsystem.

This is a native Android capability. It must not require Prowlarr, Radarr, Sonarr, qBittorrent, Docker, Termux, or a separate server.

## Scope and boundaries

- Search only media the user has explicitly added to Haven's library or wanted list.
- Use metadata-provider identifiers (TMDB IDs where available) to avoid title-only matching.
- Use user-configured indexers and their documented APIs. Respect provider authentication, rate limits, terms, and access controls.
- Do not bundle credentials, API keys, or provider definitions copied from projects without a compatible license review.
- Downloads must be limited to content the user is authorized to obtain.
- Automatic mode must be opt-in and visibly configurable.

## Domain model

Persist at least:

- MediaItem: stable Haven ID, media kind, title, year, external IDs, monitored flag.
- MovieFile: media item ID, URI, size, parsed release metadata, availability state.
- Series, Season, and Episode: stable IDs, season/episode numbering, air/availability state, monitored state.
- IndexerConfig: endpoint, enabled state, capabilities, encrypted credential reference, rate-limit settings.
- SearchJob: target media/episode, reason, state, timestamps, retry metadata.
- ReleaseCandidate: source indexer, title, external IDs, magnet/download URI, size, swarm metadata, parsed quality, match confidence, rejection reason.
- DownloadTask: candidate reference, engine task ID, state and progress.

Store secrets using Android Keystore-backed encryption. Never put credentials in logs.

## Missing-media detection

### Movies

A monitored movie is missing when no valid movie file is associated with it in the selected library location. A file is valid only after a successful scan and metadata match; a partial or corrupt file must not count as present.

### TV episodes

An episode is eligible when it is monitored, has aired or is otherwise available according to trusted metadata, and no valid matching episode file exists. Specials and season packs must be handled explicitly. Do not treat an entire season as missing when some episodes are already present.

### Reconciliation

Library scans must be idempotent. Re-running a scan must not create duplicate media records, jobs, or download tasks. Storage disconnection must produce an unavailable state, not mass deletion.

## Search pipeline

1. Select monitored missing targets.
2. Apply per-item and global cooldowns to avoid repeated searches.
3. Build a query using title, year, season/episode identifiers, and external IDs where supported.
4. Search enabled compatible indexers with bounded concurrency and timeouts.
5. Parse and normalise results into ReleaseCandidate records.
6. Match candidate titles against the intended movie/episode; reject ambiguous or mismatched results.
7. Evaluate user quality profile, size limits, language, source, codec, resolution, and release preferences.
8. Deduplicate equivalent releases across indexers.
9. Sort candidates using an explainable score; retain rejection reasons for diagnostics.
10. In approval mode, show candidates to the user. In automatic mode, queue only candidates meeting strict match and profile thresholds.
11. Record the decision and prevent duplicate queue submissions.

A failed indexer must not prevent results from other indexers from being processed.

## Scheduling and Android lifecycle

- Use WorkManager for periodic, deferrable library scans and search cycles.
- Use unique work names and persisted job state to prevent overlapping duplicate runs.
- Respect Android's minimum periodic-work interval and do not promise exact execution times.
- Use a user-visible foreground service only for a genuinely ongoing, user-noticeable download workload and only with the correct declared service type for the target Android version.
- Recover persisted jobs after process death and reboot without restart loops.
- Provide a manual Search now action.
- Expose last scan, last search, next eligible run, indexer errors, and battery/storage constraints in the UI.

## User controls

- Global automatic search toggle (off by default).
- Per-movie and per-series monitoring toggles.
- Search interval and per-indexer rate limits.
- Quality profiles and minimum match confidence.
- Approval-required mode (initial default).
- Maximum concurrent searches and downloads.
- Retry/cooldown settings.
- Exclude unwanted languages, editions, qualities, or release groups.
- Pause all automation.

## Initial implementation phases

### A — Domain and persistence
Create pure Kotlin models and repository interfaces; add Room entities/DAOs and migration tests. No network calls in this phase.

### B — Library reconciliation
Implement SAF-backed scanning, metadata matching interfaces, movie/episode availability states, and idempotency tests.

### C — Indexer adapter
Implement Torznab capability discovery and safe RSS/XML parsing with response-size limits, timeouts, category mapping, and fixture-based tests. Do not add live indexer credentials or bundled provider lists.

### D — Search coordinator
Implement query construction, bounded concurrency, cooldowns, candidate matching, deduplication, quality evaluation, and explainable decisions.

### E — Download integration
Connect accepted candidates to Haven's own download abstraction. Keep the engine behind an interface so the native engine can be selected after dependency and licence review.

### F — Android scheduling and UI
Add WorkManager scheduling, opt-in controls, status/diagnostics screens, and process-death/reboot tests.

## Acceptance criteria

- Repeated scans do not create duplicate records or jobs.
- Existing files are not queued again.
- Missing aired episodes can be identified independently, including partially complete seasons.
- Search results from one failing indexer do not discard successful results from others.
- Ambiguous title matches are never automatically queued.
- Duplicate releases from multiple indexers are collapsed.
- Automatic mode is off by default and approval mode works end-to-end first.
- Search and download state survives process death and app restart.
- Credentials are encrypted at rest and redacted from logs.
- Unit, integration-fixture, Room migration, and Android lifecycle tests pass in CI.

## Non-goals for the first implementation

- Transcoding.
- Remote access enabled by default.
- Guaranteed exact-time background execution.
- Scraping websites that do not provide an authorised, documented interface.
- Copying source code or indexer definitions from Radarr, Sonarr, or Prowlarr.
