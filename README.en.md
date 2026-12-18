<p align="right"><sub><a href="README.md">עברית</a></sub></p>

<p align="center">
  <img src=".github/icon.png" width="96" alt="Kav">
</p>

<h1 align="center">Kav</h1>

<p align="center">
  Public transport in Israel, without the ads, the account or the tracking.
</p>

<p align="center">
  <a href="https://github.com/ImNoammm/kav/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/ImNoammm/kav?label=release&labelColor=2D2438&color=8E3CC4&style=flat"></a>
  <img alt="Stars" src="https://img.shields.io/github/stars/ImNoammm/kav?label=stars&labelColor=2D2438&color=8E3CC4&style=flat">
  <img alt="Android 8.0 or newer" src="https://img.shields.io/badge/Android-8.0%2B-8E3CC4?logo=android&logoColor=white&labelColor=2D2438&style=flat">
  <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-8E3CC4?labelColor=2D2438&style=flat"></a>
</p>

<p align="center">
  <a href="https://kavapp.link/apk"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/buttons/download-en-dark.png"><img alt="Download for Android" src=".github/buttons/download-en-light.png" height="36"></picture></a>
  <a href="https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/buttons/fdroid-en-dark.png"><img alt="Add to F-Droid" src=".github/buttons/fdroid-en-light.png" height="36"></picture></a>
  <a href="https://kavapp.link/obtainium.html"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/buttons/obtainium-en-dark.png"><img alt="Add to Obtainium" src=".github/buttons/obtainium-en-light.png" height="36"></picture></a>
</p>

https://github.com/user-attachments/assets/e24440ee-d630-4a5f-b054-bbb5be0134e7

## Why Kav

Every public transport app in Israel falls short somewhere. One is full of ads, another tracks you, another locks half of what you need behind a subscription, and the rest just plan trips that aren't accurate. All I wanted was an app that works, so I built Kav.

## What's in Kav

- Trip planning with a few ways there, each with its fare, and a day pass when that's cheaper
- Routes ordered by how likely they are to really work, from how late the buses ran
- Step by step on the way, with your bus on the map, in your notifications, in a floating window and out loud
- A new route from where you are if you miss a bus
- Every bus on the map, live
- A departure board for every stop and a page for every line, with how late and how busy it usually is
- A widget with a stop's next buses
- Alerts for detours, delays and moved stops on your lines
- A map that works offline, in Hebrew or English
- Paying with Rav-Pass or egg, right from the ride
- Reporting a driver, a bus or an inspector to the Ministry of Transport, on its own form, filled in from your ride

## Extensions

