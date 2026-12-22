"""Baseline provenance tests need only the standard library, before CI installs Pillow."""
import ast
import hashlib
import importlib.util
import json
from pathlib import Path
import struct
import unittest
import zlib

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("compare_ui_goldens", ROOT / "scripts/compare-ui-goldens.py")
compare = importlib.util.module_from_spec(spec)
spec.loader.exec_module(compare)

SOURCE_COMMIT = "80a91e3ae7605a96717c7a238b37cefd81264104"
WORKFLOW_RUN = 41993059313
REVIEWED_DATE = "2026-11-05"
SCREENS = ("01-home.png", "03-detail.png", "05-movies.png", "06-series.png", "07-discovery.png", "11-settings.png")
EXPECTED_MASKS = {
    "01-home.png": [], "03-detail.png": [],
    "05-movies.png": [[410, 482, 555, 530]],
    "06-series.png": [[410, 482, 555, 530]],
    "07-discovery.png": [[410, 482, 555, 530]],
    # The port mask follows the URL row. The 2026-11-27 refresh replaced the Douban
    # developer entry with the theme row, which lifted the content; the old box had
    # drifted onto empty background while the ephemeral ServerSocket(0) port stayed
    # visible. Same 60x36 size and same x band: moved, never expanded.
    "11-settings.png": [[410, 482, 555, 530], [455, 218, 515, 254]],
}
# Exact values from the individually reviewed CI artifact and normalized preview bytes.
# Tuples are raw capture SHA and baseline PNG SHA.
# The 2026-12-14 refreshed baselines come from one reviewed CI run. Exact values
# are copied from the raw artifacts and normalized, unmasked preview PNGs.
BASELINES = {
    "tv1080": {
        "source": "a7afd12e4efe0fe628d44badc2af3f9833269552",
        "run": 49297029293,
        "artifact": 16757502115,
        "date": "2026-12-14",
        "size": [1920, 1080],
    },
    "tv4k": {
        "source": "a7afd12e4efe0fe628d44badc2af3f9833269552",
        "run": 49297029293,
        "artifact": 16759339066,
        "date": "2026-12-14",
        "size": [3840, 2160],
    },
}

LATEST_REFRESH = {
    "source": "d3f788942c3c2a6fb895697a0862fedfde5fc94d",
    "run": 49465993926,
    "date": "2026-12-15",
    "artifacts": {"tv1080": 16847240069, "tv4k": 16847450703},
    "zipSha256": {
        "tv1080": "37324267713a4ef77770f221ad813beee5d7e1af85678dff129284810c8131ee",
        "tv4k": "9af28b61c710a5e8e1a6a0a405fb84c3c21564d296997b58de3735e6c5c6330c",
    },
}

DETAIL_REFRESH = {
    "source": "e00c274b8beec6386cf0fd10c420815fd8fe08fa",
    "run": 51001521448,
    "date": "2026-12-22",
    "artifacts": {"tv1080": 17523208932, "tv4k": 17525797523},
    "zipSha256": {
        "tv1080": "2312d623b4c64000d9def5b3de9b42f4cb29934d8ac271d2caaca18c1843208d",
        "tv4k": "c18d3025571b0347bb88b8cb28f3bc4bfd955042c41f1055e71c9636c30ea0d2",
    },
}

DETAIL_V2 = {
    "source": "a9acb4d682c5f2dfd648df1b50a1023a45e3c2ee",
    "date": "2026-12-22",
    "runs": {"tv1080": 51030951365, "tv4k": 51030944900},
    "artifacts": {"tv1080": 17537032076, "tv4k": 17537242974},
    "zipSha256": {
        "tv1080": "aa8997f390dbc87341f1d099502d37d2ea41401912d20cde2f0f039685e0b841",
        "tv4k": "baa4852ce25e3177b80c0440eb1fb759fbbd4972d922fb787fbba4ea8ee866a8",
    },
}

