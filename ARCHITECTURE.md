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
  clip/           Videos to share: what he says (WeatherClipEngine), the typed names (ClipName: letters only, no swear words, never saved) and when (ClipTimeline); always Open-Meteo's forecast
  widget/         The home screen widget: stored forecast, content per moment, sentences, timeline
  minigame/       "Pofuduk'un Hava Macerası": rules, engine, spawner, score, controller, synthesized sounds
app/       Android app (Jetpack Compose, single activity, MVVM)
  speech/         SpeechService — TextToSpeech tr-TR adapter; SpokenSound — audio focus and headphones; RealisticVoice — the optional model voice (LiteRT, module voice-runtime)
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
| Game sounds are computed at run time and played with AudioTrack, no audio focus | No audio files to ship or license; other apps' music is never ducked or stopped by them. |
| His voice, his laugh after a tap (for 3 s) and the video preview take audio focus (transient, may duck) and watch for unplugged headphones, all in `SpokenSound` | Music is turned down while he speaks or laughs, as on iOS. A call, another player or lost headphones pause him; nothing resumes by itself (same as iOS). "May duck" is ignored: message sounds and TalkBack cause it. A refused request changes nothing. |
| A watchdog on the phone's voice (`SpeechLoss.patienceMillis`), and a new `TextToSpeech` when `speak` returns ERROR | An engine that dies reports nothing, and newer Android versions do not connect to it again. The text is then shown without sound. |
| "Devam et" goes on at the same place when his own voice speaks (`RealisticVoice.pause`/`resume`); the phone's voice says the sentence again | `TextToSpeech` cannot pause. Leaving the app also only pauses him: the model is given back, and what was not rendered yet waits for "Devam et". |
| The model of his own voice (about 200 MB) goes after 90 s of silence, but not while the quiz or a game is open (`gameOpened`/`gameClosed`) | A game does not wait for a model that has to be loaded again. Leaving the app gives it back in any case. |
| His own voice does not wait for the phone's speech engine; the phone's voice waits up to 8 s for it, then the text is shown | The engine may start late or never. |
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

## Home screen widget (port of iOS, 2027-01-01)
```
App after a live load, RefreshWorker ─► WidgetForecast (trimmed snapshot, place ~1 km) ─► WidgetForecastStore
WidgetForecastStore + clock ─► WidgetContent (texts, look, hours) ─► RemoteViews; alarm for the first of WidgetTimeline.changes
```
- Everything shown is worked out in `core/widget` (tested, same texts as iOS) from **one stored forecast and the clock**. Until `expiresAt` it is the reading; afterwards each full hour shows that hour of the stored forecast ("16.00 tahmini"). Only a reading may say "var" or "yağıyor". The time of the data always stands on the widget, because Android can leave a frozen picture on the screen; the small one has no room for the day ("Veri 21.26").
- **Age limit 12 hours (`WidgetForecast.MAX_AGE_SECONDS`), not the app's 6, on purpose:** the 6 hours of `CachedWeatherRepository` judge an old *reading*; the widget shows the forecast made *for this hour*. With 6 hours a phone left alone at night would show him asleep at 07.00, the most important look of the day. After 12 hours, or when the stored hours end, he sleeps and no weather is shown.
- Refresh: due after 110 minutes (`WidgetRefresh.INTERVAL_SECONDS`, the lever for the request limits; the worker runs hourly with some drift). The widget never asks for the location.
- `WidgetForecast.toStore` / `shouldReplace`: another place (~1 km square) always, the same one only with newer data or with a second opinion the stored one lacks (an offline cache copy has none of its rain); otherwise only the place's label is taken over. Demo data is never stored.
- App side (`app/widget`, RemoteViews, no Glance): `PofudukWidget` (receiver) → `WidgetUpdater` (stores, draws every widget, sets the alarm; one lock, so "Verilerimi sil" cannot be undone by a load under way) → `WidgetRenderer`. The launcher draws the widget in its own process, so `WidgetPlan` measures the texts here first: text sizes in pixels and, without room, a fixed order of what goes (chance of rain, hours, long sentence). Degrees, time of the data and sources always stay.
- Sizes: Android 12+ gets one picture per size the launcher names plus five standard ones; before that one for upright and one for sideways. Every update puts the content newly into `widget_frame`: launchers reuse the old views otherwise and would keep colours and text sizes of another look.
- Light and dark come from resources (`values-night`), so the switch needs no update; only the night sky sets its colours itself. A new font size arrives with the next update (at most an hour). The character and the icons are bitmaps from the app's own Canvas code, one for light and one for dark.
- Hour change: `AlarmManager.setWindow` with `RTC`, no wake-up, no exact alarm. `RefreshWorker` runs for notifications **or** a placed widget. Coming back to the app with a forecast of 10 minutes or more (`isWorthRenewing`) reloads quietly (`HomeViewModel.reloadIfStale`; behind an open screen once that is closed; an answer in the bubble stays; on failure the old forecast stays; the badge "Güncel olmayabilir", questions, match day, journeys and notifications keep the 30 minutes), because the widget opens an app that is still in memory. Its tap sends exactly the launcher's intent: with a package in it, Android 8–13 would open a second activity.
- Check after a change: `adb shell am start -n com.pofuduk.app/.widget.WidgetCheckActivity` (debug build) draws all contents in all sizes and font sizes, light and dark, to `Android/data/com.pofuduk.app/files/widget-check` and logs cut texts (tag `WidgetCheck`). Its `preview.webp` is `drawable-nodpi/widget_preview.webp`.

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
- **A part of today that is over** ("Öğlen yağmur var mı?" at four; `DayContext.isOver`): "Öğle saatleri geride kaldı, günün
  kalanına bakıyorum." and the answer for today without the part, never the whole day's value as noon's. "günün kalanına" only
  for answers taken from the hours (`HOURLY_TOPICS`). With several days asked, today only gets that sentence. A part inherited
  from the question before is dropped once it is over (`dayPartInherited`). Wind and UV come from the asked hours (`peak`);
  the day's maximum only for a whole day ahead.
