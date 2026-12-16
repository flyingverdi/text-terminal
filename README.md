# text-terminal

A terminal-style, text-only home screen for Android 16 on the Unihertz Jelly Star.
Apps are listed alphabetically as text, using the [Gotham](https://terminalcolors.com/themes/gotham/default/) colour scheme,
with a command prompt and a set of side apps for poking at the phone's radios and sensors.
Made for the Jelly Star's 3" screen (lines are kept to 22 characters), but it runs on any Android 13+ phone.

```
[11:07 PM] 12/09/2026
# 42 apps
> Calculator
> Camera
> Clock
> cam_
```

## Features

- Alphabetical app list (locale-aware, case-insensitive), updated live when apps are installed or removed. The launcher's side apps are listed too; they can't be `rm`ed, since that would remove the launcher.
- Tap to open an app, long-press for its App info page.
- Type at the `>` prompt (blinking block cursor) to filter; Enter opens the top match. Pressing Home clears the prompt.
- 12-hour clock with AM/PM and mm/dd/yyyy date, and two weather lines.
- Commands at the prompt: flashlight, volume, timers, alarms, a stopwatch, a calculator, an IR remote and more (see below).

Side apps, each also in the app list and opened by its command:

| App | Command | What it shows |
| --- | --- | --- |
| Signal Viewer | `sigview` | Cell towers, GNSS satellites, Wi-Fi and Bluetooth, with charts and a walk/drive log |
| Sensor Viewer | `sensors` | Motion and environment sensors, compass and bubble level |
| System Monitor | `sysmon` | CPU, memory, storage, temperatures and battery |
| Audio Scope | `scope` | Microphone sound level meter and spectrum analyser |
| BLE Scanner | `blescan` | Nearby Bluetooth LE devices and a tracker detector |
| NFC Reader | `nfcview` | A tapped card or tag's type, ID and data |
| Network Tools | `nettools` | Ping, traceroute, DNS, public IP and a LAN scan |
| Sky and Time | `sky` | Sun, Moon, planet map, coming sky events, ISS passes and GPS clock accuracy |
| Radar | `radar` | Aircraft overhead from public ADS-B feeds |
| ATC | `atc` | Nearby airports, frequencies and METAR/TAF |
| IR Remote | `ir` | TV and receiver remotes through the IR blaster |

## Weather

Three lines at the top of the app list (they scroll away with it, like the app count), e.g.

```
☁ 34°F pt cloudy rh62%
☂ 40% .02in 8mph NE
feels 29°F uv0 aqi42
```

Sky symbol, temperature, conditions and humidity; then today's chance of
precipitation (☂ rain, ❄ snow, both for a mix) and amount, and the wind speed and the direction it comes from;
then the feels-like temperature, UV index and air quality index (US AQI with imperial units,
European AQI otherwise), with UV and AQI coloured green to magenta by how bad they are.
`weather` prints the details, `weather refresh` fetches now.

- Data: [Open-Meteo](https://open-meteo.com) forecast and air quality APIs, free with no API key or account.
- Location: approximate only, from cell/Wi-Fi. Android asks once, when you tap
  "weather: tap to allow".
- Refresh: at most every 30 minutes, only while the home screen is visible.
  Nothing runs in the background. The last result is kept across restarts.
- Units: °F/mph/in in the US, °C/km/h/mm elsewhere.

## Commands

Type at the `>` prompt. Anything that isn't a command filters the list, and Enter opens the top match.

| Command | What it does |
| --- | --- |
| `open <app>` | Open an app |
| `rm <app>` / `uninstall <app>` | Uninstall an app. Android shows its own confirmation; system apps are refused. |
| `info <app>` | Android's App info page |
| `add <name>` / `install <name>` | Searches the app store (Play Store, or whichever store handles store links) for new apps; `add` alone opens the store. Without a store, Play's website opens in the browser. |
| `flashlight [on\|off]` | Flashlight; no argument toggles |
| `volume [0-100]` | Media volume; no number shows the current level |
| `brightness [0-100]` | Screen brightness (turns adaptive brightness off). Asks once for "Modify system settings". |
| `silence [on\|off]` | Silent ringer. Asks once for Do Not Disturb access. |
| `vibrate [on\|off]` | Vibrate-only ringer; `off` goes back to normal |
| `timer 5m [label]` | Starts a countdown in the Clock app (`90s`, `1h30m`, `1:30` and plain minutes work too); `timer` alone shows your timers |
| `weather [refresh]` | Weather details; `refresh` fetches now |
| `alarm` | Shows the next alarm. `alarm 6:30am [weekdays\|mon,wed\|sat-sun] [label]` adds one in the Clock app; `alarm list` opens Clock to see or edit alarms; `alarm off [next\|7am\|label\|all]`; `alarm snooze`; `alarm help` |
| `sw [start\|stop\|lap\|reset]` | Stopwatch (also `stopwatch`). While it has time on it, a green line under the clock shows it. `sw` alone prints the time and laps. |
| `badges [settings]` | Red notification counts at the end of each app's line (only when the app has some). Needs notification access for the launcher once: `badges` opens that screen, or from a PC run `adb shell cmd notification allow_listener dev.textterminal.launcher/.NotificationCounter`. Only counts are read, never what the notifications say |
| `leds [settings]` | Shows the Jelly Star's rear LED settings; `leds settings` opens Unihertz's LED app to change them |
| `wallpaper [plain]` | Sets the lock screen to the launcher's divider and prompt and the home wallpaper to its background (see below); `plain` sets the plain background on both |
| `hack [target]` | Just for fun: a green-on-black "movie hacking" screen that types out fake scans, password cracking and decryption, then ACCESS GRANTED. Nothing real happens. Tap to skip to the end, tap again (or Back) to close. |
| `sigview [cell\|gps\|wifi\|bt]` | Opens Signal Viewer (also in the app list). Each radio starts with a summary (satellites used and seen per constellation with average and best C/N0, GNSS bands, cell counts by technology with a plain-words grade for the serving cell, Wi-Fi networks per band and the busiest channels, near and far Bluetooth devices), then a table with column headings and strength bars coloured red to green: cell towers (serving cell first, with band, PCI, channel, RSRP, RSRQ and SNR), GNSS satellites (constellation, band, elevation, azimuth, C/N0, `*` = used in the fix), Wi-Fi networks (RSSI, channel, band) and nearby Bluetooth LE devices. Charts: an ASCII sky plot of where the satellites are (letter per constellation, capitals used in the fix, same colours as the sys column) with the same compass ribbon as Radar above it and a magenta `*` on the horizon where the phone points, so you can turn the phone until the plot lines up with the sky, 10-minute sparklines of serving-cell and connected Wi-Fi strength, and a Wi-Fi channel map (crowding bar per 2.4 GHz channel, networks per non-DFS 5 GHz channel, quietest channel in each band). Extras: the serving LTE tower's site and sector, band frequency and timing-advance distance, the neighbour cells, recent handoffs; GPS speed, heading, vertical accuracy, time to first fix and whether L5 is heard. `[log]` under the tabs records a walk or drive: a CSV row every 5 s (position, speed, satellites, serving cell, Wi-Fi, Bluetooth counts) into Download/, kept going with the screen off by a notification you can stop it from. Asks for precise location and nearby-devices access the first time. The radios are only scanned while the screen is open or a log is recording. Tap the tabs to show one radio. Typing `signal` still opens the Signal app. |
| `sensors [lvl\|imu\|mag\|env]` | Opens Sensor Viewer (also in the app list): the phone's motion and environment sensors, live, with sparklines. `lvl`: a bubble and tube level with tilt angles; `imu`: accelerometer and gyroscope; `mag`: magnetometer and a compass heading; `env`: pressure, light and proximity, whichever the phone has. Needs no permissions; sensors are only read while the screen is open. |
| `nfcview` | Opens NFC Reader (also in the app list). Tap a card or tag on the back of the phone to see its chip type, ID, memory and NDEF records (links, text, Wi-Fi and contact cards). Bank cards show only the payment app's name, never the card number. Read-only: nothing is written to tags. Only reads while the screen is open. |
| `sysmon [cpu\|mem\|disk\|temp\|batt]` | Opens System Monitor (also in the app list), a `top`-style screen refreshed every second while open: phone model, Android version, chip and uptime; CPU clock per core with a history sparkline (true load when Android shares `/proc/stat`, which it usually hides from apps); RAM and zram use; free space on internal storage and any SD card; Android's thermal status and headroom, battery temperature and any thermal zones the phone lets apps read; battery level, charge state, current (mA, + while charging) and watts with a sparkline, time to full or to empty, voltage, health, charge cycles (Android 14+) and estimated capacity. Other apps' processes need root, so they aren't shown. Tap the tabs to show one part. |
| `scope` | Opens Audio Scope (also in the app list): a microphone sound level meter and spectrum analyser. The meter shows the level in dBA (or flat dBZ, tap `[dBA]`), a bar with a peak marker coloured green, yellow and red, min / average (Leq) / max since the last reset, the last 9 seconds as a ramp, and what the level is like in plain words. The spectrum shows 24 bars from 40 Hz to 16 kHz with falling peak markers, plus the loudest tone with its musical note (`tone 440 Hz  A4 +0c`). `[hold]` freezes the screen, `[reset]` clears the statistics, `[-]` `[+]` adjust the calibration (dB SPL is estimated as dBFS + 120 by default; set it against a known meter). Asks for microphone access the first time; the mic is only on while the screen is open and nothing is recorded. |
| `blescan [trackers]` | Opens BLE Scanner (also in the app list): nearby Bluetooth LE devices with signal strength, maker (from the advertised company id or service), what they are (AirPods, Fast Pair, iBeacon, Eddystone, heart rate strap and so on) and their advertised services. Tap a device for its address, rough distance, advert rate, services and raw advert bytes. The tracker detector lists Find My (AirTag), SmartTag, Tile, Find Hub and other tags, says whether a Find My tag is away from its owner, and warns when one not next to its owner has been with you for 10 minutes. It only scans while the screen is open, so keep it open to watch. `blescan trackers` opens on the tracker list. |
| `nettools [ip\|ping\|trace\|dns\|lan] [host]` | Opens Network Tools (also in the app list). `ip`: this network's address, gateway, DNS and IPv6, plus your public IP, ISP and rough location from ipinfo.io. `ping`: live replies with TTL, time bars coloured by latency, loss, min/avg/max and jitter (runs until you tap stop or leave). `trace`: traceroute hop by hop, with router names. `dns`: A, AAAA, CNAME, MX, NS and TXT records with TTLs, or the PTR name for an IP. `lan`: scans the Wi-Fi subnet (up to a /24) for devices, with names from the router and hints from open ports (http, ssh, smb, cast, printer, iphone). `nettools ping 1.1.1.1` opens straight on a result. |
| `sky [sun\|moon\|planets\|events\|iss\|clock]` | Opens Sky and Time (also in the app list), worked out on the phone from its location. **Sun:** up or down now with altitude and azimuth, civil dawn, sunrise, solar noon, sunset, dusk and day length with the change since yesterday. **Moon:** phase and % lit, age, next moonrise and moonset, and the dates of the next new, first quarter, full and last quarter. **Planets:** an ASCII map of the sky right now: the whole horizon across (south in the middle, or north in the southern hemisphere), altitude up in 15 degree bands, with a letter for the Sun (`@`), Moon (`C`) and each planet (`m` Mercury, `V` Venus, `M` Mars, `J` Jupiter, `S` Saturn, `U` Uranus, `N` Neptune), then a row per body, brightest first, with its altitude and direction, or when it next rises, and its magnitude (green: up in a dark sky). **Events:** the next six months of meteor shower peaks (rate, how much moonlight, and the best hour to look from here), solar and lunar eclipses for the next year (type, and whether and how much you will see from here), the Moon within 3° of a bright planet (next 45 days), two planets within 2°, oppositions, Mercury's and Venus's best evenings and mornings, and the solstices and equinoxes. All of it is worked out on the phone with no data connection: planets from mean orbital elements with the main perturbations (after Paul Schlyter's method, within a few arcminutes), eclipses from Meeus's *Astronomical Algorithms*, meteor showers from the International Meteor Organization's list. **ISS:** where it is over the Earth, its height and speed, where it is from you, and passes over 10 degrees for the next two days (day, rise time, length, highest elevation, direction; `*` = sunlit against a dark sky, so you can see it). Orbit data comes from CelesTrak and is kept for 6 hours; the passes are computed with SGP4. **Clock:** local, UTC and GPS time, and how far the phone's clock is from GPS time (from the GNSS chip's clock when it reports one, otherwise a GPS fix, good to about a second) and from Android's network time. Asks for precise location the first time; GPS only runs while the screen is open. |
| `atc [airport] [near\|freq\|wx]` | Opens ATC (also in the app list). **Near:** the 6 nearest towered airports and the 8 nearest untowered ones, with distance, direction and the tower (or CTAF) frequency; tap one to pick it. **Freq:** the picked airport's name, position and every published frequency in the order a flight uses them (ATIS, clearance, ground, tower, departure, approach, center), with a radio face showing the one you tap. **Wx:** its latest METAR decoded (flight category VFR/MVFR/IFR/LIFR in colour, wind, visibility, clouds, ceiling, weather in words, temperature, altimeter) and its TAF split by group, from NOAA's aviationweather.gov, refreshed every 5 minutes while showing. `atc ksfo`, `atc sfo` or `atc lhr` opens an airport by ICAO, IATA or FAA code. **Listen** opens the airport on LiveATC.net (its own player) or in the LiveATC app if installed: LiveATC's terms don't allow other apps to play or link to its streams, so audio isn't played inside the launcher. Airports and frequencies come from OurAirports (public domain), bundled with the app (`scripts/build-airports.py` rebuilds the list). Asks for location the first time; it only uses the last or one quick network fix, no GPS. |
| `radar [map\|list] [nm]` | Opens Radar (also in the app list): aircraft around you from the free public ADS-B feeds at adsb.lol (airplanes.live if that fails), asked every 5 s while the screen is open. A summary (how many in range, when last updated, the nearest, highest and fastest), any aircraft squawking 7500/7600/7700 or declaring an emergency in red, then an ASCII **map** (north up, you as `+` in the middle, dotted rings at the range and half of it, each aircraft as its list number coloured by height: grey on the ground, green under 10,000 ft, yellow under 25,000 ft, cyan above) and a **list**, nearest first: callsign, height (`35k`, `8.2k`, `gnd`) with `^` climbing or `v` descending, speed in knots, distance in nm and direction from you, then the airline (from the callsign's ICAO prefix, e.g. `UAL` = United) and the aircraft in words (`Boeing 737 MAX 8`), from tables built into the app so they work offline. Private flights show the aircraft and registration. Tap a flight for its type code, registration, track, exact height and climb rate, squawk, ICAO address, position and age. Aircraft move on smoothly between updates from their speed and track. Above the map, a compass ribbon from the phone's compass (true north, corrected for the local magnetic declination) shows the eight compass points with N in red, a `^` under the way the phone points with its heading, and `<N` or `N>` when north is off the strip, saying which way to turn; the map marks the same direction with a magenta `*` on its outer ring. Lie the phone flat (top of the phone) or hold it up (back camera). Says when the compass needs a figure-8 wave. Tap `<25nm>` to step the range through 5, 10, 25, 50, 100 and 250 nm (remembered); `radar 50` opens at 50 nm. Uses approximate location (no GPS) and only while open. |
| `games` | Lists the text-mode games `play` starts in Termux (see below). |
| `play <game>` | Starts a game in a new Termux session, installing it there the first time. `nethack`, `crawl`, `angband`, `brogue`, `moria` and `zork` also work on their own. |
| `ir [remote] [button]` | IR remote (also `remote`, and IR Remote in the app list, which runs `ir` and leaves `ir ` typed). `ir` shows whether the phone's IR blaster is ready and lists remotes; `ir lg` opens a full-screen remote (tap a button to send, hold to repeat); `ir lg power` sends one button. See below. |
| `icon [hide\|show <name>]` | Hides or shows status bar icons. `icon` lists the hidden ones; `icon hide alarm`, `icon show wifi` (several names at once work); `icon reset` goes back to the phone's default; `icon names` lists slot names. Needs a one-time grant from a computer, see below. |
| `calc <sum>` | Calculator. `calc 2+3*4` prints `= 14`; a bare sum such as `12*4` or `(3+4)/2` works too, and `= <sum>` does the same. While you type a sum, its answer shows in green in place of the app count. `+ - * / ^`, `x` `×` `÷`, brackets (`2(3+4)` multiplies), `mod`, `%` as percent (`80*15%` is 12), `!` factorial, sqrt, cbrt, abs, round, floor, ceil, ln, log, log2, exp, sin, cos, tan, asin, acos, atan (in degrees), `pi`, `e`, and `ans` for the last answer (`ans*2`). `calc help` lists all this; `calc` alone still opens your Calculator app. |
| `settings` | Android settings |
| `about` | Version, licence and where the data comes from |
| `crash [clear]` | If the launcher or a side app crashed, shows when and where; `clear` forgets it. After a crash the home screen says so once. The log stays on the phone. |
| `clear` | Clear the output |
| `help` | List the commands |

`<app>` can be part of a name. If it matches several apps, nothing happens and the matches are listed.
Type a command and a space, then tap an app to run it on that app (for example `rm ` then tap Camera).

Command output clears itself so it never stays on the home screen: errors after 4 seconds (or as soon as you type),
other replies after 6 seconds plus about a second per extra line, up to 30 seconds for `help`. Typing keeps
non-error output up (the countdown restarts with each key), so help stays while you type a command.
The IR remote's status line and Signal Viewer's "saved" note after a log stops clear themselves too.

## Lock and home screen

`wallpaper` draws two wallpapers at the screen's size and sets them, replacing the current ones
(Android keeps no copy of the old wallpaper, so save it first if you want it back):

- **Lock screen:** the launcher's background with just its divider line and the yellow `>` prompt with
  its block cursor, at the launcher's own 15sp size, sitting just above the lock screen shortcuts.
- **Home screen:** the launcher's background colour. The launcher covers it, but it shows in app
  open/close animations and Android picks its system accent colours from it.

Android doesn't let a launcher draw on the lock screen itself; the clock, notifications and
shortcuts there are drawn by the system. To finish the look, turn on **Settings > Display > Dark theme**
so quick settings and notifications are dark too, and if the phone's wallpaper settings offer lock screen
clock styles, pick the thinnest one.

`./gradlew :core:test` writes previews of every wallpaper at the Jelly Star's 480×854 to
`core/build/wallpaper-preview/`.

## Status bar icons

`icon` edits Android's hidden list of status bar icons (the secure setting `icon_blacklist`, the same one System UI Tuner uses). Android only lets apps change it after a one-time grant over USB debugging:

```
adb shell pm grant dev.textterminal.launcher android.permission.WRITE_SECURE_SETTINGS
```

The grant lasts until the launcher is uninstalled. Names: `alarm`, `wifi`, `bt`, `mobile` (or `cell`), `airplane`, `dnd`, `location`, `hotspot`, `nfc`, `vpn`, `volume`, `headset`, `rotate`, `clock`, and any other slot name as typed. Some phones ignore the list for certain icons, such as the battery.

## IR remote

Uses Android's `ConsumerIrManager`, which drives the Jelly Star's IR blaster. Android can only send IR,
not receive it, so codes can't be learned from an old remote; they are typed in the format of
Flipper Zero's `.ir` files and IRDB (protocol, then address and command in hex):

```
ir add tv power nec 04 08        # NEC / NECext (LG, many others)
ir add tv vol+ samsung32 07 07   # Samsung
ir add tv mute sirc 01 14        # Sony (also sirc15, sirc20)
ir add tv input rc5 00 38        # Philips RC5 / RC5X
ir add amp on pronto 0000 006d … # any code as Pronto hex
ir add amp off raw 38000 9000 4500 560 …   # any code as on/off microseconds
ir show tv       # list a remote's codes
ir rm tv [button]
ir heli [a|b]    # fly a Syma S107G helicopter (see below)
```

Built in: Samsung, LG and Sony TV remotes (power, vol+/-, mute, ch+/-) from Flipper's universal TV
remote, plus `vizio` (Vizio TV, 38 buttons) and `pioneer` (Pioneer VSX-921 receiver, 56 buttons). Those two are
Flipper `.ir` files in `core/src/main/resources/dev/textterminal/core/ir/`, trimmed to the useful buttons with
short names by `scripts/trim-ir.py`. To add another, trim its `.ir` file the same way and list it in `IrRemotes.FILES`. Adding a button to one saves your own copy; `ir rm` on that copy brings the built-in back.
Remotes are saved on the phone. Nothing runs until a button is pressed.

`ir heli` is a controller for the Syma S107G toy helicopter. The left bar is the throttle (it stays
where you leave it), the right pad steers and springs back to centre, `[trim<]`/`[trim>]` fix a slow spin
and `[cut]` drops the throttle. The helicopter needs a steady stream, so while this screen is open it sends
one frame every 120 ms; leaving it stops the stream and the helicopter powers down. Use `ir heli b` if
the helicopter's channel switch is on B. The protocol is from hobbyists' reverse engineering
(header 2 ms, 32 bits: yaw, pitch, channel+throttle, trim).

## Power use

- The clock listens to the system's once-a-minute tick, and only while the home screen is visible.
- The app list is reloaded only when the system reports a package change. Nothing polls.
- Side apps only scan, listen or fetch while their screen is open. The one exception is Signal Viewer's log, which shows a notification while it runs.

## Layout

- `core/` is plain Kotlin with no Android code: the command parser (`Commands.kt`), and the parsing, maths and text layout for every side app. Its unit tests run in seconds on any machine.
- `app/` is the Android launcher (Jetpack Compose). Each side app is its own Activity, with a source class that reads the phone and a stateless screen that UI tests drive with fake data.

## Tests

```
./gradlew test                      # core unit tests
./gradlew lintDebug assembleDebug   # lint and build the debug APK
./gradlew assembleRelease           # release APK (signed if set up, see Releases)
./gradlew connectedDebugAndroidTest # UI tests, needs a device or emulator
```

CI runs these on every push and pull request.

## Install on the phone

Download the APK from [Releases](https://github.com/flyingverdi/text-terminal/releases), open it on the phone
(allow installing from your browser or file manager when asked), then press Home and choose **text-terminal**
as the default home app. Or install it from a computer with `adb install -r text-terminal-v1.0.0.apk`
(`-r` keeps your settings when updating).

A release APK can't be installed over a debug build you built yourself (they are signed with different keys):
uninstall the debug build first. That clears the launcher's saved data (IR remotes, stopwatch, Audio Scope
calibration), and the `icon` grant has to be given again.

## Games in Termux

`play <game>` runs a classic text-mode game in [Termux](https://termux.dev), the Linux terminal app. The launcher
only starts it: Termux installs the game with `pkg install` the first time (so the first run shows the
download), then runs it. Quitting the game ends the session; Back returns to the home screen.

| Game | Termux package | What it is |
| --- | --- | --- |
| `nethack` | nethack | The classic roguelike: find the Amulet of Yendor |
| `crawl` (`dcss`) | crawl | Dungeon Crawl Stone Soup, the console version |
| `angband` | angband | Dive 100 levels to kill Morgoth |
| `brogue` | brogue | Brogue CE, a tight 26-level roguelike |
| `moria` (`umoria`) | moria | Umoria, kill the Balrog |
| `zork` (`frotz`) | frotz | Frotz's `zgames` menu: Zork I-III, Hitchhiker's Guide, Adventure and more, downloaded on first pick |
| `kitten` | robotfindskitten | A zen simulation |
| `tetris` (`bastet`) | bastet | Tetris that picks the worst next piece |
| `snake` | nsnake | Snake |
| `invaders` | ninvaders | Space Invaders |
| `pacman` (`myman`) | myman | Pac-Man |
| `buggy` (`moon-buggy`) | moon-buggy | Drive a buggy over the Moon |
| `greed` | greed | Eat your way through a grid of digits |
| `2048` | 2048-c | Slide and merge tiles |
| `sudoku` (`nudoku`) | nudoku | Sudoku |
| `cards` (`solitaire`) | tty-solitaire | Klondike solitaire |

Only the six names in `games` before `kitten` run when typed on their own; the rest need `play`, so typing
`snake` or `solitaire` still finds those apps.

One-time setup on the phone:

1. Install Termux from [F-Droid](https://f-droid.org/packages/com.termux/) or its
   [GitHub releases](https://github.com/termux/termux-app/releases), not the Play Store (that build is old and
   can't install packages). `play` opens the F-Droid page when Termux is missing.
2. Open Termux once and let it finish setting up, then run:

   ```
   mkdir -p ~/.termux && echo "allow-external-apps=true" >> ~/.termux/termux.properties && termux-reload-settings
   ```

   Without it Termux refuses commands from other apps (it shows a notification saying so).
3. The first `play` asks to let the launcher "Run commands in Termux environment"; the game starts once you
   allow it. If you chose "don't ask again", the launcher's App info opens: Permissions, Additional
   permissions. Over adb: `adb shell pm grant dev.textterminal.launcher com.termux.permission.RUN_COMMAND`.

A tiled, touch-friendly NetHack also exists as its own Android app (NetHack by gurrhack, on F-Droid and
Play); `play nethack` uses the terminal version in Termux instead.

## Permissions

Each is asked for only when the feature that needs it is first used, unless noted.

| Permission | Used by |
| --- | --- |
| Approximate location | Weather, ATC, Radar |
| Precise location | Signal Viewer, BLE Scanner, Sky and Time (GPS only while open) |
| Nearby devices (Wi-Fi, Bluetooth scan) | Signal Viewer, BLE Scanner |
| Microphone | Audio Scope (nothing is recorded) |
| Notifications, location foreground service | Signal Viewer's walk/drive log |
| Modify system settings | `brightness` |
| Do Not Disturb access | `silence`, `vibrate` |
| Internet, network state, NFC, IR, set wallpaper, set alarm, delete packages | Granted at install |
| `WRITE_SECURE_SETTINGS` | `icon`, granted once over adb |
| Run commands in Termux environment | `play` games |

## Data sources and credits

The launcher has no account, ads or analytics, and sends nothing about you anywhere. Some features fetch
public data while their screen is open:

- Weather and air quality: [Open-Meteo](https://open-meteo.com), [CC BY 4.0](https://open-meteo.com/en/license). Free for non-commercial use.
- Aircraft: [adsb.lol](https://adsb.lol) and [airplanes.live](https://airplanes.live) (non-commercial use only).
- Airports and frequencies: [OurAirports](https://ourairports.com/data/), public domain, bundled with the app.
- METAR and TAF: [aviationweather.gov](https://aviationweather.gov) (NOAA).
- ISS orbit: [CelesTrak](https://celestrak.org).
- Planets, eclipses and meteor showers are computed on the phone, no service needed: planet positions after Paul Schlyter's [How to compute planetary positions](https://stjarnhimlen.se/comp/ppcomp.html), eclipses from Jean Meeus's *Astronomical Algorithms* (chapter 54), and shower peaks and rates from the [International Meteor Organization](https://www.imo.net/resources/calendar/)'s working list.
- Public IP and ISP: [ipinfo.io](https://ipinfo.io) (free tier, no key).
- ATC audio: [LiveATC.net](https://www.liveatc.net), opened in its own site or app; this app never plays its streams.
- Games: [Termux](https://termux.dev)'s packages, installed by Termux itself; `zork`'s story files come from the sites in Termux's `zgames` script.
- Built-in Vizio and Pioneer IR remotes: [Flipper-IRDB](https://github.com/UberGuidoZ/Flipper-IRDB), CC0.
- Colours: [Gotham](https://terminalcolors.com/themes/gotham/default/).

`about` on the phone lists these too. These services are free and run by volunteers or public bodies;
please keep to their terms if you build on this.

## Releases

Version numbers are in `app/build.gradle.kts` (`versionName`, and `versionCode`, which must go up every release).
Pushing a tag such as `v1.0.0` runs `.github/workflows/release.yml`, which builds a signed APK and attaches it to a
GitHub release. It needs four repository secrets: `KEYSTORE_BASE64` (the keystore file, base64 encoded),
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

To make a key once, and keep it and its passwords safe (losing it means users must uninstall to update):

```
keytool -genkeypair -v -keystore release.jks -alias text-terminal -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.jks     # paste the output into the KEYSTORE_BASE64 secret
```

To sign locally instead, create `keystore.properties` in the project root (it is git-ignored):

```
storeFile=/path/to/release.jks
storePassword=...
keyAlias=text-terminal
keyPassword=...
```

then run `./gradlew assembleRelease`. Without either, `assembleRelease` builds an unsigned APK.

## License

[MIT](LICENSE). Third-party data keeps its own terms, listed above.
