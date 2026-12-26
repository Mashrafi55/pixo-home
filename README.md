<p align="center"><img src="screens/show/logo.png" width="96" alt="Pixo Home logo"></p>

<h1 align="center">Pixo Home</h1>

<p align="center">A retro launcher for Android: a calm, minimalist home screen that looks like an old green LCD.</p>

<table>
<tr>
<td align="center"><img src="screens/show/green-hills.png" width="200" alt="Green, Hills, Blocks clock"><br>Green, Hills, Blocks clock</td>
<td align="center"><img src="screens/show/pink-sea.png" width="200" alt="Pink, Sea, LCD clock"><br>Pink, Sea, LCD clock</td>
<td align="center"><img src="screens/show/night-city.png" width="200" alt="Night, City, Dots clock"><br>Night, City, Dots clock</td>
<td align="center"><img src="screens/show/cream-village.png" width="200" alt="Cream, Village, Flip clock"><br>Cream, Village, Flip clock</td>
</tr>
<tr>
<td align="center"><img src="screens/show/paper-mountains.png" width="200" alt="Paper, Mountains, Hands clock"><br>Paper, Mountains, Hands clock</td>
<td align="center"><img src="screens/show/night-planet.png" width="200" alt="Night, Planet, Calendar layout"><br>Night, Planet, Calendar layout</td>
<td align="center"><img src="screens/show/green-forest.png" width="200" alt="Green, Forest, List layout"><br>Green, Forest, List layout</td>
<td align="center"><img src="screens/show/pink-rain.png" width="200" alt="Pink, Rain, Calendar layout"><br>Pink, Rain, Calendar layout</td>
</tr>
</table>

Six colours, five clocks, four fonts, three layouts and eleven pixel wallpapers, in any mix:

<table>
<tr>
<td align="center"><img src="screens/show/choose-apps.png" width="200" alt="All apps"><br>All apps</td>
<td align="center"><img src="screens/show/choose-clock.png" width="200" alt="Five clocks"><br>Five clocks</td>
<td align="center"><img src="screens/show/choose-icons.png" width="200" alt="Four icon styles"><br>Four icon styles</td>
<td align="center"><img src="screens/show/choose-wall.png" width="200" alt="Pixel wallpapers"><br>Pixel wallpapers</td>
</tr>
</table>

Make it yours:

<table>
<tr>
<td align="center"><img src="screens/show/move-apps.gif" width="240" alt="An app is held and dragged to another place"><br>Hold an app and drag it</td>
<td align="center"><img src="screens/show/edit-home.gif" width="240" alt="A block is held and dragged up in Edit home"><br>Move, add and remove blocks</td>
<td align="center"><img src="screens/show/flip-clock.gif" width="240" alt="The flip clock turns to the next minute"><br>The flip clock turns every minute</td>
</tr>
</table>

## Features

- Big clock, animated pixel weather, pixel icons made from your own apps
- Tap the weather for your phone's own weather app; hold it to change the place
- A small pixel cat: it yawns, watches a butterfly, plays with yarn and hides in a box as your steps go up, and walks while you walk. Tap it to make it happy, hold and drag it anywhere on home, and pick one animation, all, or a little story that joins them, or switch it off, in **Setup > Animations > Cat**. It stays without steps too
- Steps from Android's Health Connect, which counts all day by itself (Android 14 and newer, if you allow it), or from the phone's step sensor
- The distance you walked, small beside the steps: an estimate at 70 cm a step; switch it off in **Setup > Distance walked**
- One wallpaper everywhere: while Pixo Home is your default launcher, the phone's own wallpaper looks like home. Choose another launcher and the factory wallpaper comes back within about 15 minutes, or your own photo if you picked it in **Setup > Wallpaper**. Android lets no app save the wallpaper you had, so keep a copy of it
- **Pause app**: hold an app to pause it. It turns faint and does not open from Pixo Home until you unpause it; the full version also keeps its notifications off home. Links in other apps can still open it
- Every small animation has its own switch in **Setup > Animations**
- Tap the small gear in the corner to open **Setup** (you can hide the gear; Setup is also in **All apps**), and the clock to change its style
- Hold an app on home and drag it to move it; the blocks move the same way: the small ones (Screen time, Steps, Next event, Holiday, Focus) swap places, all others go up or down. Or use **Setup > Edit home**
- One search bar for apps and the web
- Optional blocks: music and notifications (full version), events, holidays, screen time, steps, tasks, month
- Websites and other shortcuts from "Add to Home screen"
- Under 1 MB, no ads, no account, no tracking
- Android 8 and newer

## Install

This is an early **test version**. It was tested on a Pixel 7, a Redmi 15 and emulators, not yet on real phones of other brands.

1. Download **Pixo-Home-Light** (an APK, the Android app file) from [Releases](https://github.com/Mashrafi55/pixo-home/releases) and open it. Android asks once to allow installing from there. If Play Protect says it has not seen the app before, let it scan the app, then install.
2. Press the Home button and choose **Pixo Home**.

| | Light | Full |
|---|---|---|
| Clock, weather, wallpapers, icons, search, calendar, steps, tasks, focus | Yes | Yes |
| Notifications, icon numbers, music buttons | No | Yes |
| Double tap to lock | No | Yes |

**Why two?** On some phones Google Play Protect blocks every app from a browser that can ask for notification access or accessibility ("App blocked to protect your device"). The light version has neither. You can install one over the other at any time and keep your set-up.

**"App was denied access" or "Restricted setting"?** Android 13 and newer does this for apps from outside the Play Store. Open the phone's Settings > Apps > Pixo Home, tap the three dots, then **Allow restricted settings**. Only notification access and double tap to lock, both in the full version, need this.

To go back, choose your old launcher in Settings > Apps > Default apps > Home app.

**Is the file real?** Only download it from this page. The SHA-256 codes are in the release notes. The signing certificate's SHA-256 is
`48b3c8d6ca75e61d94d18f82edbddeed41e4f5d972c691fa040673a21f06b795`

**Found a problem?** Please open an [issue](https://github.com/Mashrafi55/pixo-home/issues) with your phone model and Android version.

## Top bar

Every phone maker draws its network icons in its own way. In **Setup > Top bar**:

- **Automatic**: Pixo's bar on phones whose look it can copy, otherwise the phone's own bar
- **Pixo**: always Pixo's bar
- **Phone**: always the phone's own bar

Compared side by side with the real bar on a Pixel 7 (Android 17) and plain Android 16. Android 8 was tested with its own bar. Other brands have not been tried on a real phone yet; screenshots of both bars are very welcome.

## Privacy and permissions

No account, no ads, no tracking. All permissions are optional. [PRIVACY.md](PRIVACY.md) says what each one is for and what uses the internet.

## Build

Needs the Android SDK and JDK 17 or newer. From the `android` folder: `./gradlew assembleDebug`, which makes both the light and the full version

The tests run with `./gradlew test`. The pictures above come from `tools/show.py`, which needs an emulator and ffmpeg, and use made-up data.

## Fonts

The fonts are free under the SIL Open Font License; the texts are in [android/licenses](android/licenses).

## Licence

Copyright (C) 2026 the Pixo Home authors.

Pixo Home is free software under the [GNU General Public License, version 3](LICENSE). You may use, study, change and share it; if you share a changed version, you must share its code under the same licence. It comes without any warranty. The fonts keep their own licence, see above.
