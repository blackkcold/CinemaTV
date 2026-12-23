"""Offline contracts for the release documentation, not APK certification.

The published acceptance facts live in the release record; the install and
channel docs describe the current channel state. The product README and its
current-UI gallery are checked by test_readme_assets.py.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
STABLE_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.12.1'
DEV_RELEASE = 'https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0-dev.4'
DEV_APK = 'https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0-dev.4/CinemaTV-0.13.0-dev.4-code29-dev.apk'
DEV_FEED = 'https://github.com/blackkcold/CinemaTV/releases/download/channel-dev/update.json'


class ReleaseDocsTest(unittest.TestCase):
    def read(self, path):
        return (ROOT / path).read_text()



    def test_account_experiment_is_not_advertised_in_stable_docs(self):
        for path in ('README.md', 'docs/INSTALL.md'):
            with self.subTest(document=path):
                text = self.read(path)
                for advertised in ('开发者选项 · Dev', '开启豆瓣账号实验', '关闭并清理豆瓣账号'):
                    self.assertNotIn(advertised, text)


    def test_next_dev_release_note_records_plan_and_download_source(self):
        text = self.read('docs/releases/v0.12.0-dev.1.md')
        for value in ('0.12.0-dev.1', 'code `22`', '构建前版本说明',
                      '当前最新 Stable | `0.11.0` / code `21`', '手动下载完整 APK',
                      '不能直接安装 Stable code 21', '不宣称 60 FPS',
                      '首帧后观察约 220ms', '不要求等待首帧',
                      'phone 93/93', 'tv4k 22/22', 'GitHub Pre-release',
                      '测试前置数据依赖', '清理合成数据后同包重测通过'):
            self.assertIn(value, text)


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


    def test_current_upgrade_boundaries(self):
        install = self.read('docs/INSTALL.md')
        channels = self.read('docs/UPDATE_CHANNELS.md')
        for value in ('code 29', 'code 30', '不要', '签名', 'Dev'):
            self.assertIn(value, install)
        self.assertIn('更高 code', install)
        self.assertIn('do not guarantee complete Room or preference migration', ' '.join(channels.split()))
        self.assertIn('pre-upgrade explicit preference migration was not tested', ' '.join(channels.split()))
        self.assertNotIn('Updates retain Room data and preferences.', channels)
        self.assertIn('channel-dev', channels)
        self.assertIn('one increasing versionCode ledger across both channels', channels)

    def test_consumed_dev_candidates(self):
        import json
        ledger = json.loads(self.read('release/version-ledger.json'))
        entries = {e['versionCode']: e for e in ledger['entries']}
        for code, name in ((22, '0.12.0-dev.1'), (23, '0.13.0-dev.1')):
            self.assertEqual(entries[code]['state'], 'consumed')
            self.assertEqual(entries[code]['versionName'], name)
        old = self.read('docs/releases/v0.13.0-dev.1.md')
        for value in ('0.13.0-dev.1', 'code `23`', '签名 APK SHA-256', '未发布',
                      '新装与覆盖升级本身通过', '焦点恢复错位', '终止发布',
                      '7c33de107f824c9bc638bfa345abdc2bbda8938c',
                      'b7a6146088461e2c62dea58e8d997e7442e762eeded6d381baa16f876366b757'):
            self.assertIn(value, old)
        previous = self.read('docs/releases/v0.13.0-dev.2.md')
        for value in ('0.13.0-dev.2', 'code `24`', '自动、询问和手动', '不能直接覆盖降级到 code 21'):
            self.assertIn(value, previous)
        earlier = self.read('docs/releases/v0.13.0-dev.3.md')
        for value in ('0.13.0-dev.3', 'code `27`', '安全与稳定性修复', '63,211,155 bytes',
                      '4a479181da967d7a861c4475c9e7fb447130c286591d47e9058fb22a62b6f1d7',
                      '不能直接覆盖降级到 Stable code 26'):
            self.assertIn(value, earlier)

    def test_current_stable_and_dev_records(self):
        install = self.read('docs/INSTALL.md')
        channels = self.read('docs/UPDATE_CHANNELS.md')
        checklist = self.read('docs/RELEASE_CHECKLIST.md')
        for text in (install, channels, checklist):
            self.assertIn('0.13.0', text)
            self.assertIn('code 30', text)
            self.assertIn('0.13.0-dev.4', text)
            self.assertIn('code 29', text)
        import json
        ledger = json.loads(self.read('release/version-ledger.json'))
        published = {e['versionCode']: (e['versionName'], e['channel']) for e in ledger['entries'] if e['state'] == 'published'}
        self.assertEqual(published[30], ('0.13.0', 'stable'))
        self.assertEqual(published[29], ('0.13.0-dev.4', 'dev'))
        self.assertEqual(ledger['nextCode'], 31)
        self.assertEqual(ledger['reservations'], [])
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0', install)
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0/CinemaTV-0.13.0-code30-stable.apk', install)
        self.assertIn('a6d9f5420643d898740b979b98b605df52186beb09f68c620c1203425c84ebac', install)
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/tag/v0.13.0', channels)
        self.assertIn('https://github.com/blackkcold/CinemaTV/releases/download/v0.13.0-dev.4/CinemaTV-0.13.0-dev.4-code29-dev.apk', install)
        self.assertIn('a6d9f5420643d898740b979b98b605df52186beb09f68c620c1203425c84ebac', channels)
        self.assertIn('dca323ce728d3ba2edb471d8752c704f4b026ea2d6488d5c4e1469b66cb8673f', channels)
        self.assertIn('2026-12-30 10:10:27 UTC', channels)
        self.assertIn('2026-12-23 10:10:27 UTC', channels)
        self.assertIn('0798f1686a28ae4a386a376efcabba3a4c4bb547de760210d944a58455092e8c', channels)
        self.assertIn('dca323ce728d3ba2edb471d8752c704f4b026ea2d6488d5c4e1469b66cb8673f', checklist)
        self.assertIn('nextCode 31', channels)
        self.assertNotIn('code 30 is reserved', channels)
        self.assertNotIn('code 30 is reserved', checklist)
        self.assertIn('不要', install)
        self.assertIn('dev-compose', channels)
        evidence = self.read('docs/evidence/2026-12-23-release-v0.13.0.md')
        for value in ('6dcef26ce791d6a6525b17dc49595bb220a95117', 'a6d9f5420643d898740b979b98b605df52186beb09f68c620c1203425c84ebac', '87d9c727506e735fa8d235939648c9fc8ccaee5975b02664193d9d96080ce6be',
                      'dca323ce728d3ba2edb471d8752c704f4b026ea2d6488d5c4e1469b66cb8673f', '三项 Release 附件已公开下载并逐字节比对，Stable 清单公开读回及验签通过，Latest 为 v0.13.0。Dev 清单对比未变。\n\n八组模拟器测试均有通过记录。API 36 首次出现系统桌面无响应，复测 [51279794986](https://github.com/blackkcold/CinemaTV/actions/runs/51279794986) 通过。4K 首次加载合成首页超时，复测 [51284297371](https://github.com/blackkcold/CinemaTV/actions/runs/51284297371) 32/32 通过。候选任务 [158404693389](https://github.com/blackkcold/CinemaTV/actions/runs/51279847452/job/158404693389) 与 APK 任务 [158404576717](https://github.com/blackkcold/CinemaTV/actions/runs/51279847457/job/158404576717) 通过。\n\n隔离 Google TV API34 上 Stable 28 → 30、Dev 29 → Stable 30 覆盖安装成功，首次安装时间保持，减少动态效果、基础材质、画报主题保留。启动及方向键、OK、Back 操作成功。Stable 28 的合成订阅重启后列表为空，Dev 29 未验证订阅重启持久性。未验证订阅迁移、真实播放或实体电视，不保证特定帧率。'):
            self.assertIn(value, evidence)


if __name__ == '__main__':
    unittest.main()
