# Pixo Home

A retro launcher for Android: a calm, minimalist home screen that looks like an old green LCD.

| Home | Night | Calendar layout | All apps |
|---|---|---|---|
| ![Home](screens/home-green.png) | ![Night](screens/home-night.png) | ![Calendar](screens/home-calendar.png) | ![All apps](screens/all-apps.png) |

- Big digit clock, animated pixel weather, pixel icons made from your own apps
- One search bar for apps and the web
- Optional blocks: music, notifications, events, holidays, screen time, steps, tasks, month
- Under 1 MB, no ads, no account, no tracking
- Android 8 and newer

## Install

1. Get the APK file (the Android app file) and open it on the phone. Android asks once to allow installing from there.
2. Press the Home button and choose **Pixo Home**.

To go back, choose your old launcher in Settings > Apps > Default apps > Home app.

## Top bar

Every phone maker draws its network icons in its own way. In **Setup > Top bar**:

- **Automatic**: Pixo's bar on phones whose look it can copy, otherwise the phone's own bar
- **Pixo**: always Pixo's bar
- **Phone**: always the phone's own bar

Compared side by side with the real bar on a Pixel 7 (Android 17) and plain Android 16. Android 8 was tested with its own bar. Other brands have not been tried on a real phone yet; screenshots of both bars are very welcome.

## Permissions

All optional. Accessibility is used only for double tap to lock and to keep the top bar in place while a chat bubble is open; it cannot read the screen, and everything else works without it.

## Build

Needs the Android SDK and JDK 17 or newer. From the `android` folder: `./gradlew assembleDebug`
