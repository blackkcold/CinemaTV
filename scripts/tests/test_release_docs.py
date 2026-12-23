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



    def test_account_experiment_is_not_advertised_in_stable_docs(self):
        for path in ('README.md', 'docs/INSTALL.md'):
            with self.subTest(document=path):
                text = self.read(path)
                for advertised in ('开发者选项 · Dev', '开启豆瓣账号实验', '关闭并清理豆瓣账号'):
                    self.assertNotIn(advertised, text)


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
