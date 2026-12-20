# Release parser specification

## Purpose

Convert common scene-style release names into structured metadata. Parsing is deterministic and must not invent values. It is a domain utility independent of Android APIs.

## Output

Original release string, normalised title, kind (movie, episode, season pack or unknown), optional year, season and episode numbers, quality, source, codec and release group.

Unknown or ambiguous metadata remains absent. Parsing does not decide whether a release should be accepted or downloaded.

## Initial examples

- Example.Movie.2024.1080p.BluRay.x264-GROUP
- Example.Show.S02E05.1080p.WEB-DL.x265-GROUP
- Example.Show.S02E05E06.720p.WEBRip
- Example.Show.S03.1080p.WEB-DL

The first implementation recognises common resolutions, BluRay/WEB/HDTV/DVD sources and common codecs. It is intentionally incomplete.

## Rules

1. Preserve the original input.
2. Remove a known media extension for parsing only.
3. Detect a trailing release group where unambiguous.
4. Prefer episode notation over season-pack notation, then movie year.
5. Do not infer a movie solely because a four-digit number occurs in a name.
6. Keep quality, source and codec as separate dimensions.
7. Unknown formats return UNKNOWN rather than throwing.
8. Add a regression test for every supported pattern and bug fix.

## Known limitations

Date-based and absolute episode numbering, anime formats, episode ranges, proper/repack markers, editions, languages, HDR/Dolby Vision, audio and bit-depth metadata, title years, punctuation-heavy groups and ambiguous token boundaries remain future work. This parser is a foundation, not Sonarr/Radarr feature parity.
