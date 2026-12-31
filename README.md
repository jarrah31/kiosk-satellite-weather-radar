# Weather Radar for Kiosk Satellite

See the latest available rainfall radar on your native Kiosk Satellite dashboard. Tap the card to play the past hour of radar imagery.

## Screenshots

<img src="https://raw.githubusercontent.com/jarrah31/kiosk-satellite-weather-radar/main/docs/screenshots/radar-card.png" alt="Radar card on a dashboard" width="240">

![Popup playing the past hour of radar](https://raw.githubusercontent.com/jarrah31/kiosk-satellite-weather-radar/main/docs/screenshots/radar-popup.png)

![Card settings](https://raw.githubusercontent.com/jarrah31/kiosk-satellite-weather-radar/main/docs/screenshots/card-settings.png)

## Installation

Requires Kiosk Satellite **2026.12.44 or later**.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=jarrah31/kiosk-satellite-weather-radar)

Or open **Settings → Plugin Manager → Add plugin** and paste `https://github.com/jarrah31/kiosk-satellite-weather-radar`. Review the plugin before choosing **Trust and install**.

## Card settings

- **Location:** Use Home Assistant’s home location or enter latitude and longitude manually. When Home Assistant location is enabled, manual coordinates are ignored. No location is set by default.
- **Zoom:** Set the dashboard card and popup zoom independently. Resizing the map changes how much area you see without stretching the image.
- **Popup map height:** Choose **200–800 px**. Set **Dashboard settings → Popup → Size → Height** to **Fit to content** if you want the popup to wrap the map.
- **Editor preview:** The preview updates automatically after you apply a location or zoom change and the tiles load.
- **Times:** Radar times use the kiosk's own time zone and a 24-hour clock.

## Data and privacy

Weather data by [RainViewer](https://www.rainviewer.com/). Basemap © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The kiosk requests tiles for the selected area directly from those providers. The plugin needs no API key or extra server, and manual mode works without Home Assistant.

## Rate limits

The radar and map come from free public services with limits on how much one connection may download.

**RainViewer (radar)**
- Allows [100 requests a minute from one IP address](https://www.rainviewer.com/api/transition-faq.html). All the kiosks in your home normally share one address.
- Its free API is for [personal and educational use](https://www.rainviewer.com/api.html) and comes without an uptime guarantee.
- Publishes a new radar image every 10 minutes and has no radar detail beyond zoom 7. A higher zoom enlarges the radar over a more detailed map.

**OpenStreetMap (map)**
- Sets no fixed number, but its [tile usage policy](https://operations.osmfoundation.org/policies/tiles/) forbids bulk downloads and may block heavy use without notice.

**What the plugin does**
- Checks for new radar about every 5 minutes while a radar card or popup is open, and downloads only the tiles it needs.
- Stops at 90 RainViewer requests a minute on each kiosk and continues when there is room. If RainViewer asks it to slow down, it waits at least a minute.
- Keeps recent radar tiles in memory, so reopening the popup doesn't usually download them again.
- Saves map tiles on the kiosk until they expire, then downloads them again only if they changed.

The popup needs the most requests because it loads about seven radar images. A larger popup or several kiosks opening it at once needs more. If you see **Partial radar** or missing frames, wait a minute or two for the rest to load. If it keeps happening, reduce the popup map height or set the popup zoom to 9 or higher.
