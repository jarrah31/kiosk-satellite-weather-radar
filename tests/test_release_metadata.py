import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class ReleaseMetadataTest(unittest.TestCase):
    def test_user_agent_names_the_manifest_version(self):
        version = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())['version']
        source = (ROOT / 'src/local/radar/WeatherRadar.java').read_text()
        self.assertIn(f'"WeatherRadar-KioskSatellite/{version}"', source)
