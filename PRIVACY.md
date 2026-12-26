# Pofuduk Android — Privacy

Same principles as iOS: **no accounts, no ads, no analytics, no data collection, no sale of data.**

| Data | When | Why | Stored | Shared |
|---|---|---|---|---|
| Approximate location (`ACCESS_COARSE_LOCATION` only) | Only in the foreground when a forecast is needed, after Pofuduk's explanation | Local forecast | Last place, coarsened to ~1 km (2 decimals) | Coordinates rounded to 2 decimals (~1 km) to Apple Weather through Pofuduk's proxy (Cloudflare Worker: no storage, no logs) and, as a precipitation check on every refresh and as the fallback forecast, to Open-Meteo — and to the platform geocoder (place name) |
| Coarsened location (~1 km, 2 decimals) for the long range | Only when the "Önümüzdeki Günlerde Hava Nasıl?" screen is opened or the detailed analysis is asked for | NOAA GEFS ensemble; ECMWF IFS (also snow), Canada's GEM and Germany's ICON ensembles for the comparison | The forecasts on device (cache dir) | Open-Meteo (one request per model, up to four; it sees the IP address) |
| Place search text | Only while the user types in the picker or in the travel search ("Nereye?", ≥ 2 letters) | District search; in the travel search also places abroad | Not stored | The platform geocoder (Google on most devices); the 81 provinces and the listed world cities work offline. For a chosen travel destination abroad that is not in the list, its ~1 km coordinates also go to Open-Meteo (time zone) when its weather is asked for |
| A place name in a question that no offline list knows ("Kadıköy'de hava nasıl?"), typed or dictated (not released) | Only when such a question is asked | Find the place the question is about; a place that is not the one named is not used | Not stored | The name only, to the platform geocoder; for a place abroad also its ~1 km coordinates to Open-Meteo (time zone); then the coordinates to the weather services (first row). The public page says this (rows added 2026-12-17) |
| "Kar ne zaman yağacak?", "Ne zaman güneşli günler olacak?" and the like (not released) | When such a question names no day | Answer from the coming days | As the long-range screen | Open-Meteo, as the long-range row above, for the place asked about, without the screen being opened. The public page says this too (row added 2026-12-17) |
| "Maç Günü": the favourite club | Only after the user picks a club; then when the home screen loads or is opened again (at most once an hour unless the user refreshes; kept in memory), never in the background | The club's next match and the weather at its ground | The club on device (SharedPreferences); erased with "Verilerimi sil" or "Takımı kaldır" | The club's id to our fixtures Worker (Cloudflare sees the IP address; no logs, nothing stored about the caller, answers cached per club, not per user). The **stadium's** coordinates, never the user's, to Apple Weather (through the proxy) and Open-Meteo (rain check and fallback with every forecast, also for a match weeks away; the last days only for a match less than 3 days away). The fixtures source (The Odds API) is asked only by the Worker and learns nothing about the user. The public page says this (row added 2026-12-23) |
| Rain map ("Yağış Haritası"): the area looked at on the map (starts around the chosen place) | Only while that screen is open | Draw the map under the rain | Map tiles cached on device; cleared by "Verilerimi sil" | OpenFreeMap (map tiles: it sees which area is loaded and the IP address; no account, key or cookies). The rain data is the same for everyone and comes from GitHub, which sees the IP address; no coordinates are sent for them |
| Microphone / speech | Only after a mic tap, until the question ends (≤ 10 s) | Voice questions | Not stored | On-device recognition when available; otherwise the device's recognition service (usually Google) — the user is told on screen |
| Notifications | Only if enabled (permission asked then) | Rain/warning/morning alerts | Preferences + delivery log on device | None (local notifications, no push server) |
| Background refresh | Hourly, only while notifications are on | Plan notifications | Forecast cache | Coarsened (~1 km) last/chosen place to the weather services (proxy/Apple, plus Open-Meteo as precipitation check or fallback); location is never requested in the background |
| Quiz history (game counts, scores, joker use, last play date, ids of asked and missed questions) | Only if the quiz is played | Statistics; unseen questions first | On device (SharedPreferences); erased from the quiz's statistics screen or "Verilerimi sil" | None |
| Mini game ("Pofuduk'un Hava Macerası"): the best score | When a game ends with a better score | Show the record | On device (SharedPreferences); erased with "Verilerimi sil" | None. The game needs no weather, place or network |
| "Pofuduk'tan Video Gönder": a video with the city's name, tomorrow's date and forecast, the chosen greeting and Pofuduk's voice | Only when the user makes one | Share the forecast | On device (cache dir); deleted when a later video is made (after an hour) and with "Verilerimi sil" | Nobody, unless the user sends it from the system's share sheet. Its forecast comes from Open-Meteo (~1 km coordinates) |
| Preferences, cached forecasts | Always | App function | On device (SharedPreferences, cache dir) | None |

- Permissions today: `INTERNET`, `ACCESS_NETWORK_STATE` (only whether there is a connection; nothing is stored), `ACCESS_COARSE_LOCATION` (asked only after the explanation; picking a city works without it),
  `RECORD_AUDIO` (asked on the first mic tap; typing works without it), `POST_NOTIFICATIONS` (asked when notifications
  are turned on), `RECEIVE_BOOT_COMPLETED` (plans the alerts again after a restart). No exact-alarm or background-location
  permission. The map library (MapLibre) asks for
  precise location and Wi-Fi state in its own manifest; both are removed from the app's.
- Logs contain timings only — never coordinates or place names. The WeatherKit proxy keeps no request logs and stores nothing;
  Cloudflare sees the client IP to route the request and for the in-memory rate limit.
- The Apple Weather logo is loaded from `weatherkit.apple.com/attribution` (no location in that request).
- No background location, no continuous microphone.
- Cloud backup and device transfer are disabled for all app data (`data_extraction_rules.xml`).
- TextToSpeech: an installed offline Turkish voice is preferred; network voices are not selected.
- Built-in voice (EMA Lightning, LiteRT; on by default, can be turned off in Settings): runs on the phone; no text or audio is sent or stored.
- "Delete my data" will clear cache, history and saved places (Phase A5).
- Play "Data safety": no data collected or shared. Privacy policy: reuse the Turkish iOS policy page, adding Android specifics.
