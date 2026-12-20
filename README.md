# Haven

**Your private digital space.**

Haven is an independent, native Android personal home-server platform, initially engineered for the Realme Pad (2021) running Android 13.

The goal is to turn one Android tablet into a self-contained home server for media discovery, organisation, downloading and streaming—without requiring a Linux userspace.

## Project principles

- **Android-native first:** Kotlin and Android SDK APIs for application, lifecycle, storage and networking.
- **No Linux layer:** no Termux, chroot, proot, Debian/Alpine installation or Docker dependency.
- **Device-focused:** optimise and validate on the Realme Pad (MT6768, ARM64, Android 13) before considering anything else.
- **Composable services:** independently testable modules managed by a common host and supervisor.
- **Honest persistence:** use Android foreground-service and boot-start mechanisms where appropriate; never promise immunity from Android process management.
- **Security by default:** least privilege, explicit network exposure, secure local configuration and no hard-coded credentials.
- **Independent implementation:** upstream projects may inform behaviour and interoperability. Their source code, assets and definitions are not copied without an explicit compatible-license review.

## Planned capabilities

| Area | Responsibility |
|---|---|
| Haven Core | App shell, configuration and service registry |
| Haven Supervisor | Service lifecycle, health checks and recovery |
| Haven Parser | Release-name and media metadata parsing |
| Haven Quality | Quality definitions, profiles and ranking |
| Haven Index | Torznab indexer discovery and search |
| Haven Library | Movie and series organisation |
| Haven Download | Download engine integration and management |
| Haven Stream | Local media serving and playback |
| Haven Dashboard | Unified status and administration |

## Current status

This repository now contains the architecture, engineering constraints, Android application shell, first-pass release parser, initial quality evaluator and JVM unit tests. GitHub Actions is building and testing the project. Features will be added in small, verifiable steps.

See [Architecture](docs/architecture.md), [Roadmap](docs/roadmap.md), [Parser specification](docs/parser-specification.md) and [Development](docs/development.md).

## Target device

- Realme Pad (2021), MediaTek MT6768 / ARM64
- Android 13 (API 33)
- Rooted bootloader is available on the development device, but root is not a requirement for the basic app

## License

No license has been selected yet. Until one is added, all rights are reserved by the repository owner. Do not assume this project is open source or reuse its code.
