# MileStone

MileStone is a native Android app (Kotlin, Jetpack Compose, Material 3) that shows credit card, airline, and hotel loyalty balances on one dashboard. It is installed on the user's own phone as a signed APK; there is no Play Store listing and no server.

## Search

v0.5.0 adds Chase card benefits. MileStone reads each Chase card's benefits, credits, and spend trackers from Chase's own Benefits page through up to four isolated Chase sign-ins, added as Personal or Business from the Chase page. Every benefits program lists Personal cards, then Business cards, under collapsible headers, with compact card tiles that show bundled product artwork. Alerts sit under the card they belong to, and swiping one right acknowledges it. A benefits read interrupted by leaving MileStone starts again when MileStone returns.

v0.4.0 added a top-right Search icon for added programs and stored cards and benefits. A program-only query such as Amex includes all its stored card benefits. Selecting a match opens and briefly highlights its exact destination; Back retains the search context. Search runs locally without requesting a refresh or sign-in.

v0.11.0 retries a timed-out read once without signing in, holds a large balance drop until a second read confirms it, and opens benefit reminders in the running app.

v0.10.1 announces sign-in code texts that MileStone requested, and lets United sign in on its own again.

v0.10.0 refreshes only on schedule or on request, never just because the app opened, and shows every offer with an Offer details and a Terms and conditions section, including Chase offers whose terms were missing. Refresh notifications are silent and show the MileStone logo in the status bar.

v0.9.0 makes saved sign-ins finish on their own more often: another method when the first is not offered, background re-sign-in without codes, a Retry dialog that names why a sign-in stopped, and swipe gestures in the sign-in browser.

v0.8.1 fixes credit progress on the Benefits tab. After one Benefits refresh, every Amex and Chase credit shows a progress bar: MileStone opens each page's "Show more" sections before reading, reads every Chase credit's own page, and shows $0 of the stated amount for a credit the issuer has not started tracking. Spend trackers is now Spending goals, shown above Credits.

v0.8.0 adds a card library and a Purchase comparison. Pick a card from 268 products at 14 US and Canadian banks, or enter a custom card, without connecting to that bank. "Compare cards" in the Search header estimates what each of your cards returns for a purchase, using sourced earning rules, your point values, and offers added to that exact card, and marks each result confirmed, conditional or incomplete. It reads stored data only and never signs in or refreshes.

v0.7.0 adds category grouping to Benefits. Benefits now opens in By category when no grouping is saved. Expand a category to see its cards and items, or choose By program to browse by institution. MileStone remembers the grouping you select.

v0.6.0 adds a dedicated Offers tab for Chase and American Express with a collapsible count dashboard, local search, program and card filters, and offer details. MileStone automatically adds verified eligible Chase offers and single-card Amex offers by default, and prompts you to pick a card when an Amex offer is shared across multiple cards. Use Settings to turn off automatic adding or refresh on app open. Partial updates retain saved offers and addition history, and the refresh summary shows per-card artwork, counts, and collapsible alerts for any unadded offers.

See the [Search handbook](docs/handbooks/global-search.md) for matching, navigation and privacy details.

## What's in v0.3.1

- Benefits opens institution tiles, then cards with matching images, outlined categories, independent Show/Hide, four saved sorts, and a separate Completed last filter.
- Yellow top alerts support acknowledgement; duplicate tracker/list entries retain enrollment without changing stored issuer rows.
- Manual welcome bonuses support grouped amounts and rewards, date formatting, and calendar selection. Whole-dollar values do not gain automatic decimals.

From v0.3.0:

- Amex benefits wait for each page and card switch, follow late activity links, and read View all benefits within one 2-minute deadline. A partial read preserves the other stored sections.
- Count-only diagnostics and an offline engineering handbook support verification without storing private pages in Git.

From v0.2.0:

- A Benefits tab for American Express: one tile per card on the account, each with its next open credit and when it was last read. Each card opens a page with its spend progress, credits, completed benefits, and, for Platinum-type cards, the full benefits list with enrollment status. Cards are kept in step after every Amex refresh except the 15-minute keep-alive, and a card is identified on the phone by its last digits only.
- Benefit reminders: one private notification when a card credit's period ends soon with money left; the lock screen shows no card details. A Settings switch turns them off.

From v0.1.0:

- One dashboard for 14 catalog programs (cards, airlines, hotels). Programs whose sign-in is tested sync; the rest are listed and say they cannot sign in from MileStone yet.
- Each balance is read from the program's own site in a hidden WebView after a one-time sign-in. A saved sign-in, sealed by the Android Keystore and kept only on the phone, signs in again when a session ends; a refused password is never retried by itself.
- Refreshes run at midnight on a chosen schedule (daily, Sunday, or month end), a 15-minute background keep-alive reuses sessions without typing passwords, a tile's Refresh refreshes one program, and pulling the dashboard down asks before refreshing everything.
- Sorting by category, type, name, or a custom drag order; an animated opening screen.

## Prerequisites

- Android Studio Rabbit 2 (2026.2.2 Patch 1) or newer
- JDK 17 or newer
- Android SDK Platform 36, with `ANDROID_HOME` pointing at the SDK (default `%LOCALAPPDATA%\Android\Sdk`)

## Build

```powershell
git clone https://github.com/bendourthe/MileStone.git
cd MileStone
.\gradlew.bat assembleDebug
```

The debug APK is written to `app\build\outputs\apk\debug\app-debug.apk`. Run the unit tests and lint with `.\gradlew.bat testDebugUnitTest lintDebug`.

## Install on a phone

Enable Developer options and USB debugging on the phone, connect it, accept the RSA prompt, then run:

```powershell
adb install -r app\build\outputs\apk\release\app-release.apk
```

