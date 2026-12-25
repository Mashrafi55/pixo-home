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

Five colours, five clocks, four fonts, three layouts and ten pixel wallpapers, in any mix:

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
- Hold an app on home and drag it to move it; blocks move the same way in **Setup > Edit home**
- One search bar for apps and the web
- Optional blocks: music, notifications, events, holidays, screen time, steps, tasks, month
- Websites and other shortcuts from "Add to Home screen"
- Under 1 MB, no ads, no account, no tracking
- Android 8 and newer

## Install

This is an early **test version**. It was tested on a Pixel 7 and on emulators, not yet on real phones of other brands.

1. Download `Pixo-Home-0.2.0.apk` (the Android app file) from [Releases](https://github.com/Mashrafi55/pixo-home/releases) and open it. Android asks once to allow installing from there, and may warn that it does not know the app. In some countries Google Play Protect may block it.
2. Press the Home button and choose **Pixo Home**.

**"App was denied access" or "Restricted setting"?** Android 13 and newer does this for apps from outside the Play Store. Open the phone's Settings > Apps > Pixo Home, tap the three dots, then **Allow restricted settings**. Only notification access and double tap to lock need this.

To go back, choose your old launcher in Settings > Apps > Default apps > Home app.

**Is the file real?** Only download it from this page. Its SHA-256 code is in the release notes. The signing certificate's SHA-256 is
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

Needs the Android SDK and JDK 17 or newer. From the `android` folder: `./gradlew assembleDebug`

The tests run with `./gradlew testDebugUnitTest`. The pictures above come from `tools/show.py`, which needs an emulator and ffmpeg, and use made-up data.

## Fonts

The fonts are free under the SIL Open Font License; the texts are in [android/licenses](android/licenses).

## Licence

Copyright (C) 2026 the Pixo Home authors.

Pixo Home is free software under the [GNU General Public License, version 3](LICENSE). You may use, study, change and share it; if you share a changed version, you must share its code under the same licence. It comes without any warranty. The fonts keep their own licence, see above.
