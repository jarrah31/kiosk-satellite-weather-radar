import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class LocationSourceTest(unittest.TestCase):
    def test_home_assistant_is_opt_in_for_existing_cards(self):
        manifest = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())
        settings = {s['key']: s for s in manifest['dashboard']['cards'][0]['settings']}
        self.assertEqual(settings['use_ha_location']['type'], 'switch')
        self.assertIs(settings['use_ha_location']['default'], False)

    def test_home_toggle_explains_which_coordinates_take_precedence(self):
        manifest = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())
        settings = {s['key']: s for s in manifest['dashboard']['cards'][0]['settings']}
        self.assertIn('ignores manual coordinates', settings['use_ha_location']['name'])

    def test_both_views_use_home_attributes_only_when_enabled(self):
        for filename, zoom in [('radar.json', 'card_zoom'), ('loop.json', 'popup_zoom')]:
            with self.subTest(view=filename):
                block = json.loads((ROOT / 'assets/cards' / filename).read_text())
                args = (block['children'][-1] if 'children' in block else block)['args']
                for key in ('latitude', 'longitude'):
                    if 'let' in block:
                        binding = 'lat' if key == 'latitude' else 'lon'
                        self.assertEqual(args[key], '=' + binding)
                        expr = block['let'][binding]
                    else:
                        expr = args[key]
                    self.assertEqual(expr, f"=(config.use_ha_location ?? false) ? attr('zone.home', '{key}') : (config.{key} ?? '')")
                self.assertEqual(block.get('let', args)['zoom'], f'=config.{zoom} ?? 9')
