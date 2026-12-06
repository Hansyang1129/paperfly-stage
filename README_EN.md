<div align="center">

# PaperFly Stage · 纸飞工作台

<p><a href="README.md">简体中文</a> &nbsp;·&nbsp; <strong>English</strong></p>

**A live multi-app workspace built for Android tablets and phones**

Keep your active apps live in a side or top card rail so you can see them at a glance. Tap to swap the primary window seamlessly, drag into the main stage to split-screen, and launch your favorite app combinations in one tap.

<p>
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/v/release/businiaoyo/paperfly-stage?style=flat-square&label=Latest%20Release&color=1b2029" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-11%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 11+" />
  <img src="https://img.shields.io/badge/No_Root-Wireless_ADB_%2F_Shizuku-4b5563?style=flat-square" alt="No Root Required" />
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/downloads/businiaoyo/paperfly-stage/total?style=flat-square&label=Downloads&color=2563eb" alt="Total Downloads" />
  </a>
</p>

<p>
  <strong><a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">Download Latest Android APK</a></strong>
  &nbsp;·&nbsp;
  <a href="#phone-portrait-mode">Phone Portrait Mode</a>
  &nbsp;·&nbsp;
  <a href="#multitasking-layouts">12 Multitasking Layouts</a>
  &nbsp;·&nbsp;
  <a href="#get-started-in-3-steps">Get Started in 3 Steps</a>
  &nbsp;·&nbsp;
  <a href="#compatibility--updates">Compatibility</a>
</p>

<br />

<img src="docs/screens/default.webp" alt="PaperFly Stage default interface" width="92%" />

<sub>Captured on Xiaomi Pad 7S Pro · Live card rail on the left, full-size primary app on the right, and a bottom Dock for quick switching and adding apps</sub>

</div>

<br />

## Why PaperFly Stage

| Feature | Experience |
| --- | --- |
| **Live Cards, Seamless Switching** | Side and top rail cards render live app surfaces. Tap to smoothly promote any card to the main stage while the previous app moves back to the rail with its state intact—no restarts, no reloads. |
| **Built for Tablets & Phones** | Uses an immersive perspective side rail on tablets and landscape screens, and automatically switches to a **top horizontal card rail** in phone portrait mode with a full-width 1:1 main app for effortless one-handed use. |
| **Flexible Split-Screen & Viewport Adaptation** | Drag a rail card straight into the stage to split-screen, or switch to freeform windows and **12 multitasking layouts**. Portrait-locked apps center cleanly in landscape as borderless rounded windows with 4 aspect ratios and 3 text-scale presets. |
| **High Refresh Rate & Cross-App Handoff** | On Android 14+, virtual displays match the physical screen's peak refresh rate (tested at 144 / 240 Hz). When an app opens another app already in the stage, the target card automatically takes focus on the main stage. |
| **App Sets & Independent Cloned Apps** | Save multi-app workflows as App Sets and pin them as home screen shortcuts for one-tap launch. Cloned/dual apps are recognized independently and can run side by side with their original counterparts and persist across restarts. |
| **No-Root Activation & In-App Updates** | Activate via on-device Wireless ADB, USB, or Shizuku with no root required. Starting with V1.1.0, check, download, and verify official GitHub releases directly inside the app. |

---

## Tablet Workspace: Keep Focus on What Matters

The default rail lets you monitor background apps at a glance. When writing, reading, or watching videos in landscape, shrink the rail to **Compact** or **Icons-Only** to give the primary app more room.

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/compact.webp"><img src="docs/screens/compact.webp" alt="Compact rail" /></a><br />
      <sub><strong>Compact Rail</strong> · Slimmer previews to widen the main stage</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/icons.webp"><img src="docs/screens/icons.webp" alt="Icons-only rail" /></a><br />
      <sub><strong>Icons-Only Rail</strong> · Quick app icons only for maximum viewport width</sub>
    </td>
  </tr>
</table>

The Dock can be hidden or set to auto-hide, and frequently used toggles (**Keep Rail Active**, **Workbench Fullscreen**, **Multitasking**, **Multi-Finger Gestures**) are persisted globally. Turning off **Keep Rail Active** pauses background rail cards while retaining their last real frame, resuming instantly on tap.

<div align="center">
  <a href="docs/screens/hide-dock.webp"><img src="docs/screens/hide-dock.webp" alt="Hidden Dock mode" width="90%" /></a><br />
  <sub>Immersive main stage with the Dock hidden</sub>
</div>

---

## Phone Portrait Mode

On narrow screens such as phones in portrait orientation, PaperFly Stage automatically switches to a **top horizontal card rail**, eliminating cramped side-by-side layouts:

