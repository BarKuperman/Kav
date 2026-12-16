---
title: Docs
description: "Docs for Kav, the open source public transport app for Israel: how it works, how to build it, and how to run your own server."
---

# Docs

Kav is an Android app for public transport in Israel, and a server that gives it live buses, trip plans and arrival
times. Both are open source under the GPL-3.0, in [one repository](https://github.com/ImNoammm/kav). The server's pages
are its own Markdown from beside the code, copied here on every build, so they always match it.

## The app

- [How Kav works](/en/docs/how-it-works): the app, Kav's server, and where every piece of data comes from.
- [Building from source](/en/docs/building): the APK and the timetable, and how releases are made.
- [Download](/en/download) the latest version, or see every release so far.
- [Privacy policy](/en/privacy-policy): what the app sends, and to whom.
- [License](/en/docs/license): GPL-3.0, and the work Kav builds on.
- Found a bug or have an idea? [Open an issue](https://github.com/ImNoammm/kav/issues).

## Your own server

Everything Kav's server does can run on a machine of yours, and the app can use it in place of Kav's.

- [Self-hosting](/en/docs/self-hosting): requirements, installing, every setting, updates, backups and troubleshooting.
- [Server API](/en/docs/api): everything the app asks a server, for anyone writing their own.
- [Live sources](/en/docs/live-sources): where live buses come from, and plugging in a source of your own.
- [A planner of your own](/en/docs/planner): swap Kav's OpenTripPlanner for yours.
- [A predictor of your own](/en/docs/predictor): Kav's own arrival times, and running a model of yours.
- [Training a model](/en/docs/training): building a model pack for the predictor.
