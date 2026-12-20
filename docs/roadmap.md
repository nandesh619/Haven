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

## M3 — Indexer interoperability
- [ ] Torznab capability discovery.
- [ ] Movie, TV and general search requests.
- [ ] Safe RSS/XML parsing with size and time limits.
- [ ] Normalise categories, identifiers, magnet/download links and swarm metadata.
- [ ] Test against local fixtures before live indexers.

## M4 — Library and metadata
- [ ] Movie and series models with Room persistence.
- [ ] Metadata-provider abstraction and matching workflow.
- [ ] Import/rename with dry-run preview.
- [ ] SAF-granted removable-storage support.

## M5 — Download subsystem
- [ ] Evaluate native Android libraries and licensing.
- [ ] Queue, pause/resume, retry and integrity reporting.
- [ ] Validate background execution and storage on the tablet.

## M5A — Automatic library search
- [ ] Reconcile monitored movies and individual TV episodes against the library.
- [ ] Create idempotent missing-media search jobs.
- [ ] Apply per-item cooldowns and bounded indexer concurrency.
- [ ] Match, deduplicate and rank release candidates with explainable decisions.
- [ ] Add approval-first queueing, then opt-in automatic queueing.
- [ ] Add WorkManager scheduling and persisted recovery state.
- [ ] Add unit, fixture, database and Android lifecycle tests.

Design specification: [Automatic library search](automatic-library-search-specification.md).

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
