import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class PopupHeightTest(unittest.TestCase):
    def test_popup_height_is_configurable_with_original_default(self):
        manifest = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())
        settings = {s['key']: s for s in manifest['dashboard']['cards'][0]['settings']}
        self.assertIn('popup_height', settings)
        height = settings['popup_height']
        self.assertEqual(height['type'], 'number')
        self.assertEqual(height['default'], 350)
        self.assertLess(height['min'], height['default'])
        self.assertGreater(height['max'], height['default'])
        self.assertEqual((height['default'] - height['min']) % height['step'], 0)
        popup = json.loads((ROOT / 'assets/cards/loop.json').read_text())
        self.assertEqual(popup['height'], '=clamp(config.popup_height ?? 350, 200, 800)')
        card = json.loads((ROOT / 'assets/cards/radar.json').read_text())
        self.assertEqual(card['height'], 225)
