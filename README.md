<p align="center"><img src="docs/logo.svg" width="128" height="128" alt="AndroidCraft logo"></p>

<h1 align="center">AndroidCraft</h1>

<p align="center"><a href="https://www.buymeacoffee.com/Un1que0ff"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-violet.png" alt="Buy me a coffee" height="50"></a></p>

<p align="center"><b>English</b> · <a href="README.ru.md">Русский</a> · <a href="README.de.md">Deutsch</a> · <a href="README.es.md">Español</a> · <a href="README.zh.md">中文</a></p>

**A small, fast, private web browser for Android phones** - the phone version of [BrowserCraft](https://github.com/Un1que0ff/BrowserCraft), with a strong built-in ad blocker, tab groups, bookmarks, Reader mode, a PDF viewer and a fully customisable interface, in five languages.

Written in Kotlin on top of **Android System WebView**, the Chromium engine Chrome uses, so pages render exactly like in Chrome. The interface is the same HTML/CSS/JS as BrowserCraft for Windows and Linux, made for fingers.

*Previously called **Suppa for Android**: renamed to AndroidCraft in version 0.2. Updating keeps everything - your settings, tabs, bookmarks and passwords stay (the app's package name, `com.suppa.browser`, did not change).*

---

## Screenshots

| | | |
|---|---|---|
| ![A page in the dark theme](docs/screenshots/page.png) | ![The tabs screen](docs/screenshots/tabs.png) | ![The menu](docs/screenshots/menu.png) |
| **A page** - it gets the whole screen; the address bar slides away with your finger while you scroll | **The tabs screen** - every tab as a tile with a picture of its page | **The ≡ menu** - in the browser's theme |
| ![Reader mode](docs/screenshots/reader.png) | ![A PDF in the tab](docs/screenshots/pdf.png) | ![Settings - ad blocker](docs/screenshots/settings-privacy.png) |
| **Reader mode** - just the article, in your theme | **PDF files open in the tab** (PDF.js) | **Settings -> Privacy** - the ad blocker's filter lists, YouTube and Spotify |

---

## Highlights

### Ad blocker (uBlock Origin's filter syntax)
- **Network blocking** and **element hiding** with EasyList, EasyPrivacy, uBlock filters and Quick fixes and the cookie-banner list, on by default.
- **Anti-ad scriptlets** - the `##+js(...)` rules of the lists run in the page before its own scripts: they defuse ad scripts and "please turn off your ad blocker" walls (`set-constant`, `abort-on-property-read`, `abort-current-script`, `json-prune`, `no-setTimeout-if`, `no-fetch-if`, `window.open-defuser` and more).
- **Procedural hiding** - `:has-text()`, `:upward()`, `:remove()`, `:style()`, `:matches-css()`... for the sites that hide their ads cleverly.
- **More filter lists** (Settings -> Privacy -> Filter lists): uBlock Privacy and Unbreak, AdGuard Base, **AdGuard Mobile Ads**, AdGuard Tracking Protection, Peter Lowe's list; annoyances (Fanboy's Annoyance and Social, AdGuard Annoyances); safety (uBlock Badware and Resource abuse, the Malicious URL Blocklist); regional lists (German, Russian, Spanish, Chinese).
- **YouTube** - video ads that still get through are muted, jumped to their end and the **Skip** button is tapped like a finger; **Hide YouTube Shorts** (optional).
- **Spotify web player** - ad requests blocked, an ad that still plays is muted and skipped, "Upgrade" boxes hidden.
- **≡ -> Ad blocker**: how many requests were blocked on this page, allow ads on one site, update the lists. Your own rules: `.txt` files in `scripts/filters`.
- **Clean links** with the rules of [ClearURLs](https://github.com/ClearURLs/Rules) - tracking parts of addresses are taken out before a page opens, and tracking redirects (`google.com/url?q=...`, `l.facebook.com/l.php?u=...`) go straight to their target.
- **Cookie popups answered for you** - **only necessary cookies** ("Reject all") by default, or "Accept all".
- **Google: Web only** - a switch on Google's result pages: plain web results, without AI Overview and ads, for every search until you turn it off.

### The phone
- **The page gets the whole screen** - it reaches the bottom edge, and the **address bar slides away while you scroll down** and comes back when you scroll up.
- **Pull down to reload** - at the top of a page, pull down until the circle fills and let go. It stays out of the way of lists, maps and games that use the swipe themselves.
- **Swipe on the address bar** - sideways for the previous / next tab, down for the tabs screen.
- **Tabs in their own screen** - every tab as a **tile with a picture of its page**. Tap = switch, × or swipe = close, long press = menu, drag onto another tile and hold = **tab group**.
- **Links from other apps open reliably** - also from apps that use "custom tabs" (mail, chat and social apps). Back returns to the app the link came from.
- **Suggestions while you type** - open tabs, bookmarks, history and the **link you copied**; all looked up on the phone.
- **Picture in picture** for full-screen videos, **Search selected text** from any app, **Add to home screen**, **Save page for offline**, **Open in app**.

### Reading and files
- **Reader mode** - the article as clean text in your theme, serif or sans, bigger or smaller ([Readability](https://github.com/mozilla/readability) by Mozilla).
- **PDF viewer** - PDF files open in the tab with page number, zoom, fit to width and Save ([PDF.js](https://mozilla.github.io/pdf.js/) by Mozilla, Apache-2.0; included, nothing is downloaded).
- **Flash content** - old `.swf` games and animations play with [Ruffle](https://ruffle.rs/), loaded only on pages that have Flash.

### Privacy and safety
- **Secure connections first** - http:// links try https:// first; a site without a secure version asks before it opens.
- **Site permissions remembered** - camera, microphone and location are asked once per site; pop-ups a site opens by itself are blocked.
- **Saved passwords** - encrypted with a key that never leaves the phone; showing, copying and exporting ask for your fingerprint, face or screen lock. **Strong passwords** offered in sign-up forms. **Sync with BrowserCraft** on your PC through Dropbox or Google Drive: passwords, addresses, cards and bookmarks in one file encrypted with your passphrase.
- **Addresses and payments** - save addresses, cards and PayPal accounts (Settings -> Addresses and payments, or offered after you send a form). A **Fill in** button under a form's field fills them in; the website never sees the list, a card needs your fingerprint, face or screen lock, and the security code (CVV) is never saved.
- **Incognito tabs** with their own cookie store, no screenshots of them. No account, no telemetry, no analytics.

### Your look
- **Languages**: English, Русский, Deutsch, Español, 中文 (Settings -> Appearance; *Automatic* follows the phone).
- OLED (pure black) / darker / dark / light / lighter theme, a tint over the whole interface, any accent colour, every interface colour, round or squircle corners, five icon styles, interface scale. **The app icon takes your accent colour.**
- Address bar at the top or the bottom.

Also: history, downloads, bookmarks with folders, find in page, desktop site, text size, dark websites, zoom on every site, backup and restore, password import and export, default browser, updates from GitHub with **What's new**, your own user scripts and interface files (`Android/data/com.suppa.browser/files/scripts`).

Not available: Chrome extensions (Android's WebView has no extension support).

## Install

**Requirements:** Android 10 or newer with an up-to-date Android System WebView.

Get `AndroidCraft-<version>-android.apk` from the [Releases](../../releases) page and open it on the phone (Android asks once to allow installing apps from your browser or file manager). AndroidCraft then updates itself from GitHub.

## Build it yourself

- **On Windows:** double-click **`build.bat`**. It installs what is missing into `%LOCALAPPDATA%\SuppaAndroidTools` (Java 17, the Android SDK, Gradle; no administrator rights), creates your own signing key once in `%LOCALAPPDATA%\SuppaBrowser-android` (keep it: Android only installs an update over AndroidCraft when it is signed with the same key) and builds `dist\AndroidCraft-<version>-android.apk`.
- **On GitHub:** every push builds the APK (Actions -> *Release* -> the run -> Artifacts). *Release* -> **Run workflow** (or pushing a tag `v<version>`) publishes it as a release. Put your signing key in the repository's secrets first (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_PASSWORD` - see the top of `.github/workflows/release.yml`). *Screenshots* takes the pictures above on an Android emulator.

The version is in `version.txt`; release notes are in `docs/release-notes/<version>.md` (they are also the app's *What's new*).

## Code layout

| Path | What it is |
|---|---|
| `shared/` | The interface shared with BrowserCraft (`ui.html`, `ui.css`, `ui.js`, `menu.html`, `settings.html`, `history.html`, `downloads.html`, `newtab.html`, `cookies.js`, `youtube.js`, `i18n.js` and `lang.json` - the languages) |
| `scripts/` | The phone parts: `mobile.css` / `mobile.js` (tabs button, suggestions, swipes), `tabs.html` (the tabs screen), `page.js` (passwords, filling in addresses and cards, blob downloads, procedural ad hiding), `scriptlets.js` (anti-ad scriptlets), `spotify.js`, `google.js` (Web only), `flash.js`, `reader.js` + `readability/`, `pdf.html` + `pdfjs/` |
| `app/src/main/java/com/suppa/browser/` | The host: `MainActivity`, `Tabs`, `Bar`, `Popup` / `Menus`, `Switcher` (tabs screen), `Saved` (bookmarks), `AdBlock` (filter lists, network rules, cosmetic rules, scriptlets), `Content` (page scripts), `Links` (ClearURLs, HTTPS first), `Pdf`, `I18n`, `Passwords`, `Autofill` (addresses, cards, PayPal), `History`, `Downloads`, `Updater`, `Backup`, `Prefs`, `Bridge`, `Gestures`, `Extras`, `Icons`, `CustomTabs` |
| `.github/workflows/` | `release.yml` (APK and releases), `screenshots.yml` (README pictures on an emulator) |
| `build.bat` | Installs the tools and builds the APK on Windows |

## Credits

[Readability](https://github.com/mozilla/readability) and [PDF.js](https://github.com/mozilla/pdf.js) by Mozilla (Apache-2.0), [Ruffle](https://github.com/ruffle-rs/ruffle) (MIT / Apache-2.0, loaded from cdn.jsdelivr.net when needed), the rules of [ClearURLs](https://github.com/ClearURLs/Rules) (LGPL-3.0, downloaded), the filter lists of [EasyList](https://easylist.to/), [uBlock Origin](https://github.com/uBlockOrigin/uAssets), [AdGuard](https://github.com/AdguardTeam/AdguardFilters), [Fanboy](https://www.fanboy.co.nz/), [Peter Lowe](https://pgl.yoyo.org/adservers/) and [URLhaus](https://gitlab.com/malware-filter/urlhaus-filter) (downloaded from their makers). The scriptlets are AndroidCraft's own code with the names and arguments of [uBlock Origin's](https://github.com/gorhill/uBlock/wiki/Resources-Library).

## License

[MIT](LICENSE)