- **Full-Width 1:1 Main View**: The primary app fills the entire screen width, and extends all the way to the bottom when the Dock is hidden with virtually zero wasted space.
- **Intuitive One-Handed Gestures**: Swipe horizontally across the top rail to browse cards, **tap to swap seamlessly**, **drag downward into the main stage for top/bottom split-screen**, and **swipe upward to dismiss a card**. A compact `···` menu pill sits centered along the top edge of the main card.
- **Automatic Orientation Switching**: Automatically stays on the left/right side rail on tablets or landscape phones, and can be switched manually anytime under **Appearance & Scale**.

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-full.webp"><img src="docs/screens/phone-top-rail-full.webp" alt="Phone portrait mode with Dock hidden" width="300" /></a><br />
      <sub><strong>Hidden Dock · Full Vertical Canvas</strong></sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-dock.webp"><img src="docs/screens/phone-top-rail-dock.webp" alt="Phone portrait mode with Dock" width="300" /></a><br />
      <sub><strong>With Dock · Live Multi-Card Previews</strong></sub>
    </td>
  </tr>
</table>
</div>

---

## Use Multiple Apps Together on the Main Stage

- **Drag to Split-Screen**: Drag any side or top rail card directly onto the main stage to form a split-screen group, and drag the divider handle to resize both live surfaces in real time. Switching to another app moves the entire split group back to the rail together.
- **Freeform Windows**: Switch to Freeform mode to move, resize, and cascade multiple app windows just like on a desktop OS.
- **Borderless Portrait-Locked Apps**: In landscape, portrait-locked apps automatically center in a clean `9:16` / `3:4` rounded window. Long-press an app icon in the Dock to switch between 4 aspect ratios and 3 content-size presets anytime.
- **Automatic Cross-App Handoff**: When tapping a link inside one app launches another app already present in your workspace, the target task stays in its display and smoothly swaps onto the main stage while the previous app moves to the rail.

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/split.webp"><img src="docs/screens/split.webp" alt="Side-by-side split screen" /></a><br />
      <sub><strong>Side-by-Side Split</strong> · Drag into the main stage to group</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/split-resized.webp"><img src="docs/screens/split-resized.webp" alt="Live split-screen resizing" /></a><br />
      <sub><strong>Live Resizing</strong> · Both windows follow the divider in real time</sub>
    </td>
  </tr>
</table>

<div align="center">
  <a href="docs/screens/freeform.webp"><img src="docs/screens/freeform.webp" alt="Freeform window layout" width="90%" /></a><br />
  <sub>Freeform mode · Move and resize multiple apps independently</sub>
</div>

---

## Multitasking Layouts

Tap the multitasking icon in the top-left corner to enter tiled multitasking and interact with every window on screen directly. Use the layout button on the right side of the Dock to switch between **12 grid layouts** spanning 2, 3, or 4 windows in a single tap.

<table>
  <tr>
    <td align="center" width="33%"><a href="docs/screens/two-columns.webp"><img src="docs/screens/two-columns.webp" alt="2-Column Split" /></a><br /><sub>2-Column Split</sub></td>
    <td align="center" width="33%"><a href="docs/screens/three-left.webp"><img src="docs/screens/three-left.webp" alt="1 Left, 2 Right" /></a><br /><sub>1 Left, 2 Right</sub></td>
    <td align="center" width="33%"><a href="docs/screens/four-grid.webp"><img src="docs/screens/four-grid.webp" alt="2×2 Grid" /></a><br /><sub>2×2 Grid</sub></td>
  </tr>
</table>

<details>
<summary><strong>Expand to view all 12 multitasking layouts</strong> (click any image to enlarge)</summary>

<br />

| 2-Column Split | 2-Row Split |
| :---: | :---: |
| [![2-Column Split](docs/screens/two-columns.webp)](docs/screens/two-columns.webp) | [![2-Row Split](docs/screens/two-rows.webp)](docs/screens/two-rows.webp) |

| 1 Left, 2 Right | 2 Left, 1 Right | 3 Columns |
| :---: | :---: | :---: |
| [![1 Left, 2 Right](docs/screens/three-left.webp)](docs/screens/three-left.webp) | [![2 Left, 1 Right](docs/screens/three-right.webp)](docs/screens/three-right.webp) | [![3 Columns](docs/screens/three-columns.webp)](docs/screens/three-columns.webp) |

| 1 Top, 2 Bottom | 2 Top, 1 Bottom | 2×2 Grid |
| :---: | :---: | :---: |
| [![1 Top, 2 Bottom](docs/screens/three-top.webp)](docs/screens/three-top.webp) | [![2 Top, 1 Bottom](docs/screens/three-bottom.webp)](docs/screens/three-bottom.webp) | [![2×2 Grid](docs/screens/four-grid.webp)](docs/screens/four-grid.webp) |

