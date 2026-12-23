# CinemaTV release acceptance scope

Status: **Stable v0.12.1 / code 28 is the latest published Stable release.**
The latest published Dev is **v0.13.0-dev.4 / code 29**. Its feed is public through
2026-12-30 06:47:13 UTC. Stable 0.13.0 / code 30 is reserved for an unsigned candidate only. Stable v0.12.1 and its signed Stable feed were read back
and verified on 2026-12-18. The Stable feed is valid through 2026-12-25 07:22:08 UTC.
Stable v0.12.0 / code 26 and Stable v0.11.1 / code 25 are previous published Stable releases. The older Stable 0.11.0 feed expired on 2026-12-10 06:43:54 UTC. Codes 22 and 23
were consumed by unpublished candidates and must not be reused. Code 20 belongs to
historical Dev 0.11.0-dev.1; code 21 was Stable 0.11.0. Stable and main contain no
personal-account module.
This is not physical Android TV, codec/HDR or hardware-performance certification.
A stable channel label does not mean every possible device or workflow was tested.

## Stable release identity and source

| Item | Recorded value |
|---|---|
| Stable release commit (0.11.0) | `6f2089dbb48d683c53170c3a57a7aedcd5648cf8`; annotated tag object `4e1f2e958c44b80c8b5af45358e405756d4a8a3b` |
| Source tree (0.11.0) | `5f50d12c05e1552178568a9db9f47535b4bb8566` |
| Stable (0.11.0) | `0.11.0`, code `21`, `CinemaTV-0.11.0-code21-stable.apk`, 62,949,011 bytes |
| Stable final signed SHA-256 (0.11.0) | `e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e` |
| Unsigned candidate SHA-256 (0.11.0) | `4029595b20a740aba408a79a453c2913ec55c813ae39720f4af2bce8c4632ef2` |
| Stable release commit (0.10.0) | `f90ca3801e5fcc6ff91ff297c4a7b27f8abaa1af` |
| Source tree (0.10.0) | `ca341844368ddca70efc5c2222fb7d4a20ae0d8e` |
| Production certificate SHA-256 | `0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c` |
| Stable (0.10.0) | `0.10.0`, code `19`, `CinemaTV-0.10.0-code19-stable.apk`, 62,932,627 bytes |
| Stable final signed SHA-256 (0.10.0) | `6843867e419f60dd0b19078d125556b1ee52ea77beca9810e6f63f26ad166fdb` |
| Unsigned candidate SHA-256 (0.10.0) | `c2f1d7e50f703c6cdc17d2db857c7fab738a98993df05bb7a65f80662271a5c0` |
| Stable release commit (0.9.0) | `4ff32d99c5d2b8e516f114d3e1a227d7db5009c7` |
| Source tree (0.9.0) | `8671343ad8d5c1d958de96b04b11b3f470ea2210` |
| Production certificate SHA-256 | `0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c` |
| Stable (0.9.0) | `0.9.0`, code `16`, `CinemaTV-0.9.0-code16-stable.apk`, 43,697,734 bytes |
| Stable final signed SHA-256 (0.9.0) | `afbd143f0e82bff486b2415e7353d05de9031c6a0b1434c1518f2d475f36d97a` |
| Unsigned candidate SHA-256 (0.9.0) | `c46ea39996932aaf76662adbd9f9a328681065d2fd46817bf1acbab15a4a38e9` |
| Main release commit (0.8.0) | `95a6704e1c7298eb5aa11a74106d0f25573c5232` |
| Source tree (0.8.0) | `4aa3a187e711dd024caa7c5fc5bddc38baad2c8e` |
| Unsigned CI checkout embedded in both 0.8.0 APKs | `2c119ce4d7926bbb2252ed2c0e0afa67a98a0dcd` |
| Stable (0.8.0) | `0.8.0`, code `10`, `CinemaTV-0.8.0-code10-stable.apk` |
| Stable final signed SHA-256 (0.8.0) | `5bf5d7ff746ccde281286365e138d12050a67d8ad23d5893b3570b6127607236` |
| Unpublished acceptance target | `0.8.0-dev.1`, code `11`; not a download/release |
| Unpublished dev target signed SHA-256 | `1bd9f3f6fb28d7d9c62fb14bfa79682e5a0c6213e79081a132298c1063249262` |

