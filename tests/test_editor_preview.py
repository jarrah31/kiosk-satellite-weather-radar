import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class EditorPreviewTest(unittest.TestCase):
    def test_snapshot_is_under_live_radar_and_uses_the_whole_card(self):
        template = json.loads((ROOT / 'assets/cards/radar.json').read_text())
        self.assertEqual(template['type'], 'stack', 'The editor needs a static fallback beneath the texture')
        preview, timestamp, credits, live = template['children']
        bounds = dict(left=0, right=0, top=0, bottom=0)
        self.assertEqual(preview['type'], 'image')
        self.assertEqual(preview['fit'], 'cover')
        self.assertEqual(preview['position'], bounds)
        self.assertEqual(preview['src'], "=editor_map.url ?? 'asset:radar-preview.png'")
        self.assertEqual(template['let']['editor_map'], '=data.editor_maps[preview_key]')
        self.assertEqual(live['args']['preview_key'], '=preview_key')
        self.assertEqual(timestamp['child']['text'], '=editor_map.label')
        self.assertEqual(credits['child']['text'], '=editor_map.credits')
        for label in (timestamp, credits):
            self.assertEqual(label['fill'], '#16212CE6', 'Template colors put the opacity last')
        self.assertEqual(timestamp['position']['top'], 6)
        self.assertEqual(credits['position']['bottom'], 6)
        asset = ROOT / 'assets' / 'radar-preview.png'
        self.assertEqual(asset.read_bytes()[:8], b'\x89PNG\r\n\x1a\n')
        self.assertEqual(live['type'], 'texture')
        self.assertEqual(live['renderer'], 'weather')
        self.assertEqual(live['position'], bounds)
        self.assertEqual(template['height'], 225)
