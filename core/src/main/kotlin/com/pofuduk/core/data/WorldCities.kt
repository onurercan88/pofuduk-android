package com.pofuduk.core.data

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place

/**
 * Offline list of cities outside the 81 provinces: capitals and the big cities of Europe and Asia, with the names
 * people use in Turkish. "Düsseldorf'ta hava nasıl?" is answered from here without a network lookup; a place that is
 * not in the list is looked up by the app (see `PlaceMention`). Port of iOS `WorldCities.swift`.
 */
object WorldCities {
    data class City(
        /** Turkish name, as it is shown and spoken ("Londra"). */
        val name: String,
        val country: String,
        val coordinate: Coordinate,
        val timeZoneIdentifier: String,
        /** Normalized spellings the question may use (the name first, unless it is too much like a Turkish word). */
        val forms: List<String>,
    ) {
        val place: Place
            get() = Place(name = name, coordinate = coordinate, timeZoneIdentifier = timeZoneIdentifier, source = LocationSource.MANUAL)
    }

    enum class Region(val title: String) { EUROPE("Avrupa"), ASIA("Asya"), ELSEWHERE("Dünyanın diğer yerleri") }

    fun normalize(text: String): String = TurkishProvinces.normalize(text).replace("'", "").replace("’", "")

    /** `matchName = false` for a name that is also a Turkish word ("Şam" ≠ "sam yeli"): only the aliases are matched. */
    private fun c(
        name: String, country: String, lat: Double, lon: Double, tz: String,
        aliases: List<String> = emptyList(), matchName: Boolean = true,
    ): City {
        val forms = (if (matchName) listOf(normalize(name)) else emptyList()) + aliases.map(::normalize)
        return City(name, country, Coordinate(lat, lon), tz, forms)
    }

