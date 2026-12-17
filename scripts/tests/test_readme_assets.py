"""Offline contracts for the current README gallery and UI previews (stdlib only)."""
import hashlib
import json
from pathlib import Path
import re
import struct
import unittest
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[2]
IMAGES = ROOT / 'docs/images'
ARCHIVE = IMAGES / 'archive' / 'v0.7.0-preview'
GOLDEN_MANIFEST = 'design/ui/goldens/tv1080/manifest.json'


class ReadmeAssetsTest(unittest.TestCase):
    def test_gallery_bytes_and_current_ui_provenance(self):
        manifest = json.loads((IMAGES / 'manifest.json').read_text())
        self.assertEqual(manifest['schema'], 2)
        self.assertEqual(manifest['collection'], 'current-ui')
        self.assertFalse(manifest['release_artifact'])
        self.assertRegex(manifest['release'], r'^v[0-9]+\.[0-9]+\.[0-9]+(?:-[a-z0-9.-]+)?$')
        self.assertEqual(manifest['release_url'],
                         'https://github.com/blackkcold/CinemaTV/releases/tag/' + manifest['release'])
        self.assertEqual(manifest['golden_manifest'], GOLDEN_MANIFEST)
        golden = json.loads((ROOT / GOLDEN_MANIFEST).read_text())
        goldens = {screen['file']: screen for screen in golden['screens']}
        names = [entry['file'] for entry in manifest['images']]
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(set(names), {path.name for path in IMAGES.glob('*.png')})
        for entry in manifest['images']:
            with self.subTest(file=entry['file']):
                self.assertEqual(Path(entry['file']).name, entry['file'])
                data = (IMAGES / entry['file']).read_bytes()
                self.assertEqual(data[:8], b'\x89PNG\r\n\x1a\n')
                self.assertEqual(hashlib.sha256(data).hexdigest(), entry['sha256'])
                width, height = struct.unpack('>II', data[16:24])
                self.assertGreater(width, 800)
                self.assertGreater(height, 600)
                self.assertEqual(entry['modifications'], 'none')
                self.assertIn(entry['device'], {'tv1080', 'phone'})
                self.assertRegex(entry['source_commit'], r'^[0-9a-f]{40}$')
                self.assertRegex(entry['checkout_tree'], r'^[0-9a-f]{40}$')
                self.assertEqual(entry['source_run_url'],
                                 f"https://github.com/blackkcold/CinemaTV/actions/runs/{entry['source_run']}")
                self.assertIsInstance(entry['artifact_id'], int)
                self.assertTrue(entry['archive_entry'].startswith(f"ui-evidence-{entry['device']}/"))
                self.assertTrue(entry['archive_entry'].endswith('.png'))
                golden_file = entry.get('golden_file')
                if golden_file:
                    screen = goldens[golden_file]
                    self.assertEqual(entry['sha256'], screen['rawCaptureSha256'])
                    self.assertEqual(entry['source_commit'], screen['sourceCommit'])
                    self.assertEqual(entry['source_run'], screen['workflowRun'])
                    self.assertEqual(entry['artifact_id'], screen['artifactId'])
                    self.assertEqual([width, height], screen['rawCaptureSize'])
                else:
                    self.assertEqual(entry['device'], 'phone')
                    self.assertEqual(entry['file'], 'phone-player.png')

    def test_archived_preview_gallery_keeps_original_provenance(self):
        manifest = json.loads((ARCHIVE / 'manifest.json').read_text())
        self.assertEqual(manifest['release'], 'v0.7.0-preview')
        self.assertEqual(manifest['release_url'],
                         'https://github.com/blackkcold/CinemaTV/releases/tag/' + manifest['release'])
        self.assertRegex(manifest['evidence_sha256'], r'^[0-9a-f]{64}$')
        self.assertRegex(manifest['source_run'],
                         r'^https://github.com/blackkcold/CinemaTV/actions/runs/[0-9]+$')
        names = [entry['file'] for entry in manifest['images']]
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(set(names), {path.name for path in ARCHIVE.glob('*.png')})
        for entry in manifest['images']:
            with self.subTest(file=entry['file']):
                self.assertEqual(Path(entry['file']).name, entry['file'])
                data = (ARCHIVE / entry['file']).read_bytes()
                self.assertEqual(data[:8], b'\x89PNG\r\n\x1a\n')
                self.assertEqual(hashlib.sha256(data).hexdigest(), entry['sha256'])
                width, height = struct.unpack('>II', data[16:24])
                self.assertGreater(width, 800)
                self.assertGreater(height, 600)
                self.assertEqual(entry['modifications'], 'none')
                self.assertRegex(entry['checkout_sha'], r'^[0-9a-f]{40}$')
                self.assertRegex(entry['checkout_tree'], r'^[0-9a-f]{40}$')
                self.assertTrue(entry['archive_entry'].endswith('.png'))

    def test_relative_links_and_image_alternatives(self):
        for relative in ('README.md', 'docs/INSTALL.md', 'docs/CONFIGURATION.md',
                         'docs/DEVELOPMENT.md', 'docs/LICENSING.md', 'docs/images/README.md',
                         'docs/images/archive/v0.7.0-preview/README.md'):
            path = ROOT / relative
            body = path.read_text()
            links = re.findall(r'\]\(([^\s)]+)\)|(?:src|href)="([^"]+)"', body)
            for markdown, html in links:
                target = markdown or html
                parsed = urlsplit(target)
                if parsed.scheme or parsed.netloc or not parsed.path:
                    continue
                resolved = (path.parent / unquote(parsed.path)).resolve()
                with self.subTest(document=relative, target=target):
                    self.assertTrue(resolved.is_relative_to(ROOT))
                    self.assertTrue(resolved.exists(), f'Missing relative target: {target}')
            for image in re.findall(r'<img\b[^>]*>', body):
                self.assertRegex(image, r'\balt="[^"\s][^"]*"')

    def test_readme_uses_current_gallery_and_product_only_sections(self):
        body = (ROOT / 'README.md').read_text()
        manifest = json.loads((IMAGES / 'manifest.json').read_text())
        images = set(re.findall(r'src="docs/images/([^"/]+)"', body))
        self.assertEqual(images, {entry['file'] for entry in manifest['images']})
        self.assertIn('docs/images/README.md', body)
        self.assertIn('https://img.shields.io/github/v/release/blackkcold/CinemaTV?label=stable', body)
        self.assertNotIn('include_prereleases', body)
        self.assertNotIn('/releases/latest', body)
        self.assertEqual(re.findall(r'^## (.+)$', body, re.M),
                         ['界面', '功能', '安装', '配置', '更多文档'])
        for stale in ('v0.7.0-preview', 'dev-compose', 'archive/tv-web-5c24360',
                      'code 26', 'code 24', 'G4', 'Hybrid TV', 'WebView',
                      'SHA-256', 'React', '更新日志'):
            self.assertNotIn(stale, body)
        self.assertIsNone(re.search(r'v\d+\.\d+\.\d+', body))
        self.assertIsNone(re.search(r'\bcode\s+\d+\b', body))
        for target in ('docs/INSTALL.md', 'docs/CONFIGURATION.md', 'docs/DEVELOPMENT.md',
                       'docs/LICENSING.md', 'docs/LOCAL_LIBRARY.md',
                       'docs/RANKSYS_INTEGRATION.md', 'docs/ARCHITECTURE.md',
                       'docs/GLASS_PRODUCTION.md', 'docs/MOTION_PRODUCTION.md',
                       'docs/TEST_PLAN.md', 'docs/RELEASE_CHECKLIST.md',
                       'docs/UPDATE_CHANNELS.md', 'docs/images/README.md'):
            self.assertIn(f']({target})', body)


if __name__ == '__main__':
    unittest.main()
