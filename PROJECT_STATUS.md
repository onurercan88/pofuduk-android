# Pofuduk Android — Project Status

Updated: 2026-11-20

## Done (Phase A1)
- [x] Separate repo `C:\Source\PofudukAndroid` (iOS repo untouched); Kotlin + Compose, minSdk 26, target 36, AGP 8.11.1, Kotlin 2.1.21
- [x] Toolchain on Windows: JDK 17, Android SDK (platform 36, build-tools 35), Gradle 8.14.3 wrapper (`scripts\gradle.cmd`)
- [x] `core` port of iOS PofudukCore: models, summary/personality/clothing/travel engines, conversation (parser, resolver, answers),
      rain + morning notifications, subtitles + lip sync, tap reactions, provinces, Open-Meteo provider, fallback + cache repository,
      CAP/MGM alerts, location policy, demo data
- [x] `core` tests: 145 passing (+1 opt-in live test skipped). iOS-only tests not ported: WeatherAPI (not shipped), IP location
      (WeatherAPI-based), Apple Weather builder + cross-check (WeatherKit, Phase A6). Added: stored log, coarsening, XXE rejection
- [x] App: Compose home on labelled demo data (6 scenarios), TTS tr-TR with sentence + word sync, lip sync, Canvas character with
      sunglasses/umbrella/umbrella hat/scarf/kite, weather effects, tap reactions + giggle, typed questions, clothing, hourly, advice,
      dark + night theme, Remove-animations support, no permissions, no backup
- [x] Debug APK builds without warnings
- [x] Emulator run (AVD `pofuduk35`, Pixel 7, Android 35 Play image, WHPX): speaks Turkish (Google TTS embedded tr-TR voice),
      sentence + word highlight and lip sync confirmed — `docs/screenshots/`
- [x] GitHub https://github.com/onurercan88/pofuduk-android (public) + CI (`:core:test` + `:app:assembleDebug`)

## Done (Phase A2 — live forecast + location, 2026-11-20)
- [x] Live Open-Meteo via `CachedWeatherRepository` (file cache in `cacheDir`, 30 min fresh, offline ≤ 6 h labelled "Güncel olmayabilir")
- [x] Location: Pofuduk's explanation before the system prompt; `ACCESS_COARSE_LOCATION` only, foreground only, no Play Services;
      fused → network → GPS (timings updated 2026-11-24, see below); fix coarsened to 2 decimals before use
- [x] Reverse geocoding (platform Geocoder, tr-TR) with offline nearest-province fallback (`TurkishProvinces.nearest`, tested)
- [x] Picker: 81 provinces offline + district search (Geocoder, Turkey bounding box); header opens it
- [x] States: loading / failed (retry, choose city) / needs location (allow, settings, choose city); pull-to-refresh;
      Open-Meteo attribution + retrieval time in footer; demo mode kept behind "Örnek verilerle göster"
- [x] Emulator verified: explanation → approximate-location prompt → Kadıköy, İstanbul live briefing (location 77 ms, forecast 1.1 s);
      Alanya search → Antalya forecast spoken — `docs/screenshots/`
- [x] core tests: 146 passing (+1 opt-in live skipped)

## Done (Phase A3 — voice questions, 2026-11-20)
- [x] `SpeechRecognitionService`: tr-TR, partial results into the ask field, ≤ 10 s per question, final result sent automatically;
      on-device recognizer when available, falls back to the regular service (prefer offline) with a disclosure when the
      Turkish on-device pack is missing; `RECORD_AUDIO` requested only on the first mic tap
- [x] Listening/thinking moods; suggestion chips; Return sends (3-line field)
- [x] `core/WeatherQueryService` (moved from the iOS app layer, now tested): other provinces, travel answers compared with
      the current place (origin failure tolerated), demo answers labelled; `DemoWeatherRepository`
- [x] Emulator: travel question answered with live data; mic permission prompt + honest "no Turkish speech pack" message
      (emulator has no Turkish recognition pack) — `docs/screenshots/`
- [x] core tests: 153 passing (+1 opt-in live skipped)

## Done (Phase A4 — notifications + background refresh, 2026-11-20)
- [x] `core/NotificationPlanner` (rain/wind/storm/temperature + morning, dedup log; never from demo data) + tests — core 156 tests
- [x] App: `AppGraph` (shared by UI + background), channels per category, `NotificationScheduler` (window alarm + Doze
      fallback, shown-once record, > 30 min late → dropped), `RefreshWorker` hourly (network constraint, only when enabled)
- [x] "Pofuduk Günaydın" in the app (once per day, auto-speak or text-only) and on resume; settings screen (morning time,
      auto-speak, morning notification, categories, lead time, probability, quiet hours, planned list, honest "how it works")
- [x] Emulator (clock moved by hand): permission asked only when turned on; storm at 16.00 → alarms for 15.30 → notification
      delivered inside the 10-min window, second alarm skipped ("already shown"); morning greeting spoken at 08.00
- [x] 2026-12-25 (owner: "günaydın bildirimi iOS'ta düzgün çalışmıyor olabilir"): the next 7 mornings are planned at once, without a
      forecast too; up to 3 h late instead of 30 min; alarms set again after a restart or a new time zone (`RestartReceiver`); channel
      with sound (`pofuduk.good_morning`); the switch shows whether it really comes. Emulator: delivered, a second time chosen the
      same day, asleep (Doze), after a restart, permission taken and given back. Details: iOS `NOTIFICATIONS.md`
- [x] Fixes found while testing: replanning no longer cancels due-but-undelivered (in-flight) alarms; notification texts use clock
      times on Android (`RainNotificationEngine(relativeTimes = false)`) because delivery may shift; "denied" note only after asking;
      Android wording for denied location (no IP option)

## Done (Phase A5 — settings, travel, polish, 2026-11-20)
- [x] Settings: style, length, Turkish voice picker (installed offline voices), speech rate, voice preview, subtitle size
      (also scales with system font), location, sources (Open-Meteo, MGM), privacy note, "Verilerimi sil" (confirmed;
      clears location, cache, notification/morning settings, personalization, context; cancels pending notifications), version
- [x] Travel screen: destination search (provinces offline + geocoder, Turkey only), departure/return dates, comparison
      with the current place, daily rows, packing list, "Pofuduk anlatsın"; `core/TravelWeatherService` + tests
- [x] Home: travel entry card, MGM official-page card (no unofficial warnings), subtitle size applied
- [x] Fix: cache entries dated in the future (device clock moved back) are never treated as fresh (+test) — core 159 tests
- [x] Accessibility: 200% font checked on home (wraps, nothing clipped), labels via uiautomator, decorative emoji hidden

## Done (Phase A7 prep — release readiness, 2026-11-20)
- [x] Version 1.0.0 (code 1); release signing via git-ignored `keystore.properties`; unsigned `bundleRelease` in CI
- [x] R8 release (1.45 MB APK / 3.6 MB AAB) installed on the emulator: forecast cache + preferences JSON work after shrinking
- [x] Store art from the character renderer (debug `--ez art true`): 512 icon, 1024×500 feature graphic, launcher foreground PNGs
- [x] 7 phone screenshots 1080×1920 (demo + fixed clock via debug extras `demo/clock/ask/travel/settings`; `AppClock`)
- [x] `PLAY_STORE.md`, `RELEASE_CHECKLIST.md`, `docs/gizlilik.html` (Android privacy policy) + `docs/index.html`
- [x] Fixes: travel default date and screen dates follow the app clock; a question asked before TTS is ready is no longer
      overwritten by the pending auto-briefing; location asks all providers at once (10 s budget instead of up to 24 s)

## Done (iOS parity, 2026-11-24 — iOS 8ee0cef, 3d1d426, 9cc065e, 2adb5ce)
- [x] Location: one shared in-flight fix, 12 s budget, fresh cached fix ≤ 2 min, fallback ≤ 30 min, coarse fixes ≤ 25 km accepted;
      failed fix → last GPS place ≤ 12 h as `LAST_KNOWN` with badge "Son bilinen konum · yenilemek için aşağı çek"
      (`lastPlaceAt` stored only for real fixes); privacy page updated
- [x] Rain while already raining (`LaterPrecipitationRelation`: continues / intensifies / resumes) in briefing, answers, morning
- [x] Umbrella answer follows hourly data (daily probability only without hourly data)
- [x] Speech: `SpeechTextNormalizer` (spoken "14", "9 30", "ultraviyole", "Meteoroloji"; subtitles unchanged, word ranges mapped
      back); "Ses tonu" (Pofuduk 1.12 default / Doğal 1.0 — Android had no pitch before); hint + "Ses verilerini aç" when only a
      basic Turkish voice is in use; best voice re-picked on resume; clearer MGM card text
