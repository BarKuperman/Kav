---
title: Privacy policy
description: "Kav's privacy policy: no ads, no account, no analytics. Every place the app talks to, what each one gets, and what Kav keeps."
editLink: false
---

# Privacy policy

Kav has no ads, no account, no analytics and no crash reporting. Nothing in it reports on how you use it. This page
lists every place the app talks to, and what each one gets. It applies to the Kav app from
[GitHub](https://github.com/ImNoammm/kav/releases), its Kav payments app, Kav's server and this website.

## Kav's server

When you pick Kav for live buses, planning or timetables, the app asks Kav's server for:

- live buses on the lines, stops or rough area you're looking at;
- live buses in the rough area around you, at most every 15 seconds while Kav is open and you're moving, if you turn
  on Recognize the bus in a trip's settings, to see whether you're on one of them;
- the next buses at the stop a home screen widget shows, about every half hour and when your saved stops change, also
  while Kav is closed;
- the next buses at the stop of an alert you set, during the alert's hours or around the last ride it is for, also
  while Kav is closed;
- the walk from where you are to an alert's stop, once, when you choose When to leave or Also when to leave for
  that alert: your location and the stop are sent as for a trip you plan;
- trips between the start and end you plan, and the time;
- the English of a line alert your phone got in Hebrew;
- the server's status.

Requests go through Cloudflare, so the server sees Cloudflare, not you: your IP address and your browser's name are
taken out before a request reaches it, and it keeps no log of requests. It doesn't know who asked, and has no account to
tie requests together. Cloudflare, like any network provider, handles the connection itself.

The server keeps an alert's English once it has translated it, so the next phone gets it without waiting. The alert's
text is kept, not who asked for it.

When you open a bus's card, or follow it on a trip, the app asks the same server what kind of bus it is (what it runs on,
its year, size and seats), by the bus's number plate, which came with the live buses. Nothing about you goes with it.

If you set up [a server of your own](/en/docs/self-hosting), each choice you point at it (live buses, planning, the
timetable, share links) asks that one instead. Settings says what, if anything, still goes to Kav's server, and a Kav link
made there is always read from there.

Tel Aviv-Yafo Municipality publishes the Na'im weekend lines, and Ramat Gan Municipality and HopOn publish Sababus's timetable and live reports. Kav's server fetches the feeds directly. It sends neither your location nor your searches to those providers.

## Shared trips

Kav makes a trip's link only when you tap Share on it. A Kav link stores the trip you picked and the look you chose for
its page (and the picture chats show with the link) on Kav's server, behind a random seven-character code. Nothing about
you is stored with it. Links last 7 days unless you choose 3 or 30, and expired trips are deleted.

Someone opening the link sees a page that loads the map library Leaflet from unpkg and map pictures from Esri; both
receive their IP address, and Esri sees the map area.

## Services you choose

Some features ask a service directly. They receive what's needed for the request, and your IP address, like any website
you visit:

- **Line alerts**, only once you turn them on in Settings, from the source you pick: Kav's server (or your own)
  sends Israel's whole list, and your lines are found in it on your phone, so it learns nothing of your trip. Google Maps is asked about each ride of a trip you open, at most every five minutes: it
  gets the stop you board at and the stop you leave at, without a key or an account. For these requests only, Kav keeps
  the cookies Google sets (as a browser would), on your phone, for a week at most: then it throws them away and
  Google sets new ones.
- **How busy**, from the source you pick in Settings (new installs start on Kav's; an install from before Kav 5
  keeps the choice it had). Kav's: whichever source your live buses come from, Kav's server (or your own, when your live
  buses come from it) is asked how busy the lines you look at usually are, so it learns which lines; the levels come from
  the Ministry of Transport's count of Rav-Kav taps, and nothing goes to Google. Google's: Google Maps is asked about the
  stop you board at while a trip, navigation or a line's page is open, at most every ten minutes, with the same cookies.
  The first time for a stop, it's also asked for directions from that stop to one further along the line, which is how
  Kav finds Google's own id for it.
- **Searching for a place**: Google or OpenStreetMap's Photon search, whichever you choose in Settings,
  without a key, an account or cookies. It gets what you typed and the area around you: with private search
  (on by default) only the center of your town, or a place you pick. If your search provider doesn't find a house number,
  Kav looks it up on GovMap, the Survey of Israel's map. If Exact house numbers is on, Kav also asks GovMap to check the
  address. In both cases GovMap gets only what you typed.
- **Photos of stops and places, and Street View**: Google, for the stop or place being shown (a place's name and where it
  is), unless photos are off in Settings. Each photo is kept on your phone once it's fetched.
- **Train times and platforms**: Israel Railways, with the two stations and the day, when you open that card or trip.
- **Satellite map**: Esri, for the area on screen. Its names come from Kav's own map, on your phone or read from GitHub
  (below).
- **GovMap streets and aerial maps**: the Survey of Israel, for the area on screen. These maps load online,
  and are not saved as offline maps.
