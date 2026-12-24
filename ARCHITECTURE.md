# Pofuduk Android — Architecture

## Overview
```
core/      Pure Kotlin/JVM library (no Android imports). Port of iOS PofudukCore + its tests.
  model/          Weather, place, alert, character, preference models (immutable, kotlinx.serialization)
  engine/         WeatherSummary, CharacterPersonality, ClothingRecommendation, TravelWeatherSummary,
                  LocationResolver, WeatherProviderFallback, WeatherThresholds
  conversation/   WeatherQueryParser, WeatherIntentResolver, ConversationManager, WeatherAnswerEngine
  notification/   RainNotificationEngine, MorningBriefingEngine, preferences + delivery log
  speech/         SentenceSegmenter, SubtitleTrack (immutable), LipSync
  alert/          CAPWarningParser (DOCTYPE rejected), WeatherAlertMatcher, MGM provider/repository
  provider/       WeatherProvider contracts, HttpClient (java.net), OpenMeteoProvider
  repository/     CachedWeatherRepository + cache stores (memory, JSON files)
  data/           TurkishProvinces (81 provinces, offline)
  datetime/       TurkishFormatting/Grammar, LocalTimeParser, ForecastDateResolver
  store/          KeyValueStore (Android: SharedPreferences adapter, tests: in memory)
  mock/           MockWeatherData — previews, tests, labelled demo mode only
  clip/           Videos to share: what he says (WeatherClipEngine) and when (ClipTimeline); always Open-Meteo's forecast
  minigame/       "Pofuduk'un Hava Macerası": rules, engine, spawner, score, controller, synthesized sounds
app/       Android app (Jetpack Compose, single activity, MVVM)
  speech/         SpeechService — TextToSpeech tr-TR adapter; RealisticVoice — the optional model voice (LiteRT, module voice-runtime)
  location/       DeviceLocationProvider (LocationManager + Geocoder, coarse only) + LocationService (core policy)
  data/           SharedPreferencesStore (KeyValueStore)
  home/           HomeViewModel (load state machine, StateFlow) + HomeScreen + LocationViews
  character/      CharacterView, CharacterFigure, WeatherEffects (Compose Canvas)
  share/          "Pofuduk'tan Video Gönder": ClipScene (pictures), ClipFile (MediaCodec/MediaMuxer), ClipMaker, ClipStudio (state), ClipDialog
  minigame/       Game screen, scene and drawings (Compose Canvas), sound/haptic feedback
  ui/theme/       Palette (light/dark/night), gradients
```

## Key decisions
| Decision | Why |
|---|---|
| Kotlin + Jetpack Compose, minSdk 26, target/compile 36, Gradle Kotlin DSL + version catalog | Modern default; API 26 has `UtteranceProgressListener.onRangeStart` (word sync) and adaptive icons. |
| Business logic in a JVM `core` module, ported 1:1 from iOS with its tests | Fast tests on Windows without emulator; identical wording/thresholds on both platforms. |
| `applicationId` = `com.pofuduk.app` (same as iOS bundle ID) | Consistent identity; cannot change after Play release. |
| Forecast: Open-Meteo first; WeatherKit REST via a small backend proxy later | WeatherKit has no Android SDK and its JWT key must not ship in the APK (see API_INTEGRATIONS.md). |
| No third-party networking/JSON libs beyond kotlinx.serialization; HTTP via `java.net` | Smaller APK, fewer dependencies; works on JVM tests and Android. |
| One TTS utterance per sentence, ids `session:index` | `onStart` = exact sentence sync, `onRangeStart` = word highlight + lip sync. Subtitles are the spoken strings — no timing estimates. Stale sessions are ignored. |
| Character drawn with Compose Canvas in a 200×200 design space | Port of the iOS SwiftUI shapes; no assets; respects "Remove animations" (frozen still frame). Swap point: `CharacterView(appearance)`. |
| Mini game on Compose Canvas with a `withFrameNanos` loop; no game engine or library | iOS uses SpriteKit; three lanes and a few shapes do not need one. All rules stay in `core` with a fixed-step engine, so they are tested on the JVM. |
| Game sounds are computed at run time and played with AudioTrack, no audio focus | No audio files to ship or license; other apps' music is never ducked or stopped. |
| `SubtitleTrack` is immutable (returns new values) | Safe as Compose state; TTS callbacks update a `StateFlow` atomically. |
| No cloud backup (`allowBackup=false`, data extraction rules exclude all) | Privacy: nothing leaves the device. |
| Permissions added per phase | Phase 1 (demo) requests none. |

