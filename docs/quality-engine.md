# Quality engine

## Responsibility

The quality engine evaluates a parsed release against an explicit quality profile. It does not parse release names, search indexers or start downloads.

## Initial model

A quality definition has a stable name, an explicit rank and optional minimum/maximum size rates in MiB per runtime minute. A profile lists allowed quality names, a minimum rank and a cutoff rank.

The first evaluator returns:
- accepted/rejected;
- quality rank and score;
- whether the accepted release reaches the profile cutoff;
- explicit rejection reasons.

When size or runtime is unknown, size-rate checks are skipped rather than guessed. An unknown quality is rejected explicitly.

## Important limitations

This is a small first implementation, not a complete Sonarr/Radarr quality model. It does not yet model grouped qualities, custom ordering, preferred terms, language, HDR/audio, release age, upgrade history, movie/episode-specific size policies or profile migration. Those need explicit domain design and fixture tests before being added.
