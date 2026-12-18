# Stable / dev updates

The latest public APKs are [Stable **0.12.1 / code 28**](https://github.com/blackkcold/CinemaTV/releases/tag/v0.12.1)
and [Dev **0.13.0-dev.3 / code 27**](https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.3).
The Stable APK is [available here](https://github.com/blackkcold/CinemaTV/releases/download/v0.12.1/CinemaTV-0.12.1-code28-stable.apk),
63,211,155 bytes, SHA-256 `018351c8f2c1c3578ef5cb3067f01f16bf2dea52ed03cb434ad8e08edbad2ca4`.
The Dev APK is [available here](https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0-dev.3/CinemaTV-0.13.0-dev.3-code27-dev.apk),
63,211,155 bytes, SHA-256 `4a479181da967d7a861c4475c9e7fb447130c286591d47e9058fb22a62b6f1d7`.
Both use the public identity in `release/signing-identity.json`; private signing material remains outside GitHub.
All three public Stable Release assets were downloaded and matched byte-for-byte to verified local originals.
The Stable `channel-stable` feed was read back at 2026-12-18 07:25:08 UTC: 4,589 bytes,
SHA-256 `de3a256413c119db866c70b670ee435f32fbd5c2f80b8144a4751e24300988ae`, signature verified,
valid from 2026-12-18 07:22:08 through 2026-12-25 07:22:08 UTC. The Dev feed is public through 2026-12-25 06:40:03 UTC.
Stable **0.12.1 / code 28** is the current published Stable release. Stable **0.12.0 / code 26** and Stable **0.11.1 / code 25** are previous releases.
Dev **0.13.0-dev.3 / code 27** is the current published Dev release; Dev **0.13.0-dev.2 / code 24** is the previous release. Codes 22 and 23 were consumed by unpublished candidates
and cannot be reused. Neither line contains the personal-account experiment (removed by `95376a5`);
the anonymous public-list channel and diagnostic log ship in both.
This release APK explicitly enables user-initiated update checks. Ordinary builds still default
to disabled network updates, and debug APKs always disable them.

APK publication and active feed verification are separate records. Verify each
endpoint and manifest expiry before describing its feed as live. Final production
APK and installer acceptance are tracked separately for every release. Existing preview pipelines remain unchanged. The
obsolete production workflow is a fail-closed notice with no signing-secret
references or publication permissions.

## User behavior

- Settings → About on TV, and Settings on phones, show the installed version/channel
  and a persisted stable/dev subscription. Checking and downloading are explicit.
- Dev has a purple adaptive launcher icon, purple TV launcher banner and `CinemaTV Dev` launcher label; stable
  retains the existing reviewed icon. Selecting a subscription does not pretend that
  a different APK is installed: the icon changes only after the actual update.
- Both channels use `dev.cinematv` and the **same fixed production signing key**.
  They cannot be installed side by side. Same-key, higher-code upgrades do not
  guarantee complete Room or preference migration; verified retention is scoped below.
- Only a strictly higher versionCode can install. Switching from a newer dev build
  to stable waits for a later stable release. No uninstall, downgrade flag, database
  rollback, data deletion or silent install is attempted.
- Android 8.0 / API 26 minimum. User must allow this app to install unknown apps and
  confirm the OS package installer. Returning from permission settings does not
  install automatically. TV devices without a permission page/installer report it.
- Existing preview debug APKs may have different keys. They **cannot be promised
  an in-place upgrade to the fixed key**. Do not recommend uninstalling as a seamless
  migration: it loses the current local library, and export/import is not implemented.

## Historical Dev12 account experiment and channel switching

The account experiment below belonged to the historical Dev 0.8.0-dev.2 / code 12 release. It was removed from both current lines by `95376a5`; it is not part of Stable 0.12.1 or Dev 0.13.0-dev.3. Keep its former test notes separate from current channel behavior.

Dev12 starts with its personal-account experiment OFF. On TV, use Settings →
Connections and accounts → Developer options · Dev; on phones, use Settings →
Developer options · Dev. The Chinese labels are「设置 → 连接与账户 → 开发者选项 · Dev」
and「设置 → 开发者选项 · Dev」respectively. Confirming「开启豆瓣账号实验」then
「开启实验」only exposes「豆瓣个人账号与片单」; it does not authorize account access
or automatically log in, sync or start the LAN service. Official login and saving
an encrypted local session require separate explicit confirmation.

Before returning to stable, select「关闭并清理豆瓣账号」in dev and verify cleanup
completed. Imported library entries remain. Empty-account cleanup was tested;
real-session cleanup was not. Selecting another update channel does not itself
clear a session or establish data compatibility. Dev code12 cannot downgrade to
stable code10: wait for a higher-code stable APK, without uninstalling.

If stable has no explicitly saved channel preference, upgrading to dev12 changes
the build default to Dev. Only a Stable preference explicitly selected on dev12
was verified to survive restart; pre-upgrade explicit preference migration was
not tested. This distinction must not be reported as universal preference retention.

## Trust and transport

1. Fixed HTTPS endpoints:
   `https://github.com/blackkcold/CinemaTV/releases/download/channel-dev/update.json`
   and `.../channel-stable/update.json`. These are the fixed channel locations;
   both the Stable and Dev feeds are published. The Stable feed currently points to 0.12.1/code28; the Dev feed points to 0.13.0-dev.3/code27.
   A release APK alone does not prove a feed is present, current or valid; verify
   the actual response, signature, payload identity and expiry independently.
2. Envelope: `{ "schema": 1, "payload": "<base64 UTF-8 JSON>", "signature": "<base64>" }`.
   Exact payload bytes are signed using SHA256withRSA (or SHA256withECDSA for EC).
   The trust anchor is the **current installed APK signing certificate**, not a key
   supplied by the server. Multiple signers and key rotation fail closed in v1.
3. Payload schema: `schema`, `channel`, `versionCode`, `versionName`, `applicationId`,
   `minSdk`, `apkUrl`, `apkBytes`, `sha256`, `publishedAt`, `expiresAt`, `notes`.
   Timestamps are Unix seconds. Maximum validity is 31 days, generated manifests
   expire after 7 days. A channel-specific observed version watermark rejects older
   signed manifests. A wrong device clock can block updates, never bypass validation.
4. Only immutable APK asset URLs under this repository's releases are accepted.
   Up to five HTTPS redirects may reach GitHub's known asset hosts. An isolated
   OkHttp client sends no media cookies, provider tokens or custom source URLs.
5. Download to app-private cache; enforce 256 MiB cap, advertised byte count, free
   space and SHA-256. Recheck before install. Validate package, version, minSdk,
   channel metadata, non-debuggable state and exact signing certificate equality.
   PackageManager's archive parsing is **identity inspection, not a substitute for
   APK cryptographic verification**. Signed SHA-256 authenticates every byte;
   Android's installer performs the final APK signature and platform checks.
6. A non-exported FileProvider exposes only the update subdirectory with temporary
   read permission. There is no storage permission, DownloadManager, trust-all TLS,
   unsigned fallback, untrusted URL setting, background polling or silent install.

The Stable 0.12.1 manifest expires at **2026-12-25 07:22:08 UTC**. Its signed payload and
public feed bytes were independently verified. The live `channel-stable/update.json` is 4,589
bytes with SHA-256 `de3a256413c119db866c70b670ee435f32fbd5c2f80b8144a4751e24300988ae`.
The previous Stable 0.12.0 feed was valid through 2026-12-23 09:22:04 UTC; its preserved
readback was 1,429 bytes with SHA-256 `1f87ab426585100f374daf899e95ee7d2e958a2faf02e28ae232ef92d19e33c5`.
The previous Stable 0.11.1 feed was valid through 2026-12-23 06:48:03 UTC; its preserved
readback was 2,573 bytes with SHA-256 `eb06d1ff2c9a5f2ae0d9bdf32dfa8cc22eebfe11c5734134c1c354219f2f2e47`.
The previous Stable 0.11.0 / code21 manifest expired on 2026-12-10 06:43:54 UTC; its preserved
historical bytes were 1,933 bytes with SHA-256 `02cd42989fe1af76db03cec2b6abf5bc78c682bf57c7f901fac6806d831b53a4`.
The Dev 0.13.0-dev.3 (code 27) manifest is public through **2026-12-25 06:40:03 UTC**;
its live feed is 3,969 bytes with SHA-256 `cae1f590e01677b7c631210cc7c5a7a85102fbe0fe7ee75ee15e9990d2da30a9`. The previous Dev code24 manifest
was public through 2026-12-23 02:08:45 UTC. Expiry blocks obtaining updates from a manifest,
not use of an already installed APK; remote retrieval checks are not the final-APK installer workflow.

Expired feeds need a newly signed manifest, even if the latest APK is unchanged.
First-ever install still needs an independently verified download and certificate.
A compromised signing key is outside this v1 mechanism's recovery capability.

## Branch/version policy

- `main`: tested integration. Dev releases are prereleases from a reviewed commit on `dev-compose`; the transitional `dev` branch is retired.
- Stable release tags: `vMAJOR.MINOR.PATCH`; dev tags:
  `vMAJOR.MINOR.PATCH-dev.N`. These are separate from the movable feed pointer tags.
- Maintain **one increasing versionCode ledger across both channels**. Reserve a
  new code for each public APK; never derive it separately from branch commit counts
  or reuse a code. Example: dev code 100, dev 101, stable 102, next dev 103.
- Publish against a recorded source tree, final signed APK hashes and an explicit
  acceptance scope. Identify hardware and end-to-end checks that remain unverified
  rather than treating a stable channel label as physical-device certification.
  A successful unit test or debug build does not certify a signed update.
- Channel build selection uses `-PcinematvChannel=dev|stable`; it does not rename
  existing build types, tasks or APK output paths. Enable live updates only with
  `-PcinematvUpdatesEnabled=true -PcinematvVersionCode=<reserved-code>
  -PcinematvVersionName=<version>`, and all external signing environment variables.
  This configuration alone is not authorization to sign or publish.

## Signing and private storage

Keep **all private signing material outside GitHub**, including Actions
Secrets, logs, artifacts, caches and repository history. Public APKs, detached
signatures and certificate fingerprints are intended to be public.

Maintainers must retain the same signing identity across both channels and future
updates. Losing the key without a recoverable backup prevents future same-signature
updates. Keep encrypted recovery copies and restore instructions separate from
the repository, build artifacts and signing machine, and verify recovery through
a controlled process. Key creation and successful signing do not prove recovery.

Recovery status is tracked separately from APK acceptance. Validate
dev→stable→dev upgrades on API 26 and current Android/TV with test keys, then
perform the applicable final signed-artifact gates before publication.

The old `.github/workflows/release.yml` signing path has been retired. It now fails
with a safety notice, has read-only permissions, accepts no signing credentials
and cannot publish. Do not restore a GitHub-keystore signing path.

`scripts/updates/prepare-manifest.py` inspects a signed APK with official Android
`apksigner` and `apkanalyzer`, requiring an expected public signing fingerprint.
It only writes an unsigned public payload. Review it, then run
`java scripts/updates/SignUpdateManifest.java payload.json update.json` on the
approved external signing machine. The tool reads the existing external keystore
environment variables, refuses GitHub Actions and keys located in a Git checkout,
self-verifies its signature, never exports private material and refuses to
overwrite an existing output. It is not called by any workflow in this PR.

## Recorded acceptance and remaining coverage

The latest Stable 0.12.1 signed-artifact, public-readback and verification-scope record is [docs/evidence/2026-12-18-release-v0.12.1.md](evidence/2026-12-18-release-v0.12.1.md). The previous Stable 0.12.0 record remains at [docs/evidence/2026-12-16-release-v0.12.0.md](evidence/2026-12-16-release-v0.12.0.md), and the Stable 0.11.1 record remains at [docs/evidence/2026-12-16-release-v0.11.1.md](evidence/2026-12-16-release-v0.11.1.md).


The entries below retain historical PR32 and earlier-release acceptance. They do not replace the versioned Stable 0.11.1, 0.12.0 and 0.12.1 evidence records.

- Exact-tree Android build/lint/unit/backend checks and all 11 update-channel
  safety jobs passed for PR32. Phone/TV settings tests and API26/35 repository
  and installer probes use debug or disposable test identities as documented below.
- Final stable/code10 and the unpublished dev/code11 acceptance target passed an API26
  isolated-emulator `adb install -r` chain. APKs pulled from the installed package
  match their recorded signed hashes; dev11 was not published. One actual synthetic Favorite/Want to Watch
  record, server setting and subscription preference persisted through upgrade and
  restart. This is not complete Room/schema/history migration coverage.
- API33 final-APK installation is infrastructure-unverified: Android booted, but
  the emulator was killed during install before an installed hash or app launch
  could be obtained. This is neither an application pass nor an application failure.
- A separate empty-device API26 final-stable installation passed, with matching
  installed APK hash, rendered first launch, default stable/code10 and empty server
  setting, an empty library, unknown-source authorization OFF, successful Back
  return and correct state after restart. Cold launch exceeded the am-start wait threshold; ActivityManager later
  recorded display at 10.746 seconds. This is not a performance pass.
- Final-production remote feed verification/download, unknown-app permission
  grant/deny/revoke, package-installer confirmation/cancel/return and end-to-end
  installation have not all been exercised. `adb install` is not that workflow.
- Low storage, interrupted download, process death, missing installer, real low-end
  TV/4K hardware, four-hour playback, codec/HDR breadth and hardware frame rates
  remain outside this release's verified final-byte coverage.

- Final stable code10 → dev12 signed-byte upgrade passed on API26 with one
  UI-created synthetic Favorite/Want record and a test server retained after restart.
  Default-OFF and empty-account enable/cancel/disable flows passed. Real account
  login/sync/cleanup, complete migration, a fresh dev12 install and API33 final-APK
  installation remain unverified. API26/API33 synthetic tests are separate evidence.
  See the [Dev release acceptance attachment](https://github.com/blackkcold/CinemaTV/releases/tag/v0.8.0-dev.2).

See [release acceptance scope](RELEASE_CHECKLIST.md) and the versioned release
notes for exact hashes, source provenance and the distinction between test-key
coverage and final production APK checks.

Official references:
[Android signing](https://developer.android.com/studio/publish/app-signing),
[versioning and downgrade protection](https://developer.android.com/studio/publish/versioning),
[unknown-source authorization](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()),
[SigningInfo](https://developer.android.com/reference/android/content/pm/SigningInfo),
[FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider),
[download security](https://developer.android.com/privacy-and-security/risks/unsafe-download-manager).

## Stable isolation and release acceptance

Until the personal-account integration is accepted, `main` and stable candidates
must exclude `feature/douban-personal-account`. Its account data/UI directories
(`data/douban` and `ui/douban`) cause any `cinematvChannel=stable` build to fail.
This is a source-presence guard, not a hidden runtime toggle.

The anonymous public-list channel is not part of that experiment. It was moved out
of the guarded directory to `data/doubanchart` so the stable channel can build it
without the account sources; the guard still refuses any `.kt` file under
`data/douban` or `ui/douban`. Shipping the account module in stable would require
re-enabling those directories and reviewing the remaining account references — do
not loosen the guard for that. Dev may integrate the account branch independently;
do not merge its unaccepted code into `main`.

A stable label is not hardware certification. Each stable publication records:

1. A reserved globally increasing versionCode, clean approved source commit/tree,
   stable channel, and no unaccepted personal-account sources.
2. The fixed externally held production key matching the published certificate
   fingerprint. Disposable debug certificates and retired keys are not that identity.
3. Build/lint/unit/backend checks plus complete phone/API26 UI evidence and
   tvNative/MainActivity television evidence for the candidate source. `tv1080` and
   `tv4k` use phone system images and are not television lanes. Do not reuse a debug
   APK hash for a release APK.
4. Acceptance tied to the **final signed APK bytes and certificate**: explicit
   installer permissions/cancel/return, same-key channel upgrades, real library data
   preservation and API26/current Android. Distinguish adb upgrades from user-facing
   installer flows, and individual retained records from complete migration coverage.
   A physical-TV run is optional and recorded separately; a release without one says so.
   Run those checks on the signed artifact, then publish those unchanged bytes. Do not
   re-sign or rebuild after acceptance and call it the tested binary.
5. Public APK hash, certificate fingerprint, source commit/tree and acceptance
   evidence recorded together. Feed payload preparation is not a substitute for
   this review, and no current workflow automatically publishes stable.

`update-channels.yml` builds disposable, non-debug release fixtures with a clearly
marked test-only key outside the checkout. The key is deleted and never uploaded.
An isolated, separately packaged instrumentation probe checks private preferences
and a private SQLite sentinel across dev(100) → stable(101) → dev(102), verifies
wrong-certificate and downgrade rejection on API26/35, and retains public hashes
and test logs. The fixture APK artifact is explicitly TEST ONLY and expires after
one day. This checks Android PackageManager via adb, **not** the user-facing
installer permission screens, a real production key, all library migrations, or
physical TV. These unverified areas must remain explicit and must not be
reported as passed by this test-only suite.

If an existing preview has a different signing certificate, stop: there is no
same-package in-place migration to the new key. Do not uninstall, clear data or
suggest that a channel toggle bypasses Android signing. A separate, tested
export/import migration needs to exist before offering a data-preserving move.

## Unsigned candidate transfer

The default and `stable` candidate-builder entries produce unsigned validation artifacts for Stable 0.12.1 / code 28. The signed Stable 0.12.1 release is now public. Stable 0.12.0 / code 26 is the previous Stable release and must not be rebuilt or replaced under the same version. Stable 0.11.1 / code 25 is an earlier Stable release. The current published Dev release is 0.13.0-dev.3 / code 27 from `dev-compose`; the legacy `dev` fixture below is not that release and must never be signed or published. Codes 27 and 28 are published (`0.13.0-dev.3` on `dev-compose`, `0.12.1` Stable). Historical Dev12 was built separately; its account experiment was removed from both current lines.

`build-unsigned-candidate.sh` supports these two entries in one global
versionCode sequence:

| Invocation | Channel | Version | Code | Output | Published |
|---|---|---|---|---|---|
| no argument, or `stable` | stable | `0.12.1` | `28` | `candidate/` | published as `v0.12.1` |
| `dev` | dev safety fixture | `0.11.0-dev.1` | `20` | `candidate-dev/` | no; legacy test artifact only |

The Stable candidate is built from a reviewed short-lived branch derived from
`main`; it includes only explicitly accepted cherry-picks and never merges the
development branch. The personal-account module was removed from both lines by
`95376a5`; the Gradle stable guard remains as a regression fence even though those
paths are absent. Codes 10 (`v0.8.0`), 12 (`v0.8.0-dev.2`), 13 (the archived TV Web build),
14 (`v0.9.0-dev.2`), 15 (`v0.9.0-dev.3`), 16 (`v0.9.0`), 17 (`v0.9.0-dev.4`),
18 (`v0.9.0-dev.5`), 19 (`v0.10.0`), 20 (`v0.11.0-dev.1`), 21 (`v0.11.0`),
24 (`v0.13.0-dev.2`), 25 (`v0.11.1`), 26 (`v0.12.0`), 27 (`v0.13.0-dev.3`) and
28 (`v0.12.1`) have public release records. Code 11 was an unpublished
`0.8.0-dev.1` acceptance target and is recorded as consumed in the
ledger; it must not be reused. Codes 22 and 23 were consumed by unpublished Dev candidates
and must not be reused: v0.12.0-dev.1 used code 22 and v0.13.0-dev.1 used code 23.
Code 20 is a historical Dev release, not the current Dev; code 21 is a historical
Stable release. Codes 27 and 28 are the published Dev 0.13.0-dev.3 and Stable 0.12.1
releases. The `dev` invocation above exists only to keep the stable-line
channel-safety fixture; it is not a new Dev version reservation.

The machine-readable ledger is `release/version-ledger.json`, validated by
`scripts/updates/version-ledger.py` (`validate` / `validate-release`). It records all
published/consumed codes through code 28 (`nextCode` is 29); `prepare-manifest.py` rejects
used or unreserved codes. No reservation is currently outstanding; add an explicit
`reservations` entry before preparing a new manifest, and move the code to the
published/consumed entry after the release is recorded.

The dedicated stable and dev CI jobs check out the exact workflow SHA, not a moving
branch. PR-generated unsigned artifacts are validation outputs only: their
`sourceCommit` may be the synthetic PR merge ref and they must not be signed. For a
release candidate, dispatch this same workflow on the reviewed stable branch's
actual head and retain that receipt. After the normal PR merge, provenance must
confirm the tested source is an ancestor of the release tag and that the recorded
`app/src`, `backdrop/src` and build configuration trees match. Each candidate builds release bytes with the
updater enabled and explicit `cinematvUnsignedCandidate=true`. This mode rejects
every signing credential and outputs an unsigned, non-installable artifact labeled
**NOT FOR INSTALLATION**. Its receipt records source commit/tree, originating PR
head, app/backdrop source trees, app build configuration, workflow run/attempt,
packaged identity and unsigned APK SHA-256. Existing output is not overwritten.
Gradle also rejects production signing variables in GitHub Actions. No private
key is needed to compile public code, and neither candidate job signs or publishes.

The external signer must compare this receipt and APK hash before signing, verify
the signed APK's package/channel/version/minSdk and approved public certificate,
and record its new hash. Only the signed bytes can undergo final installer/device
acceptance. The unsigned candidate, test-key fixtures and earlier debug evidence
are never a production release. The candidate job does not publish or certify it.

## Release provenance preflight

A release is published only from an **annotated** tag whose source matches the
unsigned receipt. A docs-only commit may legitimately follow the tested source, so
commit SHAs alone cannot prove this; the trees can, because documentation never
changes them.

```sh
python3 scripts/updates/verify-release-provenance.py \
  --tag v0.11.0 --receipt candidate/unsigned-receipt.json
```

The check requires `tag:app/src`, `tag:backdrop/src` and `tag:app/build.gradle.kts`
to equal the receipt's `applicationSourceTree`, `backdropSourceTree` and
`applicationBuildBlob`, and the receipt's `sourceCommit` to be an ancestor of the
tag's peeled commit. A lightweight tag fails. Create the tag on the exact candidate
commit (or a docs-only descendant) and create the GitHub release with that explicit
commit as the target; never use a moving branch such as `main` as the target.

`v0.9.0-dev.5` has exactly this defect: its published tag points at `9bd1a4b`, the
0.9.0 documentation commit on `main`, not at the tested source. It is recorded in
`docs/evidence/2026-12-02-dev5-tag-provenance.md` and is not rewritten. `v0.9.0-dev.4`
is annotated and correct; use it as the pattern.

## Fixed public release identity

The active production identity's **public** certificate SHA-256 is
`07:98:f1:68:6a:28:ae:4a:38:6a:37:6e:fc:ab:ba:3a:4c:4b:b5:47:de:76:02:10:d9:44:a5:84:55:09:2e:8c`.
Machine-readable public metadata is in `release/signing-identity.json`. The private
key remains outside GitHub; this file contains no private key or password.
The previous unpublished identity is retired. **Backup/recovery verification is
pending for this identity**; no verified backup is claimed. Key creation alone
does not certify an APK. No previously distributed debug build is claimed to share
this signing identity. An APK signed with another key cannot be silently upgraded
to this key; v1 has no key-rotation or data-preserving migration bypass.


## Real updater instrumentation (TEST ONLY)

The `repository-acceptance` API26/API35 jobs execute the real `UpdateRepository`
against disposable, non-debug release fixtures. This is separate from adb installer
upgrade probes and does not publish any feed or production-signed APK.

- `-PcinematvUpdateAcceptance=true` selects `testBuildType=release` and the isolated
  `app/src/updateAcceptance` instrumentation source set. It requires explicit
  unsigned-candidate mode, updates enabled, dev channel and version code 100.
  Ordinary debug UI tests and their hosts are not part of this suite. APK dex
  inspection also checks that test classes do not ship in the release target.
- `build-installer-fixtures.sh` builds the existing dev100/stable101/dev102 fixtures
  with updates enabled, signs target/test APKs outside Gradle with disposable
  TEST ONLY certificates, and creates public signed envelopes through the separate
  `TestOnlySignUpdateManifest` helper. The production signing helper remains
  forbidden on GitHub. Keys stay outside checkout/artifact directories and are
  deleted by an EXIT trap; artifacts contain only public APKs, receipts and signatures.
- The instrumentation runner streams public fixtures from a host loopback HTTP
  server through adb reverse into private test cache. There is no external-storage
  permission, exported provider, run-as requirement, bundled duplicate APK asset,
  production endpoint override or trust-anchor bypass. An internal client seam
  rewrites validated official HTTPS requests to MockWebServer only in test code.
- The suite covers valid check/download/recheck for both channels, tampered,
  wrong-key and expired envelopes without watermark advancement, invalid signed
  package/channel/version/minSdk/URLs, stale manifests, SHA-256 and length failures,
  real archive package/channel/version/minSdk/signer mismatch, cancellation cleanup,
  private-path confinement, post-download tampering and untrusted redirects.
  The archive minSdk negative is a tiny non-debug fixture declaring 25 with a signed
  envelope claiming 26, so both API26 and API35 exercise identity rejection without
  an OS-incompatibility parse failure or an assumption skip. All 18 cases run on both.

Run on a clean checkout with Java17, Gradle8.13 and Android platform/build-tools36:

```sh
# Generates only disposable TEST ONLY keys; RUNNER_TEMP must be outside the checkout.
export RUNNER_TEMP="$(mktemp -d)"
bash scripts/updates/build-installer-fixtures.sh
# Fresh isolated API26 or API35 emulator, with adb connected and no existing target/test package:
bash scripts/updates/test-update-repository.sh "$RUNNER_TEMP/update-fixtures" repository-evidence
```

The fixture builder uses this base build invocation before external test-only signing:

```sh
gradle --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process \
  -PcinematvChannel=dev -PcinematvVersionCode=100 \
  -PcinematvVersionName=0.0.0-base.TEST-ONLY \
  -PcinematvUnsignedCandidate=true -PcinematvUpdatesEnabled=true \
  -PcinematvUpdateAcceptance=true :app:assembleRelease :app:assembleReleaseAndroidTest
```

Passing this test establishes only the test-certificate repository pipeline. It does
not exercise the Android installer confirmation UI, real application Room migrations,
physical TV behavior, or final production-certificate signed-feed/APK acceptance.
Those remain separate acceptance work and must not be implied by an active feed.
Local source checks alone do not establish that these instrumentation jobs compiled
or passed; use the recorded CI run for the actual result.
