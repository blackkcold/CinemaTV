"""Offline contracts for the release documentation, not APK certification.

The published acceptance facts live in the release record; the install and
channel docs describe the current channel state. The product README and its
current-UI gallery are checked by test_readme_assets.py.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
STABLE_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0'
DEV_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.4'
DEV_APK = 'https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0-dev.4/CinemaTV-0.13.0-dev.4-code29-dev.apk'
DEV_FEED = 'https://github.com/blackkcold/CinemaTV/releases/download/channel-dev/update.json'


class ReleaseDocsTest(unittest.TestCase):
    def read(self, path):
        return (ROOT / path).read_text()

    def test_public_versions_and_source_separation(self):
        for path in ('docs/INSTALL.md', 'docs/UPDATE_CHANNELS.md'):
            with self.subTest(document=path):
                text = self.read(path)
                self.assertIn('main', text)
                self.assertIn('0.11.0', text)
                for stale in ('channel-dev冻结', 'channel-dev未启用本次发布',
                              '开发通道等待后续候选', 'contains only production-signed stable',
                              'channel-dev publication is frozen', 'only stable is published'):
                    self.assertNotIn(stale, text)
        checklist = self.read('docs/RELEASE_CHECKLIST.md')
        self.assertIn('main', checklist)
        self.assertIn('0.9.0', checklist)
        for stale in ('channel-dev冻结', 'channel-dev未启用本次发布',
                      '开发通道等待后续候选', 'contains only production-signed stable',
                      'channel-dev publication is frozen', 'only stable is published'):
            self.assertNotIn(stale, checklist)

    def test_extended_docs_document_channels_and_history(self):
        install = self.read('docs/INSTALL.md')
        self.assertIn(DEV_RELEASE, install)
        self.assertIn(DEV_APK, install)
        self.assertIn('可从已发布 Dev code 20 覆盖升级到 Stable code 21', install)
        self.assertIn('code 20', install)
        self.assertIn('都不包含豆瓣个人账号模块', install)
        channels = self.read('docs/UPDATE_CHANNELS.md')
        self.assertIn(STABLE_RELEASE + ')', channels)
        self.assertIn(DEV_RELEASE, channels)
        self.assertIn('dev-compose', channels)
        architecture = self.read('docs/ARCHITECTURE.md')
        self.assertIn('archive/tv-web-5c24360', architecture)

    def test_account_experiment_is_not_advertised_in_stable_docs(self):
        for path in ('README.md', 'docs/INSTALL.md'):
            with self.subTest(document=path):
                text = self.read(path)
                for advertised in ('开发者选项 · Dev', '开启豆瓣账号实验', '关闭并清理豆瓣账号'):
                    self.assertNotIn(advertised, text)

    def test_upgrade_preference_and_downgrade_limits_remain_explicit(self):
        install = self.read('docs/INSTALL.md')
        for value in ('Stable 未明确保存渠道选择时',
                      '可从已发布 Dev code 20 覆盖升级到 Stable code 21',
                      '不能从 Stable code 21 反向覆盖安装 Dev code 20',
                      '已安装 code 30 后不能直接退回 Stable code 28',
                      'Dev code 22 与 code 23 已消费但未发布', '0.13.0-dev.4',
                      '卸载', '升级前明确渠道偏好', 'code 20'):
            self.assertIn(value, install)
        channels = self.read('docs/UPDATE_CHANNELS.md')
        self.assertNotIn('Updates retain Room data and preferences.', channels)
        self.assertIn('do not\n  guarantee complete Room or preference migration', channels)
        self.assertIn('pre-upgrade explicit preference migration was\nnot tested', channels)
        self.assertIn('wait for a higher-code stable APK, without uninstalling', channels)
        self.assertIn('2026-12-10 06:43:54 UTC', channels)
        self.assertNotIn('2026-11-12 14:40:12 UTC', channels)
        self.assertIn(DEV_FEED, channels)
        self.assertIn('one increasing versionCode ledger across both channels', channels)
        self.assertIn('0.13.0-dev.3', self.read('docs/releases/v0.13.0-dev.3.md'))

    def test_next_dev_release_note_records_plan_and_download_source(self):
        text = self.read('docs/releases/v0.12.0-dev.1.md')
        for value in ('0.12.0-dev.1', 'code `22`', '构建前版本说明',
                      '当前最新 Stable | `0.11.0` / code `21`', '手动下载完整 APK',
                      '不能直接安装 Stable code 21', '不宣称 60 FPS',
                      '首帧后观察约 220ms', '不要求等待首帧',
                      'phone 93/93', 'tv4k 22/22', 'GitHub Pre-release',
                      '测试前置数据依赖', '清理合成数据后同包重测通过'):
            self.assertIn(value, text)

    def test_code23_is_consumed_and_code29_is_latest_dev(self):
        channels = self.read('docs/UPDATE_CHANNELS.md')
        import json
        ledger = json.loads(self.read('release/version-ledger.json'))
        entries = {entry['versionCode']: entry for entry in ledger['entries']}
        for code, name, channel, state in (
            (20, '0.11.0-dev.1', 'dev', 'published'),
            (21, '0.11.0', 'stable', 'published'),
            (22, '0.12.0-dev.1', 'dev', 'consumed'),
            (23, '0.13.0-dev.1', 'dev', 'consumed'),
            (24, '0.13.0-dev.2', 'dev', 'published'),
            (27, '0.13.0-dev.3', 'dev', 'published'),
            (28, '0.12.1', 'stable', 'published'),
            (29, '0.13.0-dev.4', 'dev', 'published'),
        ):
            with self.subTest(code=code):
                entry = entries[code]
                self.assertEqual((entry['versionName'], entry['channel'], entry['state']),
                                 (name, channel, state))
        for value in ('0.12.0-dev.1 / code 22 candidate was not published',
                      '0.13.0-dev.1 / code 23', 'candidate was signed',
                      'incorrect focus restoration on settings', 'publication was terminated',
                      '[0.13.0-dev.4 / code 29](' + DEV_RELEASE + ')'):
            self.assertIn(value, channels)
        old = self.read('docs/releases/v0.13.0-dev.1.md')
        for value in ('0.13.0-dev.1', 'code `23`', '签名 APK SHA-256', '未发布',
                      '新装与覆盖升级本身通过', '焦点恢复错位', '终止发布',
                      '7c33de107f824c9bc638bfa345abdc2bbda8938c',
                      'b7a6146088461e2c62dea58e8d997e7442e762eeded6d381baa16f876366b757'):
            self.assertIn(value, old)
        previous = self.read('docs/releases/v0.13.0-dev.2.md')
        for value in ('0.13.0-dev.2', 'code `24`', '自动、询问和手动',
                      '不能直接覆盖降级到 code 21'):
            self.assertIn(value, previous)
        current = self.read('docs/releases/v0.13.0-dev.3.md')
        for value in ('0.13.0-dev.3', 'code `27`',
                      '安全与稳定性修复', '63,211,155 bytes',
                      '4a479181da967d7a861c4475c9e7fb447130c286591d47e9058fb22a62b6f1d7',
                      '不能直接覆盖降级到 Stable code 26'):
            self.assertIn(value, current)

    def test_release_evidence_has_no_unfilled_tokens(self):
        paths = ('README.md', 'docs/INSTALL.md', 'docs/UPDATE_CHANNELS.md',
                 'docs/RELEASE_CHECKLIST.md', 'docs/releases/v0.13.0-dev.3.md',
                 'docs/evidence/2026-12-18-release-v0.13.0-dev.3.md')
        for path in paths:
            with self.subTest(document=path):
                self.assertNotIn('{{CODE27_', self.read(path))
        evidence = self.read('docs/evidence/2026-12-18-release-v0.13.0-dev.3.md')
        for value in ('code 27', 'CinemaTV-0.13.0-dev.3-code27-dev.apk', DEV_FEED, 'SHA-256', '未在小米电视', '60 FPS'):
            self.assertIn(value, evidence)

    def test_dev29_release_and_readback(self):
        record = self.read('docs/releases/v0.13.0-dev.4.md')
        evidence = self.read('docs/evidence/2026-12-23-release-v0.13.0-dev.4.md')
        for value in (DEV_RELEASE, DEV_APK, 'code `29`',
                      'd546dac8675bff5dcac7e12f2f01c4946efe474160f36098666cd989b3c23ce2'):
            self.assertIn(value, record)
        for value in (DEV_APK, DEV_FEED, '51221202379', '51221202386',
                      '2026-12-30 06:47:13 UTC', '803989d7c645231917f6a894ec6c4b0c4d1a864ef61488d01be42de01d410333',
                      'Google TV API34', '未验证真实播放、全量用户数据迁移或实体电视'):
            self.assertIn(value, evidence)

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
