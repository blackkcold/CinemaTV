# v0.9.0-dev.5 tag provenance defect (2026-12-02)

**Status:** recorded defect. The published tag is **not** moved; the owner chose to record
it and correct the process for later releases. This document is evidence, not a correction
of the public ref.

## What was published

| Item | Value |
|---|---|
| Release | `v0.9.0-dev.5`, published 2026-11-27T09:21:27Z |
| Release target (`targetCommitish`) | `main` |
| Tag type | lightweight tag (a commit, not an annotated tag object) |
| Tag resolves to | `9bd1a4b6d0bf74b78b48200a62df074165cc803d` |
| That commit | `Merge pull request #61 from blackkcold/docs/v0.9.0-release-record`, 2026-11-25T17:52:42+08:00 |
| Signed APK | `CinemaTV-0.9.0-dev.5...apk`, 62,903,756 bytes, SHA-256 `cd1a8966908e30ae209fb95185a065b45aded82599721208396523ab51f2ad4f` |

The release notes describe the two-track visual theme, the real CJK variable font and the
`tvNative` lane repair, and state that the third CI run (`45960680901`) passed on source
`8868d91`.

## What the tag actually points at

`9bd1a4b` predates the entire Dev.4/Dev.5 feature work. Its `app/src` tree is
`8831f3f6c0d5e1bbf2467a605eea46991c40bcb3`, which is the 0.9.0 Stable application tree.

## What the tested source and the release commit point at

| Commit | Role | `app/src` tree | `backdrop/src` tree | `app/build.gradle.kts` blob |
|---|---|---|---|---|
| `8868d91ec11954799f1eefad916fe1eb28dd8dac` | tested source (run `45960680901`) | `ba5c305f2f32952b4292c580cca1809738017367` | `81744a6ca61015a4890492ab34153b6809cc19f5` | `68c8133b3d18c996d4d5f8bbf30a9b08faf8bd53` |
| `9c70badcdc21c888647328e9331c4789888f470e` | `release: reserve Dev 0.9.0-dev.5 / code 18` | `ba5c305f2f32952b4292c580cca1809738017367` | `81744a6ca61015a4890492ab34153b6809cc19f5` | `68c8133b3d18c996d4d5f8bbf30a9b08faf8bd53` |
| `3c19c860f2cee4e9806c05e1728ef5d12c77a2c0` | `docs: record the published v0.9.0-dev.5 assets` | `ba5c305f2f32952b4292c580cca1809738017367` | `81744a6ca61015a4890492ab34153b6809cc19f5` | `68c8133b3d18c996d4d5f8bbf30a9b08faf8bd53` |

The tested source, the release commit and the docs-record commit share the same `app/src`
tree, `backdrop/src` tree and build-file blob. The published tag does not: its values are
`8831f3f6c0d5e1bbf2467a605eea46991c40bcb3`, `81744a6ca61015a4890492ab34153b6809cc19f5`
(unchanged) and `3e3e356b098e2253391222eae8b391e33b4639c5`. These are the exact objects
recorded in the unsigned receipt (`applicationSourceTree`, `backdropSourceTree`,
`applicationBuildBlob`), which is why the guard compares trees and blobs rather than commit
SHAs.

## Why it happened

The GitHub release was created with `targetCommitish = main`. GitHub created the new tag at
`main`'s HEAD at that moment, which was the 0.9.0 release-record merge, not the Dev candidate
commit. `v0.9.0-dev.4` does not have this defect: its tag is annotated and peels to
`bbb3061abf8dbe228810edb229cac9a024072862`, the Dev.4 reservation commit.

## Impact

- Rebuilding from the published tag produces a different application than the published
  APK describes; the tag cannot serve as the source record for `v0.9.0-dev.5`.
- This violates the repository's exact-source rule for release claims (AGENTS.md §12/§13).
- The APK bytes themselves are unchanged and their hashes are still the published ones.
  Whether a rebuild from `8868d91` reproduces those bytes has **not** been verified here;
  this document does not claim it.
- The dev.4 tag remains valid and is not affected.

## Decision

The owner's instruction was to record the defect and correct the process, not to rewrite a
published ref. Force-moving `v0.9.0-dev.5` would be a history rewrite of a public tag and is
not performed.

## Prevention (this branch)

1. A release-provenance guard compares the **tree objects**, not commit SHAs, because a
   docs-only commit may legitimately follow the tested source. It requires
   `git rev-parse <tag>:app/src` and `<tag>:backdrop/src` to equal the receipt's
   `applicationSourceTree` and `backdropSourceTree`, and the tested `sourceCommit` to be an
   ancestor of the tag's peeled commit.
2. Release creation must target the exact candidate commit (or the docs-record commit whose
   trees match), never a moving branch name.
3. The tag is annotated, so the tag object and its peeled commit are both recorded.
4. `v0.9.0-dev.5` itself stays as published; the next release carries the corrected process.

## How to check

```sh
git rev-parse v0.9.0-dev.5^{}
git rev-parse v0.9.0-dev.5:app/src
git rev-parse v0.9.0-dev.5:backdrop/src
git rev-parse 9c70bad:app/src
git rev-parse 9c70bad:backdrop/src
```

Expected today: the tag resolves to `9bd1a4b`, and its `app/src` tree differs from
`9c70bad`. The mismatch is the defect; the guard turns exactly this comparison into a
failing check.
