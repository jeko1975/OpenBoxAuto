<p align="center"><img src="docs/logo.svg" alt="OpenBoxAuto" width="440"></p>

<p align="center"><b>English</b> · <a href="README.it.md">Italiano</a></p>

# OpenBoxAuto

<p align="center">
  <img src="docs/demo/openboxauto-demo.webp" width="800" alt="Animated demo of OpenBoxAuto on the car screen: card dashboard, Google Maps, split screen with Calculator, next turn, OBD gauges, K.I.T.T. style, trouble codes explained, card styles">
  <br><a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo.mp4">Download the video</a> (MP4, 55 s, no sound, 10 MB)
  <br><sub>Recorded on Google's Desktop Head Unit, the car screen emulator, with demo data; OBD values are simulated.</sub>
</p>

<p align="center">
  <img src="docs/demo/openboxauto-demo-2.webp" width="800" alt="Second animated demo of OpenBoxAuto: internet radio with station cards, full player, twenty-two animated styles shown in large, themed channels and equalizer, full-screen weather, snow ahead along the route, messages read aloud and answered by voice, calls to chosen contacts, speed camera alert, fuel stations with prices, parking expiry, gate button when almost home, backgrounds and night colours">
  <br><b>Part 2:</b> radio, weather, messages, calls, alerts, fuel prices, smart home. <a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo-2.mp4">Download the video</a> (MP4, 95 s, no sound, 16 MB)
  <br><sub>Same emulator, demo data: contacts, messages, home buttons and alerts are made up.</sub>
</p>

<p align="center">
  <img src="docs/demo/openboxauto-demo-obd.webp" width="800" alt="Third animated demo of OpenBoxAuto: OBD dashboard styles, limits on any value, live charts, trip summary, trip playback, windscreen reflection, tools">
  <br><b>Part 3:</b> the car's data over OBD. <a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo-obd.mp4">Download the video</a> (MP4, 56 s, no sound, 9 MB)
  <br><sub>Emulator and phone, values from the built-in simulator.</sub>
</p>

