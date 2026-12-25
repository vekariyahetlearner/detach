# Installing Detach

Detach isn't on the Play Store, so it's installed from an APK file. There are two ways:

- **Option A: open the APK on the phone.** Easiest, but Google Play Protect may block it (see below).
- **Option B: install from a computer over USB.** Useful for diagnosing installation errors on a device you control.

Requires **Android 9 or newer**.

---

## Option A: open the APK on the phone

1. Download the APK from [GitHub Releases](https://github.com/vekariyahetlearner/detach/releases/latest) and open it. The source archives and checksum are not installers.
2. If Android asks, allow that app (Files, Chrome, WhatsApp…) to **install unknown apps**.
3. Tap **Install**.

### If Play Protect says "App blocked" or "Unsafe app blocked"

Keep Play Protect enabled. Check the source and file checksum, review the [permissions](PRIVACY.md), and request a security scan if offered. Device management or regional security policies can prevent installation.

---

## Option B: install from a computer over USB

This uses Android's developer tool `adb`. Android may still require approval. If installation fails, keep the exact error code for [troubleshooting](#troubleshooting).

### 1. On the phone: turn on USB debugging
1. **Settings → About phone** → tap **Build number** 7 times, until it says you're a developer.
2. **Settings → System → Developer options** → turn on **USB debugging**.

### 2. On the computer: get adb
- **Windows / macOS / Linux:** download Google's [SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) and unzip it.
- Or: Arch `sudo pacman -S android-tools` · Debian/Ubuntu `sudo apt install adb` · macOS `brew install android-platform-tools`.

### 3. Connect and install
1. Plug the phone in with a USB cable and tap **Allow** on the "Allow USB debugging?" popup.
2. Run the script from this repository's `scripts/` folder, with the APK path:

   **Linux / macOS**
   ```sh
   ./scripts/install-usb.sh Detach-0.7.3.apk
   ```
   **Windows** (put `adb.exe` next to the script, or add it to PATH)
   ```bat
   scripts\install-usb.bat Detach-0.7.3.apk
   ```

   Or by hand: `adb install -r Detach-0.7.3.apk`

3. **Optional:** let your explicit **Resume** tap restore protection without a separate Settings step. Installation scripts do not grant this powerful permission. Only run this if you want one-tap Resume:

   ```sh
   adb shell pm grant io.github.detach android.permission.WRITE_SECURE_SETTINGS
   ```
   See [below](#optional-let-detach-turn-itself-back-on-after-a-pause) for what it does.

4. **Optional:** after setup, turn **USB debugging off** again. Some UPI and banking apps refuse to run while Developer options are on. Detach keeps working without it.

---

## Set up (both options)

On first launch, follow the 3-step **Welcome to Detach** guide. If you choose **Skip setup for now**, return to **Settings** in Detach whenever you're ready.

1. **Accessibility is required for blocking.** Tap **Open Accessibility → Downloaded apps** (or **Installed services**) **→ Detach → Use Detach → Allow**. Review [what Detach can see](PRIVACY.md). Return to Detach and check for **Protection is on**. If Detach covers its own switch after you enable it, tap **Go back**.
   - On Android 13 or newer, if Android says **Restricted setting**, review the APK source first. For a trusted installation, open **App info → ⋮ → Allow restricted settings**, then retry. The option may only appear after the warning.
2. **Review background activity.** If protection stops when you leave the app, open **Battery settings** and choose **Unrestricted** or **Don’t optimize** for Detach where available. This may increase battery use.
3. **Notifications are optional.** Tap **Allow notifications** for Focus timers, payment reminders and protection alerts. If previously denied, use **Notification settings**. You can block apps without this permission.
4. Tap **Start using Detach**. Use **Blocklist** to customize social filters or block entire apps, and **Home** to run a Focus timer or take a break. Basic blocking requires neither Usage Access nor a USB grant.

### Redmi, Xiaomi and POCO

In Detach’s setup card, open **Battery settings** and choose **No restrictions** for Detach. Open **Autostart settings** and enable **Detach**. The names vary by MIUI and HyperOS version. If a shortcut opens the general settings page, search for **Autostart** or **Background autostart** under **Apps → Permissions**. Battery saver is also available under **Apps → Manage apps → Detach**.

Leave **Show protection status** enabled in Detach’s payment options. On Xiaomi, Redmi and POCO devices, the existing notification lets Detach request foreground priority while Accessibility is connected. Some MIUI versions can still stop an app when its card is dismissed. If this happens, lock Detach’s card in Recents when available. Force stop and turning off Accessibility still end protection.

If **Android Settings → Accessibility → Detach** says **“Not working”**, check the service connection before relying on blocking.

1. Reopen Detach. If it says **Protection is paused**, tap **Resume protection** and follow the prompts.
2. If you see **Waiting for Android**, wait ten seconds. **Accessibility disconnected** means the switch is enabled but the service has not connected.
3. Review the battery and autostart settings above. Turn **Use Detach** off and back on. If the protection panel appears, tap **Emergency access** and confirm **Show switch for 2 minutes**.
4. Confirm **Protection is on** in Detach. Leave the app for a few minutes, then check again. If the issue returns, include the exact warning, Android and MIUI versions, and whether the screen was locked or a payment app had opened in your [bug report](https://github.com/vekariyahetlearner/detach/issues).

A **Protection needs a check** notification refers to a social app’s layout. Open **Settings → Diagnostics** in Detach to inspect the screen detection history.

### Optional: let Detach turn itself back on after a pause

[Pause for payments](USING.md#pause-for-payments) switches Accessibility off. The optional `WRITE_SECURE_SETTINGS` grant enables timed automatic resume as well as direct **Resume** taps. The 1–60 minute setting (default 5) is a reminder without that grant. Timer-only mode cannot tell whether banking has finished and can resume over an open bank; choose enough time. Grant once with USB debugging on (see [Option B](#option-b-install-from-a-computer-over-usb)); it survives updates and reboots, and is lost if Detach is uninstalled:

```sh
adb shell pm grant io.github.detach android.permission.WRITE_SECURE_SETTINGS
```

On some phones (Xiaomi, Oppo, Realme…) this fails with a security error until you also turn on **USB debugging (Security settings)** / **Disable permission monitoring** in Developer options.

Without it, pausing still works. After paying, tap **Resume** in Detach, then switch **Use Detach** back on in the Settings page that opens within three minutes. If that authorization expires, return to Detach and tap Resume again; a pending pause otherwise refuses service reconnects. To revoke the grant: `adb shell pm revoke io.github.detach android.permission.WRITE_SECURE_SETTINGS`.

Detach uses this permission for one thing: adding its own entry back to Android's list of enabled Accessibility services. See [PRIVACY.md](PRIVACY.md#permissions).

### Payment auto-pause and older installations

Choose your payment and banking apps by name/logo in Detach. Google Pay India, PhonePe, Paytm and BHIM are selected initially. Auto-pause checks only foreground package metadata, then disables Accessibility without a password prompt. This deliberately makes payment compatibility more important than anti-distraction enforcement: selected apps can bypass blocking until protection resumes.

Foreground app detection is a new, separate **off-by-default** opt-in, even if an older version had Usage Access. Enable **Resume when Instagram or YouTube opens**, review the disclosure and grant Usage Access through Android Settings; the USB grant is also required. Return and explicitly enable the option after setup. A private local foreground monitor checks package events only during pauses while unlocked, with no saved history or network access. Revoking Usage Access or turning the feature off stops monitoring. Timer-only mode needs no Usage Access. See [automatic payment resume](automatic-payment-resume.md) for timing, lifecycle and bank-detection limits.

### Recommended next steps
- **Set a password** in Detach (Password lock → Set password). Without one, the "Detach is protected" screen only asks for your fingerprint, or for a 30-second wait if the phone has none.
- **Exclude Detach from battery optimisation** if your phone is known for killing background apps (Xiaomi, Oppo, Vivo, Realme, OnePlus, Samsung): Settings → Apps → Detach → Battery → **Unrestricted**. Accessibility apps are normally left alone, but these phones sometimes stop them anyway. On phones with near-stock Android this usually isn't needed.

---

## Updating

Install a newer GitHub APK over your existing public release (0.6.0 or later) to keep your settings. Android requires compatible signing keys across all users of the device. Debug builds and older builds signed with the former `CN=Unreel` key use different keys.

## App not installed

This message alone does not identify the cause. **Pausing or turning off Google Play Protect cannot resolve a signature mismatch.** If you turned it off, turn it back on in **Play Store → profile icon → Play Protect → Settings → Scan apps with Play Protect**.

1. Check for Detach in the main profile and any other users, work profiles, private spaces or secure folders. On Motorola, check the Vault profile too. Removing the main copy can leave a second installation behind.
2. If Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE` with a signature mismatch, use an update from the same signer to preserve your data. If you have the correct public release already, leave it installed.
3. To switch from a debug build to the GitHub version, first record any settings you need. Removing Detach erases its local settings, password and blocks in that profile. Remove only the incompatible copies from profiles you control. Keep the profiles themselves.
4. Install the [latest release APK](https://github.com/vekariyahetlearner/detach/releases/latest) in your main profile. After a fresh install, open Detach and enable **Use Detach** again.

For an explicit Play Protect warning, review the source, checksum and requested permissions and use the security scan if offered. For other errors, see [Troubleshooting](#troubleshooting).

## Uninstalling

Because of the protection screen, uninstalling Detach takes one extra step:
1. Settings → Apps → **Detach** → the **"Detach is protected"** screen appears.
2. Tap **Unlock** / **Enter password** (or **Wait 30 seconds** if there's no password or fingerprint), then unlock.
3. You now have 2 minutes: tap **Uninstall**.

Forgot the password? From a computer: `adb uninstall io.github.detach`.

## Verify a download

Download the APK and its matching `.sha256` file into the same directory. On Linux run `sha256sum -c Detach-0.7.3.apk.sha256`. On Windows run `Get-FileHash .\Detach-0.7.3.apk` in PowerShell and compare the result with the checksum file. If they differ, discard the file.

The public release certificate SHA-256 is `9a5a877f8d008d76387a5088a80285c72ed06b52dfb21de7f59f080328a8ca80`. With Android SDK Build Tools, run `apksigner verify --print-certs Detach-0.7.3.apk` to check it.

## Troubleshooting

| Problem | Fix |
|---|---|
| App not installed or invalid package | Check [other profiles and signing keys](#app-not-installed), Android 9 or newer, free storage and the APK download. Compare its SHA-256 with the release checksum. |
| Package conflict or `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Check for a debug build, older signing key or another profile using a different build. Use a matching signed update to retain data. Uninstalling erases local settings and blocks. |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | Install a release with an equal or higher version code. |
| `INSTALL_FAILED_USER_RESTRICTED` or Play Protect warning | Review the installer permission and any device policies. Keep security protections enabled. |
| `INSTALL_FAILED_INSUFFICIENT_STORAGE` | Free internal storage and retry. |
| "Use Detach" is greyed out / "Restricted setting" | Setup step 2: App info → ⋮ → Allow restricted settings. |
| Detach's badge says **Off** after a while | Your phone stopped it. Turn it back on in Accessibility, and set battery to **Unrestricted** (see above). Using **Force stop** on Detach also turns its Accessibility off. |
| The feed or Reels show again after an Instagram update | Open Detach → **Diagnostics**. If items say "not yet" or show old times, the layout changed. Report it (see [SECURITY.md](../SECURITY.md#reporting)) or update the rules ([MAINTAINING.md](MAINTAINING.md)). |
| A UPI app refuses to open | Some refuse while any sideloaded Accessibility app is on: use [Pause for payments](USING.md#pause-for-payments). Others refuse while **Developer options / USB debugging** is on: turn Developer options off. |
| Detach stays off after a pause | Automatic resume needs the optional USB grant and a valid same-boot timer. Android can delay alarms or deny app monitoring. Open Detach and tap **Resume**; without the grant, complete the Accessibility-settings step within three minutes. |