- [x] core tests: 200 passing (+1 opt-in live skipped); emulator: live Apple Weather forecast, settings tone picker
- [x] Home layout (design items 2 + 4): current-conditions card right under the character; ask field pinned to the bottom
      (safe-drawing insets incl. IME + nav bar), suggestions stay in the scroll; hourly row with Canvas weather icons
      (day/night from sunrise/sunset), edge fade and a peeking next hour. Checked light/dark/1.5× font on the emulator;
      docked soft keyboard not verified (emulator Gboard only floats)

## Done (missed rain, 2026-11-30 — iOS c878596)
- [x] Open-Meteo second opinion for fresh Apple forecasts (precipitation from either source counts, now + 24 h; daily
      values updated; footer "Yağış kontrolü: Open-Meteo.com (CC BY 4.0)" only when used); wet windy Apple hours show
      rain; briefing and today's rain answer say the remaining amount (≥ 1 mm, not snow); privacy page + docs updated
- [x] Rain answer while it is already raining (iOS f370cc5): "Şu an yağmur var ve yaklaşık N saat daha sürebilir." /
      "…; sürüp sürmeyeceği kesin değil, yağış ihtimali yüzde N civarında." instead of a start time
- [x] Day answer (iOS f408725): daily drizzle/rain that no hour or probability backs up → sky from the hours and
      "yer yer hafif çisenti olabilir ama belirgin bir yağış beklenmiyor." (no "çisentili" + "yağış beklenmiyor")
- [x] core tests: 207 passing (+1 opt-in live skipped)

## Done (snow wording + day names, 2026-12-07 — iOS 54e4067, 070b0fe)
- [x] Open-Meteo snow is said as snow everywhere; long-range days 3–7 are said with their date ("13 Aralık Pazar")
- [x] core tests: 381, 4 skipped, 0 failures; shipped in 1.0.8, not yet checked on a device

## Done (tomorrow card, 2026-12-07 — iOS 2c1c1fe, 1c16aad; in 1.0.9 (code 10), sent for review 2026-12-07)
- [x] "Yarın" card under the hourly strip: Gece / Sabah / Öğle / Akşam, headline that says when, wind line
- [x] Open-Meteo precipitation check runs to the end of tomorrow (was 24 h)
- [x] Layered clothing advice starts with "Katmanlı giyin;", so "iyi olur" is not said twice
- Later ported: "Yarın Ne Giysem?" (1.0.12) and the days after tomorrow (long-range screen, 2026-12-10)

## Done (meteorology quiz, 2026-12-08 — iOS c191bde = build 55; in 1.0.10 (code 11))
- [x] "Bilgi Yarışması" card → full-screen quiz; rules and flow in core `quiz/` (`QuizController` = iOS view model),
      165 questions copied byte for byte into `core/src/main/resources/quiz/`, quiz speech rules in the normalizer
- [x] Same behaviour as iOS: countdown waits for the reading (not with sound off / TalkBack), spoken words marked in
      place, statistics only on device (reset there or by "Verilerimi sil"), no "furthest question" record
- [x] core tests: 458 (4 skipped), 0 failures. Emulator: full 15-question round, joker, leave dialog, time-out while
      away, statistics reset, "Verilerimi sil", large text, dark mode; minified release APK plays and keeps history
- [ ] Not checked on a real phone or with TalkBack
- [x] Snow speech rules added to 1.0.10 (iOS 0ef9863): spoken text only gets "kar yağışı" / "kar yağışlı" /
      "kar örtüsü"; no quiz sentence changes. core tests: 460 (4 skipped), 0 failures
- [ ] (you) Listen on an Android phone: whether its voice reads "kar" as "kâr" has not been heard, only on iOS

## Done (mini game, 2026-12-08 — iOS 2ca1e9c = build 58; 1.0.11 (code 12), published 2026-12-08)
- [x] "Pofuduk'un Hava Macerası": tap Pofuduk → invitation → three lanes, 45 s, 3 lives, stars/suns, umbrella shield,
      best score on device (cleared by "Verilerimi sil"); rules and flow in core `minigame/` (`WeatherAdventureController`
      = iOS view model), drawn on Compose Canvas, sounds computed in the app, no new library or permission
