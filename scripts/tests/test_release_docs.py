"""Offline contracts for the release documentation, not APK certification.

The published acceptance facts live in the release record; the public README and install
guide describe the current channel state. Both are asserted here so a channel or
version edit cannot silently drop either one.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
STABLE_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.11.0'
DEV_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.2'


class ReleaseDocsTest(unittest.TestCase):
    def read(self, path):
        return (ROOT / path).read_text()

    def test_public_versions_and_source_separation(self):
        for path in ('README.md', 'docs/INSTALL.md', 'docs/UPDATE_CHANNELS.md',
                     'docs/RELEASE_CHECKLIST.md'):
            with self.subTest(document=path):
                text = self.read(path)
                self.assertIn('main', text)
                self.assertIn('0.11.0', text)
                for stale in ('channel-dev冻结', 'channel-dev未启用本次发布',
                              '开发通道等待后续候选', 'contains only production-signed stable',
                              'channel-dev publication is frozen', 'only stable is published'):
                    self.assertNotIn(stale, text)

    def test_public_entry_documents_both_channels(self):
        readme = self.read('README.md')
        self.assertIn(STABLE_RELEASE, readme)
        self.assertIn(DEV_RELEASE, readme)
        self.assertIn('dev-compose', readme)
        self.assertIn('archive/tv-web-5c24360', readme)
        self.assertIn('都不包含豆瓣个人账号模块', readme)
        install = self.read('docs/INSTALL.md')
        self.assertIn(DEV_RELEASE, install)
        self.assertIn('code 21', install)
        self.assertIn('code 24', install)
        self.assertIn('0.11.1 / code 25', install)
        self.assertIn('都不包含豆瓣个人账号模块', install)

    def test_account_experiment_is_not_advertised_in_stable_docs(self):
        for path in ('README.md', 'docs/INSTALL.md'):
            with self.subTest(document=path):
                text = self.read(path)
                for advertised in ('开发者选项 · Dev', '开启豆瓣账号实验', '关闭并清理豆瓣账号'):
                    self.assertNotIn(advertised, text)

    def test_stable_candidate_reserves_code25_without_claiming_publication(self):
        checklist = self.read('docs/RELEASE_CHECKLIST.md')
        for value in ('0.11.1', 'code `25`', '0.13.0-dev.2', 'code `24`',
                      'code `21`', 'code 22', 'code 23',
                      'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e'):
            self.assertIn(value, checklist)
        readme = self.read('README.md')
        self.assertIn(STABLE_RELEASE, readme)
        self.assertIn(DEV_RELEASE, readme)
        self.assertIn('0.11.1/code25', readme)
        self.assertNotIn('releases/tag/v0.11.1)', readme)

    def test_stable_0_11_1_note_and_evidence_keep_pending_scope_explicit(self):
        notes = self.read('docs/releases/v0.11.1.md')
        for value in ('0.11.1', 'code 25', '0.11.0', 'code 21', '0.13.0-dev.2',
                      'dev-compose', '0.11.1-code25-stable.apk', '60 FPS'):
            self.assertIn(value, notes)
        evidence = self.read('docs/evidence/2026-12-16-release-v0.11.1.md')
        for value in ('candidate preparation', '0.11.1', 'code `25`', 'v0.11.0',
                      'channel-stable', 'channel-dev', 'update.json', 'Pending'):
            self.assertIn(value, evidence)

    def test_upgrade_preference_and_downgrade_limits_remain_explicit(self):
        install = self.read('docs/INSTALL.md')
        for value in ('Stable 未明确保存渠道选择时', 'Dev code 24', 'Stable code 21',
                      '不能直接降回', '0.11.1 / code 25', '卸载',
                      '升级前明确渠道偏好', 'code 24'):
            self.assertIn(value, install)
        channels = self.read('docs/UPDATE_CHANNELS.md')
        self.assertNotIn('Updates retain Room data and preferences.', channels)
        self.assertIn('do not\n  guarantee complete Room or preference migration', channels)
        self.assertIn('pre-upgrade explicit preference migration was\nnot tested', channels)
        self.assertIn('wait for a higher-code stable APK, without uninstalling', channels)
        self.assertIn('2026-12-10 06:43:54 UTC', channels)
        self.assertNotIn('2026-12-09 07:42:17 UTC', channels)
        self.assertNotIn('2026-11-12 14:40:12 UTC', channels)
        self.assertIn('1,933 bytes', channels)
        self.assertIn('02cd42989fe1af76db03cec2b6abf5bc78c682bf57c7f901fac6806d831b53a4', channels)
        self.assertIn('The Dev feed is public', channels)
        self.assertIn('2026-12-23 02:08:45 UTC', channels)
        self.assertIn('0.11.1 / code 25', channels)
        self.assertIn('v0.12.0-dev.1', channels)
        self.assertIn('v0.13.0-dev.1', channels)
        self.assertIn('unpublished Dev candidates', channels)
        self.assertIn('one increasing versionCode ledger across both channels', channels)
        self.assertIn('channel-dev', install)
        self.assertIn('2026年12月23日10:08:45', install)

    def test_stable_0_11_0_record_is_complete_and_scoped(self):
        checklist = self.read('docs/RELEASE_CHECKLIST.md')
        for value in ('6f2089dbb48d683c53170c3a57a7aedcd5648cf8',
                      '4e1f2e958c44b80c8b5af45358e405756d4a8a3b',
                      '5f50d12c05e1552178568a9db9f47535b4bb8566',
                      'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e',
                      '4029595b20a740aba408a79a453c2913ec55c813ae39720f4af2bce8c4632ef2',
                      '62,949,011 bytes', '2026-12-10 06:43:54 UTC'):
            self.assertIn(value, checklist)
        evidence = self.read('docs/evidence/2026-12-03-release-v0.11.0.md')
        for value in ('annotated', '6f2089dbb48d683c53170c3a57a7aedcd5648cf8',
                      'e3a6f905d86e75a8ef9472b160658ef7a6f3205ad20a07ca71cf0e6d8d5f055e',
                      '02cd42989fe1af76db03cec2b6abf5bc78c682bf57c7f901fac6806d831b53a4',
                      '2026-12-10 06:43:54 UTC', 'provenance OK', 'no physical Android TV T-gate'):
            self.assertIn(value, evidence)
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
        self.assertIn('Dev11 remains unpublished', text)
        self.assertIn('This environment blocker is not evidence of an', text)
        self.assertIn('app or published-feed defect', text)
        self.assertIn('no Dev feed was requested', text)


if __name__ == '__main__':
    unittest.main()