## iOS → Android mapping
| iOS | Android |
|---|---|
| AVSpeechSynthesizer (`didStart`, `willSpeakRange`) | TextToSpeech + UtteranceProgressListener (`onStart`, `onRangeStart`) |
| SFSpeechRecognizer | SpeechRecognizer (`EXTRA_PREFER_OFFLINE`, tr-TR) — Phase A3 |
| CoreLocation When-In-Use | Fused/LocationManager, coarse-first, foreground only — Phase A2 |
| BGAppRefreshTask + UNUserNotificationCenter | WorkManager periodic work + NotificationManager channels — Phase A4 |
| UserDefaults | SharedPreferences via `KeyValueStore` |
| Caches directory JSON | `FileWeatherCacheStore(context.cacheDir)` |
| WeatherKit | `proxy/weatherkit-worker` (Cloudflare Worker, WeatherKit REST) + `WeatherKitProxyProvider` |

## Data flow (Home)
```
HomeViewModel ──► (Phase 1: MockWeatherData | Phase A2: CachedWeatherRepository) ──► WeatherSnapshot
      ├──► WeatherSummaryEngine.analyze ──► WeatherAnalysis ──► CharacterPersonalityEngine.briefing
      ├──► ClothingRecommendationEngine
      └──► SpeechService.speak(sentences) ──callbacks──► SubtitleTrack + SpokenWordCue (lip sync)
```

## Conversation: outlook questions and other places (port of iOS, 2026-12-15)
- "Kar ne zaman yağacak?", "Ne zaman güneşli günler olacak?" (no day named) are answered by `WeatherOutlookEngine`
  from the coming days of the forecast, then the long-range report (`needsLongRange` decides whether it is fetched).
  Days the data does not cover are said not to be known. When the report has days, `Briefing.action` puts a button
  under the answer that opens the long-range screen for the asked place.
- Places: the 81 provinces, then `WorldCities` (the same 219 as iOS), then a name no list knows. With an apostrophe
  ("Kadıköy'de") it is surely a name; without one it is a guess, dropped when nothing is called exactly that.
  `PlaceMention` accepts a result only if it is the named place.
- Android differs from iOS in one thing: the platform geocoder gives no time zone. `PlaceLookup` asks Open-Meteo
  (`OpenMeteoTimeZone`, coordinates only) for a matched place abroad; without it there is no place.
- Hail and thunder (2026-12-17, port of iOS): `WeatherTopic.HAIL` / `THUNDER`, no longer part of the rain words. The
  question looks for hail first (`WeatherCondition.HAIL`: only Apple Weather reports it on its own, `AppleWeatherConditionMapper`
  "hail" → `HAIL`; "sleet"/"wintryMix" stay `SLEET`; Open-Meteo 96/99 stay `THUNDERSTORM` on purpose, so a thunder question
  never loses them) and ends with `HAIL_LOCAL_CAVEAT`. Only where the forecast shows none does it take the thunderstorms hail
  comes with: `HAIL_PREFACE` first, `HAIL_CAVEAT` last, each once however many days were asked; with neither it says "dolu ve
  gök gürültülü sağanak görünmüyor" (never a promise of no hail). A later day counts by its own forecast or by one of its
  hours; "yıldırım"/"şimşek" only as whole words, "Yıldırım'da" is a Bursa district. Hail is precipitation and as severe as a
  thunderstorm (`PrecipitationKind.HAIL`, stormy theme, "Dolu" notification, `UmbrellaAdvice.hasHail`, `WeatherIcon`).
  Without a day it looks at today and the coming days (`OutlookKind.HAIL/THUNDER`, regular forecast only:
  the long-range report has no storm likelihood, so no button); with a day, `WeatherAnswerEngine.storm`. Named with rain
  or snow, or about going out, clothes, an umbrella or when it ends, the question keeps its old topic.

## Rules
- No networking, business logic or speech in composables.
- Every external integration sits behind an interface in `core`.
- Every snapshot carries source, retrieval time and expiry; demo/stale data is always labelled.
