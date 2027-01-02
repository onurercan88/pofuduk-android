# Pofuduk Android — Release checklist (1.0.0, Google Play, Turkey only)

Steps marked **(you)** need your accounts, passwords or decisions — Claude never enters them.

## 1. Upload key (you, once) ✅ created 2026-11-20 (`C:\Source\pofuduk-keys\pofuduk-upload.jks`, CN=Pofuduk)
Keep the keystore and its passwords **outside the repo** and back them up (losing the upload key needs a Play reset).
Easiest: `scripts\create-upload-key.ps1` (hidden password prompt, writes `keystore.properties`). Manual alternative:
```powershell
& "$env:USERPROFILE\Android\jdk\jdk-17.0.21.1+2\bin\keytool.exe" -genkeypair -v -keystore C:\Source\pofuduk-upload.jks -alias pofuduk-upload -keyalg RSA -keysize 4096 -validity 10000
```
Then create `C:\Source\PofudukAndroid\keystore.properties` (git-ignored):
```
storeFile=../pofuduk-upload.jks
storePassword=…
keyAlias=pofuduk-upload
keyPassword=…
```

## 2. Build the bundle
```powershell
scripts\gradle.cmd :core:test :app:bundleRelease
```
Output: `app\build\outputs\bundle\release\app-release.aab` (R8 on; ~21 MB bundle since 1.0.16: the map library has
native code for four processor types, a phone gets only its own, about 11 MB installed).
Before every release: bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.

## 3. Privacy policy page ✅ published 2026-11-20
`docs/gizlilik.html` + `docs/index.html` → GitHub Pages from `main` / `docs`:
```powershell
gh api -X POST repos/onurercan88/pofuduk-android/pages -f "source[branch]=main" -f "source[path]=/docs"
```
URL: https://onurercan88.github.io/pofuduk-android/gizlilik.html

## 4. Play Console (you)
Status 2026-11-23: personal developer account "Pofuduk Apps" verified (identity: address proof needed, ID card alone was
rejected; phone verified). App created: "Pofuduk: Konuşan Hava Durumu", `com.pofuduk.app`, Türkçe, App, Free,
Play App Signing terms accepted, automatic protection (installer check) on by default. App content declarations and
store listing (texts + graphics, AI label: none) saved. Internal testing release 1 (1.0.0) published to the email
list "Pofuduk iç test"; join link https://play.google.com/apps/internaltest/4700048428489224599.
Closed testing – Alpha set up (Türkiye only, same email list, feedback → GitHub issues, release 1 (1.0.0)); all 14
changes sent to Google for review 2026-11-23 (managed publishing off: goes live when approved). Tester opt-in:
https://play.google.com/apps/testing/com.pofuduk.app. Approved the same day: closed track active ("Available to selected
testers", 2026-11-23 14:54). List raised to 15; 12 opted in on 2026-11-24 (14-day period started). Earliest
production application: 2026-12-08 (keep ≥ 12 opted in until then). Release 2 (1.0.1) on the closed track sent for
review and approved 2026-11-24 (live for testers; 100 %, tr-TR notes; only warning: native debug symbols).
Release 3 (1.0.2) on the closed track sent for review and approved 2026-11-30 (same settings and warning).
Release 4 (1.0.3) on the closed track sent for review and approved 2026-11-30 (same settings and warning).
Release 5 (1.0.4, long-range screen) on the closed track sent for review 2026-12-02 (same settings and warning).
Release 6 (1.0.5, + GEM/ICON comparison) sent for review 2026-12-02 in place of release 5 (Play restarted the review);
approved and live 2026-12-02 23:32.
Release 7 (1.0.6, iOS parity up to 2cd1f6c) on the closed track sent for review 2026-12-04 (same settings and warning);
approved and live 2026-12-04 19:14.
Release 8 (1.0.7, iOS parity up to e624b59) on the closed track sent for review 2026-12-06 (same settings and warning);
approved and live 2026-12-06 12:18.
Release 9 (1.0.8, snow wording + long-range day names, iOS 070b0fe) on the closed track sent for review 2026-12-07
(same settings and warning); approved and live 2026-12-07 15:31.
Release 10 (1.0.9, "Yarın" card + clothing wording, iOS 1c16aad) on the closed track sent for review 2026-12-07
(same settings and warning); approved and live 2026-12-07 21:33.
Release 11 (1.0.10, meteorology quiz iOS c191bde + snow pronunciation iOS 0ef9863) on the closed track sent for
review 2026-12-08 (same settings and warning). Releases during the test have not reset the day counter so far (it
showed 13 days with 12 testers on 2026-12-08). Approved and live 2026-12-08 17:00; later that evening the
dashboard showed all three closed-test criteria met and "Apply for production" offered (not clicked).
Release 12 (1.0.11, mini game, iOS 2ca1e9c) on the closed track sent for review 2026-12-08 (same settings and
warning); the review was restarted minutes later to add the new store description. Published 2026-12-08.
Release 13 (1.0.12, iOS-order home screen) sent for review 2026-12-10 (closed track, 100 %), published the same day.
Release 14 (1.0.13, long-range screen, mini game follows the finger) sent for review 2026-12-10 (closed track, 100 %), published the same day.
Release 15 (1.0.14, a number ending a sentence is read right) sent for review 2026-12-10 (closed track), published the same day.
Release 16 (1.0.15, look closer to iOS: rounded font, own icons, softer buttons) sent for review 2026-12-10 (closed track, 100 %).
Release 18 (1.0.17, Sky World) approved and live 2026-12-15. Release 19 (1.0.18, snow/sun/hail/thunder questions, places
outside the provinces, real hail, Yıldırım fix) sent for review 2026-12-17 (closed track, 100 %, same warning). Upload
note: the built-in browser cannot send a 21 MB bundle, so the owner picks the file in the upload box; Claude fills in the rest.
1. Developer account (personal accounts: identity verification; new personal accounts must run a **closed test with ≥ 12
   testers for 14 days** before production access).
