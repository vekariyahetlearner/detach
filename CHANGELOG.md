# Changelog

## 0.8.0

- Complete UI/UX overhaul using a high-contrast neutral design system across light and dark modes, with nested corners, consistent spacing, tabular countdown numerals, and aligned navigation chrome.
- Reorganized Home around **Focus session** (with a custom circular countdown dial and inline `15m`/`30m`/`1h`/`2h`/`Custom` duration presets), **What’s blocked**, and **Unblock feeds briefly** (replacing ambiguous break labels with plain-English daily allowance, cooldown, and history controls).
- Clarified **Blocklist** into **Social feed filters** and **App blocker** with explicit Instagram rule directions (`Hide inside Instagram (On = Blocked)` / `Keep open inside Instagram (On = Allowed)`), app icons, and clean status indicators.
- Grouped **Settings** into **Permissions**, **Security** (`App lock`, `Strict midnight lock`), **Payments & UPI**, **Preferences**, and **Privacy & info**.
- Locked uninstalling or modifying Detach in system settings while Focus mode is active.

## 0.7.3

- On Xiaomi, Redmi and POCO devices, Detach uses the existing status or Focus notification to help keep Accessibility connected after you swipe the app away from Recents.
- Foreground priority ends when you disconnect Accessibility or pause protection for payments. Keep **Show protection status** on in Payments for protection outside Focus.

## 0.7.2

- Added a first-run guide for Accessibility, background activity and optional notifications, with Redmi, Xiaomi and POCO battery and autostart shortcuts.
- Show recovery instructions when Android reports Accessibility enabled but Detach does not connect within ten seconds.
- Process bursts of social and Settings screen updates on the worker thread. Require screen detection failures to span at least three minutes before warning about app compatibility.

## 0.7.1