- **The time in a question** (`QuestionWords`, `TimeOfDayReader`): `QuestionWords` splits the question into clauses by
  its verbs; the time of the clause that asks counts, not what somebody does or did at another time ("saat 3'te
  toplantım var, akşam yağmur yağacak mı?", "akşam ne giyeyim, sabah çok üşüdüm"). A part word moves only the clock hour
  it is said with ("akşam saat 8'de" → 20.00). `DayPart.span` holds every time as hours from the day's midnight, those
  of the next day from 24 on: parts, hours, from/until/between ("akşama kadar" 0–18, "8'den sonra" 20–24, "13 ile 16
  arası"), two times ("sabah ve akşam") and trips ("sabah 8'de çıkacağım, akşam 6'da döneceğim" 8–19). Greetings and
  "sabahtan beri" name no time. The night runs to 6.00 of the next day; after midnight "bu gece" is the one going on.
- **Which day is meant**: the reader does not know the clock (only the weekday, for "yarın akşam ve pazar
  sabah" and "önümüzdeki cuma"), it only says how the time repeats (`LaterTime`);
  `WeatherAnswerEngine.upcoming` picks the next one ("saat 8'de" every 12 hours, "akşama kadar" every 24, "sabah"
  tomorrow's from 18.00 on, or as soon as it is over when the question is about the future). Never for a question about
  the past, nor with "bugün"/"bu sabah". "3 saat sonra" is `FromNow`, worked out by the engine. A follow-up stays on that
  day (`ResolvedQuery.earlier`), and an hour after an evening is the evening's ("Peki 9'da?" → 21.00). Two days ("cuma mı
  cumartesi mi?", "bugün ve yarın") are `DateReference.Both`, told one after the other. More of them ("cumaya kadar",
  "cuma gidip pazar döneceğim", "13-15 Kasım") are `Days`, answered together in `WeatherAnswerEngineDays.kt`; "bu hafta
  yağmur var mı?" too, while the weather of a week is the long-range report's. "Haftaya cuma" is `WeekdayNextWeek`.
  "13.11" is a day, "18.10" and "14.05" are times (`withDatesAndTimesRead`). Past midnight "yarın" is told by the name of
  its day. The rain answer tells when it began and ends outside the asked hours and the
  later rain of those hours (`laterRain`); clothes are for the asked hours (`ClothingRecommendationEngine.Asked`). Any
  change here: both platforms, and compare the answers to a long list of questions in both.

## Rules
- No networking, business logic or speech in composables.
- Every external integration sits behind an interface in `core`.
- Every snapshot carries source, retrieval time and expiry; demo/stale data is always labelled.