DETAIL_V2_HASHES = {
    "tv1080": ("5bab5d04df813e68e2fd180c6627a2f6ab7167b095898b99758b09bcba51519e",
               "71395bcf4f16097935b2c0c3eff9ee7037ad53b90f5107370128a6f2c360cd7e"),
    "tv4k": ("0fc1c6c12058dc09dc6b91b52d91ec4e7077ea823e2d88f041096fe67716d224",
             "a1b3331444bbc5528354ddedd2a4ca510eed7f82d84d66d704b55e0d2be9c555"),
}

SUPERSEDED_DETAIL = {
    "tv1080": ("91c0a65c8d35ed207eb421d7dd596815185b3d8d582fd6869ca59dd11a778f38",
               "84adffa6560721b78b54e30c2be24f9ee87d07d094be2b0eba14fa9f39ab2f37"),
    "tv4k": ("7df182084c4b7b9bdab643a0112626d939674f6c4c3b3f532946479690b647ab",
             "613e1d1a385a1d71a606056c8bb9f5573e2bd56156272126abc862157b7d7ff3"),
}

CAPTURES = {
    "tv1080": {
        "01-home.png": ("bcff1b732d43b446411353f89951d60e404dec745dec7589ad1ea55277a6bcdf",
                        "74c397529960efb423119d8d420bab0f6f6356b4d45ccf89fdf6e8d6dd939689"),
        "03-detail.png": ("e42a54d1a9aecbfdb1db613eeeb5d8ced274728934063d1bbdad82ee0004dc6b",
                        "b75dbb675dd3576ce3739673e06a7975ba8c7dc06422869a39f7062bcbdf7644"),
        "05-movies.png": ("bd66643fb86712bbc963c1a02d680b8ebb3f014b540674c14d6878d7a8a48565",
                        "ff532e3ec0f2d46305b1350f7d17773450ce596367a5d58d9af5a8777225c607"),
        "06-series.png": ("58a418b5e490d19f122d2843306a1d8144f07702e9f960d183ff21c94fdfdd84",
                        "44510f08e706fa2777affd14b061b1147e86219e5c09aeaf256bd8de7f93dfe8"),
        "07-discovery.png": ("9284c91fb24ead1272be30ab3d8ac65ddcc4a369e5e72016e3fba8666149288d",
                        "e63b1f899b34c92d16c16ffd6987062ef47a054dd391403c3a52309559288347"),
        "11-settings.png": ("dcb83ee2f66e7407eb93a59de4ea1d64e855fdc4abc898ac86abdd93899a7614",
                        "fa73c8b8f7f583a0d7619f578698714874f54ccf99b65f02f7eb6349c5e5ac36"),
    },
    "tv4k": {
        "01-home.png": ("434aa7daeaf770a1bcbd2fef6b37049c67a106e91d0e3790574fec3e8d0a3800",
                        "5cd032b80fe42ef079d3f38c16c9dccdbf47b7a9ec1a527baeb12e17d3cd42ad"),
        "03-detail.png": ("d5b100a77931dc1b34c699a99f5a7736668d6321de3a6d29ca2c7174417a64d5",
                        "02ddd48e7b47e896c75cc989176a2c045180ea472c2283da858e3f21f7853ae4"),
        "05-movies.png": ("8356132a4e426df89af4f8d13a8b97c7400cd89a9fd9125e75568e2add943a17",
                        "6a834ade808abc20930350a1f0181ba636e9ec88a4f01105c33acd508175acfd"),
        "06-series.png": ("edbaa8e8bd7c8ea939df0204f4473571542e0dcca0ead7e2c4d4c9271a6e70e5",
                        "5d9af91a04176923b2818db10a7792bc7490f31b89f08fb1ec4632eb00386d28"),
        "07-discovery.png": ("d34825b7de2bab1d2a75809ae6a545c659a601133097f3eb5b45a60c657f3a31",
                        "f530942d9fc8ab4e62d23da40d5cabb5d02fbdfecdee421686a7a367260ca64b"),
        "11-settings.png": ("db956bfbfb3db385e53c77e9036aa80ab5c9eed86a85dddcdc495e2cc6ac0339",
                        "6acd67aa58243b2b5e4448bf6304b96175e22e9508ee3ceb06632a8d074a008d"),
    },
}

