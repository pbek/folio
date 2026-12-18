# Repository instructions

## Changelog

Keep [CHANGELOG.md](CHANGELOG.md) up to date. In the same change, add or update
an entry under `[Unreleased]` for user-visible changes and notable changes to
installation or release workflows. Write entries for readers, grouping related
changes by outcome rather than listing individual commits.

## Versioning

Stable versions use `YYYY.M.N`: four-digit year, month without a leading zero,
and a release number that starts at `0` each month and increments with each
subsequent release that month. Set `VERSION_NAME` in `version.properties` and
increase `VERSION_CODE` by `100000` for each new stable base version. See
[docs/releasing.md](docs/releasing.md) for continuous builds and release steps.

## Commit messages

Use a short, imperative subject in the form `type: description`. Start the
description with a lowercase verb and omit the trailing period. Preserve the
capitalization of names such as Folio Dev.

Use the prefixes already established in this repository:

- `feat:` for new features
- `fix:` for bug fixes
- `docs:` for documentation changes
- `ci:` for CI and release workflow changes

Examples: `feat: add a cover-art playback widget` and
`fix: label the development app Folio Dev`.