    private val europe: List<City> by lazy {
        listOf(
            // Birleşik Krallık, İrlanda
            c("Londra", "Birleşik Krallık", 51.51, -0.13, "Europe/London", listOf("london")),
            c("Manchester", "Birleşik Krallık", 53.48, -2.24, "Europe/London"),
            c("Liverpool", "Birleşik Krallık", 53.41, -2.99, "Europe/London"),
            c("Birmingham", "Birleşik Krallık", 52.48, -1.90, "Europe/London"),
            c("Edinburgh", "Birleşik Krallık", 55.95, -3.19, "Europe/London", listOf("edinburg")),
            c("Glasgow", "Birleşik Krallık", 55.86, -4.25, "Europe/London"),
            c("Belfast", "Birleşik Krallık", 54.60, -5.93, "Europe/London"),
            c("Cardiff", "Birleşik Krallık", 51.48, -3.18, "Europe/London"),
            c("Dublin", "İrlanda", 53.35, -6.26, "Europe/Dublin"),
            // Fransa
            c("Paris", "Fransa", 48.86, 2.35, "Europe/Paris"),
            c("Marsilya", "Fransa", 43.30, 5.37, "Europe/Paris", listOf("marseille")),
            c("Lyon", "Fransa", 45.76, 4.84, "Europe/Paris"),
            c("Strazburg", "Fransa", 48.57, 7.75, "Europe/Paris", listOf("strasbourg")),
            // Almanya
            c("Berlin", "Almanya", 52.52, 13.40, "Europe/Berlin"),
            c("Düsseldorf", "Almanya", 51.23, 6.78, "Europe/Berlin", listOf("duesseldorf")),
            c("Münih", "Almanya", 48.14, 11.58, "Europe/Berlin", listOf("munchen", "muenchen", "munich")),
            c("Frankfurt", "Almanya", 50.11, 8.68, "Europe/Berlin"),
            c("Hamburg", "Almanya", 53.55, 9.99, "Europe/Berlin"),
            c("Köln", "Almanya", 50.94, 6.96, "Europe/Berlin", listOf("cologne")),
            c("Stuttgart", "Almanya", 48.78, 9.18, "Europe/Berlin"),
            c("Dortmund", "Almanya", 51.51, 7.47, "Europe/Berlin"),
            c("Essen", "Almanya", 51.46, 7.01, "Europe/Berlin"),
            c("Hannover", "Almanya", 52.37, 9.74, "Europe/Berlin", listOf("hanover")),
            c("Nürnberg", "Almanya", 49.45, 11.08, "Europe/Berlin", listOf("nuremberg")),
            c("Leipzig", "Almanya", 51.34, 12.37, "Europe/Berlin"),
            c("Dresden", "Almanya", 51.05, 13.74, "Europe/Berlin"),
            c("Bremen", "Almanya", 53.08, 8.80, "Europe/Berlin"),
            c("Duisburg", "Almanya", 51.43, 6.77, "Europe/Berlin"),
            c("Bonn", "Almanya", 50.74, 7.10, "Europe/Berlin"),
            c("Mannheim", "Almanya", 49.49, 8.47, "Europe/Berlin"),
            c("Karlsruhe", "Almanya", 49.01, 8.40, "Europe/Berlin"),
            // Avusturya, İsviçre
            c("Viyana", "Avusturya", 48.21, 16.37, "Europe/Vienna", listOf("wien", "vienna")),
            c("Salzburg", "Avusturya", 47.81, 13.04, "Europe/Vienna"),
            c("Innsbruck", "Avusturya", 47.27, 11.39, "Europe/Vienna"),
            c("Graz", "Avusturya", 47.07, 15.44, "Europe/Vienna"),
            c("Zürih", "İsviçre", 47.38, 8.54, "Europe/Zurich", listOf("zurich", "zuerich")),
            c("Cenevre", "İsviçre", 46.20, 6.14, "Europe/Zurich", listOf("geneva", "geneve")),
            c("Bern", "İsviçre", 46.95, 7.45, "Europe/Zurich"),
            c("Basel", "İsviçre", 47.56, 7.59, "Europe/Zurich"),
            c("Lozan", "İsviçre", 46.52, 6.63, "Europe/Zurich", listOf("lausanne")),
            // Benelüks
            c("Amsterdam", "Hollanda", 52.37, 4.90, "Europe/Amsterdam"),
            c("Rotterdam", "Hollanda", 51.92, 4.48, "Europe/Amsterdam"),
            c("Lahey", "Hollanda", 52.08, 4.31, "Europe/Amsterdam", listOf("den haag", "the hague")),
            c("Utrecht", "Hollanda", 52.09, 5.12, "Europe/Amsterdam"),
            c("Eindhoven", "Hollanda", 51.44, 5.48, "Europe/Amsterdam"),
            c("Brüksel", "Belçika", 50.85, 4.35, "Europe/Brussels", listOf("brussels", "bruxelles")),
            c("Anvers", "Belçika", 51.22, 4.40, "Europe/Brussels", listOf("antwerp", "antwerpen")),
            c("Brugge", "Belçika", 51.21, 3.22, "Europe/Brussels", listOf("bruges")),
            c("Gent", "Belçika", 51.05, 3.72, "Europe/Brussels", listOf("ghent")),
            c("Lüksemburg", "Lüksemburg", 49.61, 6.13, "Europe/Luxembourg", listOf("luxembourg")),
            // İspanya, Portekiz
            c("Madrid", "İspanya", 40.42, -3.70, "Europe/Madrid"),
            c("Barselona", "İspanya", 41.39, 2.17, "Europe/Madrid", listOf("barcelona")),
            c("Valensiya", "İspanya", 39.47, -0.38, "Europe/Madrid", listOf("valencia")),
            c("Sevilla", "İspanya", 37.39, -5.98, "Europe/Madrid", listOf("seville")),
            c("Malaga", "İspanya", 36.72, -4.42, "Europe/Madrid"),
            c("Bilbao", "İspanya", 43.26, -2.93, "Europe/Madrid"),
            c("Lizbon", "Portekiz", 38.72, -9.14, "Europe/Lisbon", listOf("lisbon", "lisboa")),
            c("Porto", "Portekiz", 41.15, -8.61, "Europe/Lisbon"),
            // İtalya
            c("Roma", "İtalya", 41.90, 12.50, "Europe/Rome", listOf("rome")),
            c("Milano", "İtalya", 45.46, 9.19, "Europe/Rome", listOf("milan")),
            c("Napoli", "İtalya", 40.85, 14.27, "Europe/Rome", listOf("naples")),
            c("Venedik", "İtalya", 45.44, 12.32, "Europe/Rome", listOf("venice", "venezia")),
            c("Floransa", "İtalya", 43.77, 11.26, "Europe/Rome", listOf("florence", "firenze")),
            c("Torino", "İtalya", 45.07, 7.69, "Europe/Rome", listOf("turin")),
            c("Bolonya", "İtalya", 44.49, 11.34, "Europe/Rome", listOf("bologna")),
            c("Cenova", "İtalya", 44.41, 8.93, "Europe/Rome", listOf("genoa", "genova")),
            c("Palermo", "İtalya", 38.12, 13.36, "Europe/Rome"),
            c("Verona", "İtalya", 45.44, 10.99, "Europe/Rome"),
            // Yunanistan, Malta
            c("Atina", "Yunanistan", 37.98, 23.73, "Europe/Athens", listOf("athens")),
            c("Selanik", "Yunanistan", 40.64, 22.94, "Europe/Athens", listOf("thessaloniki")),
            c("Gümülcine", "Yunanistan", 41.12, 25.41, "Europe/Athens", listOf("komotini")),
            c("Dedeağaç", "Yunanistan", 40.85, 25.88, "Europe/Athens", listOf("alexandroupoli")),
            c("Malta", "Malta", 35.90, 14.51, "Europe/Malta", listOf("valletta", "valleta")),
            // Kuzey Avrupa
            c("Kopenhag", "Danimarka", 55.68, 12.57, "Europe/Copenhagen", listOf("copenhagen", "kobenhavn")),
            c("Stockholm", "İsveç", 59.33, 18.07, "Europe/Stockholm", listOf("stokholm")),
            c("Göteborg", "İsveç", 57.71, 11.97, "Europe/Stockholm", listOf("gothenburg")),
            c("Oslo", "Norveç", 59.91, 10.75, "Europe/Oslo"),
            c("Helsinki", "Finlandiya", 60.17, 24.94, "Europe/Helsinki"),
            c("Reykjavik", "İzlanda", 64.15, -21.94, "Atlantic/Reykjavik"),
            // Orta Avrupa
            c("Varşova", "Polonya", 52.23, 21.01, "Europe/Warsaw", listOf("warsaw", "warszawa")),
            c("Krakov", "Polonya", 50.06, 19.94, "Europe/Warsaw", listOf("krakow", "cracow")),
            c("Gdansk", "Polonya", 54.35, 18.65, "Europe/Warsaw"),
            c("Prag", "Çekya", 50.08, 14.44, "Europe/Prague", listOf("prague", "praha")),
            c("Budapeşte", "Macaristan", 47.50, 19.04, "Europe/Budapest", listOf("budapest")),
            c("Bratislava", "Slovakya", 48.15, 17.11, "Europe/Bratislava"),
            // Balkanlar
            c("Bükreş", "Romanya", 44.43, 26.10, "Europe/Bucharest", listOf("bucharest", "bucuresti")),
            c("Köstence", "Romanya", 44.18, 28.65, "Europe/Bucharest", listOf("constanta")),
            c("Sofya", "Bulgaristan", 42.70, 23.32, "Europe/Sofia", listOf("sofia")),
            c("Filibe", "Bulgaristan", 42.14, 24.75, "Europe/Sofia", listOf("plovdiv")),
            c("Varna", "Bulgaristan", 43.21, 27.91, "Europe/Sofia"),
            c("Kırcaali", "Bulgaristan", 41.64, 25.37, "Europe/Sofia", listOf("kardzhali")),
            c("Belgrad", "Sırbistan", 44.79, 20.45, "Europe/Belgrade", listOf("belgrade", "beograd")),
            c("Zagreb", "Hırvatistan", 45.81, 15.98, "Europe/Zagreb"),
            c("Ljubljana", "Slovenya", 46.06, 14.51, "Europe/Ljubljana"),
            c("Saraybosna", "Bosna-Hersek", 43.86, 18.41, "Europe/Sarajevo", listOf("sarajevo")),
            c("Üsküp", "Kuzey Makedonya", 41.99, 21.43, "Europe/Skopje", listOf("skopje")),
            c("Tiran", "Arnavutluk", 41.33, 19.82, "Europe/Tirane", listOf("tirana")),
            c("Priştine", "Kosova", 42.67, 21.17, "Europe/Belgrade", listOf("pristina")),
            c("Podgorica", "Karadağ", 42.44, 19.26, "Europe/Podgorica"),
            // Doğu Avrupa
            c("Kiev", "Ukrayna", 50.45, 30.52, "Europe/Kiev", listOf("kyiv", "kiyev")),
            c("Odessa", "Ukrayna", 46.48, 30.72, "Europe/Kiev", listOf("odesa")),
            c("Lviv", "Ukrayna", 49.84, 24.03, "Europe/Kiev", listOf("lvov")),
            c("Harkov", "Ukrayna", 49.99, 36.23, "Europe/Kiev", listOf("kharkiv")),
            c("Kişinev", "Moldova", 47.01, 28.86, "Europe/Chisinau", listOf("chisinau")),
            c("Minsk", "Belarus", 53.90, 27.57, "Europe/Minsk"),
            c("Moskova", "Rusya", 55.76, 37.62, "Europe/Moscow", listOf("moscow", "moskva")),
            c("Petersburg", "Rusya", 59.93, 30.34, "Europe/Moscow", listOf("st petersburg", "saint petersburg", "sankt peterburg")),
            c("Kazan", "Rusya", 55.80, 49.11, "Europe/Moscow"),
            c("Soçi", "Rusya", 43.59, 39.73, "Europe/Moscow", listOf("sochi")),
            c("Riga", "Letonya", 56.95, 24.11, "Europe/Riga"),
            c("Vilnius", "Litvanya", 54.69, 25.28, "Europe/Vilnius"),
            c("Talin", "Estonya", 59.44, 24.75, "Europe/Tallinn", listOf("tallinn")),
            // Kuzey Kıbrıs
            c("Lefkoşa", "KKTC", 35.19, 33.38, "Asia/Nicosia", listOf("nicosia")),
            c("Gazimağusa", "KKTC", 35.12, 33.94, "Asia/Nicosia", listOf("magusa", "famagusta")),
            c("Girne", "KKTC", 35.34, 33.32, "Asia/Nicosia", listOf("kyrenia")),
        )
    }