## Release signing

`.\gradlew.bat assembleRelease` needs a signing key and fails with "Release signing is not configured: see README Release signing" until one is set up. Create a keystore outside the repository; `keytool` prompts for both passwords so they never reach PowerShell history:

```powershell
New-Item -ItemType Directory -Force $env:USERPROFILE\keys
keytool -genkeypair -v -keystore $env:USERPROFILE\keys\milestone-release.jks -alias milestone -keyalg RSA -keysize 4096 -validity 10000
```

Then create `keystore.properties` at the repository root (it is gitignored):

```properties
storeFile=C:/Users/<you>/keys/milestone-release.jks
storePassword=<store password>
keyAlias=milestone
keyPassword=<key password>
```

The build also accepts `MILESTONE_KEYSTORE_PATH`, `MILESTONE_KEYSTORE_PASSWORD`, `MILESTONE_KEY_ALIAS`, and `MILESTONE_KEY_PASSWORD` environment variables when `keystore.properties` is absent; the file is preferred over persistent environment variables. Keep an offline backup of the keystore: an APK signed with a different key cannot update an installed one. CI never signs builds.

## Page capture runbook

Selector work for a program needs a copy of its real balance page. Captures hold account data, so they stay on the developer's PC in the gitignored `app/src/test/resources/fixtures-private/` folder and never enter Git. Committed fixtures are synthetic.

1. Build and install the capture build, which installs beside the normal app as `com.bendourthe.milestone.capture`:

   ```powershell
   .\gradlew.bat assembleCapture
   adb install -r app\build\outputs\apk\capture\app-capture.apk
   ```

2. On the phone, open the capture build, sign in to the program once, open the page you need, and tap "Capture page" in the sign-in screen's top bar. In the capture build the window stays open after a read, so you can move to other pages and capture each one. The top bar shows the current page's host and path, with the query, the fragment, and identifier-like segments removed.
3. List the saved captures, then stream one through the sanitizer into the private folder. The sanitizer strips identifiers before anything is written on the PC, and `cmd /c` keeps the HTML bytes unchanged, which PowerShell piping does not:

   ```powershell
   adb shell run-as com.bendourthe.milestone.capture ls files/captures
   New-Item -ItemType Directory -Force app\src\test\resources\fixtures-private
   cmd /c "adb exec-out run-as com.bendourthe.milestone.capture cat files/captures/REPLACE.html | python -I app\src\capture\sanitize_capture.py app\src\test\resources\fixtures-private\REPLACE.html"
   ```

   Replace `REPLACE.html` with a file name from the list. Inspect a capture by structure only (tag, class, and attribute counts; no amounts or names), optionally filtered by a class-name substring:

   ```powershell
   python -I app\src\capture\inspect_capture.py app\src\test\resources\fixtures-private\REPLACE.html
   ```
4. Remove the capture build, which also deletes its sessions and captures. The capture build is debuggable, so anyone with USB access could read its sessions while it is installed:

   ```powershell
   adb uninstall com.bendourthe.milestone.capture
   ```

   Expected output: `Success`.

## Version

The current version is v0.11.0. It is recorded as the `0.11.0` heading in `CHANGELOG.md` and as `versionName = "0.11.0"` (`versionCode = 15`) in `app/build.gradle.kts`. Releases are tagged `vX.Y.Z` on `main`.

## Layout

| Path | Purpose |
|---|---|
| `branding/MileStone-icon.jpg` | Source artwork for the app logo and launcher icon: a stilt cabin under palm trees, a slate mountain, a navy airplane over a gold path, and gold stars on a dark navy field |
| `branding/split_mark.py` | Splits the in-app mark into the layers the opening animation builds |
| `app/` | The Android app module: Kotlin sources, resources, unit tests, and on-device tests |
| `.github/workflows/ci.yml` | Pull-request CI: unit tests, lint, debug build, schema drift and private-fixture guards, secret scan |
| `README.md` | This file |
| `CHANGELOG.md` | Version history in Keep a Changelog form |
| `CLAUDE.md` | Short project notes for coding sessions |
| `docs/DEVLOG.md` | Release index, one line per shipped release |
| `docs/README.md` | Map of the documentation tree |
| `docs/todos.md` | Living progress tracker |
| `docs/handbooks/` | Living technical overview |
| `docs/decisions/` | Architecture decision records, added when a decision is made |
| `docs/releases/v0/v0.12/` | Active v0.12 known gaps, carried from v0.11 |
| `docs/archives/README.md` | Closed minor archive index |
| `docs/archives/v0/v0.11/` | Closed v0.11 plans, evidence, and known gaps |
| `docs/archives/v0/v0.10/` | Closed v0.10 plans, evidence, and known gaps |
| `docs/archives/v0/v0.9/` | Closed v0.9 plans, evidence, and known gaps |
| `docs/archives/v0/v0.8/` | Closed v0.8 plans, evidence, and known gaps |
| `docs/archives/v0/v0.7/` | Closed v0.7 plans, evidence, and known gaps |
| `docs/archives/v0/v0.6/` | Closed v0.6 plans, evidence, and known gaps |
| `docs/archives/v0/v0.3/` | Closed v0.3 plans, evidence, and known gaps |
| `docs/archives/v0/v0.2/` | Closed v0.2 plans, evidence, and known gaps |
| `docs/archives/v0/v0.1/` | Closed v0.1 plans, evidence, and known gaps |

## Version control

This directory is a git repository. `main` is the release branch. `develop` is the integration branch. The remote `origin` is `https://github.com/bendourthe/MileStone.git`.

Work branches use these prefixes and merge through `develop` into `main`: `feat/`, `fix/`, `refactor/`, `ci/`, `docs/`, `chore/`, `test/`.
