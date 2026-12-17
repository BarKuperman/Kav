<p align="center">
  <sub><b>English</b> &nbsp;·&nbsp; <a href="README.md">עברית</a></sub>
</p>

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
  <a href="https://www.buymeacoffee.com/Noamm"><img alt="Buy me a coffee" src="https://img.shields.io/badge/Buy%20me%20a%20coffee-FFDD00?logo=buymeacoffee&logoColor=black&style=flat"></a>
</p>

<p align="center">
  <a href="https://kavapp.link/apk"><img alt="Download APK" src="https://img.shields.io/badge/Download%20APK-8E3CC4?style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88"><img alt="Add to F-Droid" src="https://img.shields.io/badge/Add%20to%20F--Droid-30363D?style=for-the-badge&logo=fdroid&logoColor=white"></a>
  <a href="https://kavapp.link/obtainium.html"><img alt="Add to Obtainium" src="https://img.shields.io/badge/Add%20to%20Obtainium-30363D?style=for-the-badge&logo=obtainium&logoColor=white"></a>
</p>

https://github.com/user-attachments/assets/e24440ee-d630-4a5f-b054-bbb5be0134e7

An Android app for getting around on public transport in Israel, in Hebrew and English, with no ads, no account,
no analytics and nothing phoning home about where you go. I built it because the app everyone uses for Israeli
transit has become unusable: full-screen ads, a subscription nag, and a permissions list that has nothing to do with
catching a bus. Kav is the same job done plainly: it plans a trip, tells you which bus, and walks you through it
while you're on the way.