You can add extensions and themes from the community to Kav: cards, tabs, map styles, route rules and more. You'll find them all in [the extension list](https://kavapp.link/en/community). Want to write one? There's [a guide](https://kavapp.link/en/docs/extensions), or [a skill to give your AI agent](https://kavapp.link/docs/extensions/agent.txt).

## Privacy

No ads, no account and no tracking. Kav's server only knows which lines, stops or rough area you look up, and keeps no logs. If you want, you can connect your own server, search for places without sending your exact location, and go through your own proxy. It's all in [the privacy policy](https://kavapp.link/en/privacy-policy).

## Download

Get the APK from [the download page](https://kavapp.link/en/download) or [Releases](https://github.com/ImNoammm/kav/releases), and it updates itself from there. You can also add Kav to [F-Droid](https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88) or [Obtainium](https://kavapp.link/obtainium.html).

Every APK is built on GitHub straight from the code, and you can check yours with [GitHub CLI](https://cli.github.com):

```sh
gh attestation verify kav-5.5.apk --repo ImNoammm/kav
```

<details>
<summary>If Play Protect blocks installation</summary>

Kav payments' ticket reader is an Android accessibility service, so Play Protect may stop the install.

1. If it was blocked, the setup sheet shows how to pause scanning and try again, and reminds you to turn it back on.
2. If Android won't let you turn on Kav payments in accessibility settings, choose **Yes, Android stopped me** in Kav.
3. Tap **Open App info**, and in the three-dot menu choose **Allow restricted settings**.
4. Go back to Kav and turn on Kav payments in accessibility settings.

</details>

## For developers

```sh
tools/android_toolchain.sh
tools/android_build.sh :app:assembleRelease
```

The first script downloads a JDK and the Android SDK into `~/Android`, without touching your system. The timetable is built nightly on GitHub; to build it yourself, see [Building from source](https://kavapp.link/en/docs/building). To run your own server: [the full guide](server/selfhost/README.md) (Kav's server only answers APKs from Releases). Kav's data is open to everyone: [the files and their format](https://kavapp.link/en/docs/data).

## Credits

<details>
<summary>Kav is built on other people's maps, data and code, and on people who helped</summary>

- Map: data © OpenStreetMap contributors, built by Protomaps, drawn with MapLibre. Satellite photos from Esri
- OpenFreeMap maps: from [OpenFreeMap](https://openfreemap.org) (© OpenMapTiles, © OpenStreetMap contributors), in the styles OSM Bright (© MapTiler, OpenMapTiles contributors and Mapbox), OSM Liberty (Maputnik), Dark Matter and Fiord Color (© MapTiler, OpenMapTiles contributors and CARTO). Code under BSD 3-Clause, design under CC BY, Noto fonts under the SIL Open Font License
- Road numbers drawn like the Ministry of Transport's sign 611
- Data: timetables and live buses from the Ministry of Transport, Rav-Kav taps ([tikufim-2021](https://data.gov.il/dataset/tikufim-2021)) and the bus fleet ([bus_fleet](https://data.gov.il/dataset/bus_fleet)) from data.gov.il
- Trip planning: [OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner)
- Place search: the instructions of [Vela Maps](https://github.com/PimpinPumpkin/Vela) (GPL-3.0), its GoogleSession and BrowserHeaders too. Addresses Google lacks from GovMap
- Alert translation: [opus-mt-tc-big-he-en](https://huggingface.co/Helsinki-NLP/opus-mt-tc-big-he-en) by Helsinki-NLP (CC-BY 4.0), on [CTranslate2](https://github.com/OpenNMT/CTranslate2) (MIT)
- Liquid glass: [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant0 (Apache 2.0)
- Your own server's setup page: [htmx](https://htmx.org) (0BSD) and [QR Code Generator](https://github.com/kazuhikoarase/qrcode-generator) by Kazuhiko Arase (MIT)
- Emissions: the UK government's 2026 conversion factors per passenger
- Operator colors: the route_colors branch of [@szaionz](https://github.com/szaionz)

Code from contributors:

- [@szaionz](https://github.com/szaionz): trip planning on the server, the OpenFreeMap maps, line badge styles and the arrow on the stop rail
- [@o29mxuhta](https://github.com/o29mxuhta) (Gil): following the bus you're on, paying with egg and exact house numbers from GovMap
- [@Kido130](https://github.com/Kido130): last night's buses on the departure board after midnight
- [@donno2048](https://github.com/donno2048): building the APK on GitHub from the tag's code
- [@GbaGuy](https://github.com/GbaGuy): clear buttons in the search fields
- [@bhl0583273229-collab](https://github.com/bhl0583273229-collab): the next buses widget

Thanks to [HTTP Toolkit](https://httptoolkit.com) for a free Pro license, and a huge thank you to [@yair-654](https://github.com/yair-654) for all the support, the reports and the ideas.

The full list with licenses: [License](https://kavapp.link/en/docs/license).

</details>

## Contact

Questions, ideas or API access: [noam@kavapp.link](mailto:noam@kavapp.link). Kav is under GPL-3.0, details in [LICENSE](LICENSE).

<p align="center">
  Want to support Kav? You can buy me a coffee.
</p>

<p align="center">
  <a href="https://www.buymeacoffee.com/Noamm"><img alt="Buy Me A Coffee" src="https://cdn.buymeacoffee.com/buttons/v2/default-orange.png" height="37"></a>
</p>
