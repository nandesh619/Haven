# Upstream behavioural research notes

This document records observations from read-only source review. It is a design reference, not a porting plan. Haven's implementation and tests are independently written.

## Sonarr and Radarr

Repositories reviewed:
- https://github.com/Sonarr/Sonarr
- https://github.com/Radarr/Radarr

Areas reviewed:
- Parser.cs and QualityParser.cs under src/NzbDrone.Core/Parser
- QualityDefinition.cs, QualityDefinitionService.cs and QualityModelComparer.cs under src/NzbDrone.Core/Qualities
- DownloadDecisionMaker.cs and quality/size specifications under src/NzbDrone.Core/DecisionEngine

Behavioural observations:
1. Parsing is a pipeline: release text is interpreted into structured title/episode/year and technical metadata; quality interpretation is a distinct concern.
2. Quality definitions carry more than a label. They need stable ordering/weight and optional size bounds.
3. Profile eligibility and release ranking are separate concerns. A release can be rejected with a reason before accepted releases are compared.
4. Size acceptance needs context. Episode runtime and movie runtime differ; missing size/runtime should not silently be treated as a known value.
5. A useful Haven decision result should explain why a release was rejected, not merely return a boolean.

Haven response:
- Keep parser output independent from profile policy.
- Model quality definitions and profile ordering explicitly.
- Implement explainable eligibility checks and a separate ranking stage.
- Add movie/episode-specific size rules only after their semantics are specified and tested.

## Prowlarr and Torznab

Repositories reviewed:
- https://github.com/Prowlarr/Prowlarr
- https://github.com/Prowlarr/Indexers

Areas reviewed:
- Torznab indexer definition and RSS parser.
- Torznab XML schema and capability/search request behaviour.

Behavioural observations:
1. Capability discovery should precede searches so supported parameters and categories are known.
2. Movie and TV searches need distinct query fields and identifier handling.
3. Results should be normalised from RSS/XML into a stable internal model.
4. Categories, title, size, download/magnet URL, seeders/leechers and external identifiers are useful first-class fields.
5. Remote XML must be treated as untrusted input.

Haven response:
- Start with plain Torznab, not Cardigann.
- Build a capability client and fixture-driven RSS/XML parser.
- Enforce timeouts, response-size limits and safe XML parsing.
- Defer tracker-specific login/scraping definitions until the core protocol is stable.

## Licensing and provenance

The source review above does not grant permission to copy implementation code, definitions, assets or documentation. Before any third-party material is reused, review its exact license, provenance and compatibility and record it in the repository. Prefer original implementations backed by behavioural tests and protocol specifications.
