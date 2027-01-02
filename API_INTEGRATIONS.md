# Pofuduk Android — API Integrations

Terms checked for iOS on 2026-11-14 (see the iOS repo's `API_INTEGRATIONS.md`). Re-check before release.

## Why not WeatherKit directly
iOS uses the WeatherKit framework. Android has no WeatherKit SDK; the WeatherKit REST API needs a JWT signed with a
private `.p8` key. A key inside an APK can be extracted, so it must live on a server → backend proxy (Phase A6).

## Provider order (A6)
Apple Weather via the proxy (when `pofuduk.weatherkitProxyUrl` is set at build time) → Open-Meteo. When the forecast fell
back to Open-Meteo, "now" is cross-checked against Apple Weather current conditions (`CrossCheckedWeatherRepository`,
5 s budget, precipitation wins — same rules as iOS). Without a proxy URL the app is Open-Meteo only.

Precipitation second opinion (2026-11-30, iOS c878596): a fresh Apple Weather forecast is also checked against Open-Meteo
(`PrecipitationSecondOpinionRepository`: ~1 km coordinates, 5 s client timeout, cached 15 min per cell in memory).
Precipitation from either source counts for "now" and the hours to the end of tomorrow; nothing else is taken, and the footer credits
Open-Meteo ("Yağış kontrolü") only when its data was used. A windy/breezy Apple hour with chance ≥ 30 % and ≥ 0.1 mm
shows drizzle/rain (snow at ≤ 1 °C). The Open-Meteo free-API terms (non-commercial) now apply to every refresh, not
only to the fallback: revisit before adding ads or payments. No radar source is usable for Turkey.
Snow (2026-12-07, iOS 54e4067) is the one difference of type taken from Open-Meteo: where it says snow, rain/drizzle is
named snow (now if its reading is ≤ 30 min old, the hours and days up to the end of tomorrow; a thunderstorm stays).

## Open-Meteo — precipitation check + fallback (primary without a proxy; no key)
- Free API is **non-commercial only**; apps with subscriptions or ads count as commercial. Open-Meteo confirmed on
  2026-12-02 (answer to the iOS e-mail) that the free, ad-free app is non-commercial use. Above the free limits a paid
  plan is needed, and its key must sit behind a proxy, never in the app.
- Limits: 600/min, 5,000/hour, 10,000/day. Attribution CC BY 4.0 → footer link to open-meteo.com.
- Adapter: `core/provider/OpenMeteoProvider.kt` (same request as iOS: current + hourly + daily, 11 days of which 10 are shown, place time zone,
  coordinates with 2 decimals, about 1 km). Current UV from the current hour; the measured precipitation of "now"
  overrides the weather code both ways: a dry code with ≥ 0.1 mm shows drizzle/rain, a rain code (61/63/80/81) with
  under 0.1 mm shows drizzle at most (heavy rain, storm and snow codes stay; iOS 16b805d).
- Hours (2026-12-22, same as iOS): amount, chance, gusts, UV index and precipitation codes (≥ 51) belong to the hour that ENDS at
  their stamp; temperature, feels-like, wind speed and the sky/fog codes are the instant of the stamp. The app's hours START at
  their stamp, so the former come from the next stamp; an hour without one is left out. A day whose hours are all there gets its
  sum, chance and code from them (the source's daily values run from 23:00 to 23:00).
- Cache: 30 min lifetime, but opening the app asks for a newer one from 10 min on (`renewedSnapshot`); offline fallback to a cache younger than 6 h, always labelled stale.

## Open-Meteo ensemble API — long range (2026-12-02)
- `core/longrange/`: `OpenMeteoEnsembleProvider` (`ncep_gefs05`, 31 GEFS members, 16 days) is the main source and
  `OpenMeteoECMWFProvider` (`ecmwf_ifs025`, 51 members, ~15 days) the second model (snow + comparison). Each reads the
  model's status file (`/data/<model>/static/meta.json`, run time), the data, then the status file again (a run that
  changed meanwhile is refused). `OpenMeteoComparisonProvider` adds Canada's GEM (`cmc_gem_geps`, 21 members, 16 days)
  and Germany's ICON (`dwd_icon_global_eps_native`, 40 members, 7.5 days) for the comparison only (iOS 77dd6a6);
  a model that fails, is older than 36 h or has < 3 whole days in common is left out. Up to 12 requests per report;
  copies cached per model, grid cell and run in `cacheDir/long-range`.
- Attribution: GEM "Data Source: Environment and Climate Change Canada"; ICON "Source / Based on data from Deutscher
  Wetterdienst" (CC BY 4.0); no endorsement implied. The owner still compares the ECCC and DWD licence texts before release.
- Coordinates with 2 decimals (~1 km). Hourly values are rebuilt into 6-hour windows; units, UTC and consecutive hours
  are checked; sums down to -1 mm count as dry (interpolation noise). Open-Meteo already moves temperatures to the
  place's height, so no correction of ours. Attribution: Open-Meteo CC BY 4.0; ECMWF CC BY 4.0 ("does not endorse").
- Same logic and sentences as iOS (PofudukCore/LongRange); tests ported 1:1 (`core/src/test/.../longrange`), opt-in live
  check with `POFUDUK_LIVE_TESTS=1`.

## WeatherKit REST via proxy — Phase A6
- `proxy/weatherkit-worker` (Cloudflare Worker, setup in its README) signs ES256 JWTs with the WeatherKit key
  (header `kid` + `id` = `TeamID.ServiceID`; claims `iss`, `iat`, `exp`, `sub`), calls
  `api/v1/weather/tr/{lat}/{lon}` with `timezone` (required), hourly/daily ranges from local midnight for 10 days,
  trims the response and caches per ~1 km cell. No logs, no storage. Optional `X-Pofuduk-Key` app key + per-IP rate limit.
- App: `core/provider/WeatherKitProxyProvider.kt` (coordinates rounded to 2 decimals before leaving the device, 6 s
  timeout without retry so the fallback is quick) → `AppleWeatherSnapshotBuilder` (port of iOS; REST condition codes are
  PascalCase, mapped like the framework values). Units are metric (°C, km/h, mm, mm/h).
- Attribution (required): Apple Weather mark from `https://weatherkit.apple.com/attribution/tr-TR` (light/dark logo,
  text fallback) + link to `https://weatherkit.apple.com/legal-attribution.html` in the footer (primary or "Anlık durum
  doğrulaması") and in Settings › Veri kaynakları.

## WeatherAPI.com — not shipped
A key cannot be embedded safely; only via the proxy if ever needed.

## Newer version in Google Play ("Yeni sürüm var", 2026-12-30)
- Core `UpdateNotice` holds the rules (as on iOS), `AppGraph.storeVersions` the source: `PlayStoreVersionSource` with Google's `com.google.android.play:app-update:2.1.0` (owner's yes 2026-12-30). `--ez updateCard true` shows the card in debug builds.
- Only `appUpdateInfo` is asked, at most once in 24 hours; no in-app download. It gives a version code, no name, and fails (= silence) without Google Play or for a side-loaded app: to be seen for real only through Play (internal app sharing or a test track). Google's data safety text for it: device metadata, app version, installed modules; encrypted, not shared, deleted after a fixed time.

## MGM warnings
No public feed; reuse requires written permission. `ConfiguredMGMWarningProvider` stays unavailable without an authorized
feed URL and the app links the official page. Never scrape. For places abroad (`OfficialWarningSource`, `Place.isInTurkey`) MGM is not asked and the
app links https://meteoalarm.org/en/live/ (a link only, no data; Europe only; its Turkish page shows raw labels).