## Previous Stable 0.11.1 / code 25 release record

| Item | Verified value |
|---|---|
| Version | `0.11.1`, code `25`, channel `stable` |
| Base | A reviewed short-lived release branch derived from `main`; no full-branch merge from `dev-compose` |
| Current public upgrade source | Stable `0.11.0` / code `21`, signed APK SHA-256 `e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e` |
| Previous APK | Stable `0.11.0` / code `21`; 62,949,011 bytes; SHA-256 `e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e` matches the public Release asset digest |
| Current Dev ledger | `0.13.0-dev.2` / code `24`; codes 22 and 23 were consumed by unpublished candidates and must not be reused |
| Selected code changes | Rail focus isolation; avoid treating poster 0 as adjacent artwork when focus has no matching item; localize player time/progress refresh; skip two focus-restore frames only for an already fully visible non-navigation hero target; retain at most two detail snapshots |
| Candidate source / tree | `9b8e411bae92703d09b44f8e88f2e8fa6331697d` / `8dd4a383634e5bd01f0283cfc6327e93239f4938` |
| Actual-head candidate job | [update-channels run 49712110165](https://github.com/blackkcold/CinemaTV/actions/runs/49712110165), job `153135011958`; candidate job succeeded, overall run also contained a documentation-contract failure |
| Unsigned candidate | 62,924,056 bytes; SHA-256 `3d3c5420c2e72af4e3af5a336cff36cf356b9077d7b728c014ceb6109c870216` |
| Release source/tag | `d443eeed497ef9a65e0e8d968f78ca36d05e7c36`; annotated tag object `b755c481df2167f9179a36ec0d72146afc7849e4`, tree `febd73e65df5dd1409288e22b23dbe23d3e7b3ef` |
| Final APK | `CinemaTV-0.11.1-code25-stable.apk`, 62,965,395 bytes; SHA-256 `97a9f1af0076cf4141722587643c28d0dcb22c421a185287225637f497fb9067` |
| Certificate / APK signature | Fixed public certificate `0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c`; v2/v3 and 16 KB alignment passed |
| Stable feed | Readback SHA-256 `eb06d1ff2c9a5f2ae0d9bdf32dfa8cc22eebfe11c5734134c1c354219f2f2e47`, 2,573 bytes, valid to 2026-12-23 06:48:03 UTC; Dev feed was not changed |
| Device acceptance | One isolated Google TV API34 AVD code21→25 `adb install -r` passed; see versioned evidence for UI checks and limits |

The candidate workflow's overall run was not all green because a documentation
contract check failed; do not label that run wholly successful. The required CI,
post-merge checks, final signed bytes and public feed readback are recorded in
[`docs/evidence/2026-12-16-release-v0.11.1.md`](evidence/2026-12-16-release-v0.11.1.md).

## Stable 0.12.1 / code 28 release record

| Item | Verified value |
|---|---|
| Version / channel | 0.12.1, code 28, Stable |
| Package / minimum Android version | dev.cinematv / API 26 |
| Candidate build source / tree | 85fae9c509c226cbfe1d995f86f41fbabeb43d49 / 741c2ee14ad6a76e799f0011edf45c2c1bf58559 |
| Stable merge / release commit | 85fae9c509c226cbfe1d995f86f41fbabeb43d49; annotated tag v0.12.1 object cdb1a12dee07109e67798b16fee33897c5e6ff89 peels to that commit and tree |
| Pull request | [#94](https://github.com/blackkcold/CinemaTV/pull/94), merged normally to main |
| Required PR workflows | Android no-Node [50243676342](https://github.com/blackkcold/CinemaTV/actions/runs/50243676342), Android TV APK [50243676351](https://github.com/blackkcold/CinemaTV/actions/runs/50243676351), update-channel safety [50243676370](https://github.com/blackkcold/CinemaTV/actions/runs/50243676370), recommendation dashboard UI [50243676376](https://github.com/blackkcold/CinemaTV/actions/runs/50243676376), diagnostics synthetic safety [50243676359](https://github.com/blackkcold/CinemaTV/actions/runs/50243676359); final required runs passed |
| Actual-head candidate | [update-channels run 50245806978](https://github.com/blackkcold/CinemaTV/actions/runs/50245806978), job 154969143458; `candidate_only=stable` scope and unsigned Stable candidate succeeded for source 85fae9c |
| APK | CinemaTV-0.12.1-code28-stable.apk, 63,211,155 bytes; SHA-256 018351c8f2c1c3578ef5cb3067f01f16bf2dea52ed03cb434ad8e08edbad2ca4 |
| Signing identity | Fixed public certificate SHA-256 0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c; one signer; v2/v3 and 16 KB alignment passed |
| Public Release assets | APK and cinematv-signing-cert.pem were downloaded and matched byte-for-byte to verified originals. PEM: 1,873 bytes, SHA-256 bf66f379f1ecc327ecc7c3862aae5c674146637b1d5ad51ea1962ce0f29e5ea5. SHA256SUMS.txt: 192 bytes, SHA-256 63090972099f1cc7480b9eb9229d1ea4ea64e2dfb1296cae07f8826cf9ecce31. |
| Stable feed | Public channel-stable/update.json readback at 2026-12-18 07:25:08 UTC; 4,589 bytes; SHA-256 de3a256413c119db866c70b670ee435f32fbd5c2f80b8144a4751e24300988ae; signature verified; valid through 2026-12-25 07:22:08 UTC |
| Dev feed | Public channel-dev/update.json for Dev 0.13.0-dev.3 / code 27: 3,969 bytes; SHA-256 cae1f590e01677b7c631210cc7c5a7a85102fbe0fe7ee75ee15e9990d2da30a9; signature verified; valid through 2026-12-25 06:40:03 UTC |
| Device acceptance | Not performed for code28: final signed APK was not installed on an emulator or device; no AVD or physical-device upgrade result is claimed |
| Known limits | No final-signed-APK installation, physical-TV certification, complete Room/history migration, media playback certification, HDR/codec breadth or hardware-performance claim |

The full versioned record, including the exact verified hashes, provenance and remaining
coverage, is in [the v0.12.1 acceptance record](evidence/2026-12-18-release-v0.12.1.md).
The previous Stable 0.12.0 / code 26 and Stable 0.11.1 / code 25 records are retained below as historical evidence.

## Previous Stable 0.12.0 / code 26 release record

| Item | Verified value |
|---|---|
| Version / channel | 0.12.0, code 26, Stable |
| Package / minimum Android version | dev.cinematv / API 26 |
| Candidate build source / tree | 60ea7dd83717ebd5f27627409e9cc96ab0c72a8e / 79b805266462711661d6a23684222c16d2255e88 |
| Stable merge / release commit | b2a240830b4c7a0e7c88d5fa1b4bda90e07ec111; annotated tag v0.12.0 object e83253f63384e0009721cdb0216fb67ea2e842fc peels to that commit and tree |
| Pull request | [#89](https://github.com/blackkcold/CinemaTV/pull/89), merged normally to main |
| Required PR workflows | Android no-Node [49750422865](https://github.com/blackkcold/CinemaTV/actions/runs/49750422865), Android TV APK [49750422781](https://github.com/blackkcold/CinemaTV/actions/runs/49750422781), update-channel safety [49750422633](https://github.com/blackkcold/CinemaTV/actions/runs/49750422633), recommendation dashboard UI [49750422713](https://github.com/blackkcold/CinemaTV/actions/runs/49750422713), diagnostics synthetic safety [49750422635](https://github.com/blackkcold/CinemaTV/actions/runs/49750422635); final required runs passed |
| Actual-head candidate | [update-channels run 49750491015](https://github.com/blackkcold/CinemaTV/actions/runs/49750491015), job 153260589487; unsigned Stable candidate succeeded for source 60ea7dd |
| APK | CinemaTV-0.12.0-code26-stable.apk, 63,178,387 bytes; SHA-256 7d5a19843e3801aebb1c1e377e63d796fa21806e9b36bad58a809f8605da737a |
| Signing identity | Fixed public certificate SHA-256 0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c; one signer; v2/v3 and 16 KB alignment passed |
| Public Release assets | APK and cinematv-signing-cert.pem were downloaded and matched byte-for-byte to verified originals. PEM: 1,873 bytes, SHA-256 bf66f379f1ecc327ecc7c3862aae5c674146637b1d5ad51ea1962ce0f29e5ea5. SHA256SUMS.txt: 192 bytes, SHA-256 87b464b68d3b421962484dfe84217cda5d948b482d1f55bae3fbffda67130235. |
| Stable feed | Public channel-stable/update.json readback at 2026-12-16 09:32:32 UTC; 1,429 bytes; SHA-256 1f87ab426585100f374daf899e95ee7d2e958a2faf02e28ae232ef92d19e33c5; signature verified; valid through 2026-12-23 09:22:04 UTC |
| Dev feed | Not changed by this release |
| AVD upgrade | Google TV API34 AVD, Stable code25 to code26 via one adb install -r; installed base.apk SHA-256 matches the signed APK. Public UI showed version/channel, Settings navigation, Back to Home and the existing synthetic Continue Watching item. |
| Known limits | One AVD only; no physical-TV certification, complete Room/history migration, media playback certification, HDR/codec breadth or hardware-performance claim |

The full versioned record, including the distinction between row visibility and
exact progress migration, is in [the v0.12.0 acceptance record](evidence/2026-12-16-release-v0.12.0.md).
The previous Stable 0.11.1 record above is retained as historical evidence.

## Release provenance (required before publication)

- [x] The release tag is **annotated** and sits on the exact candidate commit (or a
  docs-only descendant):
  `git cat-file -t <tag>` prints `tag`, never `commit`. (0.11.0: `v0.11.0` →
  `6f2089dbb48d683c53170c3a57a7aedcd5648cf8`, tag object
  `4e1f2e958c44b80c8b5af45358e405756d4a8a3b`, checked 2026-12-03. 0.10.0: `v0.10.0` →
  `f90ca3801e5fcc6ff91ff297c4a7b27f8abaa1af`, checked 2026-12-02.)
- [x] `python3 scripts/updates/verify-release-provenance.py --tag <tag> --receipt <candidate/unsigned-receipt.json>`
  prints `provenance OK`. It compares `app/src`, `backdrop/src` and
  `app/build.gradle.kts` against the receipt and requires the tested source to be an
  ancestor of the tag. (0.11.0: `provenance OK` against the 6f2089d receipt. 0.10.0:
  `provenance OK` against the f90ca38 receipt.)
- [x] The GitHub release was created with that exact commit as the target, never with
  `--target main`. (0.11.0: target 6f2089d. 0.10.0: target f90ca38.)
- [x] The provenance record and the tag object/peeled commit are written into the release
  evidence file. (`docs/evidence/2026-12-03-release-v0.11.0.md` and
  `docs/releases/v0.11.0.md`; 0.10.0: `docs/evidence/2026-12-02-release-v0.10.0.md`.)

## Optional physical-TV acceptance (owner-run)

This physical-TV list is optional. CI device lanes and the signed-artifact checks are the
release gate; production signing, fresh install, and update-path acceptance are mandatory
release checks (see "Stable isolation and release acceptance"), not optional physical-TV
items. The items below are for a physical run when the owner chooses to do one, and nothing
here is certification.

- [ ] 2GB RAM TV box: model / Android version / build fingerprint
- [ ] Mainstream Google TV: model / Android version / build fingerprint
- [ ] Physical 4K Android TV: model / Android version / build fingerprint
- [ ] Full 1080p and 4K screenshot comparisons to the current native TV golden images
- [ ] Full Glass effect performance and low-end fallback verified on hardware
- [ ] D-pad navigation, keyboard/IME, focus and scroll restoration across routes
- [ ] 4-hour continuous playback without crash, OOM, or sustained memory growth
- [ ] MP4, HLS, DASH, H.264, H.265 and 4K/HDR on explicitly capable hardware
- [ ] Player audio, subtitle, video track override and decoder failover
- [ ] Network 401/403/404, offline/online, source failover and session recovery
- [ ] Series episode indexing, progress, resume, next episode, library after restart
- [ ] Live TV channel switch, M3U, XMLTV timezones and EPG now/next
- [ ] Instrumented remote smoke tests and a native-tv-perf report that records the drawn tier and `sourceReady`
- [ ] Permissions, OSS license notices, metadata credit and lawful asset audit

The main merge and CI checkout have the same source tree. The APKs retain the
actual CI checkout revision; merging documentation does not rewrite that provenance.
Per-release APK sizes and SHA-256 values are recorded in the versioned release notes and
evidence records, not in this shared checklist. Public certificates are not private keys.

## Verified coverage

- [x] PR32 exact-tree [Android build/lint/tests](https://github.com/blackkcold/CinemaTV/actions/runs/42044983340).
- [x] All 11 [update-channel CI jobs](https://github.com/blackkcold/CinemaTV/actions/runs/42044983304): stable/dev builds, unsigned candidates, phone/TV settings UI, disposable installer fixtures, API26/35 installer probes and repository acceptance.
- [x] Final stable and dev APK signatures independently verified against the production fingerprint. Installed APKs pulled from API26 match their respective final input SHA-256 values.
- [x] API26 final stable → unpublished dev11 target upgrade with `adb install -r`, preserving one real synthetic Favorite/Want to Watch record created through production UI, the synthetic server address and selected channel subscription across restart.
- [x] Installed channel/version remains distinct from selected subscription. Dev/code11 selecting stable explains that no downgrade or data clearing is performed.
- [x] Main merge [CI 42050433165](https://github.com/blackkcold/CinemaTV/actions/runs/42050433165) passed.
- [ ] API33 final signed APK installation: **infrastructure-unverified**. Android booted, then the emulator was killed during install, without an installed hash or app launch. Neither an app pass nor an app failure is established.
- [x] Separate API26 empty-device final-stable installation: installed-byte hash matches; first launch rendered with stable/code10 defaults, empty server/library, unknown-source authorization OFF, successful Back return and correct restart state. The cold launch exceeded the am-start wait threshold, with display recorded at 10.746 seconds; this is not a performance pass.

Earlier [full source UI acceptance](https://github.com/blackkcold/CinemaTV/actions/runs/42016408458) passed phone 74, API26 43, TV1080 62 and TV4K 18 cases. That test checkout was `6263d5a068bf7266aae9c95bad0b1ff9462bbc62`, source tree `aeec2b5c04d2d016d65a7ce81ee0163fcab42c5b`, and used debug/test APKs. The release tree differs in public metadata, scripts and documentation; app/src, backdrop/src and the app build configuration are unchanged. TV4K attempt1 hit its 24-minute timeout after 7/18 progress; the same head and unchanged coverage/time limits passed all 18 in attempt2 (704 seconds overall, JUnit test duration 681.079 seconds). The failed attempt remains part of the record, not a removed test or relaxed timeout.

The API26 final stable was installed over a previous same-certificate code10
candidate, then upgraded to final dev. That earlier empty-emulator installation
alone does not establish a clean install of the final stable bytes; the separate
empty-device test above provides that evidence. The retained record
was real application data backed by Room, not a separate SQLite sentinel; its
single-record scope does not establish every table, historical schema or watched
progress migration.

## Not established by this release

- Physical 2GB TV boxes, mainstream Google TV and physical 4K Android TV.
- Physical remote/IME/focus behaviour, HDMI/decoder handling and device-specific installation.
- Four-hour continuous playback, thermal behaviour, OOM resistance and sustained memory growth.
- Broad MP4/HLS/DASH/H.264/H.265/4K/HDR support across real devices.
- Full network/authentication/source/decoder failure matrix and real home-server compatibility.
- Hardware FPS/frame-time targets, optical-glass GPU cost or low-end hardware performance guarantees.
- Complete Room schema/history/progress migrations or arbitrary existing user-library retention.
- Final production online feed → validated download → permission/installer UI → completed install end-to-end.
- Seamless migration from historical debug signatures; no generic export/import or data recovery exists.

The isolated local emulator used software CPU emulation without KVM. A parallel
attempt caused host resource pressure and was not counted as a pass. A recovery
SystemUI ANR is recorded separately from CinemaTV; it is not hidden or relabelled
as app success. No CinemaTV fatal exception or app ANR was found in the captured
final API26 chain logs. Emulator launch timings are diagnostic observations, not
physical-device performance benchmarks. No real media playback was exercised in
that final-package retention run.

A later production stable10 UI check failed closed while the emulator could not
resolve `github.com`; a separate HTTPS retrieval returned the official stable feed
successfully. No in-app feed acceptance, download or installation was established,
and no Dev feed was requested. This environment blocker is not evidence of an
app or published-feed defect; production updater end-to-end remains unverified.

## Dev 0.8.0-dev.2 scope

[Dev release](https://github.com/blackkcold/CinemaTV/releases/tag/v0.8.0-dev.2) includes the default-OFF Douban personal-account
experiment, with source and detailed acceptance attachments. It does not change
the stable APK or add account code to main.

- Actual build commit: `5a076b0b715750a4de43253726fa66c205aa9b32`;
  dev merge: `553d37076ba0f9989ad5d24942f82638cf722478`;
  both trees: `c1efb18c945034e51c03ab940875cc98ea2fb743`.
- Final APK: `CinemaTV-0.8.0-dev.2-code12-dev.apk`, 43,328,036 bytes;
  SHA-256 `83ffa9aef559dded9454adb9fdb5f9864a37341ea18bb8b4961660434dcd92f9`.
  Same production certificate as stable; v2/v3 signatures and 16KB alignment passed.
- [Android build/lint/tests](https://github.com/blackkcold/CinemaTV/actions/runs/42063468515),
  [channel safety](https://github.com/blackkcold/CinemaTV/actions/runs/42063468145) and
  [API26/API33 synthetic tests](https://github.com/blackkcold/CinemaTV/actions/runs/42063468193)
  passed; the last suite ran 17 cases per device, with no failures or skips.
- API26 final-signed stable10 → dev12 `adb install -r` passed without uninstall or
  clearing data; retrieved installed bytes match. One UI-created synthetic
  Favorite/Want record and a test server survived upgrade and restart.
- Default-OFF, cancel/confirm enable, empty-account disable/cleanup and OFF after
  restart passed. A Stable channel preference selected on dev12 survived restart.
  The stable baseline had no saved channel preference, so the default became Dev;
  pre-upgrade explicit preference migration was **not** tested.
- Real login, complete sync and real-session cleanup, all-table/history migration,
  Dev → Stable migration, fresh dev12 install, API33 final-APK installation,
  production updater end-to-end, hardware and four-hour playback remain unverified.
  Synthetic instrumentation and `adb install -r` do not cover these gaps.

Dev code12 cannot downgrade to stable code10. Before a future higher-code stable
upgrade, explicitly disable and confirm account cleanup in dev; preserve the
installation rather than uninstalling. See [installation instructions](INSTALL.md).

## Future release checks

1. Reserve one new globally increasing versionCode across both channels.
2. Record source commit/tree, exact final APK hash, package/channel/version/minSdk
   and production certificate; never substitute a debug or earlier candidate hash.
3. Run applicable build/lint/unit/backend and UI checks. State which test artifacts
   differ from the final production binary.
4. Exercise the actual final APKs for the declared acceptance scope and preserve
   evidence. Report outstanding hardware or workflow limits explicitly rather
   than claiming certification.
5. Verify uploaded release bytes and any signed feed independently. Record feed
   signature, payload identity, URL/hash/size and expiry. Feed availability alone
   is not a final-APK updater end-to-end test.
6. Retain lawful-source/metadata/asset boundaries and OSS notices. This client
   bundles no public stream source, user account or media catalogue.

## Historical previews

Preview automation uses debug signatures and its own exact-tree promotion checks.
Those results remain attributed to those versions and do not become production
signature or physical-device evidence. README shows the current UI captures from
the reviewed visual baselines; the older preview gallery is archived under
`docs/images/archive/v0.7.0-preview/` with its original version attribution.