- [x] Android only: Back pauses / closes, drags excluded from the edge back gesture, no audio focus (other
      apps' sound untouched), portrait while the game is open; sounds follow the media volume (iOS: silent switch);
      the random sky differs from iOS for the same seed
- [x] core tests: 507 (4 skipped), 0 failures. Emulator: minified release APK from invitation to game over, replay and
      home, best score kept over a restart and cleared by "Verilerimi sil"; debug build: victory, pause via button/Back/
      Home/edge swipe, night + dark mode, large text, sound off
- [ ] (you) Play on a real phone: how the sounds and vibration feel, dragging (also near the screen edge), TalkBack

## Done (long range, 2026-12-02 — iOS up to 63858f4)
- [x] "Önümüzdeki Günlerde Hava Nasıl?": core `longrange/` ported from iOS PofudukCore/LongRange (Open-Meteo GEFS
      ensemble as the main source, ECMWF IFS ensemble as second model for snow + model comparison, analysis,
      interpretation, scenario agreement, plain Turkish summary incl. snow/wind/humidity/pressure, narration)
- [x] Not ported on purpose: the iOS published-GEFS pipeline (GRIB2 decoder, NOMADS resolver, published files,
      forecast job; its schedule was cancelled on iOS), terrain height lookup (Open-Meteo corrects heights itself),
      `EnsembleReportFormatter` (console only), MGM warning parser (warnings stay off)
- [x] App: home entry card, full-screen report with canvas charts (temperature, rain/snow share, snow depth, wind,
      pressure, humidity, SPAG member lines + PXX picker, AVG/SPR table), "Pofuduk anlatsın" and the question
      "Detaylı hava analizini anlat." (also a suggestion chip) told part by part (`Briefing.followUps`), settings
      attribution (Open-Meteo, ECMWF), "Verilerimi sil" clears the long-range cache, privacy page row
- [x] Verified on the emulator: demo + live Istanbul (31 GEFS + 51 ECMWF members, snow days, comparison sentences),
      narration moves from part to part with TTS
- [x] GEM + ICON comparison (iOS 77dd6a6): Canada's GEM (21 members, 16 days) and Germany's ICON (40 members, 7.5 days)
      via Open-Meteo, comparison only; reliability text names how many models and who agrees per period; sources
      card/settings/privacy page credit ECCC and DWD. Live Istanbul on the emulator: four models, per-model rain clashes
- [x] core tests: 364 (4 skipped: 3 opt-in long-range live tests + 1 live provider test)
- [x] ECCC (GEM) and DWD (ICON) licence texts read 2026-12-25: both allow this use, commercial too, when the source is named; no logos, no
      endorsement. The "Veri kaynağı" card names both and links to them (ECCC moved its page to /open-data/en/licence/; the old
      address forwards in a browser)

## Done (iOS parity, 2026-12-04 — iOS core/app in sync up to 2cd1f6c)
- [x] Open-Meteo "now" (iOS 16b805d): a rain code (61/63/80/81) with under 0.1 mm measured shows drizzle at most; heavy
      rain/storm/snow never downgraded, unknown amount keeps the code; also fixes the second-opinion merge of "now"
- [x] Location (iOS de7ee7d): the device fix is tried a second time before GPS_UNAVAILABLE; a recent last-known place
      is used at once and a denied permission is never retried (iOS-only permission settling not needed on Android)
- [x] Open-Meteo request coordinates with 2 decimals (iOS d37cb3e); every place source was already rounded to 2
- [x] Long range: shorter several-models text (iOS 0e0f738) and each model's own run time in the header (iOS 40278e8);
      live Istanbul on the emulator: four run times (GEFS/ECMWF 09:00, GEM/ICON 03:00), shortened sentences
- [x] Not ported: Apple Watch app/complication (no Wear OS app yet), iOS store/status commits
- [x] core tests: 372 (4 skipped, opt-in live tests)

## Done (iOS parity, 2026-12-06 — iOS core/app in sync up to e624b59)
- [x] Location (iOS 60f615c): with "Son bilinen konum" shown the device fix is retried by itself, once 3 s after the
      load and on return to the foreground (core `LastKnownLocationRetry`). Same name + district only drops the badge
      (no reload), another place loads silently, no fix changes nothing; a load cancels a pending retry
- [x] Nothing to port: df16424 (Android notifications already name clock times), 2f76cda (iOS-only `CLError.denied`;
      the Android Issue sheet already retries and `onResume` reloads it when authorized)
- [x] core tests: 377 (4 skipped); app compiles. Not checked on a device (needs a failed fix after a long idle)

## Done (closing sentence follows the air, 2026-12-10 — iOS fix of the same day; in 1.0.12)
- [x] Cold, cool or very hot but inviting sky: said in one sentence before the clothing advice, no "Harika bir gün!"
      after it; friendly rain closing reworded as on iOS. Core tests 510 passing. Not checked on emulator or phone

## Done (home screen in the iOS order, 2026-12-10 — in 1.0.12)
- [x] Header, temperature above Pofuduk, speech card with stop / pause / replay inside (invitation in its place),
      hours, tomorrow, "Yarın Ne Giysem?" (detail with Bugün/Yarın), long range, travel, quiz, advice, MGM;
      suggestions moved into the ask bar (while typing). Today's low/high, humidity, wind, UV are in "Saatlik"
- [x] Android only: no TTS pause, so going on repeats the sentence; Pofuduk is smaller on short screens
- [x] Checked on the emulator (411x914 and 360x640 dp, font 1.0 / 1.3 / 2.0). With large text on a small screen,
      or at 2.0, the play button is one scroll down
- [ ] (you) Not checked on a real phone or with TalkBack

## Done (mini game: Pofuduk follows the finger, 2026-12-10 — iOS b8efeb6; in 1.0.13)
- [x] Relative drag from anywhere on the field (x1.25), he stays where the finger leaves him; arrows and gusts still
      move whole lanes; nothing is skipped over; 4 core tests; tried on the emulator, not on a real phone

## Done (long-range screen reorganised, 2026-12-10 — iOS 5217f58; in 1.0.13)
- [x] Texts as bullet lists; "Yarından Sonraki Günler" (every day the forecast has, side by side, scrolling sideways);
      all charts in one card (swipe or tap a name); one "İlk bir hafta" card; the rest opens on tap, sources stay open
- [x] 524 core tests green (4 opt-in skipped); checked on the emulator with demo and live data, large text, dark theme
- [x] Apple Weather now 10 days, as on iOS: proxy `FORECAST_DAYS` 7 → 10, deployed to Cloudflare 2026-12-10 (owner's
      OK); checked on the emulator (10 days, 240 hours, 8 days after tomorrow); 9 proxy tests green
- [ ] (you) Not checked on a real phone or with TalkBack

## Done (a number ending a sentence is not read as an ordinal, 2026-12-10 — iOS fix of the same day; in 1.0.14)
- [x] Voice only (`SpeechTextNormalizer`): "yüzde 96." loses its full stop, before another sentence it becomes a comma;
      "15. soru" and "8. günden" stay ordinals. 525 core tests green (4 opt-in skipped)
- [ ] (you) Not heard on an Android voice

## Done (look closer to iOS, 2026-12-10 — in 1.0.15, in review on the closed track)
- [x] Own vector symbols (`ui/Icons.kt`) instead of emoji; shared buttons, badge and speech bubble (`ui/Components.kt`):
      round header buttons, capsule ask field, gradient + shadow main buttons, press spring; soft halo and cheeks on Pofuduk.
      Clothing item symbols and the 🔭 🧳 🧠 home cards stay emoji (as on iOS; owner's wish). Behaviour unchanged
- [x] 525 core tests green (4 opt-in skipped); emulator: home, settings, clothing, travel, long range, quiz, mini game,
      night, large text. Not tried on a real phone
- [x] Rounded font Nunito (variable, OFL 1.1; `res/font/nunito.ttf`, license in `assets/licenses/`), owner OK'd the
      download 2026-12-10; also in the long-range charts and the mini game labels

## Done (umbrella advice and "Yarın" order, 2026-12-11 — iOS 47ea76b, 043bf85; not released)
- [x] `core/UmbrellaAdvisor`: one source for the greeting, advice list, clothing, "şemsiye gerekir mi?" and the morning
      briefing; says the hours, never from the daily probability; rainy closing lines no longer ask for an umbrella
- [x] 2026-12-25, owner's report: the later rain is tied to the rain now ("Yağış saat 14.00 sonrasında ara verebilir, ama saat
      19.00 ile 20.00 arasında şemsiye yine lazım olabilir."), and what comes is told by its name (`PrecipitationWords`: both talks
      and the answers). Hail or a thunderstorm in a second wet period is warned about with its own hours, and the rain answer for a
      part of the day speaks for that part only. Same text as iOS for 4000 random days (compared once). In 1.0.24
- [x] "Yarın" card: Sabah, Öğle, Akşam, Gece (the night after; the demo data now covers three days)
- [x] 545 core tests green (4 opt-in skipped); debug app builds. Not tried on a phone
- [ ] Still iOS only: "Yol Durumu" (needs a paid, keyed traffic provider behind a proxy; owner's call), Apple Watch
      (no Wear OS app)

## Done (rain map "Yağış Haritası", 2026-12-11 — iOS 11cea5b, c390efa; not released)
- [x] Owner chose MapLibre + OpenFreeMap (`android-sdk-opengl` 13.8.0; styles `positron` / `dark`, no key). Same
      published images as iOS (`rain-map` data branch); logic and tests in `core/rainmap`; card under the hourly forecast;
      map names in Turkish, never capitalised ("TÜRKIYE"); demo mode draws sample showers
- [x] The library's `ACCESS_FINE_LOCATION`, `ACCESS_WIFI_STATE` and wifi feature are removed in the manifest;
      "Verilerimi sil" clears the map tile cache; privacy page, `PRIVACY.md`, `PLAY_STORE.md` updated (not published
      until pushed). The arm64 app grows by about 11 MB installed
- [x] 554 core tests green (4 opt-in skipped). Emulator, release build: live data, offline + retry, data delete; debug:
      dark, demo. Map text needs `-gpu host` (SwiftShader draws none). Not tried on a phone

## Done (rain map like iOS + "Toplam yağış", 2026-12-17; `312474c` + review fixes; 1.0.19 (code 20) on the closed track since 2026-12-18)
- [x] `RainMapDialog` restyled after the iOS screen: plain page, centred title + "Kapat", stepped thin slider, centred
      loading/error, stale-data warning icon, status bar symbols follow the page, panel height follows the screen; Home card
      only inside `RainMap.coverage` (not for Düsseldorf)
- [x] New "Toplam yağış" section: rain mm / snow cm of the place's own hourly forecast, "Seçili saate kadar" or "24 saat"
      (`core/rainmap/RainMapTotals`, 11 tests; snow = water × 0.7, "yaklaşık"). Not read from the map's colours (the images
      carry no amounts) — the screen says so. Map-wide / tap amounts would need numbers in `build_frames.py`; iOS not done
- [x] Independent review (2 reviews + skeptics), confirmed and fixed: TalkBack could not reach "24 saat" (switch moved out of the merged node), a closed screen no longer lets a running load start the hours, title no longer overlaps "Kapat" with large text, images loaded in an hour that has since ended are loaded again (`RainMap.canReuse`, same on iOS), a stale forecast shows "Veriler güncel olmayabilir", spoken text spells "milimetre/santimetre", window rule moved into core (`RainMapTotals.window`). Known, not changed: Open-Meteo hourly precipitation may be stamped at the END of its hour (app-wide convention, only the fallback source; needs its own change on both apps)
- [x] 912 core tests green (4 opt-in skipped). Emulator (debug `--ez rainMap true`): rain, snow, 24 h, dark, font 1.5 checked (before the review fixes).
      Stable emulator: `-no-window -gpu host` (`swiftshader_indirect` crashed within minutes). Not tried on a phone

## Done (rain map like a printed map, 2026-12-26; in 1.0.26 code 29)
- [x] Owner: make it look like a precipitation map they had seen, with a wider circle. Opens with 6-hour periods ("6 saatlik",
      four of them and "24 saatin toplamı"); "Saat saat" keeps the player and the slider. Rain blue, sleet green, snow purple
      in six steps with numbers, thin outlines, relief, shore, a dashed 150 km circle, scale, "K", and sentences on where and
      when it is widest and heaviest (`core/rainmap/RainMapSurroundings`, same words as iOS). Always the light map
- [x] Data: `v2/hours.json`, `v2/periods.json` of the iOS repo's `rain-map` branch (areas, not pictures); relief and shore are
      assets (`app/src/main/assets/rainmap`, 2.9 MB, made by the iOS repo's `rain-map-base.yml`)
- [x] Independent review, confirmed and fixed: period buttons cut off at font size 1.15–1.3, hardly any map with the phone on its
      side, an ended period that said "Yağış beklenmiyor" while the screen stayed open (now read again on return to the app), a
      circle partly outside the data (Lefkoşa) spoke for all of it, the files were read on the main thread
- [x] Same sentences as iOS for the 81 provinces at nine times of a real forecast. Emulator (`-gpu host`; SwiftShader draws
      neither names nor dashes): real and sample data, both views, total, dark, font 1.3 / 1.5 / 2.0, on its side. Not tried on a phone

## Done (wider "Pofuduk'a sor" + asking about a date, 2026-12-11; uncommitted, not released)
- [x] The question half of iOS 8281b60 (2026-12-06) had been missed: new topics (feels like, humidity, sunrise/sunset,
      fog), greeting/thanks, "anlayamadım" instead of a guessed overview, a follow-up keeps the topic, suggestion chips
      from the hour and forecast (`QuestionSuggestionEngine`)
- [x] Owner's report: a calendar date ("26 aralık") got today's report. `DateReference.CalendarDay`, as on iOS
- [x] 583 core tests green (4 skipped). Emulator, debug: a far date, a date in the forecast, chips. Not tried on a phone

## Done (outlook questions and other places, 2026-12-15 — port of the same day's iOS change; `934b053`, CI green, not released)
- [x] "Kar ne zaman yağacak?" / "Ne zaman güneşli günler olacak?" answered from the coming days, with a button to the
      long-range screen; places outside the 81 provinces (city list + geocoder, never another place's weather);
      world cities in the location picker
- [x] 845 core tests green (4 skipped). Emulator, debug, sample weather: snow question + button + screen, Üsküdar and
      Heidelberg found by the real geocoder, an unknown name said not found, picker search. Not tried on a phone
- [x] 2026-12-17 hail and thunder (port of the iOS change, committed locally `cf5474b`): `WeatherTopic.HAIL` / `THUNDER`,
      never claims "no hail"
- [x] 2026-12-17 real `WeatherCondition.HAIL` (Apple's "hail" no longer folded into sleet; Open-Meteo 96/99 stay thunderstorm):
      hail questions look for hail first, then the thunderstorms it comes with; kind, stormy theme, "Dolu" notification,
      umbrella warning, `WeatherIcon`; 892 core tests green (4 skipped), independent review done and fixed; `:app:compileDebugKotlin` builds
- [x] 2026-12-17 `docs/gizlilik.html` got the two new rows of `PRIVACY.md`, date 17 Aralık 2026; published on push
- [x] 2026-12-17 "Bursa Yıldırım hava durumu" (no apostrophe) is a place, not lightning (port of the iOS `stormWordNames`):
      896 core tests green (4 skipped); the same 87-phrasing probe gives the same 3 left as on iOS. Committed as `2e4bf88`;
      in the 1.0.18 bundle (see below)

## Done (Open-Meteo rain hours, 2026-12-22 — both platforms; not released)
- [x] Rain, chance, gusts, UV and rain codes are stamped with the END of their hour and were read as the start: rain from
      Open-Meteo was told one hour late. Put right in `OpenMeteoProvider` (API_INTEGRATIONS.md); day sums cover the day's own
      hours. Rain that ends on the full hour is no longer said to go on until the next rain. Core 1206 tests, 0 failed.

## Done ("Maç Günü" screens, 2026-12-22 — both platforms; shown since the fixtures Worker is live; not released)
- [x] Home card, full screen, club list (search, "Takımı kaldır"), settings section, sources; `MatchDayController` in `core`.
      Design and owner steps: MATCHDAY.md in the iOS repo. The Worker's address is in `pofuduk.matchDayUrl` (gradle.properties) since 2026-12-22; checked on an emulator with real fixtures and a real forecast. Known gap: no cup, league only round by round (MATCHDAY.md 5b).
- [x] Checked on an emulator with demo data: choose, search, keep over a restart, remove, narration, dark theme, 1.8x text.
- [x] 2026-12-24: the club table knows the feed's old names for Konyaspor and Erzurumspor (`Torku Konyaspor`, `Erzurum BB`; not in
      1.0.22, which gets the known names from the Worker after its next deploy: MATCHDAY.md 5b)
- [ ] Not checked: a real phone, TalkBack

## Done ("Gerçekçi ses (deneme)", 2026-12-23 — on by default; first release: 1.0.21)
- [x] EMA Lightning (Apache 2.0) on the phone through LiteRT 2.5.0: `core/speech/SpokenWords` + `core/speech/voice` (all maths, same
      goldens as iOS), `voice-runtime` (Java module: LiteRT's Kotlin metadata is too new for our compiler), `RealisticVoice` (render +
      play threads, fallback to TextToSpeech from the failing sentence), switch in Settings, "Açık kaynak bildirimleri"
- [x] Home screen only at first; since 2026-12-26 the quiz and the games speak with it too (tried on the emulator: Sky World, star game, quiz; 1.0 s to the first word after the model was unloaded). Being late there counts for that game only. Needs 64 bit and ≥ 2.5 GB of memory; TalkBack on → TextToSpeech
- [x] Emulator: 89.5 dB SNR against the PC reference, about 200 MB while loaded (let go after 60 s and in the background), first
      sentence 0.3–0.7 s; `VoiceCheckActivity` (debug) checks the fallbacks. Package +~28 MB
- [x] Review: every finding fixed (launch briefing cancelled when the model failed first, one home screen silencing another,
      memory kept after leaving during the load, crash guard not stored, MapLibre notice …). Also: nothing is spoken any more
      when the forecast or an answer arrives after the app was left (this happened with TextToSpeech too)
- [x] Giggles after a tap in the same voice (owner chose sample 1, 2026-12-24): five recordings (59 KB, made by
      `tools/voice/laughs.py` of the iOS repository). Emulator: quick taps, speech starting over a giggle, leaving the app. Not in 1.0.21
- [x] A phone that is too slow is remembered (2026-12-24, both platforms): after 5 such launches in a row the voice is no longer
      tried until the user switches it off and on. Before, every launch could begin with up to 2.5 s of waiting (since 2026-12-27 up to 8 s while the model is being loaded). Not in 1.0.21
- [ ] Try it on a real arm64 phone (speed, sound, Bluetooth). Before a public release: LiteRT's notice lists a GPLv2 entry
      ("Google Runtime Environment", LiteRT issue #13466); the shipped libraries need only Android's own ones and have no glibc symbols.
      2026-12-25: Google has only answered "we will investigate"

## Compared with the iPhone (2026-12-28, for 1.0.28; every difference checked twice in the code)
- [x] Weather around Pofuduk in the size of the iPhone (points, not pixels), lightning as a soft glow (`character/WeatherEffects.kt`).
- [x] Sky World square: islands bob, clouds drift, each island has its weather, Pofuduk acts out his feelings (tap, after a game), own icon per
      badge (`SkySquareMotion`, `PofudukClipPlayer` in core). Still with reduced motion. Emulator: 60 pictures a second.
- [x] Home: question bar always there and the keyboard closes after a question; a refresh keeps the page; a failed forecast is told aloud;
      "Seni duyamadım"; waking up in the morning; laughing face on a tap; new style at once; clock and "Şimdi" follow the minute; figures under
      the hours from `HourlyCardDetails` (core, both platforms); "kesinlik garanti edilmez"; pull to refresh in the 16-day report.
- [x] Voice: "Devam et" goes on at the same word; the model stays loaded in the quiz and the games; no waiting for the phone's engine; the laugh
      turns music down; the phone voice's controls only when it is the one heard; newer lip movement (`LipSync`, `SpeechPace`).
- [x] Independent review: 16 findings, 14 fixed, one no fault, one open (last point). Tried on the emulator with his own voice and the phone's.
- [ ] On a phone: smoothness of the square on a cheap one, "Devam et" over Bluetooth and after a call, TalkBack.
- [ ] Left different on purpose: 3D world, "Yol Durumu" (Apple's own service; Android needs a paid, keyed provider), Apple Watch, silent
      temperature notification, no own voice under TalkBack or on phones with less than 2.5 GB of memory.
- [x] A question without a place name while only the forecast is missing no longer gets "Önce bir konum seçmen gerekiyor.", both apps
      (owner, 2026-12-28; for the version after 1.0.29). The home place is remembered before its forecast (`homePlace`), so he tries that
      place again, else "Üzgünüm, … ulaşamadım", which makes room once the weather is there. While the place is still being looked for,
      the question waits up to 10 s. A failed request looks once more for a forecast saved meanwhile.

## Four wishes of the owner's friends (2026-12-30, both platforms; 1.0.31, code 36, closed test first)
- [x] "Önümüzdeki Günler": the row of days goes on to day 16 with the report's days (`DayTendency`: median, "eğilim", paler bar; since 2027-01-02 with a sky symbol). It used to end with the regular forecast (10 days). From about midnight to the early morning it can end at day 15: say "16 güne kadar", never "16 günlük".
- [x] Yesterday's 00Z run of Open-Meteo is read past 384 h once its second delivery is there (iOS repo, LONG_RANGE_FORECAST.md 4f).
- [x] "Pofuduk'tan Video Gönder": two optional names (whom he greets, who sends it), `ClipName` lets through letters only and no swear words; same lists on both platforms, change them together.
- [x] Maç Günü: Pofuduk wears a scarf in the club's colours (iOS repo, `tools/club-catalog/colors.json`, 650 of 652 clubs; colours only, no crest).
- [x] "Pofuduk'un yeni sürümü var." on the home screen (`UpdateNotice`), asked through Google's in-app update library (`PlayStoreVersionSource`, owner's yes 2026-12-30). Works only for installs from Google Play; seen for real only when a version after the first one with it is there.
- [x] The home figure stands still behind the match screen (`isPaused`), and the knitted scarf is drawn with few paths.
- [x] Release build of code 36 tried on the emulator over an older store version (1.0.27, code 32): club, places and saved days stay; no crash.
- [x] `docs/gizlilik.html` names the names and the question to Google Play (owner's yes, 2026-12-30), and the Data safety form has its new row (`PLAY_STORE.md`), saved in Publishing overview.
- [x] Closed test 36 (1.0.31), together with the Data safety form: sent for review by the owner on 2026-12-30.
- [x] Approved: closed test 36 is out since 2026-12-30 13:51.
- [x] The owner tried it on a phone ("testler okey") and sent the public release (36, Türkiye, 100%, same note) for review on 2026-12-30 about 15:57.
- [x] 1.0.31 (36) is public: seen on the store page on 2026-12-30 at 16:44. The next version is the first one that people with 1.0.31 are told about in the app. A second upload of the same bundle is refused with "Version code … has already been used": take it with "Add from library", no new number needed.

## Two comments and a question about the widget (owner, 2027-01-02, both platforms; iPhone 1.0.29 (101) sent to TestFlight, Android not released)
- [x] "≈" on the far days was taken for fog. Now the sky symbol from the ensemble's cloud cover (LONG_RANGE_FORECAST.md), a thermometer without cloud data, and one word under every symbol. A regular day the source calls foggy keeps the fog only when half of 06–18 is foggy, tomorrow's card included.
- [x] `SpeechBar` (sentence, "Duraklat", "Durdur") under every screen he speaks about (match day, long range, travel, clothing). "Pofuduk anlatsın" leaves the screen open while he is heard; it closes when he is not (sound off, no voice), because the words are on the home screen.
- [x] "Widget said rain, after the tap no rain": normally a newer forecast. Flips without a changed forecast closed: a dry reading in an hour named rain below 30 % says "Bu saatte yağmur olabilir." like the forecast does, and before such an hour he does not say "beklemiyorum"; from 13.00 on "Günün kalanında yağış beklemiyorum."; rain only Open-Meteo saw stays for up to 3 h when it does not answer (in memory, until the process ends).
- [x] CI green on `00d25c4` (run 53295477799). In 1.0.34 (39), see "Open in Europe".

## Open in Europe (owner, 2027-01-02: "ticari değil, bireysel")
- [x] Google Play: 42 countries added to production on 2027-01-02, sent for review by the owner at 15:08, "Published" when looked at about 16:50 (all 27 of the EU, Iceland, Liechtenstein, Norway, the UK, Switzerland, Ukraine, Moldova, the Balkans, the small states; not Russia or Belarus). It also changes the test tracks that follow production.
- [x] Trader status was already declared in both consoles: non-trader (DSA).
- [ ] The privacy pages lack what GDPR Art. 13 asks for: who is responsible, a private contact, legal basis, retention, rights, right to complain. Name and e-mail need the owner's yes. An EU representative (Art. 27) is the owner's decision.
- [x] Warnings abroad: the card, the settings and the long-range sources no longer send people to MGM for a place outside Türkiye, but to the country's weather service and meteoalarm.org (`OfficialWarningSource`).
- [x] "Konum seç" finds places all over the world below the results in Türkiye (`PlacesAbroad`), with their own time zone; abroad the city stands without its county (picker and device fix). The geocoder gives no time zone: the picker stays open until Open-Meteo has told it.
- [x] Android CI run 53312325926 green (`4826510`); Augsburg, Kadıköy and a choice without internet tried on the emulator.
- [ ] 1.0.34 (39), bundle 56,237,710 bytes, SHA-256 `5f5fb1c3…` (`7e29b2e`, CI run 53321923996 green; the release build opened on the emulator: new install, Graz): uploaded and sent by the owner, with the testers since 2027-01-02 23:11. Public after the owner has tried it.
- [ ] Still only for Türkiye: the Play text promises the rain map without saying that it covers only Türkiye and its surroundings, and the storm game's safety card names only the Turkish weather service.

## Open
- [x] Privacy policy live: https://onurercan88.github.io/pofuduk-android/gizlilik.html (GitHub Pages, `docs/`)
- [x] Upload keystore, Play Console account + app, app content, store listing (2026-11-23)
- [x] Internal testing: 1 (1.0.0) live for the "Pofuduk iç test" list (3), join link
      https://play.google.com/apps/internaltest/4700048428489224599 (2026-11-23)
- [x] Closed test track (Türkiye, same list, 12 testers) approved and active (2026-11-23)
- [x] ≥ 12 testers opted in (list 15) — 14-day closed test started 2026-11-24
- [x] 1.0.1 (code 2; iOS parity + home layout) approved and live on the closed track (2026-11-24)
- [x] 1.0.2 (code 3; Open-Meteo rain check, rain answer while raining) approved and live on the closed track
      (2026-11-30, 100 %, tr-TR notes from `PLAY_STORE.md`)
- [x] 1.0.3 (code 4; day answer fix iOS f408725) approved and live on the closed track (2026-11-30 17:22, 100 %,
      tr-TR notes from `PLAY_STORE.md`)
- [x] 1.0.4 (code 5; long-range screen) sent for review 2026-12-02, then replaced by 1.0.5 before approval
- [x] 1.0.5 (code 6; long range + GEM/ICON comparison) approved and live on the closed track (2026-12-02 23:32,
      in place of 1.0.4; 100 %, tr-TR notes from `PLAY_STORE.md`)
- [x] 1.0.6 (code 7; iOS parity up to 2cd1f6c: drizzle label, location retry, model run times) approved and live on
      the closed track 2026-12-04 19:14 (100 %, tr-TR notes from `PLAY_STORE.md`; only warning: native debug symbols)
- [x] 1.0.7 (code 8; iOS 60f615c: location retried by itself while the last known place is shown) approved and live
      on the closed track 2026-12-06 12:18 (same settings and warning)
- [x] 1.0.8 (code 9; iOS 54e4067, 070b0fe: snow wording, long-range day names) approved and live on the closed track
      2026-12-07 15:31 (same settings and warning)
- [x] 1.0.9 (code 10; iOS 2c1c1fe, 1c16aad: "Yarın" card, layered clothing wording) approved and live on the closed
      track 2026-12-07 21:33 (same settings and warning)
- [x] 1.0.10 (code 11; meteorology quiz, snow pronunciation) approved and live on the closed track 2026-12-08 17:00
      (100 %, tr-TR notes from `PLAY_STORE.md`; only warning: native debug symbols)
- [x] **First public release: 1.0.23 (code 24), public on Google Play since 2026-12-25** (sent 11:43, seen live 12:01; the store page opens
      without signing in: https://play.google.com/store/apps/details?id=com.pofuduk.app) on the owner's word ("Denedim, yayınla"): the
      bundle of the closed track, Türkiye only, full rollout (a first release has no stages), tr-TR notes from `PLAY_STORE.md`; only
      warning: native debug symbols. Managed publishing is off, so an approved release goes public by itself. Play recommends for later:
      edge-to-edge (two notes) and R8 optimization
- [x] **Production access granted by Google 2026-12-24 22:23** (e-mail; second application of 2026-12-23). Seen 2026-12-25: no policy issue,
      no form open, no crash or ANR in 60 days (data up to 12-24 11:00, so without 1.0.23).
      History: refused 2026-12-09 18:31 ("more testing"): 14 more days with ≥ 12 testers, reapply from the
      evening of 2026-12-23; do not pause the closed track or change the tester list. The 14 days were complete and "Apply
      for production" active on 2026-12-23 18:33. Seen 18:08: 12 testers (no spare), installed audience 17 on 2026-12-21 (5-8 before the refusal), no crash or
      ANR in 28 days, **no testing feedback in Play Console and no GitHub issue**, though the form asks for a summary of it
- [x] 1.0.11 (code 12; mini game) and the store description with the quiz and mini game bullets published on
      2026-12-08 (closed track, 100 %); privacy page row live
- [x] 1.0.12 (code 13; iOS-order home screen, closing sentence) published on the closed track 2026-12-10 (100 %;
      only warning: native debug symbols); release APK checked on the emulator only
- [x] 1.0.13 (code 14; long-range screen, mini game follows the finger) published on the closed track 2026-12-10
      (100 %; only warning: native debug symbols); release APK checked on the emulator only
- [x] 1.0.14 (code 15; number-ending sentences read right) published on the closed track 2026-12-10 (only warning:
      native debug symbols); release APK speaks on the emulator, not heard
- [x] 1.0.15 (code 16; look closer to iOS) sent for review on the closed track 2026-12-10 (100 %, tr-TR notes from
      `PLAY_STORE.md`; only warning: native debug symbols); release APK checked on the emulator only
- [x] 1.0.16 (code 17; rain map, umbrella advice, "Yarın" order): signed bundle built 2026-12-11 (20.6 MB; upload key,
      16 KB pages ok). Rebuilt the same day with the date question and "Pofuduk'a sor" changes above; release APK of
      that code answered a far date on the emulator, no crash. Sent for review on the closed track 2026-12-11 on the
      owner's approval (100 %, tr-TR notes from `PLAY_STORE.md`; only warning: native debug symbols). Google passed
      the review the same day: Play Console shows "Closed testing - Alpha: Release 17 (1.0.16)", last updated
      Dec 11 2026, nothing left in review (checked after the owner signed in again). Code committed as `2ae3abc`.
- [x] Sky World ("Gökyüzü Dünyası", port of iOS 1.0.21; 2026-12-15, not yet in a store build): core + 197 tests (`f3e9c2e`);
      app layer in `app/.../skyworld/` (hub, Star Catcher, Storm Escape, Water Cycle, Snowflake Workshop, Rainbow Rescue),
      opened from the home invitation in its own `Dialog` window. Flat hub only (no 3D hub, no flat-view/graphics-quality
      settings), but drawn like the iOS 3D camera sees it: puffy islands with rocky undersides, scenery, rainbow bridges,
      name signs, cloud curtain between hub and games; choosing an island flies Pofuduk along the bridge and the camera
      closes in on it (cut with Reduce Motion). Checked on the emulator end to end (all five games played to the result card, progress persists); not
      checked on a real phone, with TalkBack, at large font sizes or in landscape. Debug-only launch extras `skyWorld`,
      `stormShowcase`. In 1.0.17 (code 18): signed bundle built 2026-12-15 (21.2 MB), sent for review on the closed track
      the same day on the owner's request (100 %, tr-TR notes from `PLAY_STORE.md`; only warning: native debug symbols).
      Google passed it: Play Console showed "Closed testing - Alpha: Release 18 (1.0.17)", last updated Dec 15 2026,
      nothing left in review (checked 2026-12-17).
- [x] 1.0.18 (code 19; snow/sun/hail/thunder questions, places outside the provinces, real hail condition, "Bursa Yıldırım
      hava durumu"; iOS parity up to `3eb96b2`): signed bundle built 2026-12-17 (21.3 MB; upload key, jar verified;
      `:core:test` 896 green). The owner uploaded it in Play Console (the browser tool cannot send files over 10 MB or
      outside this session's folders); release name "19 (1.0.18)", tr-TR notes from `PLAY_STORE.md` (396 characters),
      100 %, only warning: native debug symbols, new-install size 6.36 MB, no device lost. Sent for review on the closed
      track 2026-12-17 on the owner's yes; replaced the next day by 1.0.19. Release APK not tried on the emulator or a phone. Committed: `cf5474b`, `ddc9046`, `2e4bf88`, version bump +
      notes in the commit "Version 1.0.18 (code 19)" (pushed 2026-12-17)
- [x] 1.0.19 (code 20; rain map like iOS, "Toplam yağış"): uploaded by the owner 2026-12-17, released to the testers
      2026-12-18 00:12 (Play Console, seen 2026-12-23). **Code 20 is used up.**
- [x] 1.0.20 (code 21; "Maç Günü", Open-Meteo rain hours, privacy policy link in the settings, which Google asks for inside
      the app): signed bundle built 2026-12-23 on the owner's OK (21.5 MB, jar verified; `:core:test` 1235, 0 failed, 4
      skipped). Release APK checked on the emulator (update over 1.0.19 keeps the club, live forecast, rain map, link; no
      crash), not on a phone. Uploaded by the owner and sent to Google review for the
      closed track on 2026-12-23 19:30, on his yes, with the new Data safety row (App activity, Other actions). Second
      application for production access sent 2026-12-23 19:33 on his word; Google answers by e-mail, usually within 7 days.
      Passed review, live on the closed track the same evening. **Code 21 is used up.**
- [x] 1.0.21 (code 22; "Gerçekçi ses (deneme)" on by default; nothing is spoken outside the app): signed bundle built
      2026-12-23 (52.6 MB; `:core:test` 1254, 0 failed). Release APK checked on the emulator (fresh install speaks with the new
      voice, a nearly full disk falls back to the phone's voice, no crash), not on a phone. Independent review: no blocker,
      confirmed findings fixed (disk, TalkBack loading, morning greeting used up off screen, weights made again at every launch,
      hint in the settings, release notes). Uploaded by the owner and sent to Google review for the closed track on
      2026-12-24 14:42 (33.9 MB per phone instead of 27.5; no phone lost). Passed review, available to the testers since 15:18
      the same day. **Code 22 is used up.**
- [x] 1.0.25 (code 26; the videos end with the invitation): signed bundle built 2026-12-25 (52.7 MB, jar verified; `:core:test`
      1304, 0 failed, 4 skipped; Android CI green on the same code; independent check of package and code: nothing found).
      Release APK checked on the emulator as an update over 1.0.24 (video with the new ending, share sheet, no crash), not on
      a phone. Uploaded by the owner and sent to Google review for the closed track on 2026-12-25 16:21 (34 MB per phone, no phone
      lost). Passed review, available to the testers since 16:52. **Code 26 is used up.**
      **Public on Google Play since 2026-12-25 17:26** (sent 17:07 on the owner's word "Denedim, yayınla"; Türkiye, full rollout;
      store page checked), with a note that also tells what was new in 1.0.24 (the public one before was 1.0.23)
- [x] 1.0.26 (code 27; questions about hours and days, Maç Günü's coming days, the good-morning notification): signed bundle
      built 2026-12-25 from `19ba73d` (52.8 MB, jar verified, SHA-256 `744b2ef7…`; Android CI green). Release APK checked on the
      emulator as an update over 1.0.24 (seven mornings planned, the notification delivered on time after a restart, a
      three-day question answered), not on a phone. Uploaded by the owner, sent to Google review for the closed track on
      2026-12-26 (34.1 MB per phone, no phone lost; one advice: no native debug symbols). **Code 27 is used up.**
      Passed review, available to the testers since 11:14 the same day. Public release: see code 28.
- [x] 1.0.26 (code 28; code 27 plus the day names past midnight, below; same version name because iOS's build with the same
      fixes is 1.0.26 too and neither is public): signed bundle built 2026-12-26 from `59be0c7` (52.8 MB, jar verified, SHA-256
      `4c11ba3b…`; `:core:test` green). Release APK checked on the emulator as an update over 27 (trip and "24 saat sonra" for
      Los Angeles, where it was one in the morning; no crash), not on a phone. Uploaded by the owner, sent to Google review for
      the closed track on 2026-12-26 12:15 (34.1 MB per phone, no device lost; the same advice about debug symbols). **Code 28
      is used up.** Passed review, available to the testers since 12:44 the same day. The public release of 1.0.26: see code 29.
- [x] 1.0.26 (code 29; code 28 plus the new rain map and the hours counted from now, below): signed bundle built 2026-12-26
      (55.7 MB, SHA-256 `c7841720…`; `:core:test` 1406, 0 failed, 4 skipped). Release APK checked on the emulator (fresh
      install, Trabzon: 6 hours, total, hour by hour; no crash), not on a phone. Uploaded by the owner, sent to
      Google review for the closed track on 2026-12-26 16:39 (36.8 MB per phone, no device lost; the same advice about debug
      symbols). **Code 29 is used up.** Passed review, available to the testers since 17:10 the same day. The public release: see code 30.
- [x] 1.0.26 (code 30; code 29 plus the realistic voice in the quiz and the games): signed bundle built 2026-12-26 (55.7 MB,
      SHA-256 `02716a90…`; `:core:test` 1406, 0 failed, 4 skipped). Release APK checked on the emulator (Sky World, star game,
      Hava Macerası; the quiz in the debug build; no crash), not on a phone. Right after the emulator's boot, with the machine
      still busy, the voice came late twice and the phone's voice took over; four openings after that were all in time. Uploaded by the
      owner, sent to Google review for the closed track on 2026-12-26 17:25 (36.8 MB per phone, no device lost; the same advice
      about debug symbols). **Code 30 is used up.** Passed review, available to the testers since 17:51 the same day. Owner: "Denedim, yayınla"; sent to Google review for Production (Türkiye, full rollout) on 2026-12-26 20:34, **public since 20:43** (Play Console and the store page looked at).
- [x] 1.0.27 (code 31): see "Open items closed" below. Signed bundle built 2026-12-26 (55.7 MB, SHA-256 `a419dcb0…`;
      `:core:test` 1422, 0 failed, 4 skipped). Release APK checked on the emulator (fresh install without a connection, connection
      back, a call, trip to Delhi; no crash), not on a phone. Uploaded by the owner, sent to Google
      review for the closed track on 2026-12-26 22:49 (36.9 MB per phone, no device lost; the same advice about debug symbols). Open to the closed testers since 23:26. **Code 31 is used up.**
- [x] 1.0.30 (code 35): a question while the forecast is missing no longer asks for a place that is known (see "Compared with the iPhone").
      Signed bundle built 2026-12-28 21:38 from `fa253a8` (55.9 MB, SHA-256 `14a4eb95…`, jar verified; `:core:test` 1463, 0 failed, 4 skipped;
      CI green). Release APK checked on the emulator: Adana chosen in flight mode, question answered without "konum seç", forecast back online.
      With the closed testers since 2026-12-28 22:42; the owner tried it ("Denedim, yayınla"), public since 22:57 (store page looked at).
- [x] 1.0.29 (code 34): the videos say when it rains (owner, 2026-12-28: a rainy morning sounded like a rainy day; same on iOS). "Yarın İstanbul'da
      sabah yağmur var", card "Sabah yağmurlu"; "gün boyu" only when at least half of the hours from 06 to 24 are wet. A card line that is
      too long takes two, and the card grows upwards, clear of his umbrella (`ClipCheckActivity` pictures looked at).
      Signed bundle built 2026-12-28 13:57 from `27da813` (55.9 MB, SHA-256 `ce680e98…`, jar verified; `:core:test` 1460, 0 failed, 4 skipped;
      CI green, run 52280226387). Release APK on the emulator: a video with the live forecast for İstanbul (rain from 6 to 9) says and shows
      "sabah"; the voice had to be switched off and on first, the emulator was too slow for it. Uploaded and sent by
      the owner on 2026-12-28 (about 14:30), open to the closed testers since 14:46. **Code 34 is used up.** Public release after the owner's trial
      ("Denedim, yayınla"): promoted to Production (Türkiye, 100 %), sent by the owner on 2026-12-28 about 21:06, public since 21:18 (store page).
- [x] 1.0.28 (code 33): see "Compared with the iPhone". Signed bundle built 2026-12-28 10:29 from `9d5d5db` (55.8 MB, SHA-256 `2ba66ab4…`, jar
      verified; `:core:test` 1457, 0 failed, 4 skipped; CI green, run 52248156804). Release APK checked on the emulator (fresh install, own voice at
      home and in the Sky World after 100 s of silence, no crash); the owner tried it on a phone. Uploaded 2026-12-28, open to the closed testers since 11:59. **Code 33 is used up.**
      Public release on the owner's word: sent 12:52 (Türkiye, 100 %), public since 13:03. On this day Play refused every send from Claude's
      browser pane (HTTP 400, "Precondition check failed", no reason shown); the owner's own click on "Send changes for review" went through.
- [x] 1.0.27 (code 32): 31 plus the "Ne Giysem?" fix, readable texts and the longer wait for his own voice (all 2026-12-27, below).
      Signed bundle built 2026-12-27 13:35 (55.7 MB, SHA-256 `efa135f1…`; `:core:test` 1425, 0 failed, 4 skipped). Release APK
      installed over an earlier 32 on the emulator (opened four times, light, night; no crash, no fallback to the phone's voice),
      not on a phone. CI green on `651d2fa` (run 52096062331). Uploaded by the owner, sent to Google review for the closed track on
      2026-12-27 16:33 (36.9 MB per phone, no device lost; the same advice about debug symbols); approved and open to the closed test the same day (seen 17:07). **Code 32 is used up.**
      Public release on the owner's word: promoted to Production (Türkiye, 100 %), sent to Google review 2026-12-27 17:55, public since 18:11.
- [x] 2026-12-26 (after code 28, in code 29): a second independent check found older mistakes, fixed here and on iOS.
      "36 / 48 saat sonra" was answered with today's weather; "önümüzdeki 12 saatte" and "3 saat içinde" with what is left of
      today, so rain at 02.00 was missed in the evening. Now the hours are read up to ten days ahead and a span goes on past
      midnight ("Önümüzdeki 12 saatte …"). Past midnight the night to come is "Cumartesi gecesi", its rain "Pazar saat 02.00",
      and "Peki gece?" / "sabah" after "20 saat sonra" stay on the right day. On a weekend the Monday in nine days is
      "23 Kasım Pazartesi", not "Haftaya Pazartesi", and "48 saat sonra Ankara'ya gidiyorum" is a trip on that day. 9,300 random conversations got the same answers from both platforms.
      A third check went through follow-ups: "3 saat içinde yağar mı?" after a question about Ankara stays in Ankara;
      "2 saat boyunca" says how long, not when, so the day, hour or week that was named is answered; "2 saat içinde maçım
      var" asks about what comes after it; "Peki 8'de?", "Peki gece?" and the sunscreen question after "36 saat sonra" are that
      day's; "önümüzdeki 36 saatte" ends on the day it really ends (another 2,400 conversations, no difference).
- [x] 2026-12-26 (after 1.0.26 (27), in code 28): from midnight to six the travel, clothing and "ne zaman" answers
  also call the next day by its name ("Pazar Bursa'da hava …") instead of "Yarın" (`DayPart.namesTomorrow`; same as iOS). An
  independent check found and this fixed: the same in "gece 2'de" and after rain in the small hours; "24 saat sonra" past midnight
  told the weather of the current hour; clothes for two days called the second "o gün"; a trip a week ahead says "Haftaya".
- [x] 1.0.24 (code 25; umbrella, hail and thunderstorm wording): signed bundle built 2026-12-25 (52.7 MB, jar verified; `:core:test`
      1304, 0 failed, 4 skipped; Android CI green on the same code). Release APK checked on the emulator as an update over 1.0.23
      (own voice, no second introduction, live answers for İstanbul, Muğla and Bodrum, no crash), not on a phone; no storm
      or hail was in the live forecast, that wording is covered by the tests only. Uploaded by the owner and sent to Google review
      for the closed track on 2026-12-25 15:08 (100 %, 34 MB, no phone lost, only warning: native debug symbols). Passed the review;
      available to the closed testers since 15:31 the same day. **Code 25 is used up.**
- [x] 1.0.23 (code 24; "Pofuduk'tan Video Gönder", he introduces himself once, travel words, the two club names): signed bundle
      built 2026-12-24 (52.7 MB, jar verified; `:core:test` 1279, 0 failed; Android CI green on the same code). Release APK
      checked on the emulator (fresh install introduces him, the next openings do not, a video is made and the share sheet
      opens, no crash), not on a phone. Uploaded by the owner and sent to Google review for the closed track on
      2026-12-24 22:57 (34 MB per phone). Passed the review; available to the closed testers since 23:35 the same day.
      **Code 24 is used up.**
- [x] 1.0.22 (code 23; giggles in Pofuduk's own voice, a too slow phone is remembered): signed bundle built 2026-12-24 (52.7 MB,
      jar verified; `:core:test` 1256, 0 failed, 4 skipped). Release APK checked on the emulator: fresh install (first launch
      right after booting was late and fell back to the phone's voice, the second spoke with its own), giggles are the
      recordings, no crash; not on a phone. Uploaded by the owner and sent to Google review for the closed track on
      2026-12-24 17:02 (100 %, 34 MB, no phone lost, only warning: native debug symbols). Passed the review;
      available to the closed testers since 2026-12-24 17:34. **Code 23 is used up.**
- [x] Native debug symbols (Play warning at every release): nothing to upload. All native libraries come ready-made and stripped
      (checked 2026-12-24 with `llvm-readelf`: no `.symtab`), `debugSymbolLevel` would add nothing. The warning is harmless
- [x] "Pofuduk'tan Video Gönder" (2026-12-24, owner: "Evet, ekle"; same as iOS; in 1.0.23): a 13 s MP4 in which Pofuduk
      tells tomorrow's weather to the chosen person, made on the phone, sent through the share sheet. Always Open-Meteo's
      forecast (its licence allows passing it on). Emulator: made in 34 s with the live forecast, 1080x1920, picture and giggle
      in step; stopping, leaving the app, no network, rotation, dark mode and a screen left open until the next day tried. Not
      tried: a real phone, the 720p fallback, TalkBack. A device fix abroad is now named after the city, as in the search
- [x] A question about a part of today that is over ("Öğlen yağmur var mı?" at four) says so and tells the rest of the day
      (2026-12-25; same as iOS; after 1.0.25). It used to give the whole day's chance as noon's. Found on the way and fixed:
      "akşam saat 8'de" was read as 08.00, "yağmur ne zaman geçecek?" as a question about the night, the evening got the whole
      day's strongest wind and sun, the night ended at midnight, and a greeting ("İyi geceler, …") counted as the part asked
      about (`TimeOfDayReader`). Two old faults went with it: rain going on past midnight was said to stop there, and "Bugün
      hava güneşli mi?" got no word on the sky. Of several clauses the asking one counts ("Saat 3'te toplantım var, akşam yağmur
      yağacak mı?"); "saat 8'de" in the afternoon is 20.00, and "sabah" asked from 18.00 on is tomorrow's. 9260
      answers identical to iOS; 1339 core tests. Not covered (as before): hours in words ("saat yedide"), questions about yesterday
- [x] An independent check of the above (2026-12-25; same as iOS; for 1.0.26) found more questions whose time was misread,
      so the reading was rebuilt around clauses and spans (ARCHITECTURE.md, "The time in a question"). New:
      from/until/between and trips are answered for exactly those hours ("8'den sonra", "sabah 8'de çıkacağım, akşam 6'da
      döneceğim"), several days together ("cumaya kadar", "cuma gidip pazar döneceğim"), "haftaya cuma", the later rain of
      the day, fog in the weather of the asked hours, clothes for the asked hours; two days told one after the other, the
      days of a week, dates in numbers, "3 saat sonra", an hour after an evening. A second check asked 960 more: people's
      plans around the question, "2,5 saat sonra", three days in a row, night shifts. Both platforms: 5542 questions at 8
      times of day, 89856 answers identical in Swift and Kotlin. Not covered: hours in words ("saat yedide"), questions
      about yesterday.
- [x] "Maç Günü" lists the ground's today and the coming days instead of the last five (2026-12-25, owner's report with a phone
      video; same as iOS; decision in the iOS repo's MATCHDAY.md; after 1.0.25). The last five days stay as one sentence when the
      match is less than 3 days away. Emulator: Fenerbahçe's match of 16 January with the live forecast
- [x] The videos end with an invitation instead of the giggle (2026-12-25, owner's idea; same as iOS; in 1.0.25): "Beni
      telefonuna ücretsiz yükleyebilirsin, adım Pofuduk!", spoken and shown under his name; for "Herkese" without the name,
      which he has just told. It names no platform. Emulator: a 14 s video with the live forecast, picture and sound in step
- [x] He introduces himself once (2026-12-24, owner's request; same as iOS; in 1.0.23): "Ben Pofuduk" only in the first thing he
      is heard saying after installing, afterwards "Merhaba! Senin için hava durumunu inceledim." (`IntroductionStore`,
      `Briefing.onceKnown`). Someone who updates knows him already. Tried on the emulator: new user, second opening, update,
      sound off, replay before and after the place is known
- [x] Open items closed (2026-12-26, in code 31; what fits on iOS is there too):
      - Sound: `SpokenSound` (headphones pulled out, a call, another player → he stops, "Devam et" goes on with the sentence; other
        apps are turned down while he speaks), also for the video preview. Leaving the app keeps the narration paused.
      - The phone's speech engine: crashed or updated in the middle of a sentence → the whole text after 5 s + 150 ms per letter, and
        the engine is built anew. Tried by stopping Google's engine on the emulator.
      - Travel search abroad (`DestinationResolver`, time zone from Open-Meteo); differences of half hours are told ("2 buçuk saat");
        endings after foreign names ("Nancy'de"). A trip's rainy day is no longer followed by "Yağış beklenmiyor." when no single
        hour reaches the limit: the day's chance is told, or "Günün kalanında yağış beklenmiyor.".
      - "Hava durumu alınamadı" loads by itself when the app is opened again or the connection is back.
      - Largest text size: quiz countdown stays on screen, labels of the long-range charts, header of the quiz.
      - Settings: no switch for MGM warnings (nothing is ever sent), true privacy sentence, videos named in "Verilerimi sil".
      - Emulator: all of the above and denied permission → settings → back. Needs a phone: headphones and Bluetooth, a real call.
- [x] After code 31 (2026-12-27, also on iOS): "Ne Giysem?" said "13 ile 13 derece arasında" late in the day and "-3" below zero;
      now "13 derece civarında" and "eksi 3" (`TurkishFormatting.temperatureRange`, shared with Maç Günü). In code 32.
- [x] 2026-12-27, also on iOS, in code 32: all screens measured for unreadable texts in the light, dark and night look. Fixed: the word
      being spoken (dark look), date and "Hissedilen" on the sky, the light storm sky, status bar icons, the laugh and thinking
      bubbles, the warning triangle, star game countdown, map scale, lightning, progress bars. Left, all small: see the iOS notes.
- [x] 2026-12-27, owner: the phone's voice said "Günaydın", the new one spoke only after a refresh. The model was still being
      loaded, and after 2.5 s the phone's voice began. Now he waits up to 8 s for the model (`VoiceRun.LOAD_PATIENCE`; games 2.5 s), and
      a phone that always needs longer is remembered. `VoiceCheckActivity` on the emulator, model loaded in 4 s: his own voice
      after 4.7 s (in a game the phone's voice after 2.5 s). In code 32, not tried on a phone.
- [x] After code 32 (2026-12-27): touching Pofuduk showed a grey square behind him (Material ripple), a grey circle in the Sky World
      square. Gone in both; checked on the emulator with a finger held down. For the next version, not in code 32.
- [x] Alarms are planned again after a restart (`BOOT_COMPLETED`, `NotificationScheduler.restore`)
- [x] Home screen widget (2027-01-01, also on iOS; 1.0.32, code 37): 2x2 to 4x2, added from the home screen or Ayarlar; see ARCHITECTURE.md. Tried on the
      emulator (Android 35), the release build too. Open: Android 8–13, a real phone (Samsung)
- [x] Privacy page and `PRIVACY.md` tell about the widget's refresh in the background (owner's yes, 2027-01-01; published on push).
- [x] 1.0.32 (37), bundle 56,164,692 bytes, SHA-256 `bf1ba193…` (`a0b3759`, CI green): with the testers since 2027-01-01.
- [x] 1.0.33 (38), bundle 56,169,550 bytes, SHA-256 `2a0e3e15…` (`43ae234`, CI green; the release build opened on the emulator):
      "Veri 21.26" in the small widget; opening the app with a forecast of 10 minutes or more renews it and the widget (tried on the
      emulator: 22.26 → 22.37, the answer stayed). With the testers since 2027-01-01 23:17 (sent by the owner), release note added
      afterwards. The owner tried it ("İkisi de başarılı yayına alalım"): public release (Türkiye, 100%, same note) sent for review on 2027-01-02 about 00:01, seen on the store page at 14:08.
- [x] Proxy Worker with the 9-minute forecast cache deployed on 2027-01-01 (owner's yes, version `76872d83`).
- [ ] Voice recognition itself not verified (emulator has no Turkish language pack / host mic) — check on a real phone
- [x] Parser (same as iOS, 2026-12-24): "yolculuğa", "yolcuyum" and "yola çıkıyorum" are travel questions too, and never a place
      name. In 1.0.23
- [ ] Not tested by hand yet: Android 8–11 (location through `LocationManagerCompat`)
- [x] Phases A2–A7 (ROADMAP.md)
- [x] A6: WeatherKit proxy (`proxy/weatherkit-worker`, 9 Node tests) + Apple Weather provider/cross-check in core
      (25 tests), attribution UI; verified on the emulator against the Worker code with a fake Apple upstream
      (primary + fallback/cross-check paths)
- [x] A6 live (2026-11-20): Services ID `com.pofuduk.weather`, WeatherKit key, Worker `pofuduk-weatherkit.pofuduk.workers.dev`
      deployed with secrets; emulator shows live Apple Weather + attribution. Release bundles need `local.properties` set.
- [x] Open-Meteo non-commercial confirmation: Open-Meteo confirmed on 2026-12-02 (iOS notes 502b21c) that the free,
      ad-free app is non-commercial use; above the free limits an API plan is needed (key only behind a proxy)
- [ ] Long range: real-device check (TTS narration, large font sizes: chart labels are not capped like on iOS)