    private val asia: List<City> by lazy {
        listOf(
            // Kafkasya
            c("Bakü", "Azerbaycan", 40.41, 49.87, "Asia/Baku"),
            c("Gence", "Azerbaycan", 40.68, 46.36, "Asia/Baku", listOf("ganja")),
            c("Nahçıvan", "Azerbaycan", 39.21, 45.41, "Asia/Baku", listOf("nakhchivan")),
            c("Tiflis", "Gürcistan", 41.72, 44.79, "Asia/Tbilisi", listOf("tbilisi")),
            c("Batum", "Gürcistan", 41.65, 41.64, "Asia/Tbilisi", listOf("batumi")),
            c("Erivan", "Ermenistan", 40.18, 44.51, "Asia/Yerevan", listOf("yerevan", "erevan")),
            // İran, Irak
            c("Tahran", "İran", 35.69, 51.39, "Asia/Tehran", listOf("tehran")),
            c("İsfahan", "İran", 32.65, 51.67, "Asia/Tehran", listOf("esfahan")),
            c("Tebriz", "İran", 38.08, 46.29, "Asia/Tehran", listOf("tabriz")),
            c("Şiraz", "İran", 29.59, 52.58, "Asia/Tehran", listOf("shiraz")),
            c("Meşhed", "İran", 36.30, 59.61, "Asia/Tehran", listOf("mashhad")),
            c("Bağdat", "Irak", 33.31, 44.37, "Asia/Baghdad", listOf("baghdad")),
            c("Erbil", "Irak", 36.19, 44.01, "Asia/Baghdad", listOf("irbil", "arbil")),
            c("Basra", "Irak", 30.51, 47.78, "Asia/Baghdad", listOf("basrah")),
            c("Musul", "Irak", 36.34, 43.13, "Asia/Baghdad", listOf("mosul")),
            c("Kerkük", "Irak", 35.47, 44.39, "Asia/Baghdad", listOf("kirkuk")),
            // Levant
            c("Şam", "Suriye", 33.51, 36.28, "Asia/Damascus", listOf("dimask", "damascus"), matchName = false),
            c("Halep", "Suriye", 36.20, 37.16, "Asia/Damascus", listOf("aleppo")),
            c("Lazkiye", "Suriye", 35.52, 35.79, "Asia/Damascus", listOf("latakia")),
            c("Beyrut", "Lübnan", 33.89, 35.50, "Asia/Beirut", listOf("beirut")),
            c("Kudüs", "İsrail", 31.77, 35.21, "Asia/Jerusalem", listOf("jerusalem")),
            c("Tel Aviv", "İsrail", 32.09, 34.78, "Asia/Jerusalem"),
            c("Hayfa", "İsrail", 32.79, 34.99, "Asia/Jerusalem", listOf("haifa")),
            c("Amman", "Ürdün", 31.95, 35.93, "Asia/Amman"),
            // Körfez
            c("Riyad", "Suudi Arabistan", 24.71, 46.68, "Asia/Riyadh", listOf("riyadh")),
            c("Cidde", "Suudi Arabistan", 21.54, 39.17, "Asia/Riyadh", listOf("jeddah", "jidda")),
            c("Mekke", "Suudi Arabistan", 21.39, 39.86, "Asia/Riyadh", listOf("mecca", "makkah")),
            c("Medine", "Suudi Arabistan", 24.47, 39.61, "Asia/Riyadh", listOf("medina", "madinah")),
            c("Dubai", "Birleşik Arap Emirlikleri", 25.20, 55.27, "Asia/Dubai", listOf("dubay")),
            c("Abu Dabi", "Birleşik Arap Emirlikleri", 24.45, 54.38, "Asia/Dubai", listOf("abu dhabi")),
            c("Doha", "Katar", 25.29, 51.53, "Asia/Qatar"),
            c("Kuveyt", "Kuveyt", 29.38, 47.99, "Asia/Kuwait", listOf("kuwait city")),
            c("Manama", "Bahreyn", 26.23, 50.59, "Asia/Bahrain"),
            c("Maskat", "Umman", 23.59, 58.41, "Asia/Muscat", listOf("muscat")),
            // Güney Asya
            c("Kabil", "Afganistan", 34.53, 69.17, "Asia/Kabul", listOf("kabul")),
            c("İslamabad", "Pakistan", 33.69, 73.05, "Asia/Karachi"),
            c("Karaçi", "Pakistan", 24.86, 67.01, "Asia/Karachi", listOf("karachi")),
            c("Lahor", "Pakistan", 31.55, 74.34, "Asia/Karachi", listOf("lahore")),
            c("Delhi", "Hindistan", 28.61, 77.21, "Asia/Kolkata", listOf("yeni delhi", "new delhi")),
            c("Mumbai", "Hindistan", 19.08, 72.88, "Asia/Kolkata", listOf("bombay")),
            c("Kalküta", "Hindistan", 22.57, 88.36, "Asia/Kolkata", listOf("kolkata", "calcutta")),
            c("Bengaluru", "Hindistan", 12.97, 77.59, "Asia/Kolkata", listOf("bangalore")),
            c("Chennai", "Hindistan", 13.08, 80.27, "Asia/Kolkata", listOf("madras")),
            c("Dakka", "Bangladeş", 23.81, 90.41, "Asia/Dhaka", listOf("dhaka")),
            c("Katmandu", "Nepal", 27.72, 85.32, "Asia/Kathmandu", listOf("kathmandu")),
            c("Kolombo", "Sri Lanka", 6.93, 79.86, "Asia/Colombo", listOf("colombo")),
            // Orta Asya
            c("Taşkent", "Özbekistan", 41.30, 69.24, "Asia/Tashkent", listOf("tashkent")),
            c("Semerkant", "Özbekistan", 39.65, 66.96, "Asia/Tashkent", listOf("samarkand")),
            c("Buhara", "Özbekistan", 39.77, 64.42, "Asia/Tashkent", listOf("bukhara")),
            c("Astana", "Kazakistan", 51.17, 71.43, "Asia/Almaty", listOf("nursultan", "nur sultan")),
            c("Almatı", "Kazakistan", 43.24, 76.89, "Asia/Almaty", listOf("almaty", "alma ata")),
            c("Bişkek", "Kırgızistan", 42.87, 74.59, "Asia/Bishkek", listOf("bishkek")),
            c("Duşanbe", "Tacikistan", 38.56, 68.77, "Asia/Dushanbe", listOf("dushanbe")),
            c("Aşkabat", "Türkmenistan", 37.96, 58.33, "Asia/Ashgabat", listOf("ashgabat")),
            c("Ulan Batur", "Moğolistan", 47.89, 106.91, "Asia/Ulaanbaatar", listOf("ulaanbaatar", "ulan bator")),
            // Doğu Asya
            c("Pekin", "Çin", 39.90, 116.41, "Asia/Shanghai", listOf("beijing", "peking")),
            c("Şangay", "Çin", 31.23, 121.47, "Asia/Shanghai", listOf("shanghai")),
            c("Guangzhou", "Çin", 23.13, 113.26, "Asia/Shanghai", listOf("kanton", "canton")),
            c("Şincen", "Çin", 22.54, 114.06, "Asia/Shanghai", listOf("shenzhen")),
            c("Çengdu", "Çin", 30.57, 104.07, "Asia/Shanghai", listOf("chengdu")),
            c("Hong Kong", "Çin", 22.32, 114.17, "Asia/Hong_Kong", listOf("hongkong")),
            c("Taipei", "Tayvan", 25.03, 121.57, "Asia/Taipei"),
            c("Tokyo", "Japonya", 35.68, 139.65, "Asia/Tokyo", listOf("tokio")),
            c("Osaka", "Japonya", 34.69, 135.50, "Asia/Tokyo"),
            c("Kyoto", "Japonya", 35.01, 135.77, "Asia/Tokyo", listOf("kioto")),
            c("Seul", "Güney Kore", 37.57, 126.98, "Asia/Seoul", listOf("seoul")),
            c("Busan", "Güney Kore", 35.18, 129.08, "Asia/Seoul", listOf("pusan")),
            // Güneydoğu Asya
            c("Singapur", "Singapur", 1.35, 103.82, "Asia/Singapore", listOf("singapore")),
            c("Bangkok", "Tayland", 13.76, 100.50, "Asia/Bangkok"),
            c("Kuala Lumpur", "Malezya", 3.14, 101.69, "Asia/Kuala_Lumpur"),
            c("Cakarta", "Endonezya", -6.21, 106.85, "Asia/Jakarta", listOf("jakarta")),
            c("Manila", "Filipinler", 14.60, 120.98, "Asia/Manila"),
            c("Hanoi", "Vietnam", 21.03, 105.85, "Asia/Ho_Chi_Minh", listOf("hanoy")),
            c("Ho Chi Minh", "Vietnam", 10.82, 106.63, "Asia/Ho_Chi_Minh", listOf("saygon", "saigon")),
            c("Yangon", "Myanmar", 16.87, 96.20, "Asia/Yangon", listOf("rangoon")),
        )
    }