- **OpenFreeMap maps** (Liberty, Bright, Dark and Fiord): OpenFreeMap, for the area on screen, until you download them in
  Settings; after that they're drawn from your phone and nothing is asked. OpenFreeMap's own policy says its access logs
  keep no IP addresses.
- **Reporting a driver, bus, inspector or train**: the Ministry of Transport's own form, which you check and send
  yourself. Your details stay on the phone until then.

With a proxy of your own set in Settings (HTTP or SOCKS5), all of these, and Kav's server, see the proxy's address
instead of yours, and the proxy sees which services Kav connects to. Its address and login stay on your phone.

## GitHub

Kav downloads its offline map if you keep it on your phone (in setup or Settings), the OpenFreeMap maps if you ask for them, the timetable and its own updates from GitHub,
and checks GitHub for a new version each time it opens, unless both "New version alerts" and "Automatic updates" are off in Settings; daily timetable updates can be turned off there too. Once a day it also reads the
signed search recipe Vela Maps publishes on GitHub. GitHub sees your IP address for these downloads, not where you look.
Until the offline map is on your phone, or if you don't keep it there, Kav's map is read from GitHub a piece at a time as
you look at it, so GitHub sees roughly the area you view. The preview in Settings uses the same map for
one spot in Tel Aviv.

Report a bug and Ask for a feature in Settings open GitHub's forms blank. For a bug, Kav first shows what it can add
(its version, Android's, your phone's model and Kav's setup) and adds them only if you choose to.

## Rav-Pass and egg {#rav-pass}

You can't pay inside Kav. Choose Rav-Pass or egg under Payment app on the Paying page in Settings. Paying is off on a
new install. On Android 11 or newer, turning on Pay with Rav-Pass or Pay with egg asks you to install Kav payments
and turn it on in Android's accessibility settings. Kav payments uses that service to read tickets and draw the small
button back to Kav. Kav itself has no accessibility service and draws nothing over other apps. On Android 8
through 10, the Pay buttons open your payment app without Kav payments, the reader or the button back.

Kav from GitHub carries the Kav payments installer and checks its SHA-256 against the value packed with it before
handing it to Android's installer. Android may first ask you to allow Kav to install unknown apps. Kav uses that
permission for Kav payments and its own updates. If a Kav update needs a newer Kav payments, paying setup offers the
packed update. Android may still ask you to confirm.

If you had paying on before updating, on Android 11 or newer Kav opens the setup popup once when it finds Kav payments
is missing or needs an update. Paying works again once the chosen payment app is installed, Kav payments is ready
and its reader is on. Kav can then show a quiet notification while a ticket is live.

Turning off paying removes the Pay buttons, the button back and the ticket notification, stops the reader, and deletes
the tickets and ride history Kav kept. Kav payments stays installed. You can open its App info from Remove Kav payments
on the Paying page and uninstall it there. Uninstalling Kav also leaves Kav payments installed, but its reader turns
itself off.

The Pay buttons, on the home screen and on rides where you can pay, open the chosen payment app so you can pay there.
Kav tells it only which screen to open (bus, train or light rail), shares nothing about you or your trip with it, and
asks no server for it. Settings opens places in your payment account (your profile, payment cards, discount profile
and others) the same way.

To set paying up, Kav checks on your phone whether the chosen payment app is installed. If it isn't, Kav's setup popup
offers its page in the Play Store, else in Aurora Store. If neither is available, it offers Rav-Pass's APKMirror page or
egg's Play Store page in your browser. That store or website sees your IP address, as any would.

Kav payments draws the button back to Kav over the chosen payment app when Kav opens a Pay or Settings link there.
For this button the reader checks only where the scanner, codes and top bar buttons are. The button takes only touches
on itself, and you can drag it out of the way.

### Tickets from Rav-Pass and egg {#tickets-from-rav-pass}

Android sends Kav payments events from Rav-Pass and egg. The reader uses only events from the payment app you chose in
Kav and checks that the app is signed by its own maker. On a recognized ticket screen (the one that says your ride is
paid or the ticket for inspection), it reads whichever details are available: the line, the stations, the time, the
ticket number, the passengers' names and the ticket's code. To read the code, it takes a picture of the payment app's window
on Android 14 or newer, or of the display on Android 11 through 13. It decodes only the code areas and lets the picture
go at once.

Besides the ticket screens, it reads only these few lines:

- the bar that says you have no active ticket, so Kav ends the tickets it kept for that kind of ride;
- the fare's distance and the quoted price on the screen where you approve a bus ride, kept with the ticket you then
  buy and in the ride history;
- the name of your discount profile on the payment app's Profile tab, only within two minutes of tapping Get it from
  Rav-Pass or Get it from egg under Fare profile. If it matches a fare profile Kav knows, Kav sets that profile.
  A backup you save can include the chosen fare profile.

On other screens of the chosen payment app the reader looks at the layout to recognize the screen and place the button
back to Kav. It reads no screens in other apps. Before taking a picture or bringing you back, it checks that the payment
app's window is in front.

It taps only the payment app's ticket drawer, once after a purchase it sees and once after you tap Open in Rav-Pass or
Open in egg on a ticket in Kav. For several passengers it also moves through the ticket cards to read their codes,
then back toward the first. After Kav opens one of the payment app's pages over its Profile tab (Discount profile,
Passengers, Coupons, Support, Payment cards), the reader brings you to Kav when it sees the Profile tab again. It never
buys, confirms or types. The service doesn't request gestures or key events.