- Added **Settings → About Detach** with the app version, license and [Het Vekariya’s GitHub profile](https://github.com/vekariyahetlearner).
- Open the repository to star Detach or report an issue directly from Settings. Links open externally, with no new permissions.

## 0.7.0

- Choose Chat only or Complete block when selecting Instagram for Focus.
- Set multi-day Focus sessions and see days, hours, minutes and seconds on the widget.
- Block individual apps for a duration or until a chosen date and time.
- Protect Detach’s Accessibility switch outside Focus with two-step emergency access and optional ADB recovery.
- Check the public signing certificate and APK alignment before packaging a release.

## 0.6.2

- Replace the launcher, in-app, widget fallback and notification marks with a minimal open-door symbol.


## 0.6.1

- Keep Detach available during Focus and let users add blocked apps without removing selected ones.
- Preserve a Focus block by package name when its app is uninstalled and reinstalled.
- Hide saved permanent block names from summaries and app pickers.


## 0.6.0

- Refined the light and dark palettes with slightly richer section colors and a new broken-orbit launcher icon.
- Reworked Focus around a timed app blocklist, rotating mascots, a countdown overlay and ongoing notification, and protection for Detach's Accessibility switch.
- Removed the Screen Time report, archive, backups, scheduled jobs, and stored local report data.


## 0.5.0 (unreleased)

- Improve system light/dark compatibility, including readable disabled controls, distinct switch tracks/thumbs, button press/focus feedback and native dialog themes.
- Replace package-ID payment selection with a searchable local app-name/logo picker; retain unavailable saved selections internally.
- Restore a bounded same-boot automatic payment-resume timer with the optional USB grant. Without that grant, resume still requires Android Settings.
- Add separately consented, default-off Usage Access detection for Instagram/YouTube during pauses: package-only checks about every two seconds while unlocked, no wake lock or stored history, and no monitor in timer-only mode.
- Add authenticated 1–60 minute breathers that unblock all Instagram/YouTube restrictions, chosen on a native number wheel with a start animation, without changing permanent settings or weakening Settings protection. Expiry, early end, process restart and invalid state restore the usual restrictions.
- Keep pending-pause reconnects fail-closed, immutable private alarm targets, no runtime networking and no new runtime dependencies. Boot/update and app/notification opens cannot create automatic authority.
- Timer-only mode cannot know whether banking has finished; Android may delay alarms or monitoring. Selected-bank auto-pause remains an intentional password-bypass tradeoff, not tamper-proof protection.

## 0.4.0 (2026-11-13)

- Redesigned native screens with restrained light/dark styling, accessible controls, preserved disclosure/scroll state and reduced-motion-aware transitions.
- Faster opaque covers, in-place overlay updates, bounded loading-state retention and stale-action/foreground checks reduce content flashes without fading protected content into view.
- Fixed notification-shade recovery, independent shared-reel controls, Story/DM misclassification, split-screen geometry and false YouTube Shorts-player detection.
- Local, selected-package banking auto-pause disables protection completely. The duration is a reminder only: explicit Resume is required, with no background watcher or Usage access.
- A selected banking app intentionally bypasses password protection. While paused, nothing is blocked, including disabling/uninstalling Detach. Unknown banks and embedded payment flows are not automatically detected.
- Added single-use, three-minute, boot/monotonic-bound resume authorization to reject unapproved reconnects during a pending pause. Alarms, reboot, updates and app/notification opens cannot authorize resume.
- Polished silent/private status notifications and deduplicated compatibility alerts; release builds have no inspector receiver. Debug inspection rejects payment/SystemUI/Settings, foreign-package and password content.
- USB installation no longer silently grants secure-settings access. No runtime networking, analytics, broad package permission, or new runtime dependencies.

## 0.3.0 (2026-11-10)

- Renamed the app to **Detach** (it was called Unreel until 0.2.3). The package id changed to `io.github.detach`, so it installs as a new app: uninstall the old one, install this one, and set it up again (switches, password, and the optional adb grants).
- No change in behaviour.

## 0.2.3 (2026-11-10)

- Added an automated test suite (48 tests, run on the computer, no phone needed): the blocking rules for Instagram and YouTube, hostile on-screen text, the protection screen, the password, the pause, and what the installed app exposes. `scripts/release.sh` now runs it before every release.
- Hardening found while writing the tests: a tall feed post described as "Reel by …" can no longer be mistaken for the reel viewer on Home.

## 0.2.2 (2026-11-10)

- Fixed: on a fresh start of Instagram the home feed was not covered until a tab had been switched once. Instagram doesn't mark the Home tab as selected at launch; Home is now also recognised by its header.

## 0.2.1 (2026-11-10)

Fixes from the review of 0.2.0.
- The pause watcher's checks now overlap, so an Instagram or YouTube launch can't slip between two of them.
- A pause ends on time even without Usage access (the watcher keeps running for the length of the pause).
- A fingerprint lockout no longer falls through to the 30-second wait when no password is set; it says to try again later.
- If the fingerprint becomes unavailable while the unlock window is open, the 30-second wait applies instead of unlocking.
- The pause notification always asks for a tap on "Pause" when there is neither a password nor a fingerprint.
- The "Detach is still off" notice (only without the adb grant) now alerts.

## 0.2.0 (2026-11-10)

### Added
- **Pause for payments:** turns Detach off for 5 minutes so UPI apps that refuse to run alongside a sideloaded Accessibility app will open, then turns it back on. Started from a button in the app or from the new ongoing "Detach is on" notification (can be hidden); "Resume now" ends it early.
- Detach turns itself back on after a pause if `WRITE_SECURE_SETTINGS` has been granted once over adb (the USB install scripts try this). Without it, a notification asks you to switch it back on.
- A pause ends immediately if Instagram or YouTube is opened, when Usage access is granted (optional). New permissions for this: `PACKAGE_USAGE_STATS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`.
- Pause length can be set from 1 to 60 minutes in the app (default 5).
- **Fingerprint** as an alternative to the password for the switches, the "Detach is protected" screen and pausing (Android 10+). With no password set, the protected screen asks for a fingerprint instead of the 30-second wait. Changing or removing the password still needs the password.

### Changed
- New permissions: `USE_BIOMETRIC`, `RECEIVE_BOOT_COMPLETED`, `WRITE_SECURE_SETTINGS` (see docs/PRIVACY.md). Still no internet permission.

### Known limitations
- While paused, nothing is blocked and the "Detach is protected" screen is off.
- Pause, auto-resume and fingerprint weren't yet verified on a device at release time.

## 0.1.0 (2026-11-10)

First release.

### Instagram
- Home feed covered under the Stories row ("Back to stories" button), with an instant cover when Instagram returns to the front.
- Reels tab redirects to DMs.
- Reels sent in DMs play; swiping to the next (suggested) reel goes back to the chat.
- Search: account results visible; Explore grid and reel/post grids in results covered.
- Other people's profiles: header visible, posts grid covered.
- Own profile, settings, account switching, posting untouched.

### YouTube
- Shorts blocked (Shorts tab → Home; Shorts opened elsewhere closed).

### App
- Per-app main switches and per-feature Instagram switches.
- Optional password (salted PBKDF2, `*`-masked input) for every switch; Change requires the current password; Remove always asks.
- "Detach is protected" panel on Detach's Accessibility page, App info and uninstall prompt (password or 30-second wait, then a 2-minute window).
- Guided first-run setup, including Android 13+ "Allow restricted settings".
- Diagnostics and a notification if an app update breaks detection.

### Security
- No internet permission; Accessibility limited to Instagram, YouTube, Settings and package installers.
- Independent audit: all medium and low findings fixed (see SECURITY.md).

### Known limitations
- The "reel from a DM" flow wasn't yet verified on a device at release time.
- Some fallback detection uses English labels.