# The 2026-11-05 settings bytes, kept only because REVIEW.md's superseded ledger
# still quotes what that review saw.
LEGACY_SETTINGS_CAPTURE_HASHES = {
    "tv1080": ("2574fa628d8fb3f3baceba7aaed604d5c439fa72dc4f6948cb564bf894dfa8cd",
               "e63a35a868615d95b9c0f0cd924e37882ad4047a3aa0146c00a952e5e49ad2cd"),
    "tv4k": ("be69fd0bc6fad07f2d9fb19d44a3fbf1a8ba06d830f9eee46f10d457dfe3eb2c",
             "d86173e19bafc82bb9a6230ae6cd2f605df71df0bf3923082e88ba738f4bec36"),
}

# Only settings uses the later reviewed capture. Preserve the exact source and
# bytes above for the five unchanged screens and the superseded settings ledger.
SETTINGS_SOURCE_COMMIT = "ce0ee6c11a936c0e1b0297f132957838502b6f5f"
SETTINGS_WORKFLOW_RUN = 42183795256
SETTINGS_REVIEWED_DATE = "2026-11-06"
SETTINGS_CAPTURES = {
    "tv1080": {
        "artifactId": 13487249284,
        "rawCaptureSha256": "587954dc787a0705049f906ad588c8f80b338cc347946ac0452f5bf70abd4f8d",
        "baselineSha256": "4236126c5b52dbd53d23511da0079ff666a74adc1628751c3d8539a965440151",
        "zipSha256": "19741025b80fb71c6127b1fc0980e1bb9671da4e9c6f928013be59f5fcd3bd4d",
    },
    "tv4k": {
        "artifactId": 13488310708,
        "rawCaptureSha256": "24cb21b122f06cb5454353d1ea906fdcee1d03b9fbe139fc0a62664f16648f49",
        "baselineSha256": "c1f013ed41c77001199aebb5e5e7f76dcfec4f67746e0f87fbe385bba0d9641c",
        "zipSha256": "1805ac955ad7a4336a63e4675f2e0f6e5659a52af785d49595c92e51d0cc2c91",
    },
}

# Historical detail/settings overrides remain recorded in REVIEW.md. Do not
# erase earlier capture evidence when accepting a later per-screen refresh.
HISTORICAL_CAPTURES = [('tv1080/03-detail.png',
  '3b2e9842d9efa305f56f1cef0148b0fcd3fe0a45',
  41911066064,
  13363940974,
  '1920×1080',
  '2026-11-04',
  'e7f9ff92d5bc57b5e44c8af6d2dcd34d10487fc63e337cb56cc12d7468e7b1c1',
  '54fcdb4ab13acaeb4896879dc9895e27149f4194d0307be9c26b0438a5ab6d84'),
 ('tv1080/11-settings.png',
  '5576a108ee44f15d86adc2f215567cfeb79a31fb',
  41887458013,
  13353160716,
  '1920×1080',
  '2026-11-04',
  'f7d5cff8d2acaa509c22aaa4f112f96c3385286391f2c031044f38a9060068a6',
  'f4113041908110f04eb9c28cfe331076b829a17b7ce744310c2a76d7fafce58c'),
 ('tv4k/03-detail.png',
  '3b2e9842d9efa305f56f1cef0148b0fcd3fe0a45',
  41911066064,
  13364155858,
  '3840×2160',
  '2026-11-04',
  '4449d164e4341c1924a73227944b1b5352fcc4a314d4a08a6ce87a90b0578d7a',
  '749e2176e215464042463eed5c635e71cec1b4e495104d0f4df8db67c8e15f53'),
 ('tv4k/11-settings.png',
  '5576a108ee44f15d86adc2f215567cfeb79a31fb',
  41887458013,
  13353325309,
  '3840×2160',
  '2026-11-04',
  '51d44392904580a3b43c7a25b82351a8fb71c95547709d3627490883e4d4cffa',
  '9c4ce90776a49f733dd5d44d3da85630d59e6937ec0b9994cfeae1ef54e58083')]