**Contents:** [What it does](#what-it-does) · [Privacy](#privacy-and-your-data) · [Getting it](#getting-it) ·
[For developers](#for-developers) · [Credits](#credits) · [Contact](#contact) · [License](#license)

## What it does

<table>
  <tr>
    <td align="center" width="33%" valign="top"><a href="#planning-a-trip"><b>Planning a trip</b></a><br><sub>A few ways there, with the fare</sub></td>
    <td align="center" width="33%" valign="top"><a href="#on-the-way"><b>On the way</b></a><br><sub>Step by step, with your bus on the map</sub></td>
    <td align="center" width="33%" valign="top"><a href="#line-alerts"><b>Line alerts</b></a><br><sub>Detours, delays and moved stops</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top"><a href="#live-buses"><b>Live buses</b></a><br><sub>Every bus around you, free</sub></td>
    <td align="center" valign="top"><a href="#stations-and-lines"><b>Stations and lines</b></a><br><sub>Departure boards, line pages, a widget</sub></td>
    <td align="center" valign="top"><a href="#map-and-look"><b>Map and look</b></a><br><sub>Its own map, kept on the phone</sub></td>
  </tr>
  <tr>
    <td align="center" valign="top"><a href="#paying"><b>Paying</b></a><br><sub>Opens Rav-Pass or egg to pay</sub></td>
    <td align="center" valign="top"><a href="#reporting"><b>Reporting</b></a><br><sub>The ministry's form, filled from your ride</sub></td>
    <td align="center" valign="top"><a href="#extensions"><b>Extensions</b></a><br><sub>Cards, tabs and map styles</sub></td>
  </tr>
</table>

### Planning a trip

A few ways there, each with its fare, ordered by how likely they are to work.

<details>
<summary>More about planning a trip</summary>

- Gives you a few ways there and walks you through the one you pick.
- Route cards show what a trip costs by the Ministry of Transport's fares, with
  a day pass where that's cheaper, and are ordered by how likely they are to
  work, from how late the buses really ran.
- Routes for you: your walking pace, how much you'll walk, fewer changes and the
  time you want at a stop shape the routes you get. Departure or arrival times
  you use a lot can be kept and planned with in one tap.
- Up to three stops on the way, each one passed by or stayed at for as long as
  you say.

</details>

### On the way

Walks you through the trip you picked, step by step, and shows where your bus actually is.

<details>
<summary>More about the way there</summary>

- The step moves on by itself as you walk and ride, the map turns with you, and
  if you leave the app the current step follows you in a small floating window.
- If you miss a bus, can't make a change or go off the route, it offers a new
  route from where you are.
- Shows where your bus actually is. The trip stays in the notification shade
  while you're on the way, and on Android 16 it shows up as a live update.
- Alerts can be said out loud, and if you turn it on, a bus arriving and getting
  off during a phone call too, only in your ear and never on speakerphone.
- Already on a bus? Tap "Get off here" at your stop on the line's page, or let
  Home suggest the bus you're on (off until you turn it on), and Kav follows it
  to your stop.

</details>

### Line alerts

Detours, delays and moved stops on your rides, in Hebrew or English.

<details>
<summary>More about line alerts</summary>

They come from Kav's server, Google or your own server, and they're off until you
turn them on. Kav's server sends the whole country's list, so it never learns your lines.

</details>

### Live buses

Live bus locations on the map, free, and a live screen with every stop around you.

<details>
<summary>More about live buses</summary>

- Live bus locations on the map, free. With Kav selected, they come from its
  server ([server/](server)), which takes them straight from the Ministry of
  Transport's real-time feed, and it plans your trips too, on the ministry's
  timetable with OpenTripPlanner.
- A live screen with every stop around you and the buses reporting their
  position.

</details>

### Stations and lines

Departure boards for every station, a page for every line, a home screen widget, and how busy your next bus usually is.

<details>
<summary>More about stations and lines</summary>

- Departure boards for every station, and a page for every line with both its
  directions, a day's schedule, its route on a map, its stops and its buses on
  the road. A line's page also says how late it usually runs at that time of
  the week.
- A home screen widget shows a stop's next buses, offline too.
- How busy your next bus usually is, from Kav's server by the Ministry of
  Transport's count of Rav-Kav taps, or as Google Maps predicts it, or not at
  all: your choice in Settings. A live bus's card says what kind of bus it is.

</details>

### Map and look

Kav's own map kept on the phone, or satellite photos and other maps, in OLED black, light or dark.

<details>
<summary>More about the map and look, and what gets downloaded</summary>

- Kav's own map, kept on the phone, with its places and streets named in Hebrew
  or English, and road numbers drawn as Israel's route markers. It can show 3D
  buildings when tilted, if you turn them on.
- Or satellite photos, or one of OpenFreeMap's four maps, loaded online or
  downloaded to the phone too. GovMap also offers streets and aerial photos
  from the Survey of Israel.
- OLED black, light and dark, or following the phone's dark mode, with liquid
  glass or solid bars.

**Maps and timetable: what gets downloaded, and who sees what.**
Setup asks whether to keep the map on the phone (about 176 MB once, on Wi-Fi,
in the background) and downloads the timetable (about 6 MB), both from GitHub,
for offline use. GitHub builds the timetable nightly, and Kav checks for it in
the background. Daily updates can be turned off in Settings. Until the map is on
the phone, or if it isn't kept there, it's read from GitHub as you look, so
GitHub sees roughly the area on screen. The preview in Settings uses the
same map for one spot in Tel Aviv. Every download is checked against
the SHA-256 the app was built with before it's used.

The satellite map loads its photos from Esri as you look, so Esri sees your IP
address and the area on screen. The OpenFreeMap maps load from OpenFreeMap the
same way, so OpenFreeMap sees them too, until you download them in Settings
(about 102 MB once, from the `maps-1` release here; GitHub sees only your IP
address). Settings shows each map kept on the phone, with its size, and deletes it.
GovMap's streets and aerial photos load from the Survey of Israel as you look;
they receive your IP address and the map area and aren't downloaded for offline use.

</details>

### Paying

Pay with Rav-Pass or Egged's egg: Kav opens the app to pay for a bus, train or light rail ride.

<details>
<summary>More about paying</summary>

On Android 11 or newer, setup offers to install Kav payments, the separate app that
reads your ticket and draws the button back to Kav. Kav shows the ticket and any
passenger codes the reader finds, with a ride history on your phone. You can't pay
inside Kav, and Kav tells the payment app nothing about you or the ride.

</details>

### Reporting

Reports a driver, a bus, an inspector or a train to the Ministry of Transport on its own form.

<details>
<summary>More about reporting</summary>

Kav fills it in from your ride, and you check it and send it yourself. Your details
stay on the phone and only go into that form.

</details>

### Extensions

Android code other people make for Kav, each with settings of its own.

<details>
<summary>More about extensions</summary>

Extensions are Android code other people make for Kav, added from a GitHub
repository or a bundle file. They can add cards, tabs, map styles, route rules
and more, each with settings of its own. Kav's own six come in off.

Making one? Start at [kavapp.link/en/docs/extensions](https://kavapp.link/en/docs/extensions),
or give your AI agent [the agent file](https://kavapp.link/docs/extensions/agent.txt).

</details>

## Privacy and your data

<table>
  <tr>
    <td><b>No ads, no account, no tracking.</b> Kav's server only learns the lines, stops or rough area you're
    looking at and the start and end of a trip you plan, through Cloudflare, and keeps no logs.</td>
  </tr>
</table>

<details>
<summary>More about privacy</summary>

- Separate choices for trip planning, live locations and timetables. Pick Kav or
  your own server for each. The timetable kept on the phone remains available
  without signal.
- Kav's server only learns the lines, stops or rough area you're looking at and
  the start and end of a trip you plan, through Cloudflare, and keeps no logs.
- Private search, on by default, keeps your exact location out of searches:
  Google or OpenStreetMap's Photon search sees only the center of the town
  you're in, or a place you pick. Choose the search provider in Settings.
- Exact house numbers, off until you turn it on, also asks GovMap, the Survey of
  Israel's map, so a typed address lands on the right house. GovMap gets only
  the typed text.
- Your own HTTP or SOCKS5 proxy for everything Kav asks for, so the services it
  talks to see the proxy instead of you.
- Favorite places on the home screen, and backups of your places and settings
  to a `.kav` file.

</details>

## Getting it

Three ways to install Kav, each one keeping it up to date:

- **APK:** grab it from [kavapp.link](https://kavapp.link/en/download) or
  [Releases](https://github.com/ImNoammm/kav/releases) and open it. It updates
  itself from GitHub's releases.
- **Kav's own F-Droid repository:** open [this link](https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88) on your phone and tap Add.
  Or add the address `https://imnoammm.github.io/kav-fdroid/repo` with the fingerprint
  `01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88`.
- **Obtainium:** [add Kav to Obtainium](https://kavapp.link/obtainium.html).

GitHub builds every APK there from the code in this repo, and you can check the
one you downloaded with the [GitHub CLI](https://cli.github.com):

```sh
gh attestation verify kav-5.5.apk --repo ImNoammm/kav
```

Installing, using Kav and running your own server are all covered on
[kavapp.link](https://kavapp.link/en/docs/).

<details>
<summary>If Play Protect blocks installation</summary>

Kav payments has the optional ticket reader, which is an Android accessibility
service. Play Protect may stop its installation. If Android reports a
verification failure and Kav can open Play Protect, Kav asks whether it
blocked the install or you chose not to install it. If you say it was blocked,
the setup sheet shows how to pause scanning and try again. Kav opens Play
Protect for you and leaves the setting up to you. If you pause scanning, Kav
reminds you to turn it back on when setup finishes or you leave it.

After installing Kav payments, use the setup sheet to turn it on in Android's
accessibility settings. If Android denies access, return to Kav and choose
**Yes, Android stopped me**. Tap **Open App info** for Kav payments and choose
**Allow restricted settings** in the three-dot menu, if Android offers it.
Then return to Kav and turn on Kav payments in Android's accessibility settings.

</details>

## For developers

<details>
<summary>Building it</summary>

You need a JDK and the Android SDK. There's a script that fetches both into
`~/Android` without touching your system packages:

```sh
tools/android_toolchain.sh
tools/android_build.sh :app:assembleRelease
```

The APK contains no timetable. The nightly [workflow](.github/workflows/timetable.yml)
compiles the ministry's feed, Tel Aviv's weekend lines and Ramat Gan's Sababus feed from HopOn, signs
the manifest with `KAV_TIMETABLE_KEY`, and publishes the download to the
`timetable` release. To compile a local copy:

```sh
tools/fetch.sh
curl -fsSL -o .cache/sababus-gtfs.zip https://hopon-gtfs.s3.eu-central-1.amazonaws.com/hopon_sababus_gtfs.zip
KAV_FROM=today KAV_REGION=il KAV_BBOX=national KAV_MANIFEST=1 python3 tools/export_web_bundle.py
```

To use Kav as the live or planning provider in a build of your own, you need
your own server (below): Kav's server only answers the APKs from Releases.

</details>

<details>
<summary>Running your own server</summary>

[Read the guide](server/selfhost/README.md).

| What runs | Minimum CPU cores | Minimum RAM at night | RAM while running | Minimum disk |
|---|---|---|---|---|
| Live buses and the app's timetable | 2 | 2 GB | 1 GB | 4 GB |
| Kav's planner, one area | 2 | 7 GB | 3 GB | 7 GB |
| Kav's planner, one area, with Kav's arrival times | 2 | 9.5 GB | 5.5 GB | 8 GB |
| Kav's planner, all of Israel | 2 | 22 GB | 6 GB | 7 GB |
| Kav's planner, all of Israel, with Kav's arrival times | 2 | 24.5 GB | 8.5 GB | 8 GB |
| The above, with the second planner on the ministry's times | 2 | 29.5 GB | 13.5 GB | 9 GB |

</details>

## Credits

Kav is built on other people's maps, data and code, and on the people who
helped make it.

<details>
<summary>Everyone and everything Kav uses, with licenses</summary>

- Map data © OpenStreetMap contributors, from the Protomaps build, drawn with
  MapLibre. Satellite photos from Esri.
- How busy, Kav's own, counts the Ministry of Transport's Rav-Kav taps by line and hour
  ([data.gov.il, tikufim-2021](https://data.gov.il/dataset/tikufim-2021)).
- The OpenFreeMap maps: tiles, fonts and sprite from
  [OpenFreeMap](https://openfreemap.org) (© OpenMapTiles, © OpenStreetMap
  contributors). Their styles come from OSM Bright (© MapTiler, OpenMapTiles
  contributors and Mapbox), OSM Liberty (Maputnik), Dark Matter and Fiord Color
  (© MapTiler, OpenMapTiles contributors and CARTO): code under the BSD 3-Clause
  License, design under CC BY. Noto fonts under the SIL Open Font License.
  [@szaionz](https://github.com/szaionz) brought them to Kav in
  [#71](https://github.com/ImNoammm/kav/pull/71), with the map names language.
  `tools/map_packs.py` builds the downloadable pack.
- Road numbers are drawn as the Ministry of Transport's route marker (sign 611):
  blue for freeways, red for main roads, green for regional and black for local
  roads, by each stretch's class in OpenStreetMap.
- The liquid glass shaders come from Kyant0's
  [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Apache
  License 2.0).
- What kind of bus a live bus is comes from the Ministry of Transport's file of
  the operators' buses ([data.gov.il, bus_fleet](https://data.gov.il/dataset/bus_fleet)).
- Timetables and live buses from the Israel Ministry of Transport. Trips are
  planned on that timetable and OpenStreetMap by
  [OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner).
- Places and exact addresses from Google Maps' public web search, asked the way
  a logged-out browser asks it: no key, no account, no cookies. It gets the typed
  text and the area above. The request recipe is
  [Vela Maps](https://github.com/PimpinPumpkin/Vela)' (GPL-3.0). Once a day Kav
  reads Vela's signed recipe from GitHub, so a fix for Google reaches it without
  an update. A file without the right signature, or pointing anywhere but
  Google, is ignored.
- Addresses Google doesn't have from GovMap, the Survey of Israel's map, sent
  just the typed text.
- Google alerts and How busy ask Google Maps as one logged-out browser does, with
  the cookies Google sets and Chrome's headers, the way Vela Maps' GoogleSession
  and BrowserHeaders do (GPL-3.0).
- English line alerts are translated on Kav's server by Helsinki-NLP's
  [opus-mt-tc-big-he-en](https://huggingface.co/Helsinki-NLP/opus-mt-tc-big-he-en)
  (OPUS-MT, CC-BY 4.0), run with [CTranslate2](https://github.com/OpenNMT/CTranslate2)
  (MIT), with the Ministry of Transport's English stop names.
- Street View from Google: each stop's photo is its panorama facing the stop,
  fetched when the stop is shown unless photos are off in Settings, and the
  viewer opens when you tap it. Google then sees that stop and your IP
  address, and its viewer keeps no cookies.
- Photos of places from Google Maps: the one it shows first for the place,
  fetched when the place is shown and kept on the phone. Google then sees the
  place's name and where it is, and your IP address.
- Emissions are Kav's estimate from each ride's distance and mode, with the UK
  government's 2026 conversion factors per passenger.
- Train times between two stations from Israel Railways' own timetable, asked
  only when you open that card, and the platforms of a train another planner
  planned, asked when you open that trip. It learns the two stations and the day.
- Kav trip links save the selected itinerary, page choices and the picture
  chats show with the link on Kav's server (or your own) behind a random
  seven-character code. Links expire after 7 days by default;
  Link customization also offers 3 or 30 days. Expired trips are deleted
  automatically. The preview loads Leaflet from unpkg and map tiles from Esri.
  Both receive the viewer's IP, and Esri sees the map area.
- The operator colors come from [@szaionz](https://github.com/szaionz)'s
  route_colors branch.
- The self-hosted server's setup page uses [htmx](https://htmx.org) (0BSD) and
  Kazuhiko Arase's [QR Code Generator](https://github.com/kazuhikoarase/qrcode-generator)
  (MIT).
- Code from Kav's contributors: [@szaionz](https://github.com/szaionz) wrote the
  OpenTripPlanner routing backend, the line badge styles, the arrow on the stop
  rail and the switch that turns off update prompts;
  [@Kido130](https://github.com/Kido130) kept last night's buses on the departure
  board after midnight; [@donno2048](https://github.com/donno2048) made the
  release workflow build the APK on GitHub from the tagged code; and
  [@GbaGuy](https://github.com/GbaGuy) added clear buttons to the search fields;
  [@o29mxuhta](https://github.com/o29mxuhta) (Gil) made following the bus you're
  on, paying with egg, the question before a bug report adds your phone's
  details, and exact house numbers from GovMap; and [@bhl0583273229-collab](https://github.com/bhl0583273229-collab)
  made the next buses widget.
- Thanks to the amazing team at [HTTP Toolkit](https://httptoolkit.com), who
  kindly gave Kav a free Pro license.
- A huge thanks to [@yair-654](https://github.com/yair-654) for all the support
  for Kav, and for the bug reports and ideas behind a lot of it.

</details>

## Contact

Questions, ideas, or a developer who wants to build on Kav or needs API access: [noam@kavapp.link](mailto:noam@kavapp.link).

## License

GPL-3.0. See [LICENSE](LICENSE).

<p align="center">
  Want to support Kav? You can buy me a coffee.
</p>

<p align="center">
  <a href="https://www.buymeacoffee.com/Noamm"><img alt="Buy Me A Coffee" src="https://cdn.buymeacoffee.com/buttons/v2/default-orange.png" height="37"></a>
</p>
