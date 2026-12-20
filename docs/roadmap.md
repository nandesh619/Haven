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
- [x] Implement initial native Torznab search client and normalized result model.
- [x] Add bounded response handling and secure XML parser settings.
- [x] Add JVM fixtures for parsing and validation.
- [x] Import enabled torrent indexers from Prowlarr into Haven's local catalog.\n- [ ] Add Torznab capability discovery.
- [x] Persist imported Torznab indexers locally.\n- [ ] Add user-managed indexer settings and edit/remove UI.
- [ ] Add concurrent multi-indexer search and result aggregation.
- [ ] Validate adapters against lawful public indexer endpoints.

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
