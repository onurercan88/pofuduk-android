# Pofuduk Android — Roadmap

Goal: feature parity with iOS 1.0 (App Store build 7), then a Google Play release (Turkey only, free, no ads).
Each phase ends with `:core:test` green, `:app:assembleDebug` building and, where possible, an emulator screenshot.

## A1 — Skeleton + core port + talking demo home ✅ (2026-11-20)
Gradle multi-module, `core` port with tests, Compose home on labelled demo data, TTS with sentence/word-synced
subtitles and lip sync, Canvas character with accessories, weather effects and tap reactions, dark/night theme.

## A2 — Live forecast + location ✅ (2026-11-20)
- Open-Meteo + file cache, stale/offline labelling; coarse-only foreground location after Pofuduk's explanation,
  coarsened to ~1 km before use; province picker + district search (platform Geocoder); pull-to-refresh, error states,
  attribution footer. Precise location is intentionally not requested (weather needs ~1 km).

## A3 — Voice questions ✅ (2026-11-20)
- Mic tap → `SpeechRecognizer` tr-TR (on-device first, disclosed fallback), ≤ 10 s, auto-send; context, other provinces,
  travel questions via `core/WeatherQueryService`.

## A4 — Notifications + background refresh ✅ (2026-11-20)
- Opt-in notifications (permission asked when turned on), one channel per category, quiet hours; `core/NotificationPlanner`.
- Alarms without exact-alarm permission: 10-min `setWindow` + Doze fallback `setAndAllowWhileIdle`, shown once, dropped if
  > 30 min late. Hourly WorkManager refresh from the chosen/last coarsened place (no background location).
- "Pofuduk Günaydın": morning greeting once per day (time presets/custom, auto-speak or text), optional notification; settings screen.

## A5 — Settings, travel, polish ✅ (2026-11-20)
- Settings (style, length, voice, speech rate, subtitle size, sources, privacy, "Verilerimi sil"), travel screen
  (`core/TravelWeatherService`), MGM official page card, accessibility pass (200% font, labels, decorative emoji hidden).
- Moved to A7: final launcher icon art, store screenshots (demo data, fixed clock).

## A6 — Data source upgrade ✅ code (2026-11-20; keys/deploy are yours — `proxy/weatherkit-worker/README.md`)
- Cloudflare Worker holding the WeatherKit `.p8` key → WeatherKit REST (ES256 JWT, 7 days, trimmed, ~1 km cache, no logs,
  optional app key + rate limit; `node --test`).
- App: Apple Weather first when `pofuduk.weatherkitProxyUrl` is set, Open-Meteo fallback with Apple cross-check of "now",
  Apple Weather attribution (logo + legal link). Core: iOS builder/reconciler/cross-check ported with tests.
- Open-Meteo stays as fallback (non-commercial confirmation still sensible, see RELEASE_CHECKLIST.md).

## A7 — Google Play release (prep ✅ 2026-11-20, store steps are yours — see RELEASE_CHECKLIST.md)
- Done: release signing from `keystore.properties`, R8 release verified on the emulator, version 1.0.0, store icon +
  feature graphic + launcher icon rendered from the character, 7 store screenshots (debug extras + fixed clock),
  `PLAY_STORE.md` (listing, data safety proposal, declarations), Android privacy page `docs/gizlilik.html`, CI builds the bundle.
- Play Console account (user), upload key + Play App Signing (user creates keystore; never committed).
- Data safety form (answers in `PLAY_STORE.md`), content rating, privacy policy URL (Turkish).
- New personal accounts: closed test with ≥12 testers for 14 days before production.
- Release: Turkey only, free, AAB with R8.
