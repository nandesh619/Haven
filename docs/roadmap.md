# Development roadmap

Milestones are evidence-gated. Complete each with passing CI and target-device validation where platform behaviour is involved.

## M0 — Repository and build foundation
- [x] Define project boundary and architecture.
- [x] Add Android application skeleton.
- [x] Add first-pass release parser and unit tests.
- [ ] Run CI and fix build/test failures.
- [ ] Produce first debug APK artifact.

## M1 — Core host and diagnostics
- [ ] App configuration and build information.
- [ ] Structured logging with rotation and redaction.
- [ ] Service registry and explicit lifecycle state model.
- [ ] Dashboard reports app, storage and network health.
- [ ] Verify process-death and reboot behaviour.

## M2 — Release parsing and quality
- [ ] Expand parser fixtures using anonymised release examples.
- [ ] Add confidence and ambiguous outcomes.
- [ ] Define quality/source/codec models and profile ordering.
- [ ] Add size/runtime evaluation and explainable rejection reasons.
- [ ] Add property-based and regression tests.

## M3 — Native indexer engine
- [x] Keep existing Torznab client and optional Prowlarr import.
- [x] Add safe Cardigann YAML parsing for the v11 definition shape.
- [x] Extract definition metadata, search paths, inputs, rows, fields and download selectors.
- [x] Enforce definition size, alias, duplicate-key and nesting limits.
- [x] Extract per-path response types, JSON row attributes, request header names, settings and login requirements from real v11 definition shapes.
- [ ] Implement bounded template evaluation for common Cardigann expressions.
- [ ] Implement HTML parsing, selectors and the first safe filter set.
- [ ] Add remote definition catalogue and update/cache mechanism.
- [ ] Add native indexer browser, enable/disable and test controls.
- [ ] Add bounded concurrent search, result aggregation and deduplication.
- [ ] Validate compatible adapters against lawful public indexer endpoints.

## M4 — Library and metadata
- [ ] Movie and series models with Room persistence.
- [ ] Metadata-provider abstraction and matching workflow.
- [ ] Import/rename with dry-run preview.
- [ ] SAF-granted removable-storage support.

## M5 — Download subsystem
- [x] Evaluate native Android libraries and licensing (jlibtorrent Android ARM64 spike).
- [x] Import .torrent metadata and start real transfers.
- [x] Add pause, resume, stop and remove controls; validate live transfers on stock ARM64 Android.
- [x] Persist selected torrent metadata and last control state; re-add the torrent on app relaunch (initial recovery implementation).
- [ ] Verify partial-data recheck and recovery after force-stop/process death on device.
- [ ] Persist libtorrent fast-resume data and handle resume alerts safely.
- [ ] Move the session into a correctly typed Android foreground service.
- [ ] Validate notification, background execution, battery restrictions and reboot recovery.
- [ ] Validate removable-storage destinations and disconnection/reconnection on the Realme Pad.

## M6 — Streaming
- [ ] Evaluate Android-native HTTP serving and playback components.
- [ ] Local streaming with explicit network binding and access control.
- [ ] Validate direct play and HTTP range/seek behaviour.
- [ ] Transcoding is out of initial scope.

## M7 — Integrated release
- [ ] Unified dashboard and service controls.
- [ ] Backup/restore and migration format.
- [ ] Performance, memory, thermal and battery testing.
- [ ] Security review and recovery procedure.

## Initial non-goals
Multi-device compatibility, public cloud accounts, subscriptions, Play Store distribution, Docker/Linux userspace, transcoding and remote access enabled by default.