Kav payments passes what it reads to Kav on the phone through an Android content provider. It also asks Kav for the
chosen payment app and the settings and state it needs for reading and drawing the button. Kav checks the caller's
package name, signing certificate and a permission reserved for apps signed with the same key. Kav payments checks
the provider's package name and signing certificate before it calls it.

Kav keeps tickets and ride history on your phone and leaves both out of backups. The built-in reader and ride history
stay offline. Kav keeps a bus ticket for 6 hours, a light rail ticket for 3 and a train entrance for 4, from the time
shown or the time it was read. Reading a train exit ends its entrance ticket, and Kav keeps the exit for an hour
after reading it. A ticket can also end when the payment app shows there is no active ticket of that kind or when you
turn off paying. After a ticket ends, its ride stays on your phone, in the ride history on the Paying page and in Home's
monthly summary. Kav keeps the line, stations, time, passenger count, fare distance and quoted price there, without the
ticket code, number or passenger names. You can delete the ride history with Clear history or by turning off paying.
Turning the reader off in Android's accessibility settings stops new readings. The tickets already read still expire
and the ride history stays. An extension you switch on can reach the tickets and history Kav keeps
([Extensions](#extensions)).

After a bus ticket bought from Kav's Pay button, Kav comes back by itself once the code is read, or a few seconds
after the payment app says it's done, if its ticket screen is still in front. Kav opens on the ticket.

## Extensions

An extension is someone else's code. Other people make and publish extensions; Kav doesn't make, review or approve
them, and this policy doesn't cover them. What an extension does with what it can reach, and what it sends anywhere, is
its publisher's business, not Kav's ([Third-party extensions](/en/third-party-extensions)). The exception is Kav's own
source, Kav extensions (github.com/ImNoammm/kav-extensions): Kav makes those extensions, and they send nothing anywhere.
Kav adds that source the first time you open Settings › Extensions or add a source. No extension runs until you switch
it on.

**What Kav asks for them.** For a source on GitHub, when you add it, and each time Kav's background check runs or you
tap Check now, Kav asks GitHub's API for the repository's latest release. For public repositories, it does this without
signing in. For a private repository, it sends the access token you provided to GitHub. It's a conditional
request, so GitHub sends the release again only when it has changed. When there's a newer bundle, Kav downloads it from
GitHub. For a source whose bundle has no picture of its own, Kav also asks GitHub for the picture of the repository's
owner. Nothing else about you, and nothing about your trips, goes with these requests. GitHub sees your IP address and
which repository is asked for, as with any web request. Kav doesn't check a bundle file you added from your phone for
updates. Kav reads its own source from GitHub the same way. In the same check, and when you tap Check now, Kav asks GitHub for its security
block list, as it does for its own updates; nothing about you goes with it. With the list's switch off, Kav doesn't ask
for it or apply it. Today the list is empty. While Add a source is open, Kav asks this website, at most once a day, for
the [community list](/en/community) and its sources' pictures, to suggest a few sources there; nothing about you goes with
it, and this website keeps no access logs.

**What an extension can reach.** Every extension comes in off. Its page lists, under Details, what its publisher
declares it does. Once you switch one on, it runs at once, inside Kav, with full access, whatever its page says:
anything Kav can do, it can do. That includes your location, the camera, notifications and the internet, everything Kav
keeps on your phone (your places, favorites, recent trips and settings, and tickets and ride history from
Rav-Pass or egg). It can send any of this to any server, and that server gets your IP
address too. Kav can't limit or see what an extension does.

An extension can also draw over other apps, or open Kav over them, but only after you turn on Display over other apps
for Kav in Android's settings. Kav declares that permission for extensions alone: it comes off, Kav never asks for it,
and Kav itself draws nothing over other apps.

For each extension, Kav keeps a log on your phone, shown on its page: the lines the extension writes there itself, and
its failures. An extension connects to the internet by itself, not through Kav, so its requests aren't in that log.

The [add-source page](/en/add-source) on this website reads a shared link in your browser and sends it nowhere, and the
[community list](/en/community) shows sources' pictures from this site, so neither asks GitHub anything.

## On your phone

Your places, favorites, recent trips and settings stay on your phone. Backups are a `.kav` file you save where you
choose. Location is used on the phone to plan from where you are and to follow your trip; it isn't sent anywhere except
as described above.

Glyph alerts and trip progress on supported Nothing phones run on the phone and send nothing.

## This website

kavapp.link uses no cookies, no analytics and no fonts or scripts from anyone else, and keeps no access logs. The
Download button and version history use the release list your browser requests from GitHub, so GitHub sees that request.
The APK itself downloads from GitHub.

## Questions

Kav is open source, so all of this can be checked in [the code](https://github.com/ImNoammm/kav). Questions and
corrections are welcome as [an issue on GitHub](https://github.com/ImNoammm/kav/issues).
