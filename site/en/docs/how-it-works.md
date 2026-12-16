---
title: How Kav works
description: "How Kav works: what the app does on the phone, what Kav's server does, and where every piece of data comes from, from live buses to the map."
---

# How Kav works

Kav is an Android app and an optional server. The app does most of its work on the phone, and asks outside services only
for what it can't know itself: where the buses are now, and trips planned against live data.

## On the phone

- **The map** is a vector map of Israel from OpenStreetMap (the Protomaps build, about 176 MB), downloaded once from
  GitHub if you keep it on the phone, and read from there as you look until then, drawn with MapLibre. Kept, it works
  without signal. The satellite view loads from Esri when you use it.
- **The timetable** for the coming week, compiled every night by GitHub Actions from the Ministry of Transport, Tel Aviv's
  Na'im weekend service and Ramat Gan's Sababus service via HopOn and downloaded in the background. Departure boards, line pages and timetables read it, with or without
  signal.
- **Your places**, favorites, recent trips and settings never leave the phone, except in a `.kav` backup you save
  yourself.
- **Paying** opens Rav-Pass or egg. On Android 11 or newer, the separate Kav payments app reads tickets from the app
  you chose and draws the button back to Kav. It passes the tickets to Kav on the phone.
  See the [privacy policy](/en/privacy-policy#tickets-from-rav-pass).

## Sources you pick

Planning, live buses and timetables are three separate choices in Settings. Each can be Kav's server or
your own server. Only the providers you picked are ever asked. The [privacy policy](/en/privacy-policy) lists what each one gets.

Place search is a separate choice: Google or OpenStreetMap through Photon. Both respect private search.
GovMap provides house-number fallback and two online map choices. The standard offline map can show 3D buildings
when tilted. Supported Nothing phones also offer Glyph alerts and trip progress in Settings.

## Line alerts

Detours, delays and moved stops on your rides are a choice of their own (Settings › Privacy › Detours
and alerts), off until you turn them on:

- **Google**: Google Maps, asked from your phone about each ride of a trip you open, at most every five minutes. Google
  sees the stops you board and leave each ride at, and your IP address. Kav shows only alerts that name your line.
- **Kav**: Kav's server sends Israel's whole list from the Ministry of Transport's own feed, with the notices in English
  too, translated on the server. Your lines are found in it on your phone, so the server never learns your trip.
- **My own**: your own server, from the source you set it up with ([Self-hosting](/en/docs/self-hosting#line-alerts)).

## How busy

How busy the next bus or train usually is at that hour, on trips, in navigation and on a line's page. Kav uses Rav-Kav
tap counts by default. In Settings › Privacy › Live times and trips, choose Custom and set How busy to Kav, Google or Off.
If you choose Google, Kav asks Google Maps from your phone about the stop you board at, at most every ten minutes, so
Google sees that stop and your IP address. It's Google's prediction for the line at that hour, not a count of who's on board.

## Your own proxy

Settings › Privacy › Proxy sends everything Kav asks for through an HTTP or SOCKS5 proxy of yours: Kav's
server, Google, the planners, the maps, and the pages Kav shows (they can log in to an HTTP proxy, not to a SOCKS5 one).
Addresses on your own network are never sent to it. Save and try checks it carries a request before you rely on it.

## Kav's server

Kav's own server is a few Docker containers behind Cloudflare:

- **Live buses** (`server/live.py`, plain Python). It reads the Ministry of Transport's real-time feed (SIRI) for the
  whole country every 15 seconds while the app is in use (every minute otherwise), keeps it in memory, and answers the app by line, stop or area.
  It also records when each bus passed each stop, kept for ten weeks, for the predictor.
- **Trip planner**: OpenTripPlanner, rebuilt every night from the ministry's timetable and OpenStreetMap, on Kav's own
  predicted times, with a second one on the ministry's official times beside it.
- **Predictor**: Kav's own arrival times, every 30 seconds, from a model trained on that history. They replace the
  ministry's estimates in the app and the planner. See [A predictor of your own](/en/docs/predictor).
- **Shared trips**: links like `share.kavapp.link/Ab3dE7f`, kept until they expire.

The app signs every request to the server, so it answers official Kav builds only. Requests reach it without your IP
address, and it keeps no log of them.

## Addresses

| Address | What's there |
| --- | --- |
| `kavapp.link` | This website |
| `api.kavapp.link` | The server's API, for the app |
| `share.kavapp.link` | Shared trip links, and the page someone without Kav sees |
| `kav.noammm.uk` | The server's first address, kept working for every copy of Kav already installed |

## Running your own

Every part of the server runs on a machine of yours, from one install command, and the app can use it in place of
Kav's. Start with [Self-hosting](/en/docs/self-hosting), then [Server API](/en/docs/api) if you want to write a part
yourself.