2. Create app: name, default language Türkçe, App, Free.
3. **Play App Signing**: accept (Google keeps the app signing key; you upload with the upload key).
4. Store listing: texts and graphics from `PLAY_STORE.md` / `docs/store/`.
5. App content: privacy policy URL, ads = no, app access = all features available, content rating (IARC),
   target audience (recommend 13+), data safety (proposal in `PLAY_STORE.md`).
6. Countries: Turkey only. Price: free.

## 5. Tests
1. **Internal testing**: upload the AAB, install via the Play link on a real phone. Check on device:
   location prompt flow, live forecast speed, Turkish TTS voice, **voice questions** (not verifiable on the emulator),
   notifications (rain/morning), "Verilerimi sil".
2. **Closed testing**: ≥ 12 testers opted in for 14 continuous days, then apply for production.
3. Pre-launch report (Play runs it automatically on the closed track): fix crashes/accessibility findings.

## 6. Production
Staged rollout (e.g. 20 % → 100 %), release notes from `PLAY_STORE.md`.

## Store graphics (regenerate when the UI changes)
Debug build only; run on the emulator (AVD `pofuduk35`):
```powershell
adb shell am start -n com.pofuduk.app/.MainActivity --ez art true
adb exec-out run-as com.pofuduk.app cat files/store-art/icon-512.png > docs\store\icon-512.png
adb exec-out run-as com.pofuduk.app cat files/store-art/feature-1024x500.png > docs\store\feature-1024x500.png
adb shell wm size 1080x1920
adb shell am start -n com.pofuduk.app/.MainActivity --es demo RAINY_AFTERNOON --es clock 2026-11-14T09:00 --es ask "'Yağmur saat kaçta başlayacak?'"
adb shell wm size reset
```
Other debug extras: `--es travel Bursa`, `--ez settings true`, `--ez matchDay true --es matchDayClub Fenerbahçe` ("Maç Günü", with `--es demo`; `--ez tellMatchDay true` also presses "Pofuduk anlatsın"), `--ez updateCard true` ("Pofuduk'un yeni sürümü var."); dark mode via `adb shell cmd uimode night yes`.
Play screenshot rule: the long side may be at most twice the short side (hence 1080×1920, not the emulator's 1080×2400).

## Before release — open items
- [ ] WeatherKit proxy (recommended): Apple key + Services ID, Cloudflare deploy and secrets, then
      `pofuduk.weatherkitProxyUrl` / `pofuduk.weatherkitAppKey` in `local.properties` before `bundleRelease`
      (`proxy/weatherkit-worker/README.md`). Check the footer shows the Apple Weather mark.
- [x] Open-Meteo (precipitation check, fallback, long range): confirmed non-commercial on 2026-12-02 (free, ad-free app).
- [ ] Real-device checks listed under 5.1.
- [ ] Final launcher icon art (currently a simplified vector; the 512 px store icon uses the real character renderer).