def read_manifest(viewport):
    return json.loads((ROOT / "design/ui/goldens" / viewport / "manifest.json").read_text())


class GoldenProvenanceTest(unittest.TestCase):
    def test_detail_v2_preserves_previous_capture_and_independent_runs(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        section = review.split("\n## Native detail pilot v2 refresh · 2026-12-22", 1)[1]
        for value in (DETAIL_V2["source"], *map(str, DETAIL_V2["runs"].values()),
                      *map(str, DETAIL_V2["artifacts"].values()), *DETAIL_V2["zipSha256"].values(),
                      "0.028976 / 0.071030", "0.029814 / 0.071921",
                      "9feebbd", "Codex visual review", "human review in the PR",
                      "No owner sign-off"):
            self.assertIn(value, section)
        for viewport in BASELINES:
            row = next(r for r in read_manifest(viewport)["screens"] if r["file"] == "03-detail.png")
            old = row["supersededCapture"]
            self.assertEqual(old["sourceCommit"], DETAIL_REFRESH["source"])
            self.assertEqual(old["workflowRun"], DETAIL_REFRESH["run"])
            self.assertEqual(old["artifactId"], DETAIL_REFRESH["artifacts"][viewport])
            self.assertEqual((old["rawCaptureSha256"], old["baselineSha256"]),
                             CAPTURES[viewport]["03-detail.png"])
            for value in (*CAPTURES[viewport]["03-detail.png"], *DETAIL_V2_HASHES[viewport]):
                self.assertIn(value, section)

    def test_original_screen_retains_manifest_defaults(self):
        self.assertEqual(compare.baseline_provenance({"sourceCommit": "original", "workflowRun": 1}, {}),
                         {"baselineSourceCommit": "original", "baselineWorkflowRun": 1})

    def test_reviewed_screen_overrides_only_its_own_source(self):
        self.assertEqual(compare.baseline_provenance({"sourceCommit": "original", "workflowRun": 1},
                         {"sourceCommit": "reviewed", "workflowRun": 2}),
                         {"baselineSourceCommit": "reviewed", "baselineWorkflowRun": 2})

    def test_missing_legacy_workflow_is_not_invented(self):
        self.assertIsNone(compare.baseline_provenance({"sourceCommit": "legacy"}, {})["baselineWorkflowRun"])

    def test_reviewed_files_match_recorded_bytes_and_dimensions(self):
        for viewport in CAPTURES:
            folder = ROOT / "design/ui/goldens" / viewport
            manifest = read_manifest(viewport)
            self.assertEqual([row["file"] for row in manifest["screens"]], list(SCREENS))
            self.assertEqual(sorted(p.name for p in folder.glob("*.png")), sorted(SCREENS))
            for row in manifest["screens"]:
                with self.subTest(viewport=viewport, screen=row["file"]):
                    data = (folder / row["file"]).read_bytes()
                    self.assertEqual(hashlib.sha256(data).hexdigest(), row["baselineSha256"])
                    self.assertEqual(data[:8], b"\x89PNG\r\n\x1a\n")
                    self.assertEqual(struct.unpack(">II", data[16:24]), (960, 540))
                    # Validate every PNG chunk/CRC and the complete RGB scanline
                    # stream without needing Pillow in the pre-install CI stage.
                    cursor, chunks, pixels = 8, [], bytearray()
                    while cursor < len(data):
                        length = struct.unpack(">I", data[cursor:cursor + 4])[0]
                        kind = data[cursor + 4:cursor + 8]
                        payload = data[cursor + 8:cursor + 8 + length]
                        crc_end = cursor + 12 + length
                        self.assertLessEqual(crc_end, len(data))
                        crc = struct.unpack(">I", data[crc_end - 4:crc_end])[0]
                        self.assertEqual(zlib.crc32(kind + payload) & 0xffffffff, crc)
                        chunks.append(kind)
                        if kind == b"IHDR":
                            self.assertEqual(payload, struct.pack(">IIBBBBB", 960, 540, 8, 2, 0, 0, 0))
                        if kind == b"IDAT":
                            pixels.extend(payload)
                        if kind == b"IEND":
                            self.assertEqual(length, 0)
                            self.assertEqual(crc_end, len(data))
                        cursor = crc_end
                    self.assertEqual(chunks[0], b"IHDR")
                    self.assertEqual(chunks.count(b"IHDR"), 1)
                    self.assertEqual(chunks[-1], b"IEND")
                    decoder = zlib.decompressobj()
                    raster = decoder.decompress(bytes(pixels)) + decoder.flush()
                    self.assertTrue(decoder.eof)
                    self.assertEqual(decoder.unused_data, b"")
                    self.assertEqual(len(raster), 540 * (1 + 960 * 3))
                    self.assertTrue(all(value in range(5) for value in raster[::1 + 960 * 3]))

    def test_each_screen_records_its_exact_reviewed_capture_provenance(self):
        for viewport, captures in CAPTURES.items():
            manifest = read_manifest(viewport)
            baseline = BASELINES[viewport]
            self.assertEqual(list(captures), list(SCREENS))
            for row in manifest["screens"]:
                with self.subTest(viewport=viewport, screen=row["file"]):
                    refresh = (DETAIL_V2 if row["file"] == "03-detail.png" else
                               LATEST_REFRESH if row["file"] == "11-settings.png" else None)
                    expected = ({**DETAIL_V2, "run": DETAIL_V2["runs"][viewport]}
                                if refresh is DETAIL_V2 else refresh or baseline)
                    self.assertEqual(row["sourceCommit"], expected["source"])
                    self.assertEqual(row["workflowRun"], expected["run"])
                    self.assertEqual(compare.baseline_provenance(manifest, row), {
                        "baselineSourceCommit": expected["source"], "baselineWorkflowRun": expected["run"],
                    })
                    artifact = refresh["artifacts"][viewport] if refresh else baseline["artifact"]
                    self.assertEqual(row["artifactId"], artifact)
                    self.assertEqual(row["rawCaptureSize"], baseline["size"])
                    hashes = DETAIL_V2_HASHES[viewport] if row["file"] == "03-detail.png" else captures[row["file"]]
                    self.assertEqual((row["rawCaptureSha256"], row["baselineSha256"]), hashes)
                    self.assertEqual(row["reviewedDate"], expected["date"])
                    self.assertGreater(len(row["reviewReason"]), 100)
            self.assertEqual(len({row["reviewReason"] for row in manifest["screens"]}), 6)

    def test_refresh_preserves_reviewed_masks_and_viewport_defaults(self):
        for viewport in CAPTURES:
            manifest = read_manifest(viewport)
            baseline = BASELINES[viewport]
            self.assertEqual(manifest["sourceCommit"], baseline["source"])
            self.assertEqual(manifest["workflowRun"], baseline["run"])
            self.assertEqual(manifest["reviewedDate"], baseline["date"])
            self.assertEqual(manifest["viewport"], viewport)
            self.assertEqual(manifest["normalizedSize"], [960, 540])
            self.assertEqual({row["file"]: row["masks"] for row in manifest["screens"]}, EXPECTED_MASKS)

    def test_settings_moves_existing_port_mask_without_expanding_it(self):
        # The port mask has followed its input twice: 2026-11-05 put it at
        # [455, 199, 515, 235], the 2026-11-06 settings refresh moved it to
        # [455, 262, 515, 298], and the 2026-11-27 theme refresh moved it back up to
        # [455, 218, 515, 254]. Each move is recorded so a later edit cannot quietly
        # grow the masked area instead of following the URL row.
        original = [455, 199, 515, 235]
        for viewport in CAPTURES:
            row = next(row for row in read_manifest(viewport)["screens"] if row["file"] == "11-settings.png")
            self.assertEqual(len(row["masks"]), 2)
            self.assertEqual(row["masks"][0], [410, 482, 555, 530])
            relocated = row["masks"][1]
            # x band is fixed; only the y position follows the row the port is drawn on.
            self.assertEqual([new - old for new, old in zip(relocated, original)], [0, 19, 0, 19])
            self.assertEqual((relocated[2] - relocated[0], relocated[3] - relocated[1]),
                             (original[2] - original[0], original[3] - original[1]))

    def test_comparison_limits_and_normalization_are_not_weakened(self):
        self.assertEqual(compare.SIZE, (960, 540))
        tree = ast.parse((ROOT / "scripts/compare-ui-goldens.py").read_text())
        defaults = {}
        for node in ast.walk(tree):
            if (isinstance(node, ast.Call) and isinstance(node.func, ast.Attribute)
                    and node.func.attr == "add_argument" and node.args
                    and isinstance(node.args[0], ast.Constant)):
                for keyword in node.keywords:
                    if keyword.arg == "default":
                        defaults[node.args[0].value] = ast.literal_eval(keyword.value)
        self.assertEqual(defaults["--mean-limit"], 0.020)
        self.assertEqual(defaults["--changed-limit"], 0.08)
        normalization = next(node for node in tree.body if isinstance(node, ast.FunctionDef) and node.name == "normalized")
        code = ast.unparse(normalization)
        self.assertIn("image.convert('RGB').resize(SIZE, Image.Resampling.LANCZOS)", code)

    def test_detail_and_settings_historical_records_are_preserved(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        # Exact protection for both pre-existing reviews, including their failure
        # caveats. New refreshes append evidence rather than rewrite those claims.
        historical = review.split("\n## Production glass and motion refresh · 2026-11-05", 1)[0]
        self.assertEqual(hashlib.sha256(historical.encode()).hexdigest(),
                         "84fe038a1af826bb5c50ebef07bdc38bf2954ebaa62dfbeec6617bca063ca41c")
        ledger = review.split("### Superseded per-screen provenance", 1)[1]
        for record in HISTORICAL_CAPTURES:
            with self.subTest(capture=record[0]):
                line = next(line for line in ledger.splitlines() if f"`{record[0]}`" in line)
                for value in record[1:]:
                    self.assertIn(str(value), line)

    def test_review_keeps_failure_boundary_and_artifact_identity_explicit(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text().split(
            "## Production glass and motion refresh · 2026-11-05", 1)[1]
        for required in (SOURCE_COMMIT, str(WORKFLOW_RUN), "13398969985", "13400124111",
                         "1408c53d8e9e15e88956d70039be9eba768c4d76ab5b3b81320e7fd574861e3e",
                         "104fd1d4e938a5b451adefb4941394b24648ae114675a0d2297b8a8da51dfc41",
                         "19 of 21", "six native button tests", "ten native motion tests",
                         "The source run remains failed", "12× font scale", "before any Down input",
                         "4 pixels at 1080p, 8 pixels at 4K", "not a new scroll request",
                         "not added to the six-screen baseline set", "no masks baked into the PNG",
                         "final new tree must still pass the complete exact-commit acceptance matrix"):
            self.assertIn(required, review)
        for name in SCREENS:
            self.assertIn(f"`{name}`", review)

    def test_december_refresh_records_failed_ci_run_and_exact_artifacts(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        section = review.split("\n## Native TV experience refresh · 2026-12-14", 1)[1]
        for required in ("a7afd12e4efe0fe628d44badc2af3f9833269552", "49297029293",
                         "16757502115", "16759339066",
                         "31bc36ce4385a27355fd9770f41974436b84129fa2d61f2fcc3234710b6f7cf2",
                         "f94b16ac4298086aff7bde4ce4411760ccdb26fec309cee094bb5d76cb52f363",
                         "The source run remains failed", "one instrumentation failure",
                         "tv4k reported two", "0.020", "0.08",
                         "physical television behavior", "agent-reviewed 回归基线",
                         "用户尚未逐张目视确认", "焦点框落在“全部”筛选项"):
            self.assertIn(required, section)
        for viewport, baseline in BASELINES.items():
            manifest = read_manifest(viewport)
            self.assertEqual(manifest["sourceCommit"], baseline["source"])
            self.assertEqual(manifest["workflowRun"], baseline["run"])
            self.assertEqual(manifest["reviewedDate"], baseline["date"])
            self.assertEqual({row["file"]: row["masks"] for row in manifest["screens"]}, EXPECTED_MASKS)

    def test_december_15_refresh_records_only_reviewed_detail_and_settings(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        section = review.split("\n## Detail and settings refresh · 2026-12-15", 1)[1]
        for required in (
                LATEST_REFRESH["source"], str(LATEST_REFRESH["run"]),
                *(str(value) for value in LATEST_REFRESH["artifacts"].values()),
                *LATEST_REFRESH["zipSha256"].values(),
                "77/77", "28/28", "The source run remains failed",
                "0.036567 / 0.112473", "0.035665 / 0.108098",
                "0.052271 / 0.105968", "0.050958 / 0.098025",
                "Pillow 11.3.0", "mean ≤ 0.020", "changed ≤ 0.08",
                "Superseded 2026-12-14 per-screen records"):
            self.assertIn(required, section)
        for viewport, baseline in BASELINES.items():
            manifest = read_manifest(viewport)
            for row in manifest["screens"]:
                if row["file"] == "11-settings.png":
                    self.assertEqual(row["sourceCommit"], LATEST_REFRESH["source"])
                    self.assertEqual(row["workflowRun"], LATEST_REFRESH["run"])
                    self.assertEqual(row["artifactId"], LATEST_REFRESH["artifacts"][viewport])
                    self.assertEqual(row["reviewedDate"], LATEST_REFRESH["date"])
                elif row["file"] == "03-detail.png":
                    old_section = review.split("### Refreshed 2026-12-15 per-screen captures", 1)[1]
                    line = next(line for line in old_section.splitlines() if f"{viewport}/03-detail.png" in line)
                    for value in (LATEST_REFRESH["source"], str(LATEST_REFRESH["run"]),
                                  str(LATEST_REFRESH["artifacts"][viewport]), *SUPERSEDED_DETAIL[viewport]):
                        self.assertIn(value, line)
                else:
                    self.assertEqual(row["sourceCommit"], baseline["source"])
                    self.assertEqual(row["workflowRun"], baseline["run"])
                    self.assertEqual(row["artifactId"], baseline["artifact"])
                    self.assertEqual(row["reviewedDate"], baseline["date"])
        superseded = {
            "tv1080": {
                "03-detail.png": ("5d225b89c031e00244e8d9d2397e9981a6fe90c9696bc44e7c8033482ba11aa4",
                                  "1c6c15534399cb33f123ee427d19d541746c62db011679a5fcc8e4ed530fd479"),
                "11-settings.png": ("e2658eaf39d9ab240b28a8dfd641a2184758e08b456153ff67d0d824e203aad2",
                                    "05fa222d3a48eec20b86c136872733b81e2191f13ebc325a2a6852b36a7998d1"),
            },
            "tv4k": {
                "03-detail.png": ("e8018d8983e96f9feed38c401b50499d3d8859f2a9b736520348f6e495b35f3e",
                                  "5a63d36f981e5f5c4e949e17a11b2377ed68128ff270f3140842807e6288ab5d"),
                "11-settings.png": ("00491a51dc7db700f306acf37e4cc08413debe9088d876aed167d7691fd6512e",
                                    "9b249c59d3736b4380cf35100c75638705d25ba76755e91eb7ca3c36a1ec0986"),
            },
        }
        for viewport, screens in superseded.items():
            for name, hashes in screens.items():
                with self.subTest(viewport=viewport, screen=name):
                    self.assertIn(f"{viewport}/{name}", section)
                    for value in hashes:
                        self.assertIn(value, section)

    def test_detail_pilot_refresh_preserves_history_and_exact_evidence(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        previous, section = review.split("\n## Native detail pilot refresh · 2026-12-22", 1)
        self.assertEqual(hashlib.sha256(previous.encode()).hexdigest(),
                         "3b99f1c2bc5e88364be1b647c9754d9573036a43c7bef2f874d34bbaff92867c")
        for value in (DETAIL_REFRESH["source"], str(DETAIL_REFRESH["run"]),
                      *DETAIL_REFRESH["zipSha256"].values(), "The source run remains failed",
                      "d14ac9a07a8533ae222e5c76f41a7f0669436155", "Pillow 11.3.0",
                      "0.074136 / 0.222463", "0.073390 / 0.215424",
                      "Codex visual review", "human review in the PR"):
            self.assertIn(value, section)
        for viewport in BASELINES:
            for label, hashes in (("Superseded", SUPERSEDED_DETAIL[viewport]),
                                  ("Refreshed", CAPTURES[viewport]["03-detail.png"])):
                ledger = section.split(f"### {label} detail records", 1)[1]
                line = next(line for line in ledger.splitlines() if f"{viewport}/03-detail.png" in line)
                for value in hashes:
                    self.assertIn(value, line)
            self.assertIn(str(DETAIL_REFRESH["artifacts"][viewport]), section)

    def test_settings_review_preserves_prior_history_and_exact_capture_evidence(self):
        review = (ROOT / "design/ui/goldens/REVIEW.md").read_text()
        previous, current = review.split("\n## Settings destinations refresh · 2026-11-06", 1)
        self.assertEqual(hashlib.sha256(previous.encode()).hexdigest(),
                         "a66732365a117846778255728ab69694fbca739a2c974c8e4c7bd3ed81715949")
        for required in (SETTINGS_SOURCE_COMMIT, str(SETTINGS_WORKFLOW_RUN),
                         "6f3d64d375dc82d5ca467fb38db59ab5643354c0", "62 of 62", "18 of 18",
                         "The source run remains failed", "63 normalized pixels", "no area expansion",
                         "0.033476/0.070604", "0.032889/0.066644", "0.000007/0",
                         "Pillow 13.0.0", "no masks baked into the PNG", "fresh exact-commit acceptance"):
            self.assertIn(required, current)
        for viewport, capture in SETTINGS_CAPTURES.items():
            with self.subTest(viewport=viewport):
                for value in capture.values():
                    self.assertIn(str(value), current)
                ledger = current.split("### Superseded 2026-11-05 settings captures", 1)[1]
                line = next(line for line in ledger.splitlines() if f"`{viewport}/11-settings.png`" in line)
                old_artifact = {"tv1080": 13398969985, "tv4k": 13400124111}[viewport]
                for value in (SOURCE_COMMIT, str(WORKFLOW_RUN), REVIEWED_DATE, str(old_artifact),
                              *LEGACY_SETTINGS_CAPTURE_HASHES[viewport]):
                    self.assertIn(value, line)


if __name__ == "__main__":
    unittest.main()