> ⚠️ **The OBD functions are used at your own risk.** The authors are not liable for any damage to the car, to people or to property. Read the [OBD disclaimer](#obd-disclaimer) before connecting an adapter.

**Any Android app on your car's screen, through Android Auto, without root and without other apps.**

OpenBoxAuto turns your phone into an "AI box" like the Ottocast ones, with no extra hardware.
Your phone, connected to the car with Android Auto, shows real phone apps on the car display,
side by side if you want, next to a dashboard of widgets. The phone's own screen stays
independent.

> **Status: early public preview.** It works, but it has been tried on two phones and one car so
> far (see [Tested with](#tested-with)), and it needs a one-time setup in the developer options.

## Install

1. On the phone, download the latest `OpenBoxAuto-<version>.apk` from
   [Releases](https://github.com/jeko1975/OpenBoxAuto/releases/latest) and open it. Android asks you to
   allow installs from your browser or file manager. (The `.sha256` file next to it is for checking the
   download.)
2. Open OpenBoxAuto and follow the guided setup, one step per screen; the same steps are under
   [Setup](#setup). You need Android 11 or later and a Wi-Fi network: no root, no computer.
3. Connect the car and open **OpenBoxAuto** from the Android Auto launcher.

**If OpenBoxAuto disappears from Android Auto**: unplug and reconnect the car; check that it is ticked in the app list of Android
Auto's settings; turn *Unknown sources* off and on again; force stop Android Auto from the phone's settings and reconnect. OpenBoxAuto → Diagnostics
→ **Install source: Play Store** reinstalls the app on the phone itself, keeping your settings, but **it is not always enough**: on a Pixel 7
with a real car (30/12/2026) Android Auto asked the Play Store whether the app belonged to the account and hid it anyway. On the Desktop
Head Unit that check doesn't happen. Don't uninstall the app: you would lose your settings. It can happen even when everything is set up: according to
[Google](https://developer.android.com/training/cars/testing#unknown-sources) *Unknown sources* does not cover apps built
with the car app library, like this one, which are expected to come from the Play Store.

If Android refuses *Notification access* as a restricted setting, open the phone's Settings → Apps →
OpenBoxAuto → ⋮ → **Allow restricted settings** (Android 13 or later), then try again.

**To update**, open the new APK over the old version: the settings stay. A debug build (one you compiled
or downloaded from Actions) is signed with a different key and has to be uninstalled first, which
deletes the settings: export the configuration before.

## Tested with

| Phone | Android | Screen | Tested |
|---|---|---|---|
| Realme X2 Pro | 11 (ColorOS) | Geely Starray, by cable; Desktop Head Unit | The phone OpenBoxAuto is developed on |
| Pixel 7 | 17 | Desktop Head Unit only, not in a car | Dashboard, app grid, split screen, touches, Google Maps, Waze, Instagram and Google Weather in landscape |

The Desktop Head Unit is Google's emulator of the car screen. The new features of 0.22.0, 0.23.0,
0.24.0, 0.25.0, 0.26.0, 0.27.0, 0.28.0, 0.29.0, 0.30.0, 0.31.0, 0.31.1, 0.32.0, 0.33.0, 0.33.1, 0.34.0, 0.34.1, 0.35.0, 0.35.1, 0.35.2, 0.35.3, 0.35.4, 0.35.5, 0.35.6, 0.36.0, 0.37.0, 0.38.0, 0.38.1, 0.38.2, 0.38.3, 0.39.0 and 0.40.0 have not been tried in a car yet: see [Known limitations](#known-limitations).

**Do you have another phone or car?** Tell us how it goes, in English or Italian, even if everything works:
[report what you tested](https://github.com/jeko1975/OpenBoxAuto/issues/new?title=Tested%20with%3A%20&body=Phone%20and%20Android%20version%3A%0ACar%20%28make%2C%20model%2C%20year%3B%20no%20plate%20or%20VIN%29%3A%0ACable%20or%20wireless%3A%0AOpenBoxAuto%20version%3A%0AWhat%20works%3A%0AWhat%20does%20not%3A%0A).
For something that doesn't work, use the [problem form](https://github.com/jeko1975/OpenBoxAuto/issues/new/choose).
Issues are public: leave out addresses, number plates, VINs and Wi-Fi names.

## Screenshots

Taken on Google's Desktop Head Unit (800x480) with the phone in Italian; personal data blurred.

| Widget dashboard | Split screen |
|---|---|
| ![Widget dashboard](docs/screenshots/dashboard.png) | ![Split screen: dashboard and Calculator](docs/screenshots/split-screen.png) |
| **Full-screen weather** | **App grid** |
| ![Full-screen weather](docs/screenshots/weather.png) | ![App grid with favourites and categories](docs/screenshots/app-grid.png) |
| **Card styles** (Large panes, demo data) | **Message alert** |
| ![Dashboard with neon clock, LED speedometer, odometer trip, gauges, countdown agenda and parking radar](docs/screenshots/card-styles.png) | ![Message alert strip over the dashboard](docs/screenshots/message-alert.png) |
| **Favorites as a left bar** | **Favorites 3x vertical** |
| ![Dashboard with the Favorites card as a vertical bar on the left and the other cards beside it](docs/screenshots/favorites-bar-left.png) | ![Dashboard with the Favorites card three cells tall, 12 apps in three rows](docs/screenshots/favorites-3x-vertical.png) |
| **OBD dashboard, classic** | **OBD dashboard, digital** |
| ![Full-screen OBD dashboard with rev counter and speedometer](docs/screenshots/obd-dashboard.png) | ![Digital OBD dashboard](docs/screenshots/obd-digital.png) |
| **OBD values, trouble codes and functions** | **Internet radio: full player with the turntable style** |
| ![OBD values and explained trouble codes: stored, pending, permanent](docs/screenshots/obd-codes.png) | ![Radio player with the turntable style, large controls and the Equalizer button](docs/screenshots/radio.png) |

The OBD screens use the built-in ELM327 simulator. On the phone:

| Phone app | Card styles |
|---|---|
| <img src="docs/screenshots/phone-app.png" alt="Phone app main page" width="300"> | <img src="docs/screenshots/phone-styles.png" alt="Choosing the clock style" width="300"> |

The nine sizes of the Favorites card (left to right, top to bottom): 1x, 2x and 3x wide;
2x and 3x tall, left bar; right bar, top bar and bottom bar. Demo data, without the cards that
show personal data.

![The nine sizes of the Favorites card on the car dashboard](docs/screenshots/favorites-sizes.png)

The 25 car backgrounds drawn by the app (the last five move):

![The 25 drawn backgrounds: landscapes, sky and space, city and road, abstract and animated](docs/screenshots/backgrounds.jpg)

Choosing a card style with animated previews (speedometer, Large panes, made-up data):

![Grid of the ten speedometer styles, each drawn as a small animated card, the chosen one framed in blue](docs/screenshots/style-previews.png)

The K.I.T.T. style of the OBD dashboard, a tribute to the talking car of the 80s series: red
scanner, voice bars, lit buttons that do real things, each with its own sound (generated in the app),
a scanner bar that sounds in time with its light when tapped (each sound can be replaced
with an audio file of your own in the OBD settings; it stays on that phone only), and a voice that reads out
speed, revs and engine temperature through the phone's speech synthesis. Sounds and voice play
like navigation prompts, so Android Auto sends them to the car speakers.

The buttons on the left say a value of the car and light up with its state (blinking when it needs
a look): voltage, service date, oil temperature, catalyst temperature, fuel and range. The others
open the music app, the AI assistant, the navigation app or an app of your choice (P1), read the
trouble codes (SCAN), show the turbo pressure, control the music and listen for a voice command.
With speed camera alerts on, RADAR lights up, blinks near a camera and says the distance and limit of the next
one ahead, besides opening the navigation app. AUTO CRUISE splits the screen and starts navigation home, PURSUIT leaves only speed and revs and
mutes message alerts. The modes change the screen, never the driving. EJECT is just for show.

![OBD dashboard in the K.I.T.T. style: red segment speed inside an LED arc, three-column voice bars between two columns of lit buttons, green rev arc and bars on the right](docs/screenshots/obd-kitt.png)

## Features

- **Phone apps on the car screen.** Apps run on a virtual display sized to the car screen;
  touches, scrolls, Home and Back are forwarded to them. On Android 13 and later they keep
  working with the phone locked, like Android Auto's own screen.
- **Keyboard on the car screen.** Text fields in the panes open the keyboard in the car, also with
  the phone locked. Where the phone's keyboard cannot show there (Android 11, or apps while the phone is
  locked), another keyboard opens and the text goes to the app: Android Auto's own, full screen, or
  OpenBoxAuto's, which keeps the app visible above the keys but takes one key at a time. Pick it in
  Settings. OpenBoxAuto's stays closed while the car moves; passwords are typed on the phone.
- **«Cast» from the YouTube app.** With «Another phone» open in the car, tap Cast in YouTube on any Android phone or iPhone on the
  same Wi-Fi and pick the phone in the car, or type the TV code shown on the car screen. The video plays in YouTube's own embedded
  player, ads included; queue, pause, seek and volume are controlled from the phone. Netflix and other apps need a receiver certified by Google and don't work,
  and a few YouTube videos can't be played outside YouTube. As with any TV, whoever is on the same network can cast.
- **Another phone's screen, iPhone included.** Open «Another phone» from the car's app grid. An iPhone or iPad needs nothing
  installed: Control Center → Screen Mirroring (AirPlay), and a four-digit code shown in the car the first time. A second Android
  phone (10 or later) with OpenBoxAuto, on the same Wi-Fi or on the hotspot of either phone, shows its screen in the pane, with
  the sound of the apps that allow it, after a six-digit code the first time. That connection is
  encrypted and goes straight from phone to phone. View only: the other phone is controlled from the phone itself.
- **Internet radio.** «Radio» in the car's app grid, by voice ("open radio") or as a card (off by default): the stations of your
  country (the 5,000 most played, where there are more), in tabs: favorites, popular and one per category (news, pop, rock, sport...), filled in
  automatically from each station's tags, name and website. Search by name, area or genre; song title when the station sends it. The country is
  the one set in Android; in Settings or on the page you can pick others, even several: each one then gets a tab above its categories. There
  you can also update the lists (otherwise once a week). Logos come from the list or, where it has none, from the station's own website: on Wi-Fi
  they are downloaded by themselves after the list, otherwise as you see them. «Test stations» opens them all without sound: those that don't
  play stay in the list, dimmed, with the date, and a tap tries them again. Forty-two animated styles, chosen separately for the card and for the
  page with live previews: sound bars, radio waves, vintage dial, magic eye, VU meter, turntable, cassette, 80s stereo, neon, oscilloscope,
  car voice, halo, LED matrix, flames, 80s sunset, city at night, space travel, loudspeaker, reel-to-reel, piano, lava lamp, and since 0.42.0
  northern lights, rain, fireworks, sea, aquarium, radar, snowfall, hot-air balloons, volcano and more. They move with the sound being played (not the microphone) and stop when it is paused. The card comes in four sizes: the larger it
  is, the more favorites it shows. It is music for Android Auto too: its music tile and the wheel's next/previous go through the
  favorites. It keeps playing with the phone's screen off, reconnects after a gap in coverage and pauses when the car disconnects.
  Under «Listening» (all off by default): it can resume by itself in the car, only if it was playing when the car disconnected and
  nothing else is playing;
  with a weak network it can switch to a lighter version of the same station, when the list has one, and says so. The menu also shows the
  data used by the radio today and this month.
  The page shows the stations as large logo cards, with Radio, Search and Favorites beside or below them and what is playing in a bar at the
  bottom: tap it for the full player, with the animated style, big controls and a seven-band equalizer (ready-made settings or your own
  curve). On a wide screen the animated style is also shown large on the right, next to the stations. Beside another Android Auto app the
  page stays within the part you can see. When a broadcaster has more channels in the list, a «Themed channels» button under the large
  animation shows them all.
  Since 0.42.0 it has the same functions as [OpenRadioTuner](https://github.com/jeko1975/OpenRadioTuner), except its sleep timer, alarm,
  Home widget and favorites file: more equalizer settings, your own ones saved by name, same volume on all stations, mono and balance; spatial
  sound (headphones, wide, room, hall, concert) with its strength; groups of favorites, recent stations, songs heard, a station at random;
  an optional light theme and a color of your choice; resuming when the car's Bluetooth you picked connects. On the phone you can also send
  the radio to a Chromecast, Sonos or DLNA speaker on your network, share a station, put it on the Home screen, and add one by sharing its
  address or its website from another app. Spatial sound is a simulation done by the app, not a surround format.
  A pause can keep your place: you can go back 30 seconds at a time, up to 5 minutes, then return to live. That sound stays in memory only
  and is gone when you change station or stop: nothing is recorded, and a pause downloads for 5 minutes at most.
  It needs the Internet and uses mobile data (128 kbit/s is about 58 MB an hour); it is not an FM or DAB tuner. The list comes from
  [Radio Browser](https://www.radio-browser.info), kept by volunteers: some stations may be missing or silent. A few themed
  channels it lacks (RTL 102.5 Caliente, Napulè…) come with the app, and in the radio's settings «Add a station» takes any other by its
  stream address or its website: if it answers, it joins your favorites and stays on your phone only. Radio Browser is not told
  what you listen to, except when a station stops answering and the app asks for its new address; the text you search leaves the
  phone only if the countries you picked have no match. Many stations and logos still use
  plain HTTP, which is not encrypted.
- **Smart home.** A card with up to 12 buttons of yours (off by default; «Smart home» in Settings): lights, gate, scenes, routines. Each
  button calls an https address you paste on the phone: an eWeLink/Sonoff scene webhook (their paid Advanced plan), a Home Assistant
  webhook, or a third-party skill that bridges to Alexa routines, which Amazon does not open to other apps in most countries. No account is
  asked for. By voice, say the button's exact name. Buttons marked as gate, door or alarm ask to confirm on the screen, need the phone
  unlocked and never start by voice. The addresses are secrets: they stay encrypted on the phone, out of the backup file and the log.
  «Sent» means the service received the command, not that the device obeyed; a command is never sent twice by itself. Tested on a phone
  and on the simulator with made-up buttons, not yet in a car or with the real services.
  Optionally (off by default), the button you choose appears by itself over any app when you get home, 100, 200 or 500 m away. It never
  sends anything on its own: it waits for your tap, and gates still ask to confirm. It shows once per arrival, not when you set off from
  home, and vehicle and speed camera alerts go first. The location of your home stays encrypted on the phone, out of the backup and the
  log; if you pick it from the address in Destinations, that address goes to Android's address service (usually Google's), and the app
  says so first. Tested on the simulator with a made-up route, not yet in a car.
- **Calls.** A card with up to 6 contacts you choose (off by default; «Calls» in Settings), in four styles. Tap one, confirm
  on a large prompt that closes by itself after 8 seconds, and the call starts. You add contacts on the phone with Android's own picker, one
  at a time: the app never asks to read your address book, so there are initials instead of photos. The *Phone* permission is asked when you add
  the first one; without it the card opens the keypad with the number ready. Android and Android Auto handle the call itself. During a call the
  card says so and does not start another. Emergency numbers, numbers of up to 4 digits and codes with * or # only ever open the keypad. No call
  log, no incoming numbers. Names and numbers stay encrypted on the phone, out of the backup file and the log. Tested on a phone with the car
  simulator, using made-up contacts and a simulated permission. **The real permission and a real call are untested**, and so are in-car audio, the
  Android Auto call screen, a locked phone, the contact picker, the real keypad and two SIMs.
- **Split screen.** Two panes, each with its own app. Tap the divider, swipe to move it, tap again
  to let it go; or pick 5:5, 7:3 or 3:7 from the side rail or by voice.
- **Sharp, well-proportioned apps.** Each pane renders at up to three times the car's
  resolution, so apps that ignore the display density (such as ColorOS's own apps) keep their
  proportions instead of coming out oversized. Normal, Double or Triple in Settings.
- **Large panes (Android 16+).** Lowers the pane density so that portrait-only apps (Instagram,
  for one) fill the pane in landscape, and the dashboard fits more rows.
- **Auto start and app zoom.** When the car connects, OpenBoxAuto can open the apps you choose, or the
  last ones you used, in the panes (off by default). Apps can also be drawn smaller, down to 65%.
- **Restart when back on the phone.** Apps that measure the screen only once (eWeLink, for one)
  are restarted when they move from a car pane back to the phone, so they get the phone's
  layout again. You choose which apps.
- **Widget dashboard.** Cards for clock, weather, music, speed, phone status, calendar,
  favourite apps, destinations and navigation, plus real Android widgets. Vertical scrolling
  or pages, with the rows and columns you choose; in large cells the cards scale up as a whole.
  Rows fill the pane and are shown whole, also when the dashboard comes back after a restart.
  Configure, reorder, remove and add cards from the phone (drag and drop) or directly from
  the car. The same cards open on the phone too (its own dashboard: from the app, or from the «Dashboard» shortcut that appears when you
  hold the app icon, which can be dragged to the Home screen):
  while it is in front the screen stays on and the phone does not lock.
- **Fixed speed camera alerts (off by default).** A strip above any app with the speed limit sign and
  the distance counting down, for cameras marked on OpenStreetMap. The list of a whole country is
  downloaded and matched on the phone, so your position never leaves it. The data is incomplete and may be
  old, covers fixed cameras only, and is no reason not to respect the limits. In some countries (Germany,
  Switzerland and France among them) such alerts are banned or restricted while driving: the app
  pauses them when the mobile network says you are there, but checking the local rules is up to you.
- **Favorites card sizes.** One cell, two or three cells side by side or stacked, or a bar
  along the left, right, top or bottom edge of the dashboard (as tall or as wide as the
  screen, with as many apps as fit); the other cards use the space that is left.
- **Card styles.** Clock: digital, with seconds, analog, minimal, flip, rings, stacked, red
  LED display, neon. Phone battery: ring,
  liquid, horizontal battery, vertical bar, segments, big number, always animated while
  visible (moving towards full while charging, slowly draining otherwise, pulsing below 20%),
  blue when plugged in. Speedometer: arc, needle dial, car dial (black face,
  chrome bezel, red needle, speed in digits), digital, LED rev-counter row, scrolling
  tape, speed-limit road sign, sport (slanted digits and lighting arrows), glowing neon, retro
  cream dial with a red needle. Weather: animated sky, big, hourly temperature chart with rain bars, large hour
  columns, minimal. Music: classic, full-card cover, spinning vinyl, bouncing equalizer,
  minimal. Trip: classic, tiles, rolling odometer, driving-time ring, bars.
  Agenda: list, next event (countdown, or a ring while it is on), timeline, calendar pages,
  tiles. Parking: classic, compass arrow, radar, blue P sign, minutes on foot.
  Status: list, tiles, quick-settings buttons, gauges (RAM/storage rings, signal bars),
  dashboard warning lights. Favorites: classic, icons only, colour bubbles, tiles, dock with
  reflections (on top of the 1x/2x/3x sizes and edge bars). Destinations: buttons, list, round,
  green road signs, highlight. Navigation: classic, sign, approach ring, road, head-up. OBD card: classic, gauges,
  bars, LCD digits, warning-light tiles. Chosen in the phone settings, they apply to the car and to the phone dashboard at once.
- **Animated style previews.** Choosing a card style (Configure on the card, in the car or on
  the phone, or the style rows in the phone settings) shows a grid of small cards instead of a
  list of names: each one is the real card in that style, scaled down, with made-up data
  (never your Wi-Fi, calendar, music, places or apps), so hands, sky, vinyl, equalizer,
  charging battery and navigation arrow move as on the dashboard. The chosen style has a blue
  frame; a tap picks one. The grid has as many columns as fit (fewer in split screen) and
  scrolls; the animations stop when it closes. The full-screen OBD dashboard styles too.
- **Default music app.** Pick one in the phone settings («Default music app») or in Configure
  on the Music card, among the installed music apps (Android Auto media apps, music apps and
  apps already seen playing). When nothing is playing the card shows its icon and name with
  «Tap to open»: a tap opens it in the car pane and play starts playback there without
  opening it (through its own session, or its media browser like Android Auto does). When
  several apps have a session, the card prefers the default one. Without one the card works
  as before.
- **Trip card.** Since the car was connected: distance (filtered GPS), driving and total time,
  average and top speed; after disconnecting it shows the last trip. Kilometres or miles
  depending on the region, and the speed card follows (km/h or mph). Uses the GPS the app
  already listens to, no extra one; with an OBD adapter set up, the trip and speed cards use the
  car's own speed instead (more accurate, also in tunnels).
- **Trip log.** Every drive with the car connected is kept on the phone, month by month: times,
  distance, driving time, average and top speed, the car from your garage and, with an OBD
  adapter, estimated fuel and cost (missing data is shown as missing). Label trips personal or
  work, filter, delete, export to CSV for Excel. Stops under 10 minutes belong to the same trip.
  On the car screen, tap the Trip card for this month's totals. No coordinates are ever stored;
  saving the town of departure and arrival is optional and off by default.
- **Work trips and mileage claims.** Mark each trip as work or personal with one tap in the log, several
  at once, from the parking notification, or on the Trip card while stopped, and add a short note. An
  optional rule (car, days, times; off by default) only suggests: you confirm. Totals by month, year or
  chosen days, by label and by car; reimbursement at the rate you enter for each car (none is suggested),
  as a printable PDF or in the CSV. Unlabelled trips are counted apart and never reimbursed. Distances are
  the ones the app measured, not the odometer's.
- **Navigation.** Destinations start in Google Maps or Waze, your choice. With Google Maps the
  navigation card shows the next turn, distance and arrival time, with an animated arrow. With no trip under way it
  shows an animated waiting scene in the style you chose.
- **Next turn on the instrument cluster.** OpenBoxAuto passes Google Maps' next turn to Android
  Auto as its own navigation, so cars that show turns in the instrument cluster or head-up
  display can show it (Maps inside a pane can't). Can be switched off in Destinations.
- **Where did I park.** When the car disconnects, the phone's location is saved with the time
  and address. Both are kept only on the phone; the address is looked up from the coordinates by
  Android's own geocoding service (Google's on most phones). The Parking card shows the address, how long ago
  and how far away; a tap starts Google Maps walking directions back to the car.
- **Paid parking expiry.** From the "Car location saved" notification or the Parking card, tap 30 min, 1 h,
  2 h or an exact time: the phone reminds you 15 minutes before (5 to 45, your choice) and when it runs out, also with
  the screen off, with buttons to extend, walk back or say you are back. The card shows the countdown, on the phone and
  in the car, and reconnecting the car ends it. If the app knows you are far away the first reminder comes earlier
  (a straight-line estimate). It is only a reminder: it does not pay or extend anything with the parking operator.
- **OBD card** ([read the disclaimer](#obd-disclaimer) first). Live car data (speed, RPM, coolant, load, fuel, module voltage, intake air) and
  stored trouble codes from an ELM327 adapter, classic Bluetooth, Bluetooth LE (such as
  Veepeak OBDCheck BLE+, Vgate, vLinker, OBDLink CX, UniCarScan, Kiwi 3 or WiCAN; [full list](https://github.com/jeko1975/OpenCarScan#adapters)), Wi-Fi or a USB cable. Choose
  the adapter (paired, found by a Bluetooth LE search, or a Wi-Fi address with a step-by-step
  test) and 2-4 values on the phone; it
  connects while the car is connected, for the speed, and otherwise only while the card is on
  screen.
  Generic trouble codes come with a short description in 5 languages (about 8,500 codes: the part,
  the kind of fault and, where the code says so, cylinder, bank and sensor); a tap searches a code
  online with the car's make and model. The VIN is read (read-only) and decoded offline.
  A tap opens a full-screen OBD dashboard (in the car in its pane; on the phone dashboard in
  landscape, also without Android Auto or an adapter) with animated gauges and warning lights in
  26 styles (ten inspired by real cars, without logos, plus classic, digital, K.I.T.T., nixie tubes and more); swipe for all values, the engine
  faults and the functions. Trouble codes can be cleared there (mode 04) only with the car
  stopped and the engine off or idling, after two confirmations; nothing else is ever written
  to the car.
- **Peugeot, Citroën, DS and Opel data.** On PSA-based cars (Opel Crossland X and Grandland X
  included) the engine computer also gives battery charge, current and temperature, odometer, oil change
  distances and, on diesels, particulate filter soot, regenerations, filter life and AdBlue range.
  Read-only, over a normal ELM327 adapter, when the car's make is one of these (chosen in the garage or
  read from the VIN). They are shown only if the same computer's coolant temperature or engine speed matches
  the standard reading. The other computers (body, ABS, airbag) are often on pins a normal ELM327 does
  not reach. Tested with the simulator, not yet in a car. On these cars about 1,300 more trouble codes name the part
  involved (when engines differ, the app lists each possible part), so the filter additive (Eolys), AdBlue and the particulate filter are told apart. The
  app also asks the engine computer for its own fault list, because the standard reading may leave out maker
  codes such as P1435.
- **Share the OBD log.** The car's raw answers stay in a log on the phone (512 KB at most); a button in the OBD
  settings shows it and sends it to the app you choose. VIN, plate, position, adapter name and address are left out.
- **OBD alerts while driving.** A strip over any app in OpenBoxAuto, with an optional chime in the
  car speakers, for high engine temperature, low or high voltage (with separate limits for engine
  on and off), low fuel, a new trouble code or the engine light coming on. A value must stay past
  its limit for a while, and an alert does not repeat until the value is back to normal (only high
  temperature reminds you every 5 minutes). Limits can be changed and each alert switched off; the
  gauges use the same limits for their colours. It shows the value the car reports, not a
  diagnosis. A tap opens the OBD dashboard. If another Android Auto app is in front, the chime
  plays at once and the strip shows when you come back. Tested with the simulator, not yet in a car.
- **Trip alerts.** On the same strip, after engine faults and speed cameras: *possible ice* when the
  outside temperature is 3 °C (37 °F) or less (adjustable), from the car's sensor or, if it has none, from
  recent weather, and the strip says which; *hot phone* when Android starts slowing it down (animated
  backgrounds pause until it cools, your settings stay as they are); and a *break reminder* after two
  hours of driving, reset by a stop of at least 15 minutes. It is a timer, it does not detect
  tiredness. Each has its own switch. Spoken, with a chime or silent; they wait for the
  navigation voice and for the end of a phone call. No OBD adapter needed. Not yet tested in a car.
  While the car is connected the weather stays fresh whatever app is on screen (about every 15 minutes,
  sooner if you have travelled far); weather older than half an hour is marked and never triggers an alert.
  *Weather along the route* (off by default): with a destination started from OpenBoxAuto and Google Maps
  navigating, it says whether heavy rain, snow or ice risk is forecast ahead and in about how long; one alert
  each, repeated only if it gets worse, plus a line in the full-screen weather. Maps does not share the route,
  so this is an estimate on up to 10 points of the straight line, timed from the arrival time; it stays silent
  when the road can be far from that line, over the sea, and about snow and ice on high mountains. While
  it is on, those points go to Open-Meteo rounded to about 10 km, and the destination address goes once
  per trip to Android's address service (Google). It does not work with Waze, which does not publish time and
  distance. Tested with fake trips, not yet on a real one.
- **OBD diagnosis.** On the second page of the OBD dashboard, with the car stopped: stored, pending
  and permanent codes, the values saved when the fault occurred (freeze frame), which emissions
  checks are done (petrol and diesel), and the control unit's self-tests with value, limits and
  result (mode 06, CAN only). "This car does not offer this reading" is kept apart from "no
  codes", and manufacturer-specific tests are shown by number, without guessing. All read-only;
  it does not tell whether a roadworthiness test will be passed. While driving, only the engine
  light and the stored codes are shown.
- **All the control units.** With the car stopped, a button asks every control unit (ABS, airbag, steering, dashboard,
  body...) for its faults, with the kind of fault, whether it is there now, and the part number. Read-only: it never opens a
  diagnostic session, and does not clear those faults. Units on other pins or behind a gateway do not answer. Tested with the
  simulator, not yet in a car.
- **Electric cars.** Charge, health, voltage, current, power, temperatures and cell voltages of the traction battery on about 300
  model names of 50 makes, electric and hybrid, plus a table for each whole make, chosen by make and model in the garage, even when the car gives no standard OBD values. When the name also belongs to a petrol
  car, the battery is shown only if it answers with at least 100 V. Compared with answers recorded on real cars by OBDb, not yet tried in
  a car; Smart, Xpeng, Zeekr, Lynk & Co, Ora, KGM, Maxus, Leapmotor and Fisker come only from other projects' reports. Geely EM-i hybrids and EX5 included (from [geely-ex5-obd-mqtt-gateway](https://github.com/aciseau/geely-ex5-obd-mqtt-gateway)
  and [ex-30-driver-display](https://github.com/ifmeidan/ex-30-driver-display), MIT); on the hybrids nobody has checked them yet.
- **Fault history.** For each car and each trouble code: when the app first and last saw it, whether it came back,
  its kind (stored, pending, permanent, PSA computer), the mileage if known, and what happened after the app
  cleared it. A failed or incomplete reading never counts as "fault gone", and the dates are those of the
  readings, not of the fault. Kept on the phone and in the backup, without plate or VIN. Tested with the
  simulator, not yet in a car.
- **Report for the mechanic.** An A4 PDF to share or print: car, mileage, what was read and when, present and past
  faults with their history, values saved with the fault, battery and emissions checks. You see it before you
  send it. What was not read is marked as not read, and it says that a code names the part, not the cause. Plate and
  VIN only if you tick them, off every time. Tested with the simulator, not yet in a car.
- **Battery over time.** For each car, the resting and charging voltage at every start, day by day,
  with a cautious note when the resting voltage keeps falling (not a diagnosis). The resting voltage
  can only be read if the phone connects before the engine starts; the true minimum while cranking
  cannot be measured at about one reading per second, so it is never shown as such.
- **OBD tools.** Every standard value the car offers; distances in km or miles, pressures in kPa or psi; USB cables as well as
  Bluetooth and Wi-Fi; a live chart of up to six values; an alert on any other value past the limits you choose; the
  dashboard mirrored for the windscreen at night; a read-only terminal. For each recorded trip: distance, times, fuel, cost, and
  playback on the dashboard. A recording started by hand goes on with the screen off, and trips move to and from
  [OpenCarScan](https://github.com/jeko1975/OpenCarScan) on a phone or PC (`.ocs`). Tried with the simulator, not yet in a car.
- **OBD recordings.** Started by hand or on every trip: values with their time, a scrolling chart with
  up to four values, new trouble codes on the timeline, CSV export and a 0-100 km/h time with its
  error, worked out afterwards. The oldest recordings are deleted at a size limit unless marked
  "keep". Tested with the simulator, not yet in a car.
- **Fuel card.** From the same OBD adapter: consumption now and trip average (l/100 km, km/l or
  mpg), fuel used, range and trip cost, in three styles (numbers, live bar, trip chart). It uses
  the fuel rate if the car gives it, otherwise the air flow, otherwise manifold pressure, RPM and
  air temperature with the engine displacement from the garage. Reset the trip
  with *Configure* on the card; the range needs the tank capacity in the garage. In Italy, France and Spain the
  price comes by itself from the governments' open data (median price within 10 km, self-service in Italy,
  with its date on the card); a price you type in always wins, and elsewhere it is the only way.
  Whole national files are downloaded and distances are worked out on the phone: your
  location is never sent. Sources: MIMIT (Italian Ministry of Enterprises), IODL 2.0 licence;
  [prix-carburants.gouv.fr](https://www.prix-carburants.gouv.fr/rubrique/opendata/), Licence Ouverte 2.0; Spain: "Origen de los
  datos: Ministerio para la Transición Ecológica y el Reto Demográfico".
- **Celsius or Fahrenheit.** *Temperature* in the phone settings (also under *OBD adapter* and in *Configure* on
  the Fuel card): automatic, °C or °F, for weather, OBD values, gauges, alerts and their limits, the mechanic's
  report and the voice. Automatic follows Android's regional preferences (Android 14 and later), otherwise the
  phone's country, not its language. Saved data, recordings and CSV files stay in Celsius.
- **Fuel log.** For each car in the garage, write down fill-ups (two of volume, price and total are enough) and get
  the real consumption from one full tank to the next, spending by month and year and cost per km or mile. Partial
  fill-ups are added to the next full tank; a missing one, an odometer going backwards or an unbelievable figure is
  flagged and left out of the averages. It is compared with the OBD estimate and, after three stretches between full tanks, can correct
  the Fuel card if you turn that on. An optional question (off by default) asks if you refuelled when the OBD fuel level
  has gone up a lot between two drives. CSV export, included in the backup; where you refuelled is not saved.
- **Fuel stations card (Italy, France and Spain, off by default).** The 3 to 5 cheapest stations nearby for the
  fuel of your car, with price, brand, self-service or attended, date of the price and distance as
  the crow flies. Sort by price or distance, choose the radius, tap one to navigate there with
  Google Maps or Waze. Prices older than 8 days are marked. In France and Spain the data do not say
  self-service or attended, so the card shows the fuel's name at the pump instead; France does not publish brands, so you see the
  address. You choose the petrol: 95 with or without E10, or 98. The country follows the phone's network. Germany is
  left out: its open price service forbids requests the user did not start and filtered results. It uses the same daily download as the
  Fuel card, filtered on the phone. With the card on, the low-fuel alert leads to the nearest
  station that is not expensive. With a plug-in hybrid in the garage it also lists the nearest charging stations, and with an electric
  car only those: AC or DC, power and price per kWh **where OpenStreetMap has them**. OpenStreetMap has the price of about 1 station in 100, so in Italy
  the card otherwise shows the operator's list price, marked with "~" and "list price": more than half of the stations have one. The lists are read daily from the
  operators' sites; the price shown before charging is the one that counts. The country's list ([data/chargers](data/chargers/README.md)) is refreshed monthly and searched on the phone.
- **Garage.** Your cars with number plate, make and model (searchable lists), year, VIN, OBD
  adapter, fuel, tank and displacement, and due dates (road tax, insurance, roadworthiness test, service). Due dates within
  30 days are shown in the garage and on the main page, and a phone notification reminds you
  30, 7 and 1 day before, on the day and once overdue. Maintenance items (service, oil, filters, tyres,
  belt, your own) can count distance, months or whichever comes first, from the odometer read from the car
  (PSA models, or PID A6 where supported; not tried in a car yet), typed in or estimated from the trip log.
  Switch the car in use with a tap, or
  automatically when the OBD adapter reads another car's VIN.
  Optionally, each car keeps its own **screen** (cards, order, sizes, styles, background, zoom, dock, favourite apps
  and stations): it changes with the car, without closing the apps, and can be copied from one car to another. Off by default.
- **Full-screen weather.** A landscape weather screen for the car (current conditions, hourly
  and 7-day forecast, rain, wind, air quality), with animated sky and weather icons and data
  from Open-Meteo.
- **App grid.** All your apps with categories and favourites.
- **Side rail.** A pull-out rail for split, apps/widgets, edit mode and voice commands.
- **Back at the top.** Inside an app, the Android Auto button in the top-right corner
  becomes a **Back arrow** and sends Back to the app of the active pane; on the dashboard and
  the app grid it is Apps/Widgets again.
- **Voice commands.** "Open YouTube", "split", "widgets"... in all supported languages, and also:
  - radio: "play BBC Radio 1", "turn on / stop the radio", "next station". Your favorites come first, then the lists of the
    countries you picked. When several stations fit, it reads out their names instead of guessing;
  - directions: "take me home", "go to work", or the name of your Favorite ("go home" opens the home screen);
  - fuel: "cheapest gas station", "nearest gas station" (Italy, France and Spain, with the Fuel stations card on) says name and price
    and starts the navigation;
  - parking: "where did I park". The spot is saved by itself when the car disconnects.

  The full list is on the phone, under Voice. Anything else goes to the assistant. What you say is not written to the log. These new
  commands were tried on a phone with the car simulator by typing the phrases: not yet in a car or with a real voice.
- **Message alerts.** When a message arrives on the phone (WhatsApp, Telegram, Messages,
  Signal...), a strip at the top of the car screen shows the app, the sender and the first words
  for a few seconds; tap it to open the app. While driving it shows only app and sender. It can
  be switched off, and you choose which apps alert.
- **Read and reply by voice.** The strip has a **Read** button that reads the message aloud and, when the app's
  notification allows it, a **Reply** button: dictate, or tap one of three ready replies you can edit.
  OpenBoxAuto reads the reply back and sends it only after a clear "yes" or a tap on Send; silence, errors
  or anything not understood send nothing. Optional: read messages on arrival, or say only who is writing.
  It waits for the navigator and stays quiet during calls. Dictation uses the phone's speech recognition (usually
  Google's), which may use the Internet. Names and texts are never saved.
- **Steering-wheel buttons for other apps (optional, off by default).** Android Auto sends the
  wheel's media buttons only to its own media apps. When this is on, OpenBoxAuto shows up as a
  media source with the title of whatever plays in a pane (YouTube, a browser, a radio app) and
  passes play, pause, next and previous on to it. Next/previous only work if that app supports
  them (YouTube ignores them for a single video).
- **Steering-wheel next/previous for panes and pages (optional, off by default).** In split
  screen they switch the active pane, in full screen the dashboard page; hold one to open or
  close split screen. Over a full-screen app, or when the dashboard fits on one page, they still
  change track, and play, pause and Android Auto's on-screen buttons always control the music.
  While this is on, Android Auto's media card shows OpenBoxAuto with the current track instead of
  the app that is playing. Needs notification access.
- **YouTube videos in full screen.** On wide car screens, and with *Large panes*, YouTube behaves as on a tablet and leaves the
  video next to the suggestions: the video you tap now goes to full screen by itself, also from the suggestions. Go back and
  it stays small until you choose another one. In split screen the video is already as wide as its pane; it goes to full
  screen when the pane gets wider («Full», or another ratio).
  On by default; «YouTube videos in full screen» in Settings turns it off.
- **Hide video while driving (optional).** Video apps **stay visible** while driving unless you turn off
  *Show video while driving* in the phone settings. With it off, they are covered above 10 km/h and
  the audio keeps playing. Please turn it off if you can see the screen while driving.
- **Backgrounds.** 25 drawn backgrounds in five categories (landscapes, sky and space, city and
  road, abstract, animated), plus gradients and your own photos from the gallery, any folder or
  the phone wallpaper. The five animated ones move slowly and stop when they are not visible.
  Portrait-only apps get the blurred background instead of black bars.
- **Automatic day and night.** At night the car screens fade to softer, warmer colours with no
  full whites. It follows the car (headlights, light sensor or the Android Auto setting) or
  sunrise and sunset at your location, or stays always day or always night. Apps in the panes
  keep their own night theme.
- **The phone's own screen.** Its panel can be switched off, by hand or whenever the car connects,
  while the apps in the car keep running. Or you can open the phone dashboard, or a black standby
  page.
- **No helper apps.** The privileged part (virtual displays, touches) runs in OpenBoxAuto's own
  process with the shell user's permissions, the same a computer gets over USB debugging.
  OpenBoxAuto starts it by itself through the phone's **Wireless debugging**: you pair it once
  by typing the pairing code into a notification, and after every phone restart it starts the
  service again on its own as soon as the phone is on Wi-Fi. No Shizuku, no computer.
- **Service watch.** After the phone restarts, and when the car connects, OpenBoxAuto checks
  that its service is running and starts it; if it can't (no Wi-Fi, for example), a
  notification opens a step-by-step guide.
- **Copy your configuration.** Export all settings (cards and layout, styles, backgrounds and
  theme, destinations, favourites, auto start...) to a .zip file, share it and import it on
  another phone or after reinstalling. Before anything changes, a summary lists the apps that
  are missing, the Android widgets to add again and the permissions to grant. Number plates and
  VINs are never in the file, and you can leave out your destination addresses.
- **Automatic backup (optional, off by default).** The same file, saved by itself every day, week or month in a
  folder you choose, only when something has changed and never while the car is connected. Before you switch it on you see what goes
  in and can change it. The app uploads nothing: if the folder belongs to a cloud app, that app does. The file is
  not encrypted. The last 5 copies are kept; only copies made by this installation are ever removed, after the new one has been read
  back. If it fails, the setup page says so. After reinstalling, *Restore from an automatic copy* finds the
  latest one, also from the guided setup. Tried on one Android 11 phone with a folder in its own
  storage: choosing the folder, copying, removing old copies, a missing folder, listing the copies. In 0.33.0 copies were not
  made by themselves, only when you switched it on or tapped *Do it now*: **fixed in 0.33.1**. Not tried yet: a full restore from an automatic copy, cloud folders, SD cards and a real reinstall.
- **Languages.** English, Italian, French, German and Spanish, following the system language
  (English otherwise). On Android 13+ you can also pick the app language in Settings.
- **Guided setup.** On first launch the phone app walks you through the Wireless debugging
  pairing, Android Auto's developer mode, permissions and the recommended developer options, one step per screen, with
  a green tick for what it can check and a button to the right setting. Skip it any time and
  reopen it from Diagnostics.
- **Card profiles.** A step of the guided setup asks what you want to see in the car: *Essential* (time,
  weather, music, navigation, favourites), *Travel* (plus speed, trip, radio, parking and travel alerts),
  *Car and OBD* (plus car data and fuel use) or *I'll choose*. Each one lists its cards, alerts and
  permissions, with a preview. Later you find them under *Card profile* in the setup: you see what changes
  before you confirm, and you can undo it.
- **Unexpected closures.** When the app or its service closes by itself (an error, a freeze, the system
  short of memory), a readable log stays on the phone under *Diagnostics → Unexpected closures*. Nothing
  is sent: you read it, share it or delete it. Addresses, places, Wi-Fi, Bluetooth, plate, VIN and
  notification texts are left out. Android 11 or later; on Android 10 only errors are recorded.
- **Update check (optional, off by default).** Switch it on under *Diagnostics*. At most once a day, when
  you open the app, it looks for a newer version in the GitHub Releases and offers to open its page;
  it never downloads or installs anything by itself.

## Requirements

- Android 11 or later, with the developer options on. Tested on Android 11 (Realme X2 Pro) and,
  on the Desktop Head Unit, on Android 17 (Pixel 7).
- A Wi-Fi network to pair and to start the service after a phone restart: any network will do,
  even another phone's hotspot, and no internet is needed. Once started, the service keeps
  running without Wi-Fi until the next restart. The first time on each Wi-Fi network (each
  access point) Android asks whether to allow Wireless debugging there: tick **Always allow on
  this network** and tap **Allow**, or the question comes back after every restart.
- Android 10 has no Wireless debugging: there the service is started from a computer with one
  adb command (shown in the app), after every restart.
- Android Auto with developer mode and **Unknown sources** enabled (the app is not on the Play
  Store; that option may not be enough, see [Install](#install)).

## Setup

1. **Android Auto developer mode:** Android Auto settings → tap **Version** ten times →
   ⋮ menu → Developer settings → enable **Unknown sources**.
2. **Install the APK** from the Releases (see [Install](#install)).
3. **Pair with Wireless debugging (once):** in OpenBoxAuto tap **Pair**. A notification appears
   and the developer options open: turn on **Wireless debugging**, open it, choose **Pair
   device with pairing code**, then pull down the notification shade and type the 6-digit code
   into OpenBoxAuto's notification. OpenBoxAuto pairs, starts its service and gives itself the
   permission to turn Wireless debugging back on after a restart. On Realme/ColorOS first enable
   *Disable permission monitoring* in the developer options, and allow OpenBoxAuto's *Auto
   launch* so it can restart the service after a phone restart.

   <img src="docs/demo/openboxauto-pairing.webp" width="720" alt="Pairing step by step: Fix, Pair, Wireless debugging, Pair device with pairing code, the 6-digit code typed into OpenBoxAuto's notification, service ready">
   <br><sub>Step by step on a Pixel 7: <a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-pairing.mp4">download the video</a> (MP4, 35 s, no sound, 4 MB). Made from real screens; other notifications and network names are removed.</sub>

4. **Recommended developer options:** *Stay awake while charging* (up to Android 12, Android pauses
   the apps on the car display when the phone screen is off) and *Force activities to be resizable* (apps adapt
   when you resize a split-screen pane).
5. Connect the car (or the Desktop Head Unit) and open **OpenBoxAuto** from the Android Auto
   launcher.

On first launch the app's guided setup walks you through these steps; afterwards the setup
screen lists anything still missing under *To fix*.

## Build

Standard Android/Gradle project (Kotlin, Car App Library 1.4).

```powershell
.\build.ps1
```

`build.ps1` keeps the SDK, Gradle cache and debug key on `E:\Android`; adapt the paths at the
top of the script, or run `gradle assembleDebug` (Gradle 8.14.9, JDK 17+) with your own SDK. The
APK ends up in `app\build\outputs\apk\debug\app-debug.apk`.

GitHub Actions builds a debug APK on every push to `main` that changes more than documentation
(downloadable from the run's artifacts) and, for every `v*` tag, a signed release published in GitHub Releases, with the notes in `docs/releases/<version>.md`. The release
key is read only from the repository secrets (`OPENBOX_KEYSTORE_BASE64`,
`OPENBOX_KEYSTORE_PASSWORD`, `OPENBOX_KEY_ALIAS`, `OPENBOX_KEY_PASSWORD`); without them the
release workflow stops with an error instead of signing with a debug key. Step-by-step setup (in
Italian) in [README.it.md](README.it.md#pubblicare-github-actions).

## Try it without a car

Google's Desktop Head Unit (SDK package `extras;google;auto`) emulates the car screen on a PC:
in Android Auto's developer menu choose **Start head unit server**, then

```powershell
adb forward tcp:5277 tcp:5277
```

and start `desktop-head-unit.exe` from `extras\google\auto` in its own window.

## Known limitations

- **No DRM video without root.** Without root the service runs as the shell user: apps that
  protect their window (Netflix, Prime Video, Disney+) show black: the menus appear, the
  video turns black as soon as it starts (seen in a real car too).
- **Another phone's screen:** protected windows (Netflix, banking apps) come out black and some apps refuse to share their
  sound: Android decides. Android asks for consent at every start. On the iPhone only screen mirroring is supported, not sending
  a single video or music with AirPlay. AirPlay is not an Apple-certified implementation: an iOS update may break it. Wireless Android Auto
  already uses the Wi-Fi of the phone in the car: with the hotspot the two may get in each other's way, so prefer the cable.
- **The service needs Wi-Fi to start.** Android only runs Wireless debugging while the phone is
  on a Wi-Fi network, turns it off at every restart and when the phone leaves Wi-Fi. The
  service itself survives that, but after a restart it can only start again once the phone
  joins a Wi-Fi network (OpenBoxAuto does it by itself and tells you if it can't). Without root
  there is no other way to get the shell user's permissions.
- **Android forgets the pairing after 7 days**, even if OpenBoxAuto uses it: the service keeps running, but after a
  phone restart or an app update you have to pair again. The guided setup offers *Pairing that doesn't expire* (developer
  option *Disable adb authorization timeout*): it also keeps the computers you allowed for debugging.
- **Portrait-only apps** stay portrait, with side bands. On Android 16 and later the *Large
  panes* setting lowers the pane density until its short side reaches 600 dp, where Android
  ignores portrait locks: those apps then fill the pane in landscape, but everything looks a
  third smaller.
- Some apps (eWeLink, for one) measure the screen only when they start: opened in a car pane
  and then on the phone, they keep the car's layout (huge, cut-off elements) until they are
  closed and reopened. Pick them under *Restart when back on the phone*: OpenBoxAuto then
  restarts them as soon as they move to the phone, and closes them when the car disconnects.
- Waze does not share its turn-by-turn instructions with other apps: with Waze the navigation
  card only says that Waze is open, and a tap brings it back.
- The next turn on the instrument cluster is tested on the Desktop Head Unit only. There, Android
  Auto accepts it, Maps keeps navigating, and the DHU's cluster window shows the turn type, street,
  distance and arrival time as text, without the arrow. What a real car's cluster or head-up
  display shows is still to be checked.
- The navigation template requires an Android Auto action strip: it appears on tap at the top
  right and hides by itself.
- **Wi-Fi OBD adapters** have been tested with a simulated adapter only, not a real one yet. The
  phone has to join the adapter's own Wi-Fi, which usually has no internet; only the OBD connection
  uses it. Wireless Android Auto needs Wi-Fi too and a phone usually stays on one network at a
  time, so plan on Android Auto over the cable. OpenBoxAuto's service needs an already trusted
  Wi-Fi to start: start it before joining the adapter. None of these combinations has been tried.
- The OBD card and the K.I.T.T. dashboard have been used in a real car with a Bluetooth
  LE adapter; the functions behind the K.I.T.T. buttons (new in 0.22.0) and the full diagnosis (pending and permanent codes, saved fault data, emissions checks,
  self-tests) have been tested with the built-in simulator only.
- The fuel card's figures are estimates, tested with the built-in simulator only, not yet in a car. On a diesel that
  gives neither the fuel rate nor lambda, consumption from the air flow reads higher than real.
- The fuel log's question after refuelling and its correction of the OBD estimate have been tried with the simulator and made-up
  data only. Bi-fuel cars: stretches with different fuels are not worked out.
- **Android 17:** if OpenBoxAuto's process is killed while it is projecting (force stop, an
  APK update, a crash), Android Auto hands the restarted app the same car surface, still
  attached to the dead process, and never detaches it. A virtual display on that surface made
  SurfaceFlinger abort ("You can't generate an SkSurface for a read-only texture") and the
  phone's interface restart. OpenBoxAuto now checks the surface with EGL first and detaches the
  dead producer itself (`car/SurfaceProbe.kt`); tested on a Pixel 7: no crash, the dashboard
  comes back in about 2 s. If detaching ever fails the car screen just freezes on the last
  frame: switch to another Android Auto app and back to get a fresh surface.
- Android Auto updates can change behaviour; this approach is not allowed on the Play Store.
- Not a replacement for paying attention to the road: use it with care and follow local laws.

## OBD disclaimer

**By using OpenBoxAuto's OBD functions, you accept that you do so entirely at your own risk.**

- **No warranty.** OpenBoxAuto is a free hobby project, provided "as is". Values, trouble codes, descriptions and alerts can be wrong, late, incomplete or missing. The app is not a professional diagnostic tool and has been tried on very few real cars.
- **No liability.** To the fullest extent permitted by law, the authors and contributors are not liable for any damage or cost arising from the use of the app, from being unable to use it, or from trusting what it shows. This includes damage to the car, its control units, battery, alarm or adapter, to the phone or PC, breakdowns, repairs, loss of data or warranty, fines, accidents, and harm to people or property.
- **Your car, your adapter.** The app talks to the car's control units through an adapter we neither make nor check. Some cars react badly even to read requests. If anything unusual happens (warning lights, horn, alarm, odd behaviour), unplug the adapter at once. Don't leave it plugged in with the car parked: it can drain the battery.
- **Clearing trouble codes** erases data a mechanic may need and resets the emission readiness checks. It does not repair the fault. Don't clear codes without knowing the cause.
- **On the road.** Never operate the app while driving, and follow the law of your country. Never rely on it for safety: the car's own instruments and warning lights always come first.
- **Before repairing or replacing anything**, have the car checked by a qualified mechanic.

If you don't accept this, don't use the OBD functions. These terms add to sections 15 and 16 of the [GPL-3.0 licence](LICENSE), and do not limit rights or liability that the law does not allow to be excluded.

## Credits

Built from scratch, with ideas from [AnyAuto](https://github.com/GitMag/AnyAuto) (Android Auto
surface), [scrcpy](https://github.com/Genymobile/scrcpy) (virtual displays and input),
[Shizuku](https://github.com/RikkaApps/Shizuku) (starting a shell-user process through Wireless
debugging; OpenBoxAuto's own Kotlin implementation of adb's pairing protocol and of BoringSSL's
SPAKE2, no code copied),
[UnknownAuto](https://github.com/GitMag/UnknownAuto/wiki) and
[DiLink-Auto](https://github.com/andersonlucasg3/dilink-auto-android). Weather data by
[Open-Meteo](https://open-meteo.com/). PSA data identifiers and the electric cars' battery data (`ev.txt`) from [OBDb](https://github.com/OBDb)
([CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)), control unit addresses checked against [Caruspex](https://github.com/SenseiIssei/Caruspex) (MIT), other electric car data from the [WiCAN](https://github.com/meatpiHQ/wican-fw) vehicle profiles (GPL-3.0) and from facts published by the authors of LeapBat-SOH and esp32-obd2-phev, the PSA addresses cross-checked with [CarScannerPSAConfigs](https://github.com/kt819a/CarScannerPSAConfigs); addresses and trouble codes from
[arduino-psa-diag](https://github.com/ludwig-v/arduino-psa-diag). Standard and manufacturer trouble codes from
[dtc-database](https://github.com/Wal33D/dtc-database), the powertrain ones checked against
[OBDIICodes](https://github.com/fabiovila/OBDIICodes) (both MIT,
[notice](app/src/main/resources/dev/openboxauto/obd/NOTICE-dtc.txt)). Speed camera and charging station data © [OpenStreetMap](https://www.openstreetmap.org/copyright)
contributors, [ODbL](https://opendatacommons.org/licenses/odbl/1-0/) (see [data/speedcams](data/speedcams/README.md) and [data/chargers](data/chargers/README.md)). The YouTube receiver follows the protocol
described by [yt-cast-receiver](https://github.com/patrickkfkan/yt-cast-receiver) (MIT). YouTube is a trademark of Google LLC;
this project is not affiliated with Google. The AirPlay receiver is built from
[UxPlay](https://github.com/FDH2/UxPlay) and [android-airplay-server](https://github.com/jqssun/android-airplay-server) (GPL-3.0),
[libplist](https://github.com/libimobiledevice/libplist) (LGPL-2.1+), llhttp (MIT) and [OpenSSL](https://www.openssl.org) (Apache-2.0):
versions, changes and licences in [app/src/main/cpp](app/src/main/cpp/README.md).
The radio plays with [Media3 ExoPlayer](https://github.com/androidx/media) (Apache-2.0), with stations from
[Radio Browser](https://www.radio-browser.info) (public domain); names and logos belong to the stations.
AirPlay, iPhone and iPad are trademarks of Apple
Inc.; this project is not affiliated with Apple. On Android 11 the pairing uses
[HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0) to read the
TLS keying material from the system's Conscrypt: that call only became public in Android 12.

The detailed development notes (in Italian) are in [README.it.md](README.it.md).

## License

[GPL-3.0](LICENSE): you can use, modify and redistribute it; if you distribute a modified
version, its source code must be released under the same license.