    private val elsewhere: List<City> by lazy {
        listOf(
            c("New York", "ABD", 40.71, -74.01, "America/New_York", listOf("newyork")),
            c("Washington", "ABD", 38.91, -77.04, "America/New_York"),
            c("Boston", "ABD", 42.36, -71.06, "America/New_York"),
            c("Miami", "ABD", 25.76, -80.19, "America/New_York"),
            c("Chicago", "ABD", 41.88, -87.63, "America/Chicago"),
            c("Los Angeles", "ABD", 34.05, -118.24, "America/Los_Angeles"),
            c("San Francisco", "ABD", 37.77, -122.42, "America/Los_Angeles"),
            c("Toronto", "Kanada", 43.65, -79.38, "America/Toronto"),
            c("Montreal", "Kanada", 45.50, -73.57, "America/Toronto"),
            c("Vancouver", "Kanada", 49.28, -123.12, "America/Vancouver"),
            c("Meksiko", "Meksika", 19.43, -99.13, "America/Mexico_City", listOf("mexico city")),
            c("Sao Paulo", "Brezilya", -23.55, -46.63, "America/Sao_Paulo"),
            c("Rio de Janeiro", "Brezilya", -22.91, -43.17, "America/Sao_Paulo"),
            c("Buenos Aires", "Arjantin", -34.60, -58.38, "America/Argentina/Buenos_Aires"),
            c("Bogota", "Kolombiya", 4.71, -74.07, "America/Bogota"),
            c("Lima", "Peru", -12.05, -77.04, "America/Lima"),
            c("Kahire", "Mısır", 30.04, 31.24, "Africa/Cairo", listOf("cairo")),
            c("İskenderiye", "Mısır", 31.20, 29.92, "Africa/Cairo", listOf("alexandria")),
            c("Kazablanka", "Fas", 33.57, -7.59, "Africa/Casablanca", listOf("casablanca")),
            c("Tunus", "Tunus", 36.81, 10.18, "Africa/Tunis"),
            c("Cezayir", "Cezayir", 36.75, 3.06, "Africa/Algiers", listOf("algiers")),
            c("Trablus", "Libya", 32.89, 13.19, "Africa/Tripoli", listOf("tripoli")),
            c("Lagos", "Nijerya", 6.52, 3.38, "Africa/Lagos"),
            c("Nairobi", "Kenya", -1.29, 36.82, "Africa/Nairobi"),
            c("Cape Town", "Güney Afrika", -33.92, 18.42, "Africa/Johannesburg", listOf("kapstadt")),
            c("Johannesburg", "Güney Afrika", -26.20, 28.05, "Africa/Johannesburg"),
            c("Sidney", "Avustralya", -33.87, 151.21, "Australia/Sydney", listOf("sydney")),
            c("Melbourne", "Avustralya", -37.81, 144.96, "Australia/Melbourne"),
            c("Auckland", "Yeni Zelanda", -36.85, 174.76, "Pacific/Auckland"),
        )
    }

    val all: List<City> by lazy { europe + asia + elsewhere }

    /** Matched forms, split into words: "tel aviv" → ["tel", "aviv"]. */
    val index: List<Pair<List<String>, City>> by lazy { all.flatMap { city -> city.forms.map { it.split(" ") to city } } }

    /** The cities of a region whose name, spelling or country contains the text; all of them for an empty text. */
    fun search(query: String, region: Region): List<City> {
        val cities = when (region) {
            Region.EUROPE -> europe
            Region.ASIA -> asia
            Region.ELSEWHERE -> elsewhere
        }
        val text = normalize(query)
        if (text.isEmpty()) return cities
        return cities.filter { city ->
            normalize(city.name).contains(text) || normalize(city.country).contains(text) || city.forms.any { it.contains(text) }
        }
    }
}
