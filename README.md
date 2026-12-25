<div align="center">
  <img src="docs/detach.svg" width="92" alt="Detach open door logo">
  <h1>Detach</h1>
  <p>Keep the conversations. Skip the endless scroll.</p>
  <p>
    <a href="https://github.com/vekariyahetlearner/detach/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/vekariyahetlearner/detach?style=flat-square&amp;color=24745e"></a>
    <img alt="Android 9 and newer" src="https://img.shields.io/badge/Android-9%2B-24745e?style=flat-square">
    <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/license-MIT-645093?style=flat-square"></a>
  </p>
  <p>
    <strong><a href="https://github.com/vekariyahetlearner/detach/releases/download/v0.8.0/Detach-0.8.0.apk">Download APK · v0.8.0</a></strong>
    &nbsp; · &nbsp; <a href="https://github.com/vekariyahetlearner/detach/releases/download/v0.8.0/Detach-0.8.0.apk.sha256">SHA-256</a>
    &nbsp; · &nbsp; <a href="docs/INSTALL.md">Installation guide</a>
    &nbsp; · &nbsp; <a href="CHANGELOG.md">Changelog</a>
  </p>
</div>

Detach works with the official Instagram and YouTube apps. Read a message, watch a video a friend sent, or post a story without getting pulled into a feed. No root, extra account, or modified social app is required.

## Get started

1. Download **Detach-0.8.0.apk** from [GitHub Releases](https://github.com/vekariyahetlearner/detach/releases/latest) on a device running Android 9 or newer. Choose the APK under **Assets**.
2. Open the file and tap **Install** or **Update**. Keep the existing app installed when updating from a previous public release signed with the same key.
3. Follow **Welcome to Detach** and enable **Accessibility → Detach → Use Detach**. Review [what the service can see](docs/PRIVACY.md) before granting access. Notifications are optional.
4. Return to Detach and check for **Protection is on**. If Android says the service is “not working,” [review background settings and reconnect](docs/INSTALL.md#redmi-xiaomi-and-poco).
   - On Redmi, Xiaomi and POCO devices, keep **Show protection status** enabled under **Settings → Payment app compatibility → Payment preferences** to help protection continue after you dismiss Detach from Recents.
5. Choose your filters in **Blocklist** or start a timed block in **Home**.

> [!IMPORTANT]
> **App not installed?** Check for another copy of Detach in a work profile, private space or Motorola Vault. A debug build in any profile can prevent the GitHub APK from installing. **Pausing or turning off Play Protect cannot fix a signing conflict.** [Check the cause before uninstalling](docs/INSTALL.md#app-not-installed).

## What you can control

| Feature | How it works |
| --- | --- |
| **Instagram** | Hide the home feed, Explore grid and Reels tab. Keep messages, stories, posting and profile controls available. |
| **YouTube** | Block Shorts while keeping regular videos and subscriptions. |
| **Focus** | Choose apps, set a timer up to 99 days, 23 hours, 59 minutes and 59 seconds, and track it from the home screen. Add apps during a session. Saved selections stay locked until it ends. |
| **Instagram during Focus** | Choose **Chat only** for DMs and shared reels without scrolling, or **Complete block** to cover the entire app. Separate app blocks take priority. |
| **App limits** | Block an app for a duration, until a date and time, or permanently. |
| **Unblock feeds briefly** | Temporarily pause Instagram and YouTube feed filters using your daily allowance while keeping whole-app blocks locked. |
| **Payment pause** | Temporarily stop the service for payment apps that reject Accessibility. All blocking stops during a pause. [Review resume options](docs/automatic-payment-resume.md). |

## Privacy and recovery

Detach has **no internet permission**. Filters run on your phone. The Accessibility service inspects supported social screens and relevant system pages. App blocking and payment detection use package names. Optional Usage Access monitoring during payment pauses is [explained here](docs/PRIVACY.md).

While the service runs, its own Accessibility switch is protected. Tap **Emergency access** and confirm **Show switch for 2 minutes** to reach it. [Recovery instructions](docs/USING.md#detach-is-protected) include the ADB option. Password and fingerprint controls for other settings are separate.

Screen detection can change with app updates, language and device software. Focus is a self-control tool. Safe mode, stopping the service or uninstalling the app can interrupt protection.

## Build and test

Use JDK 17 or 21 and Android SDK platform 35. Set `ANDROID_HOME` to your SDK directory.

```sh
git clone https://github.com/vekariyahetlearner/detach.git
cd detach
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is in `app/build/outputs/apk/debug/`. Use a test device or emulator if your phone already runs the public APK.

## Documentation and support

[User guide](docs/USING.md) · [Installation help](docs/INSTALL.md) · [Architecture](docs/HOW-IT-WORKS.md) · [Maintainer guide](docs/MAINTAINING.md) · [Security policy](SECURITY.md)

For a [bug report](https://github.com/vekariyahetlearner/detach/issues), include your Android version, Detach version, affected app version and steps to reproduce. Remove private messages and account details from screenshots.

## License

[MIT](LICENSE). Detach is independent of Instagram, Meta, YouTube and Google.
