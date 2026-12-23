"""Offline contracts for the release documentation, not APK certification.

The published acceptance facts live in the release record; the install and
channel docs describe the current channel state. The product README and its
current-UI gallery are checked by test_readme_assets.py.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
STABLE_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.12.1'
DEV_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.3'


class ReleaseDocsTest(unittest.TestCase):
    def read(self, path):
        return (ROOT / path).read_text()

    def normalized(self, path):
        return re.sub(r"\s+", " ", self.read(path))

    def test_public_versions_and_source_separation(self):
        for path in ('docs/INSTALL.md', 'docs/UPDATE_CHANNELS.md',
                     'docs/RELEASE_CHECKLIST.md'):
            with self.subTest(document=path):
                text = self.read(path)
                self.assertIn('main', text)
                self.assertIn('0.12.0', text)
                self.assertIn('0.12.1', text)
                for stale in ('channel-dev冻结', 'channel-dev未启用本次发布',
                              '开发通道等待后续候选', 'contains only production-signed stable',
                              'channel-dev publication is frozen', 'only stable is published'):
                    self.assertNotIn(stale, text)

    def test_extended_docs_document_channels_and_history(self):
        install = self.read('docs/INSTALL.md')
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.4', install)
        self.assertIn('code 21', install)
        ledger = __import__('json').loads(self.read('release/version-ledger.json'))
        entry = next(e for e in ledger['entries'] if e['versionCode'] == 24)
        self.assertEqual((entry['versionName'], entry['channel'], entry['state']),
                         ('0.13.0-dev.2', 'dev', 'published'))
        self.assertIn('0.11.1 / code 25', self.read('docs/releases/v0.11.1.md'))
        self.assertIn('都不包含豆瓣个人账号模块', install)
        channels = self.read('docs/UPDATE_CHANNELS.md')
        self.assertIn(STABLE_RELEASE, self.read('docs/evidence/2026-12-18-release-v0.12.1.md'))
        self.assertIn('0.13.0-dev.3', self.read('docs/evidence/2026-12-18-release-v0.12.1.md'))
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.4)', install)
        self.assertIn('dev-compose', channels)
        architecture = self.read('docs/ARCHITECTURE.md')
        self.assertIn('archive/tv-web-5c24360', architecture)

    def test_account_experiment_is_not_advertised_in_stable_docs(self):
        for path in ('README.md', 'docs/INSTALL.md'):
            with self.subTest(document=path):
                text = self.read(path)
                for advertised in ('开发者选项 · Dev', '开启豆瓣账号实验', '关闭并清理豆瓣账号'):
                    self.assertNotIn(advertised, text)

    def test_current_stable_code28_is_published_with_exact_release(self):
        checklist = self.normalized('docs/RELEASE_CHECKLIST.md')
        for value in ('0.12.1', 'code 28', '0.13.0-dev.3', 'code 27',
                      '0.12.0', 'code 26', '0.11.1', 'code 25',
                      '018351c8f2c1c3578ef5cb3067f01f16bf2dea52ed03cb434ad8e08edbad2ca4',
                      'de3a256413c119db866c70b670ee435f32fbd5c2f80b8144a4751e24300988ae',
                      '2026-12-25 07:22:08 UTC',
                      '2026-12-25 06:40:03 UTC',
                      'Not performed for code28'):
            self.assertIn(value, checklist)

    def test_stable_0_11_1_note_and_evidence_record_published_facts(self):
        notes = self.read('docs/releases/v0.11.1.md')
        note_text = re.sub(r"\s+", " ", notes)
        for value in ('0.11.1', 'code 25', '0.11.0', 'code 21', '0.13.0-dev.2',
                      'dev-compose', '0.11.1-code25-stable.apk', '60 FPS'):
            self.assertIn(value, note_text)
        self.assertIn('published', notes)
        self.assertNotIn('尚无可下载', notes)
        evidence = self.read('docs/evidence/2026-12-16-release-v0.11.1.md')
        for value in ('Status: published', '0.11.1', 'code 25', '0.11.0',
                      'channel-stable/update.json', 'Dev feed', 'update-channels run 49712110165',
                      'documentation-contract failure', '268/268', 'adb install -r',
                      'No instrumentation method ran'):
            self.assertIn(value, evidence)
        self.assertNotIn('Pending', evidence)

    def test_stable_0_12_0_code26_is_published_and_read_back(self):
        notes = self.normalized('docs/releases/v0.12.0.md').lower()
        for value in ('0.12.0', 'code 26', 'dev.cinematv', 'api 26',
                      '0.11.1 / code 25', '0.13.0-dev.2 / code 24',
                      '7d5a19843e3801aebb1c1e377e63d796fa21806e9b36bad58a809f8605da737a',
                      'published'):
            self.assertIn(value, notes)
        self.assertIn('releases/tag/v0.12.0', notes)
        channels = self.normalized('docs/RELEASE_CHECKLIST.md').lower()
        self.assertIn('0.12.0 / code 26', self.read('docs/RELEASE_CHECKLIST.md'))
        self.assertIn('0.13.0-dev.2 / code 24', notes)
        self.assertIn('0.13.0 / code 30', self.normalized('docs/UPDATE_CHANNELS.md').lower())
        self.assertIn('1f87ab426585100f374daf899e95ee7d2e958a2faf02e28ae232ef92d19e33c5', channels)
        self.assertNotIn('stable 0.12.0 / code 26 is reserved', channels)
        checklist = self.normalized('docs/RELEASE_CHECKLIST.md').lower()
        self.assertIn('latest published stable is **0.13.0 / code 30**', checklist)
        self.assertIn('tag object', checklist)
        self.assertIn('e83253f63384e0009721cdb0216fb67ea2e842fc', checklist)
        evidence = self.read('docs/evidence/2026-12-16-release-v0.12.0.md')
        self.assertIn('Status: published', evidence)
        self.assertIn('2026-12-16 09:32:32 UTC', evidence)
        self.assertIn('adb install -r', evidence)
        self.assertIn('does not certify physical-tv performance', evidence.lower())

    def test_stable_0_12_1_code28_is_published_and_read_back(self):
        notes = self.normalized('docs/releases/v0.12.1.md').lower()
        for value in ('0.12.1', 'code 28', 'dev.cinematv', 'api 26',
                      '0.12.0 / code 26', '0.13.0-dev.3 / code 27',
                      '018351c8f2c1c3578ef5cb3067f01f16bf2dea52ed03cb434ad8e08edbad2ca4',
                      'published'):
            self.assertIn(value, notes)
        self.assertIn('releases/tag/v0.12.1', notes)
        channels = self.normalized('docs/RELEASE_CHECKLIST.md').lower()
        self.assertIn('0.12.1 / code 28', channels)
        self.assertIn('0.13.0-dev.3 / code 27', channels)
        self.assertIn('0.13.0 / code 30', self.normalized('docs/UPDATE_CHANNELS.md').lower())
        self.assertIn('de3a256413c119db866c70b670ee435f32fbd5c2f80b8144a4751e24300988ae', channels)
        self.assertIn('cae1f590e01677b7c631210cc7c5a7a85102fbe0fe7ee75ee15e9990d2da30a9', channels)
        self.assertNotIn('stable 0.12.1 / code 28 is reserved', channels)
        checklist = self.normalized('docs/RELEASE_CHECKLIST.md').lower()
        self.assertIn('latest published stable is **0.13.0 / code 30**', checklist)
        self.assertIn('annotated tag v0.12.1 object cdb1a12dee07109e67798b16fee33897c5e6ff89', checklist)
        self.assertIn('not performed for code28', checklist)
        evidence = self.read('docs/evidence/2026-12-18-release-v0.12.1.md').lower()
        for value in ('status: published', '2026-12-18 07:25:08 utc',
                      'not performed for this release', 'provenance ok',
                      'does not certify physical-tv performance'):
            self.assertIn(value, evidence)

    def test_upgrade_preference_and_downgrade_limits_remain_explicit(self):
        install = self.read('docs/INSTALL.md')
        for value in ('Dev code 29 时，Stable code 30 的版本号方向允许升级',
                      '从 Stable 切回 Dev 需等待更高 code 的 Dev 包', '卸载'):
            self.assertIn(value, self.normalized('docs/INSTALL.md'))
        channels = self.read('docs/UPDATE_CHANNELS.md')
        self.assertNotIn('Updates retain Room data and preferences.', channels)
        self.assertIn('do not guarantee complete Room or preference migration', self.normalized('docs/UPDATE_CHANNELS.md'))
        self.assertIn('pre-upgrade explicit preference migration was not tested', self.normalized('docs/UPDATE_CHANNELS.md'))
        self.assertIn('wait for a higher-code stable APK, without uninstalling', channels)
        self.assertIn('If stable has no explicitly saved channel preference, upgrading to dev12 changes the build default to Dev.',
                      self.normalized('docs/UPDATE_CHANNELS.md'))
        self.assertIn('2026-12-10 06:43:54 UTC', channels)
        self.assertNotIn('2026-12-09 07:42:17 UTC', channels)
        self.assertNotIn('2026-11-12 14:40:12 UTC', channels)
        self.assertIn('2,573 bytes', channels)
        self.assertIn('eb06d1ff2c9a5f2ae0d9bdf32dfa8cc22eebfe11c5734134c1c354219f2f2e47', channels)
        self.assertIn('02cd42989fe1af76db03cec2b6abf5bc78c682bf57c7f901fac6806d831b53a4',
                      self.read('docs/evidence/2026-12-16-release-v0.11.1.md'))
        self.assertIn('The Dev 0.13.0-dev.4 / code 29 feed is public', channels)
        self.assertIn('2026-12-23 02:08:45 UTC', channels)
        self.assertIn('2026-12-25 06:40:03 UTC', channels)
        self.assertIn('2026-12-25 07:22:08 UTC', channels)
        self.assertIn('0.12.0 / code 26', self.read('docs/RELEASE_CHECKLIST.md'))
        self.assertIn('0.12.0-dev.1', str(__import__('json').loads(self.read('release/version-ledger.json'))))
        self.assertIn('0.13.0-dev.1', str(__import__('json').loads(self.read('release/version-ledger.json'))))
        ledger = __import__('json').loads(self.read('release/version-ledger.json'))
        entries = {entry['versionCode']: entry for entry in ledger['entries']}
        for code, name in ((22, '0.12.0-dev.1'), (23, '0.13.0-dev.1')):
            self.assertEqual(entries[code]['versionName'], name)
            self.assertEqual(entries[code]['state'], 'consumed')
        self.assertIn('one increasing versionCode ledger across both channels', channels)
        self.assertIn('channel-dev', install)
        self.assertIn('2026-12-30 06:47:13 UTC', install)
        self.assertIn('2026-12-30 10:10:27 UTC', install)

    def test_stable_0_11_0_record_is_complete_and_scoped(self):
        checklist = self.read('docs/RELEASE_CHECKLIST.md')
        for value in ('6f2089dbb48d683c53170c3a57a7aedcd5648cf8',
                      '4e1f2e958c44b80c8b5af45358e405756d4a8a3b',
                      '5f50d12c05e1552178568a9db9f47535b4bb8566',
                      'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e',
                      '4029595b20a740aba408a79a453c2913ec55c813ae39720f4af2bce8c4632ef2',
                      '62,949,011 bytes'):
            self.assertIn(value, checklist)
        evidence = self.read('docs/evidence/2026-12-03-release-v0.11.0.md')
        for value in ('annotated', '6f2089dbb48d683c53170c3a57a7aedcd5648cf8',
                      'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e',
                      '02cd42989fe1af76db03cec2b6abf5bc78c682bf57c7f901fac6806d831b53a4',
                      '2026-12-10 06:43:54 UTC', 'provenance OK', 'no physical Android TV T-gate'):
            self.assertIn(value, evidence)
        self.assertIn('2026-12-10 06:43:54 UTC', evidence)
        notes = self.read('docs/releases/v0.11.0.md')
        for value in ('0.11.0', '21', 'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e',
                      '未验证真实豆瓣账号登录'):
            self.assertIn(value, notes)

    def test_dev_identity_and_acceptance_are_scoped(self):
        text = self.read('docs/RELEASE_CHECKLIST.md')
        for value in ('5a076b0b715750a4de43253726fa66c205aa9b32',
                      '553d37076ba0f9989ad5d24942f82638cf722478',
                      'c1efb18c945034e51c03ab940875cc98ea2fb743',
                      '83ffa9aef559dded9454adb9fdb5f9864a37341ea18bb8b4961660434dcd92f9',
                      'CinemaTV-0.8.0-dev.2-code12-dev.apk', '43,328,036 bytes'):
            self.assertIn(value, text)
        for limit in ('empty-account', 'pre-upgrade explicit preference migration was **not** tested',
                      'Real login', 'real-session cleanup', 'fresh dev12 install',
                      'API33 final-APK installation', 'production updater end-to-end',
                      'hardware and four-hour playback remain unverified'):
            self.assertIn(limit, text)
        self.assertIn('Unpublished acceptance target', text)
        self.assertIn('code `11`', text)
        self.assertIn('This environment blocker is not evidence of an', text)
        self.assertIn('app or published-feed defect', text)
        self.assertIn('no Dev feed was requested', text)


    def test_stable30_publication_and_scoped_acceptance(self):
        import json
        ledger = json.loads(self.read('release/version-ledger.json'))
        entries = {entry['versionCode']: entry for entry in ledger['entries']}
        self.assertEqual((entries[30]['versionName'], entries[30]['channel'], entries[30]['state']),
                         ('0.13.0', 'stable', 'published'))
        self.assertEqual((entries[29]['versionName'], entries[29]['channel'], entries[29]['state']),
                         ('0.13.0-dev.4', 'dev', 'published'))
        self.assertEqual(ledger['nextCode'], 31)
        self.assertEqual(ledger['reservations'], [])
        url = 'https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0/CinemaTV-0.13.0-code30-stable.apk'
        digest = 'a6d9f5420643d898740b979b98b605df52186beb09f68c620c1203425c84ebac'
        for path in ('docs/INSTALL.md', 'docs/UPDATE_CHANNELS.md', 'docs/releases/v0.13.0.md'):
            text = self.read(path)
            self.assertIn(url, text)
            self.assertIn(digest, text)
        evidence = self.read('docs/evidence/2026-12-23-release-v0.13.0.md')
        for value in (digest, 'dca323ce728d3ba2edb471d8752c704f4b026ea2d6488d5c4e1469b66cb8673f',
                      '2026-12-23 10:10:27 UTC', '2026-12-30 10:10:27 UTC',
                      'Stable 28 → 30', 'Dev 29 → Stable 30', '未验证订阅迁移',
                      '158404693389', '158404576717', '51279794986', '51284297371'):
            self.assertIn(value, evidence)


if __name__ == '__main__':
    unittest.main()