| 3 Top, 1 Bottom | 1 Top, 3 Bottom | 1 Left, 3 Right | 3 Left, 1 Right |
| :---: | :---: | :---: | :---: |
| [![3 Top, 1 Bottom](docs/screens/four-top-three.webp)](docs/screens/four-top-three.webp) | [![1 Top, 3 Bottom](docs/screens/four-bottom-three.webp)](docs/screens/four-bottom-three.webp) | [![1 Left, 3 Right](docs/screens/four-right-three.webp)](docs/screens/four-right-three.webp) | [![3 Left, 1 Right](docs/screens/four-left-three.webp)](docs/screens/four-left-three.webp) |

</details>

---

## App Sets & Home Screen Shortcuts

Save apps you frequently use together (for example, Video + Notes + Chat) as an App Set. Next time, tap once on the home screen to launch the entire workspace, or pin your favorite App Sets as home screen shortcuts.

<div align="center">
  <a href="docs/screens/combinations.webp"><img src="docs/screens/combinations.webp" alt="App Sets and home screen" width="90%" /></a><br />
  <sub>The home screen displays your last active workspace alongside saved App Sets</sub>
</div>

---

## Get Started in 3 Steps

> [!NOTE]
> Requires **Android 11 or higher**. Wireless and USB activation require **no root**, and pairing/connection traffic stays strictly on the device's loopback interface (`127.0.0.1`).

1. **Install the app**: Download the latest `OpenWorkbench-*-public-debug.apk` from [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) and install it.
2. **Pair via on-device Wireless ADB**: Open PaperFly Stage → **Wireless Activation** → enable **Wireless debugging** in Android Developer Options and choose **Pair device with pairing code** → pull down the notification shade and enter the 6-digit code in the activation notification (if notifications are unavailable, use split-screen and enter the port and code manually under **Advanced Options**).
3. **Enter the Stage**: Return to the app to confirm the service is connected, then start adding apps. After a device reboot or app update, reconnect in one tap using your saved pairing identity.

> [!IMPORTANT]
> - **Xiaomi / Redmi / MIUI & HyperOS users**: Enable both **USB debugging** and **USB debugging (Security settings)** in Developer Options; otherwise apps will render on screen but cannot receive touch or back input.
> - **Honor / Huawei users**: Enable **Allow ADB debugging in charging only mode** so the debugging service stays active after unplugging USB.

<details>
<summary><strong>Other Activation Methods & Advanced Options</strong> (USB Script / Shizuku / Root)</summary>

- **USB Activation via Computer**: Connect your device to a computer and run the [macOS USB activation script](scripts/activate-usb.command).
- **Shizuku Activation**: Primary users with Shizuku 13+ installed and running can authorize and activate directly from the activation page.
- **Root Activation**: Rooted primary users on Android 14+ can launch the service directly via their existing root manager (Magisk / KernelSU / APatch).
- **Auto-Import Background Apps**: An empty workspace opens the app picker by default. To automatically import recent background apps instead, enable **Auto-add background apps** in **Home → Help & Settings**.

</details>

---

## Compatibility & Updates

- **Tested Devices**: Core workflows have been validated on Honor tablets, Xiaomi Pad 7 / 8 series, REDMI phones, OPPO / OnePlus devices, and Lenovo Xiaoxin Pad Pro GT.
- **OEM & App Differences**: Vendor ROMs and individual apps may vary in soft-keyboard, rotation, and window-size behavior (for example, WeChat fullscreen on certain Honor devices preserves its native aspect ratio with letterboxing). See each GitHub Release's notes for per-version test coverage and known boundaries.
- **In-App Updates**: On V1.1.0 and later, go to **Home → Help & Settings → Software Update** to check, download, and verify official GitHub releases. Updating in place preserves your workspace configuration and saved App Sets.

---

## Building from Source & Project Structure

Ensure **JDK 17** and **Android SDK Platform 34** are installed with `ANDROID_HOME` set, then run from the repository root:

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

The built APK is output to `app/build/outputs/apk/debug/app-debug.apk`.

| Key Entry Point | Responsibility |
| --- | --- |
| [`model`](app/src/main/java/cn/paperfly/workbench/model) · [`data`](app/src/main/java/cn/paperfly/workbench/data) | Pure Java configuration model, stable identities, draft & saved App Set persistence, and schema migrations |
| [`StageLayout.java`](app/src/main/java/cn/paperfly/workbench/StageLayout.java) · [`CardSession.java`](app/src/main/java/cn/paperfly/workbench/CardSession.java) | Workspace geometry rules (side rail / phone top rail / split-screen), card ownership, focus, merging, and splitting |
| [`WorkbenchService.java`](app/src/main/java/cn/paperfly/workbench/WorkbenchService.java) | Virtual display lifecycle management, task ownership verification, and ordered input dispatch |
| [`third_party/libadb-android-bc`](third_party/libadb-android-bc/UPSTREAM.md) | On-device Wireless ADB pairing, connection, and protocol unit tests (including upstream version and license notices) |
