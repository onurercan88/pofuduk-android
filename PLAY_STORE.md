# Pofuduk — Google Play listing (draft, Turkish)

| Field | Value |
|---|---|
| App name (30) | Pofuduk: Konuşan Hava Durumu |
| Package | `com.pofuduk.app` (cannot change later) |
| Category | Hava Durumu (Weather) |
| Price | Ücretsiz — reklam yok, uygulama içi satın alma yok |
| Countries | Türkiye ve 42 Avrupa ülkesi (2027-01-02'den beri yayında; Rusya ve Belarus yok). Trader status: non-trader |
| Default language | Türkçe (tr-TR) |
| Contact e-mail | *(user's support address — entered in Play Console)* |
| Privacy policy URL | https://onurercan88.github.io/pofuduk-android/gizlilik.html (live since 2026-11-20, GitHub Pages from `docs/`) |
| Graphics | `docs/store/icon-512.png`, `docs/store/feature-1024x500.png`, `docs/store/screenshots/*.png` (1080×1920) |

## Short description (max 80)
Havayı Türkçe anlatan sevimli bulut: yağmur saati, ne giysem, seyahat havası.

## Full description (max 4000)
Pofuduk, hava durumunu sana Türkçe anlatan sevimli bir bulut arkadaş.

• Günün havasını doğal Türkçe konuşmayla ve birebir altyazıyla anlatır; söylediği kelime altyazıda vurgulanır
• Yağmurun ne zaman başlayacağını, ne kadar süreceğini ve ne kadar kuvvetli olacağını söyler
• "Yağış Haritası" ile önümüzdeki 24 saatte yağmur ve karın nereye gideceğini harita üzerinde izle (model tahmini, radar değil)
• "Ne giysem?" ile hava durumuna göre kıyafet önerir ve nedenini açıklar
• "Seyahat Hava Durumu" ile gideceğin yerin havasını bulunduğun yerle karşılaştırır ve yanına ne alacağını söyler
• "Yağmur Başlamadan Haber Ver" bildirimleriyle şemsiyeni unutmazsın (isteğe bağlı)
• "Pofuduk Günaydın" ile güne hava özetiyle başlarsın
• Sorularını yazarak ya da sesli sorabilirsin: "Yarın hava nasıl?", "Akşam yağmur var mı?"
• "Bilgi Yarışması" ile meteoroloji bilgini 15 soruluk turlarda sına; her sorunun açıklaması ve kaynağı var
• Pofuduk'a dokun, "Hava Macerası" mini oyununu oyna: engellerden kaç, yıldız topla, rekorunu kır
• Güneşte gözlük takar, yağmurda şemsiyesini açar, karda atkısını sarar
• Sesi kapalıyken her şey yazılı görünür; TalkBack, büyük yazı ve karanlık tema desteklenir
• Hesap yok, reklam yok; tercihlerin yalnızca cihazında saklanır

Pofuduk yalnızca gerçek tahmin verilerine dayanır ve resmi meteorolojik uyarıları kendi tahmininden asla üretmez; resmi uyarılar için MGM'nin sayfasına yönlendirir.

Hava verisi: Apple Weather ve Open-Meteo.com (CC BY 4.0). Yağış haritası: Deutscher Wetterdienst (ICON-EU, CC BY 4.0); harita: OpenFreeMap © OpenMapTiles, veriler OpenStreetMap; kabartma: NOAA ETOPO 2022.

## Release notes (tr-TR, max 500 characters)
**1.0.34 (39), 2027-01-02 23.11'den beri kapalı testte (herkese açık öncekisi 1.0.33)**
Konum seç artık dünyanın her yerinden şehirleri buluyor. Yurt dışında resmi uyarılar için o ülkenin meteoroloji kurumuna yönlendiriyor.

Duraklat ve Durdur düğmeleri artık Pofuduk'un konuştuğu ekranlarda da var, ana ekrana dönmen gerekmiyor.

Önümüzdeki Günler'de uzak günlerin hava simgeleri daha net, altlarında kısa bir açıklama da var.

Widget'ın yağış cümlesi uygulamadaki cevapla daha uyumlu.

**1.0.33 (38), 2027-01-02'den beri herkese açık (00.01 dolaylarında gönderildi, 14.08'de mağaza sayfasında görüldü; kapalı testte 1 Ocak 23.17'den beriydi; herkese açık öncekisi 1.0.31)**
Pofuduk artık ana ekranında! Havaya göre giyinir, dereceyi gösterir ve havayı tek cümleyle söyler.

Eklemek için: Ayarlar, Ana ekran widget'ı, Ana ekrana ekle.

Widget'taki "Veri" saati, tahminin alındığı saattir. Kendini arka planda yeniler. Uygulamayı açtığında tahmin on dakikadan eskiyse yenisi alınır, widget da onu gösterir. Bu sırada Pofuduk'un son cevabı ekranda kalır.

**1.0.32 (37), kapalı test (öncekisi 1.0.31)**
Pofuduk artık ana ekranında! Havaya göre giyinir, dereceyi gösterir ve havayı tek cümleyle söyler. Geniş boyda önümüzdeki saatler de var.

Eklemek için: Ayarlar, Ana ekran widget'ı, Ana ekrana ekle.

Widget kendini arka planda yeniler, konumunu istemez. Bilginin günü ve saati hep yazar. Çok eskiyse Pofuduk uyuyakalır; dokun, baksın.

Uygulamaya uzun aradan sonra döndüğünde hava artık kendiliğinden yenileniyor.

**1.0.31 (36), herkese açık sürüm, 2026-12-30'dan beri yayında (öncekisi 1.0.30; 16.44'te mağaza sayfasında görüldü)**
Pofuduk'tan Video Gönder artık isme özel: İstersen Pofuduk gönderdiğin kişiye adıyla seslenir ve selamın kimden geldiğini söyler.

Önümüzdeki Günler listesi 16 güne kadar uzuyor. İleri günler kesin tahmin değil, "eğilim" yazısıyla ayrılıyor.

Maç Günü'nde Pofuduk, seçtiğin takımın renklerinde atkı takıyor.

Bundan sonra yeni bir sürüm çıkınca Pofuduk sana ana ekranda haber verecek.

**1.0.30 (35), herkese açık sürüm, 2026-12-28 22.57 - 2026-12-30 (öncekisi 1.0.29)**
Hava bilgisi gelmediğinde soru sorarsan Pofuduk artık boşuna konum seçmeni istemiyor. Bulunduğun yerin havasını yeniden deniyor, ulaşamazsa bunu söylüyor.

Uygulama açılırken soru sorarsan yerin bulunmasını bekleyip öyle cevaplıyor; karşılama cümlesi araya girmiyor.

Maç Günü'nde artık Süper Kupa ve Türkiye Kupası maçları da var.

**1.0.29 (34), herkese açık sürüm, 2026-12-28 21.18-22.57 (öncekisi 1.0.28)**
Pofuduk'tan Video Gönder: Pofuduk artık yağışın ne zaman olacağını da söylüyor. Yağmur yalnızca sabah yağacaksa videoda "sabah yağmur var" diyor, kartta da "Sabah yağmurlu" yazıyor.

Yağış günün farklı saatlerinde değişiyorsa hepsini sırayla anlatıyor: sabah yağmur, akşam kar gibi.

**1.0.28 (33), herkese açık sürüm, 2026-12-28 13.03-21.18 (öncekisi 1.0.27)**
Güneş, yağmur ve kar artık Pofuduk'un çevresinde çok daha büyük.

Gökyüzü Meydanı canlandı: adalar sallanıyor, yağmur ve kar yağıyor. Pofuduk seviniyor, dans ediyor, üzülüp toparlanıyor.

Soru kutusu hep açık: Konum seçmeden de "Ankara'da hava nasıl?" diye sorabilirsin.

"Devam et" dersen Pofuduk kaldığı yerden sürdürüyor. Sabahları önce uyanıyor, sonra günaydın diyor.

Sayfayı yenileyince kartlar kaybolmuyor. Seçtiğin yerin saati tarihin yanında yazıyor.

**1.0.27 (32), herkese açık sürüm (öncekisi 1.0.26)**
Uygulamayı açtığında Pofuduk seni kendi sesiyle karşılıyor; sesi hazırlanırken kısa bir an bekliyor.
Kulaklığını çıkarınca ya da telefonun çalınca susuyor. "Devam et" dersen kaldığı cümleden sürdürüyor.
Seyahat ekranında yurt dışındaki şehirleri de arayabilirsin.
İnternet yokken açtıysan, bağlantın gelince hava kendiliğinden yükleniyor.
Gece ve koyu görünümde zor okunan yazılar düzeldi.
"Ne Giysem?" sıcaklıkları daha anlaşılır söylüyor.

**1.0.27 (32), kapalı test (31 ile aynı not; "Ne Giysem?" cümlesi düzeldi)**
Kulaklığını çıkarınca ya da telefonun çalınca Pofuduk artık susuyor; "Devam et" dersen kaldığı cümleden sürdürüyor. O konuşurken arkadaki müzik kısılıyor.

Seyahat ekranında yurt dışındaki şehirleri de arayabilirsin.

İnternet yokken açtıysan, bağlantın gelince hava kendiliğinden yükleniyor.

Yazı boyutun çok büyükse bilgi yarışmasında süre hep ekranda kalıyor, uzun vadeli grafiklerin yazıları birbirine girmiyor.

**1.0.26 (30), herkese açık sürüm (öncekisi 1.0.25)**
Yağış Haritası yenilendi: Bulunduğun yerin 150 km çevresini 6 saatlik dilimlerle ya da saat saat izle, yağışın ne zaman ve en çok nereye düşeceğini oku.
Pofuduk artık yarışmada ve Gökyüzü Meydanı'nda da kendi sesiyle konuşuyor.
Sorduğun saati ve günü daha iyi anlıyor: "Akşam saat 8'de", "Cumaya kadar yağmur var mı?"
Maç Günü, stadın bugünkü ve önümüzdeki günlerdeki havasını gösteriyor.
Günaydın bildirimi artık sesli geliyor, telefonunu yeniden başlatsan da kaybolmuyor.

**1.0.26 (30), kapalı test**
Pofuduk artık bilgi yarışmasında ve Gökyüzü Meydanı'nda da ana ekrandaki sesiyle konuşuyor. Ses yetişemezse telefonunun sesi kaldığı yerden devam eder. Kapatmak istersen: Ayarlar > Gerçekçi ses.

**1.0.26 (29), kapalı test**
Yağış Haritası yenilendi: Yağmur mavi, karla karışık yeşil, kar mor; koyulaştıkça yağış artıyor. Bulunduğun yerin 150 km çevresini 6 saatlik dilimlerle ya da saat saat izle. Haritanın altında yağışın ne zaman yayıldığı ve en çok nereye düşeceği yazıyor.

Pofuduk saatleri daha iyi sayıyor: "36 saat sonra hava nasıl?" ya da akşam "Önümüzdeki 12 saatte yağmur var mı?" diye sorduğunda gece yarısından sonrasına da bakıyor.

**1.0.26 (28), kapalı test**
Gece yarısından sonra sorduğunda Pofuduk ertesi günü artık adıyla söylüyor. Cumartesi gece 01.00'de "Yarın Bursa'ya gideceğim" dersen "Pazar Bursa'da hava…" diye başlar. "Yarın ne giysem?" ve "Ne zaman gök gürler?" gibi sorularda da öyle; böylece hangi günü anlattığı karışmıyor.

Gece "24 saat sonra yağmur var mı?" dediğinde artık doğru saatin havasını anlatıyor. "Yarın ve pazartesi ne giysem?" sorusunda da iki günü adıyla söylüyor.

**1.0.26 (27), kapalı test**
Maç Günü artık ileriye bakıyor: Stadın çevresinde geçmiş günlerin yerine bugünün ve önümüzdeki günlerin havasını görürsün.

Pofuduk sorduğun zamanı daha iyi anlıyor. "Akşam saat 8'de" dediğinde saat 20.00'ye, akşam "Sabah yağmur var mı?" dediğinde yarın sabaha bakar. "Sabah 8'de çıkıp akşam 6'da döneceğim, şemsiye lazım mı?" ya da "Cumaya kadar yağmur var mı?" diye de sorabilirsin.

Günaydın bildirimi artık sesli geliyor; telefonunu yeniden başlatsan da kaybolmuyor.

**1.0.25, herkese açık sürüm (öncekisi 1.0.23)**
Pofuduk'tan Video Gönder: Videoların sonu değişti. Pofuduk artık videonun sonunda gülmüyor, videoyu alan kişiye "Beni telefonuna ücretsiz yükleyebilirsin!" diyor.
Yağış anlatımı daha anlaşılır: Şu an yağıyorsa ve yağış sonra yeniden başlayacaksa ikisini bağlıyor. Gelecek olan karsa kar, doluysa dolu diyor. Dolu ve gök gürültülü sağanak uyarısı da kendi saatini söylüyor. "Akşam yağmur var mı?" gibi sorularda yalnızca sorduğun saatleri anlatıyor.

**1.0.25, kapalı test**
Pofuduk'tan Video Gönder: Videoların sonu değişti. Pofuduk artık videonun sonunda gülmüyor; videoyu alan kişiye kendi sesiyle "Beni telefonuna ücretsiz yükleyebilirsin!" diyor ve kendi adını da kartta gösteriyor.

**1.0.24**
Pofuduk şemsiyeyi artık daha anlaşılır anlatıyor. Şu an yağıyorsa ve yağış akşam yeniden başlayacaksa ikisini bağlıyor: "Yağış saat 14.00 sonrasında ara verebilir, ama saat 19.00 ile 20.00 arasında şemsiye yine lazım olabilir." Gelecek olan karsa kar, doluysa dolu diyor. Dolu ve gök gürültülü sağanak uyarısı da kendi saatini söylüyor. "Öğlen yağmur var mı?" gibi sorularda yalnızca sorduğun saatleri anlatıyor.

**1.0.23**
Yeni: "Pofuduk'tan Video Gönder". Pofuduk yarının havasını annene, babana ya da arkadaşına kendi sesiyle anlatan kısa bir video hazırlar, sen de WhatsApp gibi uygulamalardan paylaşırsın. Video telefonunda hazırlanır; Pofuduk'un kendi sesinin çalıştığı telefonlarda var.

Pofuduk artık her açılışta kendini tanıtmıyor, doğrudan havaya geçiyor. "Yarın yolculuğa çıkıyorum" gibi soruları daha iyi anlıyor. Maç Günü'nde Konyaspor ve Erzurumspor maçları düzeldi.

**1.0.22**
Pofuduk'a dokununca çıkan gülme artık onun kendi sesiyle. Gerçekçi sesin yetişemediği yavaş telefonlarda Pofuduk bunu birkaç açılışta fark ediyor; sonra seni bekletmeden telefonunun sesiyle konuşuyor. Yeniden denemek istersen Ayarlar'da "Gerçekçi ses" düğmesini kapatıp aç.

**1.0.21**
Yeni: Pofuduk'un artık kendi sesi var! Sana daha doğal bir sesle konuşuyor. Bu ses bir insana ait değil, yapay zekâ ile üretildi; telefonunda çalışır, Pofuduk'un söyledikleri hiçbir yere gönderilmez. Açık gelir; istersen Ayarlar'da "Gerçekçi ses" düğmesinden kapatabilirsin. Eski ya da belleği 3 GB'tan az telefonlarda bu ses yok, orada eski ses kalır. Yarışmada ve oyunlarda da telefonunun sesi kalır. Pofuduk artık sen uygulamadan çıktıktan sonra konuşmaya başlamıyor.

**1.0.20**
Yeni: Maç Günü! Takımını seç; Pofuduk sıradaki maçını, maça yaklaşık 10 gün kala da stadın havasını söylesin. Lig arasında ya da listede olmayan kupalarda maç görünmeyebilir. Yağmur saatleri artık daha doğru söyleniyor. Ayarlar'a gizlilik politikası bağlantısı eklendi.

**1.0.19**
Yağış Haritası yenilendi: sade bir ekran, ince kaydırıcı ve daha net, ayrıntılı yağış alanları (bilgisayar modeli tahminidir, radar değil). Yeni "Toplam yağış" bölümü: seçili saate kadar ya da 24 saatte bulunduğun yere kaç mm yağmur, kaç cm kar düşeceğini gösterir. Ana ekrandaki harita kartı Türkiye dışındaki yerlerde artık görünmüyor.

**1.0.18**
Yeni: Pofuduk'a "Kar ne zaman yağacak?", "Güneşli günler ne zaman olacak?", "Dolu ne zaman yağacak?" ve "Gök gürültüsü olacak mı?" diye sorabilirsin; önümüzdeki günlere bakıp cevap verir. Türkiye dışındaki şehirleri de buluyor ("Düsseldorf'ta hava nasıl?"). Dolu artık ayrı bir hava durumu: bildirimi ve şemsiye uyarısı var. "Bursa Yıldırım hava durumu" gibi yer adları artık yıldırım sanılmıyor.

**1.0.17**
Yeni: Gökyüzü Dünyası! Pofuduk'la gökyüzü meydanına çık, bir adaya uç ve oyna: Yıldız Avcısı, Fırtınadan Kaçış, Su Döngüsü Macerası, Kar Tanesi Atölyesi ve Gökkuşağını Kurtar. Oynadıkça yıldız, rozet ve kıyafet kazanır, günlük görevleri tamamlarsın. Adalar arasında Pofuduk gökkuşağı köprüsünden uçar.

**1.0.16**
Yeni: Yağış Haritası! Önümüzdeki 24 saatte yağmur ve karın Türkiye üzerinde nereye gittiğini saat saat izle (bilgisayar modeli tahminidir, radar değil). "Pofuduk'a sor" daha çok soruyu anlıyor: tarih ("14 Aralık hava nasıl?"), nem, gün batımı, sis. Anlamadığında da söylüyor. Şemsiye önerisi artık saatlik tahmine dayanıyor ve ne zaman lazım olacağını söylüyor. "Yarın" kartı sabah, öğle, akşam, gece sırasıyla.

**1.0.15**
Görünüm yenilendi: yuvarlak hatlı yeni yazı tipi, yeni simgeler ve düğmeler, kuyruklu konuşma balonu ve daha yumuşak bir Pofuduk. Özellikler aynı.

**1.0.14**
Sesli okuma düzeltmesi: Pofuduk cümle sonundaki sayıları artık sıra sayısı gibi söylemiyor; "yüzde 96" artık "yüzde doksan altıncı" diye okunmuyor.

**1.0.13**
"Önümüzdeki Günler" ekranı yenilendi: metinler madde madde, grafikler tek kartta, ayrıntılar dokununca açılıyor. Yarından sonraki günlerin hepsi yan yana; yana kaydırarak ileriye bak. Mini oyunda Pofuduk artık parmağını takip ediyor: nereye sürüklersen oraya gidiyor.

**1.0.12**
Yeni ana ekran: sıcaklık Pofuduk'un üstünde; durdur, duraklat ve tekrar dinle konuşma kartının içinde. Yarının havasının altında "Yarın Ne Giysem?" kartı var, dokununca bugünün önerisini de görürsün. Soru örnekleri artık soru kutusuna dokununca çıkıyor. Gökyüzü güzel ama hava soğuk, serin ya da çok sıcaksa Pofuduk artık bunu söylüyor.

**1.0.11**
Yeni mini oyun: Pofuduk'un Hava Macerası! Ana ekranda Pofuduk'a dokun, davetini kabul et. Sağa sola kaydırarak yıldırım, dolu, buz ve fırtına bulutlarından kaç; yıldızları ve güneşleri topla. Üç canınla 45 saniye dayan. Şemsiyeyi kaparsan bir çarpmadan korunursun; en yüksek skorun saklanır.

**1.0.10**
Yeni: Pofuduk Meteoroloji Bilgi Yarışması! 15 soruluk bir turda bildiklerini sına; sorular giderek zorlaşır, 15. soru finaldir. Her soruda geri sayım, her turda bir 50/50 jokeri var. Yanlış cevapta ya da süre dolunca tur biter; doğru cevabı açıklaması ve kaynağıyla öğrenirsin. Pofuduk soruyu sesli okur ve okuduğu kelimeyi işaretler; süre okuma bitince başlar.

**1.0.9**
Yeni "Yarın" kartı: yarını gece, sabah, öğle ve akşam olarak ayrı ayrı gösteriyor; yağışın ne zaman beklendiği başlıkta yazıyor, altında rüzgârın gücü var. Katmanlı giyim önerisinde aynı sözün iki kez geçmesi de düzeldi.

**1.0.8**
Karlı havada anlatım düzeldi: Open-Meteo kar bildiriyorsa Pofuduk artık "yağmur" ya da "çisenti" yerine "kar" diyor. Uzun vadeli raporda yarından sonraki günler artık tarihiyle söyleniyor ("13 Aralık Pazar" gibi), böylece hangi günden söz edildiği karışmıyor.

**1.0.7**
Konum ilk denemede bulunamayıp son bilinen konum gösterildiğinde Pofuduk artık birkaç saniye sonra ve uygulamaya geri döndüğünde konumu kendiliğinden bir kez daha deniyor. Bulursa "Son bilinen konum" etiketi kendiliğinden kalkıyor, yenilemek için aşağı çekmen gerekmiyor.

**1.0.6**
Şu anki hava daha doğru: ölçülen yağış çok azken Pofuduk artık "yağmurlu" yerine en çok "çisentili" diyor. Uzun süre kullanılmadıktan sonra konum ilk denemede bulunamazsa bir kez daha deneniyor, böylece "Konumunu bulamadım" daha seyrek çıkıyor. Uzun vadeli raporda modellerin karşılaştırması kısaldı ve her modelin kendi çalıştırma saati başlıkta görünüyor.

**1.0.5** (also tells the long-range screen of 1.0.4: testers may get 1.0.5 without having had 1.0.4)
Yeni: "Önümüzdeki Günlerde Hava Nasıl?" 16 güne kadar uzun vadeli görünüm: sıcaklık, yağış, kar, rüzgâr, nem ve basınç grafikleri ve senaryo uyumu. NOAA GEFS tahmini ECMWF, Kanada GEM ve Alman ICON topluluk tahminleriyle karşılaştırılır; rapor hangi modelin uyumlu olduğunu ve yağışta ayrıştıkları günleri söyler. "Pofuduk anlatsın" düğmesiyle ya da "Detaylı hava analizini anlat." sorusuyla Pofuduk raporu bölüm bölüm anlatır.

**1.0.4**
Yeni: "Önümüzdeki Günlerde Hava Nasıl?" 16 güne kadar uzun vadeli görünüm. NOAA GEFS ve ECMWF topluluk tahminlerinin senaryolarıyla sıcaklık, yağış, kar, rüzgâr, nem ve basınç grafikleri, senaryo uyumu ve iki modelin karşılaştırması. "Pofuduk anlatsın" düğmesine bastığında ya da "Detaylı hava analizini anlat." dediğinde Pofuduk raporu bölüm bölüm anlatır.

**1.0.3**
Daha tutarlı gün cevapları: günlük tahmin hafif yağış gösterse de saatlik tahmin bunu desteklemiyorsa Pofuduk artık önce "çisentili" deyip ardından "yağış beklenmiyor" demiyor. Gökyüzünü saatlik tahmine göre anlatıyor ve "yer yer hafif çisenti olabilir ama belirgin bir yağış beklenmiyor" diyor.

**1.0.2**
Kaçan yağmurlar azaldı: Apple Weather tahmini yağışı gözden kaçırdığında Open-Meteo ile ikinci kez kontrol ediliyor. Rüzgârlı saatlerde beklenen yağmur artık gösteriliyor ve gün sonuna kadar beklenen toplam yağış miktarı söyleniyor. Yağmur zaten yağıyorsa başlama saati yerine ne kadar süreceği söyleniyor.

**1.0.1**
Yeni ana ekran: anlık hava Pofuduk'un hemen altında, soru alanı ekranın altında sabit. Saatlik tahminde hava simgeleri. Yağmur yağarken daha doğru anlatım, saatlik tahmine göre şemsiye önerisi, konum bulunamazsa son bilinen konum, saatlerin daha doğal okunması ve yeni Ses tonu ayarı.

**1.0.0**
Pofuduk Android'de! Konuşan hava durumu, yağmur bildirimleri, kıyafet önerileri ve seyahat havası.

## Screenshots (phone, 1080×1920, demo data with the "Örnek veri" label, fixed clock 14 Kasım)
1. `1-home-sunny` — Güneşli sabah, konuşurken altyazı
2. `2-rainy-afternoon` — Yağmurda şemsiyeli Pofuduk
3. `3-clothing` — Karlı gün, "Ne giysem?"
4. `4-question` — "Yağmur saat kaçta başlayacak?" cevabı
5. `5-travel` — Bursa seyahat havası, yanına al listesi
6. `6-settings` — Kişiselleştirme ve ses ayarları
7. `7-stormy-dark` — Fırtınada karanlık tema

Regenerate: see RELEASE_CHECKLIST.md › "Store graphics".

## Data safety form (proposal — the user confirms when filling it in)
Reasoning: the app has **no account, no analytics, no ads SDK**, and no server that stores anything about the user (the
WeatherKit proxy only forwards rounded coordinates to Apple and the fixtures Worker only answers for a club id, both
without logs or storage). Everything below is sent by the app itself
only to answer the user's request in real time; the one exception is Google's in-app update library (from 1.0.31), see its row.

| Question | Answer |
|---|---|
| Does the app collect or share any of the required user data types? | **Yes** (conservative: approximate location leaves the device to fetch the forecast) |
| Is all collected data encrypted in transit? | **Yes** (HTTPS only) |
| Can users request that data be deleted? | **Yes** — in-app "Verilerimi sil" erases what the app holds, and our servers store nothing. What Google keeps of the question for an update it deletes itself after a fixed time (length not published). The deletion questions were looked at on 2026-12-30: all answered, the link goes to `gizlilik.html#verilerini-silmek`, which names what Google keeps. An update can be held back while one is open (https://support.google.com/googleplay/android-developer/answer/13327111) |
| Location › Approximate location | Collected: **yes**; Shared: **no** (the proxy / Apple Weather / Open-Meteo, and OpenFreeMap for the rain map's tiles, act as service providers answering the request); Processed ephemerally: **yes**; Required: **no** (a city can be picked instead); Purpose: **App functionality** |
| Location › Precise location | **Not collected** (only `ACCESS_COARSE_LOCATION`; fixes rounded to ~1 km) |
| App activity › Other actions (**new with "Maç Günü"**, prepared 2026-12-23) | The chosen football club's id goes to our fixtures Worker. Collected: **yes**; Shared: **no**; Processed ephemerally: **yes** (never logged or stored); Required: **no** (only when a club is chosen); Purpose: **App functionality**. Google wants data that is processed ephemerally in the form too, but does not show it on the store page (https://support.google.com/googleplay/android-developer/answer/10787469, read 2026-12-23) |
| App info and performance › Other app performance data (**new with 1.0.31**, entered in the Console 2026-12-30; the owner sends it together with the release) | Google's in-app update library asks Google Play, at most once a day, whether a newer version exists. Google lists device metadata, app version and the installed modules of this app (https://developer.android.com/guide/playcore/in-app-updates). Collected: **yes**; Shared: **no** (Google answers the app's own request as a service provider and passes nothing on); Processed ephemerally: **no** (kept for a fixed time); Required: **yes** (no switch); Purpose: **App functionality**. Not ephemeral, so the store page will show it. The type is our judgement: Google names none. `docs/gizlilik.html` has its row since the same day |
| Audio / Voice | **Not collected by the app**: speech recognition is done by the device's recognition service (on-device when available); no audio leaves through the app |
| Personal info, financial, health, messages, photos, contacts, other app activity (interactions, search history, installed apps), web history, device IDs | **Not collected** |
| Crash logs / diagnostics | **Not collected** (no crash SDK) |

## Other Play Console declarations
- **Ads:** No ads.
- **App access:** All functionality is available without special access (no login).
- **Content rating (IARC):** no violence, no user interaction/chat with other users, no location sharing with others,
  no purchases → expected "3+ / Herkes".
- **Target audience:** declared 13-15, 16-17, 18+. Adding an under-13 group brings in the Families policy: speech
  recognition, Apple Weather, Open-Meteo, OpenFreeMap and the geocoder would first have to be checked for child-directed
  use (or put behind a neutral age screen), and the Data safety answers and privacy texts reviewed.
- **News app:** No. **Health app:** No. **Government app:** No. **Financial features:** None.
- **Permissions:** `ACCESS_COARSE_LOCATION`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `INTERNET` — each asked only when the
  related feature is used; no background location, no exact alarms.
