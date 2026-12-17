# Rapor Notları

Bu dosya, her adımın tasarım kararlarını gerekçeleriyle ve test sonuçlarını içerir; proje raporunun ham maddesidir.
Her adımın sonunda yeni bir bölüm eklenir (docs/gelistirme-notlari.md kuralı).

---

## Adım 2: Flyway'e geçiş
- **Karar:** Şema artık Hibernate'in `ddl-auto=update` ayarıyla değil, Flyway'in sürümlü SQL migration'larıyla (`V<n>__aciklama.sql`) kuruluyor. Hibernate yalnızca doğrulama yapıyor (`ddl-auto=validate`).
  - **Gerekçe:** Şema tekrar üretilebilir ve geçmişi izlenebilir oldu. Trigger, kısmi indeks ve CHECK gibi Hibernate'in üretemediği nesneler de SQL ile yazılabiliyor.
- Eski şema silinmeden önce `pg_dump` ile proje klasörü dışına yedeklendi. Ardından temiz bir `V1__init.sql` yazıldı. Örnek veri ekleyen `DataInitializer` sınıfı kaldırıldı.
- Kısıtlara anlamlı adlar verildi (`pk_`, `fk_`, `uq_`, `ux_`, `ck_`, `ix_`). Böylece hata mesajlarında hangi kuralın ihlal edildiği okunabiliyor ve servis bu adları yakalayabiliyor.
- **Kural:** Uygulanmış bir migration dosyası düzenlenmez; her değişiklik yeni bir sürüm dosyasıyla yapılır.

## Adım 3a: V2, şemanın tamamlanması ve ek tabloların gerekçesi
- **Transfer geçmişi:** `team_players` tablosuna `joined_at` ve `left_at` kolonları eklendi; aktif kayıt `left_at IS NULL` olan kayıttır.
  - Kısmi tekil indeksler iki kuralı DB seviyesinde garanti ediyor: bir oyuncunun tek aktif takımı olabilir ve aktif kadroda forma numarası takım içinde tekildir.
- **Maç planlama:** Fikstür önce TASLAK olarak oluşturuluyor; saha, tarih ve saat sonradan atanıyor.
  - `ck_matches_scheduling` kısıtı, TASLAK veya IPTAL olmayan bir maçta bu üç alanı zorunlu tutuyor.
  - `ux_matches_venue_slot` kısıtı, aynı saha, tarih ve saate iptal edilmemiş ikinci bir maç yazılmasını engelliyor.
- **Ek tablo `tournament_teams`:** Tanımdaki "turnuvaya başvuru/kayıt" işlemi, bir takımın birden fazla turnuvaya katılabildiği N:N bir ilişkidir.
  - Başvurunun durumu (BEKLEMEDE/ONAYLANDI/REDDEDILDI) ve tarihi bu ilişkiye ait özelliklerdir; `teams` ya da `tournaments` tablosunda tutulamaz.
  - `UNIQUE(tournament_id, team_id)` kısıtı, aynı takımın bir turnuvaya iki kez başvurmasını engeller.
- **Ek tablo `player_match_stats`:** Gol/sayı kralı sıralaması ve performans grafiği (sparkline), maç başına oyuncu düzeyinde veri gerektirir; `match_results` ise yalnızca takım skorunu tutar.
  - Bu tablo maç ile oyuncu arasındaki N:N ilişkiyi gol, asist ve performans puanıyla (1–10) birlikte saklar.
- **Test:** `sema_kisit_testleri.sql` içindeki kısıt ve trigger testlerinin 40'ı da geçti. Test dosyası tek bir transaction'da çalışır ve `ROLLBACK` ile biter.

## Adım 3b: Aynı gün trigger'ı ve advisory lock (V3)
- **Kural:** Bir takım aynı turnuvada aynı gün ikinci bir maça çıkamaz; ev sahibi ya da deplasman olması fark etmez. Kural bir `BEFORE INSERT OR UPDATE` trigger'ıyla uygulanıyor ve ihlalde `SL001` hata kodunu veriyor.
  - Tarihsiz (TASLAK) ve IPTAL maçlar kontrol dışında. UPDATE sırasında maçın kendisi hariç tutuluyor.
- **Neden kısıt değil de trigger:** Bir maç satırında iki takım kolonu (`home_team_id`, `away_team_id`) var.
  - UNIQUE veya EXCLUDE kısıtları yalnızca aynı kolonu satırlar arasında karşılaştırabilir.
  - Bir satırın ev sahibi takımını başka bir satırın deplasman takımıyla karşılaştıramaz.
- **Eşzamanlılık:** İki işlem aynı anda kontrol yaparsa ikisi de birbirinin commit edilmemiş satırını göremez ve ikisi de geçebilir. Bunu önlemek için trigger önce iki takım için `pg_advisory_xact_lock` alıyor.
  - Kilitler deadlock oluşmasın diye her zaman küçük id'den başlayarak alınıyor.
  - READ COMMITTED seviyesinde, kilit alındıktan sonra çalışan kontrol sorgusu yeni bir snapshot ile önceki işlemin commit ettiği satırı görüyor.
- Aynı trigger dosyasındaki ikinci trigger istatistik satırlarını denetliyor:
  - Takım o maçta oynamıyorsa `SL002`.
  - Oyuncu maç tarihinde o takımın kadrosunda değilse ya da maçın tarihi yoksa `SL003`.
- **Test:** Kilit beklemesi iki ayrı psql oturumuyla gösterildi; ikinci oturum birincinin commit'ini bekledi ve ardından `SL001` aldı.

## Adım 4: Dev seed yaklaşımı
- **Karar:** Örnek veri bir Flyway repeatable migration'ı (`db/seed/R__ornek_veri.sql`) olarak tutuluyor ve yalnızca `dev` profilinde yükleniyor; Java kodu veri eklemiyor.
  - Dosya önce `TRUNCATE … RESTART IDENTITY CASCADE` çalıştırıyor, ardından ID'leri sabit `INSERT`'ler geliyor. Bu yüzden tekrar çalıştırılabilir ve mükerrer kayıt oluşturmaz.
  - **Not:** Dosya her değiştiğinde dev veritabanı sıfırlanır.
- ID'ler elle verildiği için dosyanın sonunda her tablo için `setval` çağrılıyor. Seed'den sonra arayüzden eklenen takım id 9'u aldı ve duplicate key hatası oluşmadı.
- **Veri:** 8 takım, 96 oyuncu, 3 transfer, 3 turnuva, 32 maç ve 408 oyuncu istatistiği.
  - Veri trigger'lar kapatılmadan yüklendi; yani tüm kuralları geçiyor.
  - Her maçta oyuncuların gol toplamı takım skoruna eşit.
  - Puan tablosu bilerek ilginç kuruldu: net bir lider, 6 beraberlik ve puanı eşit olup averajla ayrışan iki takım var.
- Seed uygulandıktan sonra uygulama profilsiz açıldığında Flyway, seed dosyasını göremediği için doğrulamada hata verir. Bu yüzden `ignore-migration-patterns=*:future,repeatable:missing` ayarı eklendi; bu ayar yalnızca eksik repeatable migration'ı yok sayıyor.
- **Doğrulama sorguları** (tablo başına satır sayısı, puan tablosu, gol kralı, form değişimi, skor ile gol toplamı tutarlılığı, transfer edilen oyuncuların istatistik takımları) beklenen sonuçları verdi. Skor ile gol toplamı tutarsız maç sayısı 0.

## Adım 5: MatchService ve durum geçişleri
- **Karar:** Aynı gün ve saha slotu kuralları hem serviste hem DB'de kontrol ediliyor.
  - **Gerekçe:** Servis kontrolü kullanıcıya erken ve anlaşılır bir mesaj veriyor. DB kontrolü, eşzamanlı işlemlerde bile kuralın bozulmamasını garanti ediyor.
  - DB'den gelen `SL001`/`SL002`/`SL003` ve `ux_matches_venue_slot` hataları `DbErrorTranslator` ile Türkçe mesaja çevriliyor.
- **Yalnızca serviste olan kurallar:**
  - Takımın turnuvada ONAYLANDI olması ve maç tarihinin turnuva tarih aralığında olması.
  - Bu kurallar birden fazla tabloya bakmayı gerektiriyor ve iş akışına bağlı (ör. başvurusu sonradan reddedilen takım). Bu yüzden DB yerine serviste tutuldu.
- **Durum geçişleri** tek bir tabloda tanımlı: TASLAK→PLANLANDI/IPTAL, PLANLANDI→OYNANDI/IPTAL, IPTAL→PLANLANDI.
  - IPTAL→PLANLANDI geçişinde maç tüm kontrollerden yeniden geçiyor.
  - OYNANDI maçın tarihi, saati, sahası ve takımları değiştirilemiyor. Bunun dışındaki her geçiş Türkçe bir hata veriyor.
- **Uygulama ayrıntısı:** Kontroller entity değiştirilmeden önce, yeni değerler üzerinden yapılıyor.
  - Aksi halde Hibernate, kontrol sorgusundan önce değişikliği otomatik olarak veritabanına yazar.
  - Bu durumda trigger hatası, servisin hata yakalayan bölümünün dışında ve Türkçeye çevrilmeden fırlar.
- **Test ortamı:** Testler gerçek PostgreSQL'de, `spor_ligi_test` veritabanında çalışıyor.
  - İki katmanlı bir güvence var: veritabanı adı `_test` ile bitmiyorsa test context'i açılmıyor, ve `TRUNCATE`'ten önce `current_database()` ayrıca kontrol ediliyor.
- **Test:** 44 testin 44'ü geçti.
  - Kapsam: kurallar, 5 izinli ve 11 yasak geçişin her biri, trigger hatalarının çevirisi ve commit edilen eşzamanlı INSERT/UPDATE.
  - Eşzamanlı testte ikinci işlemin advisory lock'ta en az 1,2 saniye beklediği ölçüldü.

## Adım 7: Native SQL puan tablosu
- **Karar: VIEW değil, repository'de native query.**
  - Proje kuralı, lig tablosu sorgusunun native SQL ile, JOIN ve GROUP BY içerecek şekilde yazılmasını istiyor. Sorgu kodda görünür ve turnuva filtresi parametre olarak toplamadan önce uygulanıyor.
  - VIEW'da her sorgu değişikliği yeni bir migration gerektirirdi. Puan hesabını başka sorgular da (13. adım) kullanmaya başlarsa sorgu bir VIEW'a taşınabilir.
- **Karar: Puan kuralı sorgunun içinde, `tournaments.sport_type` üzerinden SQL `CASE` ile.** Kurallar: FUTBOL 3/1/0, BASKETBOL 2/1 (beraberlik yok), VOLEYBOL 3/0.
  - Spor türü zaten `ck_tournaments_sport_type` kısıtıyla üç sabit değere bağlı.
  - Ayrı bir tablo, fayda sağlamadan bir migration ve bir tablo daha eklerdi.
  - Java enum'una koymak puan hesabını Java ile SQL arasında bölerdi.
  - Basketbol ve voleybolda beraberlik olursa 0 puan veriliyor; beraber sonucun hiç girilmemesi 12. adımda serviste engellenecek.
- **Kapsam:**
  - Yalnızca OYNANDI ve sonucu girilmiş maçlar sayılıyor.
  - ONAYLANDI olup henüz maç oynamamış takımlar 0 değerleriyle listede görünüyor.
  - BEKLEMEDE ve REDDEDILDI takımlar listede yer almıyor.
  - Önceki Java döngüsü tüm turnuvaları ve sporları tek tabloda topluyordu; bu hata giderildi.
- **Sıralama:** puan, averaj, atılan gol, takım adı. Takım adı Türkçe alfabeye göre sıralanıyor (`COLLATE "tr-TR-x-icu"`).
  - Veritabanının varsayılan `C` collation'ı "İİBF"yi en sona, "Toros"u "Tıp"ın önüne koyuyordu.
  - Bu nedenle PostgreSQL'in ICU desteğiyle kurulmuş olması gerekiyor (README). Bu koşul `VeritabaniOrtamiTest` ile denetleniyor; collation yoksa test anlaşılır bir mesajla başarısız oluyor.
- **Test:** 58 testin 58'i geçti; bunların 14'ü yeni.
  - Puan tablosu: futbol (beraberlik dahil), basketbol, voleybol, sıralamanın dört kuralı, maçı olmayan takım, BEKLEMEDE takım, IPTAL/PLANLANDI/sonucu girilmemiş maçlar, iki turnuvanın karışmaması ve varsayılan turnuva seçimi.
  - MockMvc ile ekran testleri: 200 ve 404 yanıtları, hiç turnuva olmaması durumu.
- **Seed ile doğrulama:** Futbol tablosu, 4. adımdaki psql doğrulama sorgusunun sonucuyla 8 satırda da aynı çıktı (Anadolu FK 13 puan; Boğaziçi Spor ve Mühendislik Yıldızları 7 puanda, averajla ayrılıyor).
  - Basketbol tablosu elle hesaplanan sonuçla aynı: Anadolu FK 4, Boğaziçi Spor 3 (+1), Tıp Aslanları 3 (−4), Toros Gençlik 2.

### Puan tablosu sorgusu satır satır
Sorgu `StandingRepository.puanDurumu` içindedir. Amaç, bir turnuva için her takımın tek satırlık özetini (O, G, B, M, AG, YG, Av, P) tek bir SQL ifadesiyle çıkarmaktır.

**1. `WITH sonuc AS ( … )`: CTE (Common Table Expression).**
CTE, sorgunun içinde adı olan geçici bir ara tablo tanımlar. Burada `sonuc` adlı bu tablonun her satırı "bir takımın bir maçtaki sonucu"dur: takım id'si, attığı (`ag`) ve yediği (`yg`). Bir maç bu tabloda iki satır üretir; biri ev sahibi, biri deplasman için. Bu dönüşüm sayesinde ana sorgu ev sahibi ve deplasman ayrımıyla uğraşmaz.

**2. İlk `SELECT … FROM matches m JOIN match_results r ON r.match_id = m.id`.**
Maçı sonucuyla birleştirir. `JOIN` (INNER JOIN) yalnızca iki tarafta da eşleşmesi olan satırları getirir; bu yüzden sonucu girilmemiş maçlar burada kendiliğinden düşer. Bu satırlar ev sahibi gözündendir: takım `home_team_id`, attığı `home_score`, yediği `away_score`.

**3. `WHERE m.tournament_id = :turnuvaId AND m.status = 'OYNANDI'`.**
Yalnızca istenen turnuvanın oynanmış maçları alınır. IPTAL veya PLANLANDI bir maça yanlışlıkla sonuç girilmiş olsa bile sayılmaz. Filtre toplama işleminden önce uygulandığı için diğer turnuvaların satırları hiç işlenmez.

**4. `UNION ALL` ve ikinci `SELECT`.**
Aynı maçları bu kez deplasman gözünden okur: takım `away_team_id`, attığı `away_score`, yediği `home_score`. `UNION ALL` iki sonucu alt alta ekler. `UNION` yerine `UNION ALL` kullanıldı, çünkü `UNION` tekrar eden satırları siler. Örneğin aynı takımın iki ayrı maçı 1–0 bitti ve iki satır aynı göründü diyelim; `UNION` bunlardan birini silerdi. `UNION ALL` silmez ve tekrar arama işini de yapmadığı için daha hızlıdır.

**5. `FROM tournament_teams tt JOIN tournaments tr … JOIN teams t …`.**
Ana sorgu maçlardan değil, turnuvaya kayıtlı takımlardan başlar. `WHERE tt.tournament_id = :turnuvaId AND tt.status = 'ONAYLANDI'` koşulu listeye yalnızca onaylı takımları alır. `tournaments` tablosu puan kuralı için gereken spor türünü (`sport_type`), `teams` tablosu da takım adını ve fakültesini getirir.

**6. `LEFT JOIN sonuc s ON s.team_id = tt.team_id`.**
Her takımı `sonuc` tablosundaki maç satırlarıyla eşleştirir. `LEFT JOIN`, soldaki tablodaki (takımlar) her satırı, sağda eşi olmasa da korur. Henüz maç oynamamış bir takım listeden düşmez; `s.*` kolonları NULL olan tek bir satırla gelir. Burada INNER JOIN kullanılsaydı bu takımlar tabloda hiç görünmezdi.

**7. `GROUP BY t.id, t.name, t.faculty_or_city`.**
Aynı takıma ait tüm maç satırlarını tek bir gruba toplar. `COUNT` ve `SUM` gibi aggregate fonksiyonlar her grup için ayrı ayrı çalışır, böylece her takım için tek bir özet satır çıkar. SELECT'te aggregate içinde olmayan kolonlar (ad, fakülte) GROUP BY'da da yer almalıdır.

**8. `COUNT(s.team_id)`: O.**
`COUNT(kolon)` NULL olmayan değerleri sayar. Maçı olmayan takımın tek satırında `s.team_id` NULL olduğu için sonuç 0 çıkar. Burada `COUNT(*)` kullanılsaydı bu takım için yanlış olarak 1 sayılırdı.

**9. `SUM(CASE WHEN s.ag > s.yg THEN 1 ELSE 0 END)`: G (B ve M aynı kalıpla).**
`CASE`, SQL'deki if/else ifadesidir. Her maç satırı için galibiyetse 1, değilse 0 üretir; `SUM` bunları toplayarak galibiyet sayısını verir. Maçı olmayan takımda karşılaştırma NULL verir, `ELSE 0` devreye girer ve sonuç 0 olur.

**10. `COALESCE(SUM(s.ag), 0)`: AG, YG, Av.**
Toplanacak bütün değerler NULL ise `SUM` sonucu NULL döner. `COALESCE` bu durumda NULL yerine 0 yazar. Averaj, her maçtaki farkların toplamıdır (`ag - yg`).

**11. Puan `SUM(CASE … CASE tr.sport_type … END …)`.**
Dıştaki CASE maçın sonucunu (galibiyet, beraberlik, mağlubiyet) belirler; içteki CASE bu sonucun o spor türünde kaç puan ettiğini verir. Örneğin galibiyet basketbolda 2, diğer sporlarda 3 puan; beraberlik yalnızca futbolda 1 puan; mağlubiyet yalnızca basketbolda 1 puan eder. `SUM` maç başına puanları toplar. Puan kuralı böylece tamamen SQL'in içinde, tek bir yerde durur.

**12. `ORDER BY "points" DESC, "goalDifference" DESC, "goalsFor" DESC, t.name COLLATE "tr-TR-x-icu"`.**
Sıralama sırasıyla puana, averaja ve atılan gole göre büyükten küçüğe yapılır. Hepsi eşitse takım adı Türkçe alfabe kurallarıyla sıralanır. Takma adlar çift tırnak içinde yazıldı, çünkü PostgreSQL tırnaksız adları küçük harfe çevirir. Spring Data da sonucu bu tırnaklı adlar üzerinden Java'daki `PuanSatiri` arayüzüne (`getPoints()` vb.) eşler.

## Adım 8: Ortak tasarım temeli

- **Layout, parametreli bir Thymeleaf fragment'ıyla yapıldı** (`fragments/layout :: sayfa(baslik, icerik, aktif)`):
  - Layout Dialect bağımlılığı eklenmedi. Her sayfa yalnızca kendi `<title>` ve `<main>` öğesini verir. Navbar, flash kutuları ve footer ayrı fragment'lardır. Hata sayfaları controller modeli olmadan da çalışır.
  - Fragment adı `footer` olunca seçici aynı adlı `<footer>` elemanını da eşledi ve fragment kendini çağırdı ("inclusion depth exceeded"). Bu yüzden fragment `altBilgi` olarak yeniden adlandırıldı.
- **Tema, CSS değişkenleriyle tek yerde tanımlandı** (`static/css/app.css`):
  - Ana renk `--sl-ana` (lacivert), vurgu rengi `--sl-vurgu` (turuncu). Bootstrap'in `--bs-primary` gibi değişkenleri de bunlara bağlandı.
  - Bileşenler `sl-` önekli sınıflardır: kart, tablo, form, flash ve hata sayfası.
  - Mobil görünümde tablodaki Fakülte sütunu gizlenir.
- **Puan tablosu vurguları:**
  - Lider ve son sıradaki (küme düşme) takımın satırı yalnızca en az bir maç oynanmışsa vurgulanır. Hiç maç yokken sıralama yalnızca alfabetiktir; vurgu yanıltıcı olurdu.
  - Düşme vurgusu için en az 3 takım gerekir.
  - Av ve P sütunları öne çıkarıldı. Averaj işaretli (+/−) ve renklidir.
- **Flash mesajları** `RedirectAttributes.addFlashAttribute("basari" | "hata", …)` ile taşınır ve layout'taki ortak kutuda gösterilir. İlk kullanımı `/takim-ekle` sonrası başarı mesajıdır.
- **Türkçe 404 ve 500 sayfaları** `templates/error/` altındadır; Spring Boot bunları kendiliğinden kullanır. 500 sayfasında teknik ayrıntı gösterilmez. MockMvc, hata yönlendirmesini (error dispatch) çalıştırmadığı için bu sayfalar gerçek portta (`RANDOM_PORT`) `HttpClient` ile test edildi.
- **Test sonuçları:**
  - 67/67 test geçti: 58 eski, `TasarimTest` 6, `HataSayfasiTest` 3.
  - Dev seed ile `/`, `/turnuva/1..3/puan-durumu` ve `/takim-ekle` 200 döndü; olmayan adres ve olmayan turnuva 404 döndü.
  - Sayfalar tarayıcıda masaüstü (1280 px) ve mobil (375 px) genişlikte kontrol edildi.

## Adım 9: Turnuvalar

- **Liste sayıları tek bir native SQL sorgusundan gelir** (`TournamentRepository.turnuvaListesi`):
  - `tournaments` tablosuna başvurular ve maçlar LEFT JOIN ile bağlanır; böylece takımı ve maçı olmayan turnuva da 0 sayılarla görünür.
  - İki LEFT JOIN satırları çoğaltır (başvuru × maç). Bu yüzden sayımlar `COUNT(DISTINCT …)` ile yapılır, duruma göre ayrım `FILTER (WHERE …)` ile; sonuç `GROUP BY t.id` ile tek satıra iner.
  - Toplam maça iptal edilenler girmez; detay sayfasındaki maç özeti (planlı, taslak, iptal) de aynı sorgudan gelir.
- **Turnuva durumu SQL'de CASE ile hesaplanır.** Bugünün tarihi sorguya parametre olarak verilir; böylece testler sabit bir tarihle çalışır. Sınır günleri "Devam ediyor" sayılır. NULL tarih o tarafta sınırsız kabul edilir; bu, maç servisindeki tarih aralığı kuralıyla tutarlıdır.
- **Doğrulama iki katmanlıdır:**
  - Formda Bean Validation (`TurnuvaForm`): boş ad, seçilmemiş spor, eksik tarih, ters tarih aralığı.
  - Veritabanında kısıtlar: mevcut `ck_tournaments_dates` ve `ck_tournaments_sport_type`, yeni `ux_tournaments_name` (V4, `lower(name)` üzerinde; büyük-küçük harf farkı gözetilmez).
  - Servis kayıttan önce adı kontrol eder. DB hataları `DbErrorTranslator` ile Türkçe mesaja çevrilir ve formun üstünde gösterilir; 500 sayfası açılmaz.
  - Testlerde servis ve form bilerek atlanıp DB kısıtlarının tek başına da çalıştığı doğrulandı.
- **Silme ve spor türü kuralları serviste:**
  - `tournament_teams` FK'si `ON DELETE CASCADE` olduğu için DB başvuruları sessizce silerdi. Bu yüzden maçı veya başvurusu olan turnuva serviste reddedilir; detay sayfasında silme butonu pasiftir ve nedeni yazılıdır.
  - Maçı olan turnuvada spor türü kilitlidir, çünkü puan kuralı spor türüne bağlıdır. Formda alan pasiftir, servis de ayrıca reddeder (elle değiştirilmiş isteğe karşı).
  - Düzenlemede tarih aralığı, iptal edilmemiş bir maçı dışarıda bırakacak şekilde daraltılamaz.
- **Arayüz:**
  - Navbar'da Turnuvalar artık bağlantı. Puan tablosundaki turnuva adı detay sayfasına gider.
  - Spor, durum ve tarih rozetleri ortak `fragments/bilesenler.html` dosyasına taşındı. Yeni stiller (kart bağlantısı, durum rozetleri, sayı kutuları) yalnızca `app.css`'e eklendi.
  - Flash'lı yönlendirmede URL'e `;jsessionid` eklenmesin diye oturum yalnızca çerezle izleniyor (`server.servlet.session.tracking-modes=cookie`).
- **Test sonuçları:**
  - 99/99 test geçti: 67 eski, `TurnuvaListesiTest` 6, `TournamentServiceTest` 12, `TurnuvaSayfaTest` 14.
  - Dev seed ile liste doğru çıktı: futbolda 8 onaylı takım ve 20/27 maç (27 = 20 oynanan + 3 planlı + 4 taslak; 1 iptal hariç), basketbolda 4 ve 4/4, voleybolda 0 ve 0/0 (Yaklaşan).
  - Tarayıcıda (masaüstü ve mobil) şunlar denendi: büyük-küçük harf farklı aynı ad (formun üstünde hata), oluşturma (yeni id 4, duplicate key yok), ters tarihle düzenleme (alan hatası), düzeltilmiş düzenleme ve silme.

## Adım 10: Turnuvaya başvuru ve onay/red

**Başvuru durum geçiş tablosu** (`RegistrationService.GECISLER`, DB'de `fn_tournament_teams_rules`):

| Mevcut durum | İzin verilen hedef | Arayüz | Not |
|---|---|---|---|
| BEKLEMEDE | ONAYLANDI | Onayla | Karar zamanı yazılır |
| BEKLEMEDE | REDDEDILDI | Reddet | Gerekçe isteğe bağlı (en fazla 500 karakter) |
| ONAYLANDI | REDDEDILDI | Reddet | Yalnızca fikstür yokken |
| REDDEDILDI | BEKLEMEDE | Yeniden değerlendir | Gerekçe ve karar zamanı temizlenir |
| Diğer tüm geçişler | — | — | Serviste Türkçe hata, DB'de SL005 |

Fikstür oluşmuş turnuvada (iptal edilmemiş maç varsa) tablodaki hiçbir geçiş yapılamaz ve yeni başvuru alınmaz (SL004).

- **Neden REDDEDILDI → ONAYLANDI doğrudan yok?** Ret kararı geri alınacaksa başvuru önce "beklemede" durumuna döner; böylece onay her zaman bekleyen bir başvuruya verilir ve karar geçmişi tutarlı kalır. Yeniden değerlendirmede eski gerekçe silinir; ayrı bir karar geçmişi tablosu tutulmadı (kapsam dışı, kullanıcıyla kararlaştırıldı).
- **Fikstür oluşunca başvurular kapanır.** Puan tablosu ve fikstür ONAYLANDI takımlara dayanır. Fikstürden sonra takım eklenmesi veya çıkarılması maçları olmayan veya eksik takımlı bir lig üretirdi.
  - "Maçı olan onaylı takım reddedilemez" kuralı bu kuralın özel hâlidir. Takımın iptal edilmemiş maçı varsa turnuvada fikstür vardır ve hiçbir başvuru değişemez. Bu yüzden ayrı bir kontrol yazılmadı; test bunu gösterir.
  - Yalnızca iptal edilmiş maç varsa başvurular açıktır. Reddedilen takımın iptal maçı yeniden planlanamaz, çünkü MatchService ONAYLANDI şartını arar.
- **Kurallar hem serviste hem DB'de:**
  - Servis anlaşılır Türkçe mesaj için önce kontrol eder.
  - DB'de `trg_tournament_teams_rules` (SL004 fikstür, SL005 geçiş), `ck_tournament_teams_review` (bekleyen başvuruda karar bilgisi, onaylı başvuruda gerekçe olamaz) ve mevcut `uq_tournament_teams` vardır. Servis atlansa da veri tutarlı kalır.
  - Trigger, turnuva için `pg_advisory_xact_lock(4243, turnuva_id)` alır. Bu, V3'teki 4242 takım alanından ayrıdır. 6. adımdaki fikstür üretimi aynı kilidi alacak; böylece onay ile fikstür üretimi aynı anda yürüyemez.
  - **"Tamamlanmış turnuvaya başvuru yok" kuralı yalnızca serviste.** Kural bugünün tarihine bağlı. DB'de olsaydı aynı satır (ör. seed yeniden yüklenirken) bir gün geçerli, ertesi gün hatalı olurdu.
- **Sorgular (native SQL):**
  - `basvuruListesi`: `teams` ile JOIN; filtre `CAST(:durum AS VARCHAR) IS NULL OR …` ile isteğe bağlı.
  - `basvuruOzeti`: üç durum sabit bir `VALUES` listesinden gelir ve başvurulara LEFT JOIN ile bağlanır; böylece başvurusu olmayan durum 0 ile döner. `GROUP BY GROUPING SETS ((durum), ())` toplam satırını da SQL'de üretir; Java'da toplama yapılmaz.
  - `basvurmamisTakimlar`: `NOT EXISTS` ile bu turnuvaya başvurmamış takımları, Türkçe alfabe sırasıyla getirir.
  - Puan tablosu ve turnuva listesindeki "onaylı takım" sayısı için yeni bir şey gerekmedi; ikisi de ONAYLANDI satırlarını her istekte canlı sorguluyor. Onaylanan takım LEFT JOIN sayesinde puan tablosunda 0'larla görünür (testle doğrulandı).
- **Şema ve veri:**
  - V5 mevcut kararlara `reviewed_at = applied_at` yazar (veri silmez).
  - Seed'e karar zamanları ve bir ret gerekçesi eklendi; seed değiştiği için dev veritabanı ilk açılışta yeniden yüklendi.
  - Test verisinde başvurular maçlardan önce eklenir. psql testlerindeki başvuru senaryoları bu yüzden maçsız T3 turnuvasına taşındı.
- **Test sonuçları:**
  - JUnit: 129/129 geçti; yeni testler `RegistrationServiceTest` 21, `BasvuruSayfaTest` 9.
  - psql: 53/53 kısıt testi geçti; 13'ü yeni (SL004, SL005, `ck_tournament_teams_review`, yalnızca iptal maçla açık kalma).
  - Tarayıcı (dev seed): Voleybolda Ege Kaplanları ve Mühendislik Yıldızları onaylandı. İkisi puan tablosunda 0'larla göründü ve listede onaylı takım sayısı 2 oldu. İİBF Şimşekleri yeniden değerlendirmeye alındı (gerekçesi temizlendi). Basketbolda "Fikstür oluşturulduğu için başvurular kapandı" mesajı gösterildi.

## Adım 6: Otomatik round-robin fikstür

**Algoritma (`RoundRobin`, veritabanından bağımsız saf Java):** circle / Berger yöntemi.
- Takım sayısı n tekse listeye "BAY" yer tutucusu eklenir ve sayı çifte (n') tamamlanır. Yer tutucu sabit konumda (dizinin sonu) durur; kalan n'−1 konum her turda bir adım döner. Tur sayısı n'−1, turdaki eşleşme sayısı n'/2'dir. BAY ile eşleşen takım o turda bay geçer; bu eşleşme için maç kaydı oluşmaz.
- r. turda (0'dan): sabit konum r. konumdaki takımla eşleşir. Diğer eşleşmeler (r+k) mod (n'−1) ile (r−k) mod (n'−1) konumlarıdır (k = 1 … n'/2−1).
- **Ev/deplasman kuralı:** (r+k) konumundaki takım ev sahibidir. Böylece dönen her takım k'li eşleşmelerde n'/2−1 kez ev, n'/2−1 kez deplasman oynar. Sabit konumla eşleşmede r çiftse dönen takım, r tekse sabit takım ev sahibidir. Sonuç: tek devrede ev ve deplasman sayıları arasındaki fark en fazla 1'dir. Takım sayısı tekse fark 0'dır, çünkü sabit konumda BAY durur.
- **Çift devre:** 2. yarıdaki her tur, 1. yarıdaki karşılığının ev/deplasman ters çevrilmiş hâlidir; tur numaraları kaldığı yerden devam eder. Her ikili iki kez, iki farklı yönde karşılaşır; her takımın ev ve deplasman sayısı eşittir.
- **Takım sırası:** Varsayılan olarak onaylı takımlar Türkçe alfabe sırasıyla alınır, yani aynı girdi her zaman aynı fikstürü verir. "Takım sırasını karıştır" seçilirse controller rastgele bir seed üretir ve servis sırayı `Collections.shuffle(liste, new Random(seed))` ile karıştırır. Testler sabit seed kullandığı için sonuç tekrarlanabilir. Karıştırma yalnızca girdi sırasını değiştirir; algoritmanın özellikleri her sırada korunur (testle gösterildi).

| Takım | Tek devre (tur / maç) | Çift devre (tur / maç) | Bay |
|---|---|---|---|
| 3 | 3 / 3 | 6 / 6 | her takım her devrede 1 kez |
| 4 | 3 / 6 | 6 / 12 | yok |
| 7 | 7 / 21 | 14 / 42 | her takım her devrede 1 kez |
| 8 | 7 / 28 | 14 / 56 | yok |

**Bay için tablo tutulmadı; bay SQL ile hesaplanır.**
- **Gerekçe:** Bay, maç tablosunda zaten var olan bilginin sonucudur: bir turda maçı olmayan onaylı takım o turda bay geçmiştir. Ayrı bir tablo aynı bilgiyi ikinci kez tutar ve zamanla maçlarla çelişebilirdi; örneğin maç silindiğinde ya da takım değiştirildiğinde. Fikstürden sonra onaylı takımlar değişemediği için (SL004) hesaplanan sonuç her zaman doğrudur.
- **Sorgu (`MatchRepository.bayGecenler`), satır satır:**

```sql
SELECT tur.round_no AS "roundNo",                         -- (1)
       t.name       AS "teamName"
  FROM (SELECT DISTINCT round_no FROM matches
         WHERE tournament_id = :tournamentId) AS tur      -- (2)
 CROSS JOIN tournament_teams tt                            -- (3)
  JOIN teams t ON t.id = tt.team_id                        -- (4)
 WHERE tt.tournament_id = :tournamentId                    -- (5)
   AND tt.status = 'ONAYLANDI'
   AND NOT EXISTS (SELECT 1                                -- (6)
                     FROM matches m
                    WHERE m.tournament_id = :tournamentId
                      AND m.round_no = tur.round_no
                      AND tt.team_id IN (m.home_team_id, m.away_team_id))
 ORDER BY tur.round_no, t.name COLLATE "tr-TR-x-icu"       -- (7)
```
  1. Sonuç satırı: tur numarası ve o turda bay geçen takımın adı.
  2. Türetilmiş tablo `tur`: turnuvanın maçlarında geçen farklı tur numaraları. Turlar ayrı bir tabloda tutulmadığı için maçlardan çıkarılır; maçı olmayan tur da olmaz.
  3. `CROSS JOIN`: her tur, başvuru satırlarının her biriyle eşlenir (tur × başvuru kartezyen çarpımı). Her (tur, takım) ikilisi için bay olup olmadığı sorulacak.
  4. `JOIN teams`: takım adını getirir.
  5. Çarpım, bu turnuvanın yalnızca ONAYLANDI başvurularıyla sınırlanır. Bekleyen veya reddedilen takımlar fikstürde olmadığı için bay da sayılmaz.
  6. `NOT EXISTS`: bu turnuvada, bu turda, takımın ev ya da deplasman olarak yer aldığı hiçbir maç yoksa satır kalır. Bu satır o turun bay geçen takımıdır. İptal maçlar da sayılır: maçı iptal edilen takım o turda bay değildir, çünkü fikstürde bir eşleşmesi vardı. Alt sorgu `ix_matches_tournament` indeksini kullanır.
  7. Tura göre, tur içinde Türkçe alfabe sırasıyla sıralanır. Java yalnızca bu satırları tur kartlarına dağıtır; hesap yapmaz.

**Servis (`FixtureService.olustur`) ve kilit:**
- İşlemin tamamı tek transaction'dır.
- **İlk iş:** `pg_advisory_xact_lock(4243, turnuvaId)` alınır. Bu, başvuru trigger'ının (V5) aldığı turnuva kilidinin aynısıdır. Maç sayısı ve onaylı takımlar bu kilitten **sonra** okunur. READ COMMITTED'da her ifade yeni bir snapshot gördüğü için, kilidi bekleyen işlem öncekinin commit ettiği maçları görür.
  - Aynı anda başlatılan ikinci üretim "Bu turnuvanın fikstürü zaten var." hatasını alır.
  - Üretim sürerken verilen bir onay, trigger'da bekler ve SL004 ile reddedilir. Böylece fikstür, onaylı takım listesinin yarım hâline dayanmaz.
- **Ön koşullar:**
  - En az 2 onaylı takım gerekir.
  - Turnuvada maç varsa yalnızca yeniden oluşturma istenirse devam edilir.
  - **Yeniden oluşturma kuralı (kullanıcı kararıyla genişletildi):** PLANLANDI veya OYNANDI maç yoksa izin verilir ve TASLAK ile İPTAL maçların hepsi silinir. Planlanmış veya oynanmış maç, saha/tarih ataması ya da sonuç demektir; bunları silmek gerçek veriyi yok ederdi.
  - Silme işlemi `DELETE … WHERE tournament_id` ile yapılır. İptal maçların olası sonuç ve istatistik satırları FK'deki `ON DELETE CASCADE` ile gider.
- **Kayıt:** Maçlar TASLAK olarak (saha, tarih ve saat boş) `round_no` ile toplu kaydedilir. Tarihsiz oldukları için SL001 trigger'ı devreye girmez; saha ve tarih 11. adımda atanır.
- **"Turda tek maç" kuralı:** Bu adımda kuralı algoritma garanti ediyor ve testle sınanıyor. DB'deki karşılığı 11. adımda V6 trigger'ı (SL006) olarak eklenecek; o adımda elle takım değiştirme gelecek.

**Arayüz:**
- Turnuva detayında "Fikstür" bölümü var.
  - Tek/çift devre seçimi ve her biri için tur/maç önizlemesi; takım sayısı tekse bay notu.
  - "Takım sırasını karıştır" seçeneği.
  - Uyarı: "Fikstür oluşturulduğunda başvurular kapanır.", bekleyen başvuru sayısıyla.
  - Zorunlu onay kutusu. Tarayıcıda `required`, sunucuda `onay` parametresi kontrol edilir.
  - Yalnızca TASLAK/İPTAL maç varken "Fikstürü sil ve yeniden oluştur"; planlanmış maç varsa kilit mesajı.
- `/turnuva/{id}/fikstur`: tur kartları, maç durum rozeti (`bilesenler :: macRozeti`), saha/tarih (yoksa "—"), skor ve "Bay: …" satırı.
- Navbar'da "Fikstür" artık bir bağlantı. `/fikstur`, puan tablosundaki varsayılan turnuva kuralıyla yönlendirir.

**Test sonuçları:**
- JUnit: 207/207 geçti. Yeni testler:
  - `RoundRobinTest` 54: 2, 3, 4, 7 ve 8 takım açıkça; ek olarak 2–20 arası her sayı tek ve çift devrede, ve 8 farklı seed ile karıştırılmış sıra. Her durumda ikililer, turda tek maç, ev/deplasman dengesi, bay sayısı ve ayna devre denetlendi.
  - `FixtureServiceTest` 14: ön koşullar; TASLAK + İPTAL karışıkken yeniden oluşturma; PLANLANDI/OYNANDI kilidi; SL004; sabit seed tekrarı; eşzamanlılık.
    - Eşzamanlılık: iki üretimden yalnızca biri başarılı oluyor; ikinci üretim kilidi en az 1,2 saniye bekliyor; üretim sırasında gelen onay SL004 alıyor.
  - `FiksturSayfaTest` 10 (MockMvc). `TasarimTest`'te "yakında" sayısı 4'e indi.
- psql: 53/53 kısıt testi geçti (şema değişmedi, migration yok).
- Tarayıcı (dev seed, masaüstü ve mobil):
  - Voleybolda İİBF Şimşekleri onaylandı ve takım sayısı 3 oldu. Onay kutusu işaretlenmeden gönderim tarayıcıda durdu.
  - Çift devre fikstür oluştu: 6 tur, 6 maç, her turda bir bay; her takım iki kez bay geçti ve 4–6. turlar 1–3'ün ters hâli çıktı.
  - Ardından detayda "başvurular kapandı" mesajı ve yeniden oluşturma seçeneği göründü.
  - Futbol fikstüründe skorlar, saha/tarih ve durum rozetleri doğru göründü; yeniden oluşturma kilitliydi.

## Adım 11: Fikstür planlama ekranı, aynı tur (SL006) ve saha-spor uyumu (SL007)

**Veritabanı (V6, V7):**
- **V6 `trg_matches_same_round` (SL006):** Bir takım aynı turnuvada aynı turda (`round_no`) iptal edilmemiş ikinci maça çıkamaz. 6. adımda bu kuralı yalnızca round-robin algoritması garanti ediyordu; elle takım değiştirme ve iptal edilen maçı geri alma geldiği için DB'ye taşındı. Trigger, V3'teki gibi iki takım için 4242 kilidini (önce küçük id) alır; IPTAL maçlar kontrol dışıdır. Migration önce mevcut veride ihlal var mı diye bakar (`GROUP BY … HAVING count(*) > 1`) ve varsa açık bir hatayla durur.
- **V7 `venue_sports` + `trg_matches_venue_sport` (SL007):** Saha-spor uyumu için ayrı tablo seçildi (kullanıcı kararı, seçenek A). Bir saha birden çok spora uygun olabilir (Kapalı Spor Salonu: basketbol + voleybol); bu çok değerli bir özellik olduğu için sütun yerine N:N tablo (1NF). Mevcut veri, sahaların iptal edilmemiş maçlarda ağırladığı sporlardan doldurulur. Kural serviste de var; trigger servisi atlayan yazımlara karşı güvencedir.
- Trigger sırası alfabetiktir (`same_day` → `same_round` → `venue_sport`); servis de aynı sırayla denetler (SL001 → SL006), böylece kullanıcı DB'den ve servisten aynı mesajı alır.

**Elle planlama (`/turnuva/{tid}/fikstur/mac/{macId}/planla`):**
- `MatchService.planla` kullanılır (5. adımın geçişleri: TASLAK/IPTAL → PLANLANDI, PLANLANDI değişikliği; OYNANDI kilitli). Saha listesi yalnızca spora uygun sahalardır (`VenueRepository.uygunSahalar`, JOIN `venue_sports`).
- Kural ihlalinde (SL001, saha dolu, tarih aralığı, SL006, SL007, eksik bilgi) form 200 ile yeniden çizilir; mesaj formun üstünde, girilen değerler korunur. "Dolu saatleri göster" (GET) seçilen sahanın o günkü dolu saatlerini (tüm turnuvalar) ve turnuvanın o günkü maçlarını JOIN'li native SQL ile listeler; hatanın nedeni böylece ekranda görülür.
- **Elle planlamada turnuva kilidi alınmaz.** 5. adımda farklı takımların planlamaları birbirini beklemesin diye kilit yalnızca takım bazındaydı (4242); doğruluk trigger'lar ve `ux_matches_venue_slot` ile sağlanıyor. Turnuva kilidi denenince eşzamanlılık testi bu özelliğin bozulduğunu gösterdi ve geri alındı.
- Başka turnuvanın maçı adres değiştirilerek açılamaz (404).

**Otomatik toplu planlama (`OtomatikPlanlayici` + `PlanlamaService`):**
- Girdi: başlangıç tarihi, maç günleri, saat dilimleri, sahalar. Yalnızca TASLAK maçlar planlanır; bitiş tarihi turnuvanın bitişidir.
- Algoritma (saf Java, DB'siz test edilir): turlar sırayla yerleşir; her tur, önceki turların (mevcut planlı maçlar dahil) son gününden sonraki ilk maç gününde başlar; güne sığmayan maç sonraki maç gününe kayar. Her maç için saat, sonra saha sırasıyla ilk uygun slot seçilir: saha boş olmalı (tüm turnuvalar) ve iki takımın da o gün bu turnuvada maçı olmamalı (SL001). Dolu slotlar ve takım günleri DB'den native SQL ile okunur (`doluSlotlar`, `takimGunleri` UNION).
- Sığmazsa "Fikstür turnuva bitiş tarihine (…) sığmıyor: N / M maç yerleştirilemedi." hatası verilir; hiçbir şey kaydedilmez (önizleme zaten yazmaz).
- **Önizleme → kayıt:** Önizleme yalnızca okur; atamalar gizli alanlarla (`macId|tarih|saat|sahaId`) kayda gelir. Kayıt tek transaction'da, önce turnuva kilidi (4243) alınarak yapılır; atamalar turnuvanın *şu anki* TASLAK maçlarının tamamını kapsamalı ve her biri `MatchService.planla`'nın tüm kurallarından geçmelidir. Biri bile geçmezse tamamı geri alınır ve "Önizlemeden sonra fikstür değişti; önizlemeyi yenileyin." mesajı gösterilir. Yeniden hesaplamak yerine önizlenen planın kaydedilmesi, kullanıcının gördüğüyle kaydedilenin aynı olmasını garanti eder.

**Fikstür sayfası:**
- İlerleme: `planlamaOzeti` tek satırda `COUNT(*) FILTER` ile ("27 maçtan 23'ü planlandı", iptal maçlar toplama girmez; Türkçe iyelik eki sayının okunuşuna göre).
- Durum filtresi sayıları: dört durum `VALUES` listesinden gelir, maçlara `LEFT JOIN` edilir (maçı olmayan durum 0), `GROUPING SETS` toplamı verir. Tur seçimi ve tur başlığındaki tarihler `turBilgileri` (GROUP BY round_no, `MIN/MAX … FILTER`) sorgusundandır. Filtreler SQL'de uygulanır (`CAST(:p AS …) IS NULL OR …`).
- Her maçta duruma göre Planla / Değiştir / Yeniden planla ve İptal et (onaylı POST).

**Test sonuçları:**
- JUnit: 258/258 geçti (207 eski + 51 yeni): `OtomatikPlanlayiciTest` 18 (sığar, taşma, dolu slot, SL001, tur sırası, sığmıyor, değişmezler 7 boyutta), `PlanlamaServiceTest` 13 (önizleme/kayıt, sığmıyor, kısmen planlı, önizleme eskidi + tam geri alma, girdi hataları, 4243 kilidinde bekleme), `MatchServiceTest` +5 (SL006, SL007, tarih mesajı), `TriggerHataCevirisiTest` +3 (SL006 INSERT/UPDATE, SL007), `PlanlamaSayfaTest` 12 (MockMvc: filtreler, her hata mesajı, değiştir/iptal/yeniden planla, OYNANDI, 404, otomatik akış).
- Mevcut testlerde değişiklik: test yardımcıları her maçı yeni bir tura yazıyor (SL006'ya istemeden takılmasın); test sahaları her spora uygun.
- psql: 69/69 (53 eski + SL006 9 senaryo + SL007 7 senaryo). `m()` yardımcısında varsayılan tur artık maç id'si.
- Tarayıcı (dev seed, mobil ve masaüstü): voleybolda üç takım onaylanıp çift devre fikstür üretildi; otomatik planlama (Cmt/Paz, 14:00/16:00, Kapalı Spor Salonu) 06–07, 13–14, 20–21 Mart 2027 önizledi ve kaydetti. Futbolun 7. turu 19.12.2026'ya elle planlandı (27/27). Dolu slot denemesinde "Saha bu tarih ve saatte dolu.", 12.12'ye alma denemesinde SL001 mesajı ve o günün maçları göründü; Kapalı Spor Salonu futbol formunda listelenmedi.

## Şema: 8 yerine 11 tablo
Proje tanımı "yaklaşık 8 tablo" öneriyor (`users`, `teams`, `players`, `team_players`, `tournaments`, `matches`, `match_results`, `venues`). Şemada bunlara ek üç tablo var; üçü de bir N:N ilişkiyi ya da çok değerli bir özelliği taşır ve 8 tabloya sığdırılamaz (ayrıntılar: Adım 3a, Adım 10, Adım 11).
- **`tournament_teams` (takım × turnuva):** Bir takım birden çok turnuvaya, bir turnuvaya birden çok takım katılır (N:N). Başvurunun durumu (BEKLEMEDE/ONAYLANDI/REDDEDILDI), karar zamanı ve ret gerekçesi ne takıma ne turnuvaya aittir; ilişkinin kendi özellikleridir. `uq_tournament_teams` aynı başvurunun iki kez yapılmasını engeller.
- **`player_match_stats` (oyuncu × maç):** Bir oyuncu birçok maçta oynar, bir maçta birçok oyuncu oynar (N:N). Gol/sayı, asist ve performans puanı bu ilişkiye aittir. `match_results` yalnızca takım skorunu tuttuğu için gol kralı sıralaması ve form grafiği (sparkline) ancak bu tabloyla mümkündür.
- **`venue_sports` (saha × spor türü):** Bir saha birden çok spora uygun olabilir (Kapalı Spor Salonu: basketbol + voleybol). Bu çok değerli bir özelliktir; `venues` tablosunda virgüllü bir sütun 1NF'i bozardı. Ayrı tablo, saha-spor uyumunun trigger'la (SL007) ve JOIN ile sorgulanmasını sağlar.
- **Tablosu olmayanlar: tur ve bay.** Tur, `matches.round_no` sütunudur; turun tarihleri ve maç sayısı maçlardan GROUP BY ile türetilir. Bay geçen takım, turun maçlarında yer almayan onaylı takımdır (`bayGecenler`: CROSS JOIN + NOT EXISTS). Türetilebilen veriyi ayrıca saklamak tutarsızlık riski doğururdu (maç silinince bay kaydı yanlış kalır).

## Adım 12a: Maç sonucu girişi (V8: SL008, SL009)
16. adım (oyuncu istatistiği girişi) bu adımla birleştirildi; 12a takım skoru, 12b oyuncu istatistikleridir.

**Kurallar ve yerleri** (ölçüt: bugünün tarihine veya iş akışına bağlı kural serviste; verinin her zaman sağlaması gereken kural DB'de de):
- Sonuç yalnızca PLANLANDI maça girilir; giriş `match_results` INSERT'i ve maçın OYNANDI yapılmasıyla tek transaction'dır (`MatchService.durumDegistir`, 5. adımın geçiş tablosu). Düzeltme yalnızca OYNANDI maçta yapılır. Bunlar serviste.
- Tarihi gelmemiş maça sonuç girilmez: bugüne bağlı olduğu için yalnızca serviste. "Bugün" bir `Clock` bean'inden okunur; testler `@Primary` sabit saatle 10.01.2027'yi "bugün" yapar, böylece "bugün kabul / yarın red" sınırı tarih değişse de aynı sonucu verir.
- **V8 `trg_match_results_rules`:** Basketbolda beraberlik yok (SL008); voleybolda skor set sayısıdır ve yalnızca 3-0, 3-1, 3-2 ve tersleri geçerlidir (SL009). Kural başka tablodaki `sport_type`'a bağlı olduğu için CHECK ile yazılamaz. Maçı olan turnuvanın spor türü değiştirilemediğinden yalnızca `match_results` yazımlarını denetlemek yeterli. V6'daki gibi migration önce mevcut veriyi denetler; dev seed'deki 24 sonuç kurala uyduğu için V8 sorunsuz uygulandı. Kural serviste de var; trigger servisi atlayan yazımlara karşı güvencedir.
- Futbolda yalnızca negatif skor yasak; V1'deki `ck_match_results_scores` bunu zaten sağlıyor.
- **Eşzamanlılık:** Servis maç satırını `SELECT … FOR UPDATE` ile kilitler (`MatchRepository.kilitliBul`). Aynı maça aynı anda iki giriş yapılırsa ikincisi bekler, kilidi aldığında maçı OYNANDI görür ve "Sonuç yalnızca planlanmış maça girilebilir." mesajını alır; `uq_match_results_match` hatasına hiç düşülmez. 12b'deki istatistik düzeltmesi de aynı kilidi kullanacak.

**Ekranlar:**
- `/mac/{id}`: takımlar, skor, turnuva, tur, saha, tarih/saat, durum. Fikstür sayfasında her maçın skoru (ya da "vs") bu sayfaya bağlantıdır. Tarihi gelmemiş planlı maçta "Sonuç gir" düğmesi pasiftir ve nedeni yazılır.
- `/mac/{id}/sonuc` (GET/POST): PLANLANDI maçta "Sonuç Gir", OYNANDI maçta mevcut skorla dolu "Sonucu Düzelt". Voleybolda etiket "Set", diğerlerinde "Skor". Kural hatası formun üstünde gösterilir, girilen değerler korunur. Adres doğrudan açılsa ya da POST elle gönderilse de servis reddeder.
- Kendi kalesine gol kapsam dışıdır (12b'de oyuncu gol toplamı takım skoruna eşit olacağı için kendi kalesine gol bu modelde gösterilemez; bilinçli bir sınırlamadır).

**Test sonuçları:**
- JUnit: 291/291 geçti (258 eski + 33 yeni). `MatchResultServiceTest` 22: bugün ve geçmiş tarih kabul, gelecek tarih red, TASLAK/IPTAL/OYNANDI red, negatif/eksik skor, basketbol beraberlik (giriş ve düzeltme), voleybol 12 skor (6 geçerli, 6 geçersiz), düzeltmede puan tablosunun iki kez değişmesi (3 → 1 → 0 puan), eşzamanlı iki giriş (biri kaydedilir, diğeri Türkçe hata). `TriggerHataCevirisiTest` +2: SL008 ve SL009, servis atlanarak INSERT ve UPDATE ile. `MacSayfaTest` 9 (MockMvc): detay, pasif düğme, gelecek maç formu ve POST'u, giriş, hata ve değer koruma, voleybol etiketi, düzeltme, fikstür bağlantısı, 404.
- psql: 80/80 (69 eski + V8 11 senaryo: basketbol beraberlik INSERT/UPDATE, futbol beraberlik serbest, negatif skor, voleybol 3-3, 2-1, 4-0, 2-3 ve UPDATE).
- Tarayıcı (dev seed, 8082): 12.12.2026 tarihli Ege Kaplanları – Anadolu FK maçında düğme pasif; adres ve POST doğrudan denenince "Maçın tarihi (12.12.2026) henüz gelmedi" mesajı. Anadolu FK 2-0 Toros Gençlik maçı 0-2'ye düzeltildi: Anadolu FK 13 → 10, Toros Gençlik 4 → 7 puan (7. sıradan 5.'ye). Ardından skor 2-0'a geri alındı ve tablo eski hâline döndü.

## Adım 12b: Oyuncu istatistiği girişi (V9: SL010, puan 0,5 adım)
Skor ve oyuncu istatistikleri aynı formda, tek transaction'da kaydedilir.

**Kurallar ve yerleri:**
- **Kadro maç tarihine göre:** Formda her takımın maç günündeki kadrosu listelenir (`joined_at <= tarih AND (left_at IS NULL OR left_at > tarih)`, `PlayerMatchStatRepository.macKadrosu`: matches JOIN team_players JOIN players LEFT JOIN player_match_stats). Transfer edilen oyuncu, maç tarihine göre eski ya da yeni takımında görünür. Kadroda olmayan oyuncu için servis SL003 mesajını verir; DB'deki V2 trigger'ı da aynı kuralı denetler.
- **Oyuncu başına:** oynadı, gol/sayı, asist, performans puanı. Yalnızca oynayan oyuncular kaydedilir. Puan, oynayan her oyuncu için zorunludur, 1–10 arasında ve 0,5 adımlıdır. Gol/sayı ve asist negatif olamaz.
- **Toplam kuralı:** Futbol ve basketbolda bir takımın oyuncu gol/sayı toplamı takım skoruna eşittir. Voleybolda skor set sayısı olduğu için kural uygulanmaz. Kendi kalesine gol kapsam dışıdır; bu modelde gösterilemez.
- **İstatistik zorunluluğu:** Futbol ve basketbolda iki takım için de en az bir oyuncu işaretlenmelidir. Bu kural yalnızca serviste.

**V9 ve neden DEFERRABLE:**
- `trg_player_match_stats_tutarlilik` ve `trg_match_results_tutarlilik`, `DEFERRABLE INITIALLY DEFERRED` constraint trigger'lardır (SL010). Kural tek satıra değil bir maçın tüm satırlarına bağlıdır. Satırlar tek tek yazılırken ara durum tutarsızdır: skor 3-1 iken ilk golcü eklendiğinde toplam 1'dir. Hemen çalışan bir trigger ilk INSERT'te hata verirdi. Ertelenmiş trigger transaction'ın sonunda, son durumu denetler. Düzeltmede skor ve goller değişirken de ara adımlar serbesttir.
- **Hata serviste yakalanır:** Commit sırasında çıkan hata Spring'in `@Transactional` sınırının dışında kalır ve çevrilemezdi. Servis yazımdan sonra `SET CONSTRAINTS … IMMEDIATE` çalıştırır; bekleyen denetimler o anda yapılır ve SL010 `DbErrorTranslator` ile Türkçe mesaja çevrilir. Servis aynı kuralı önceden de denetler ve hangi takımda kaç fark olduğunu yazar; trigger servisi atlayan yazımlara karşı güvencedir.
- **Kapsam (bilinçli karar):** Trigger yalnızca sonucu ve en az bir istatistik satırı olan maçta toplamı denetler. "Futbol/basketbolda istatistik zorunlu" kuralı DB'ye konmadı; yalnızca serviste. DB şunu garanti eder: istatistik varsa skorla çelişmez. Bu sayede istatistiksiz sonuç (ör. 12a testleri, hükmen sonuçlar) DB'de geçerli kalır. Tüm istatistiklerin silinmesi de serbesttir.
- **`ck_player_match_stats_rating_step`:** `rating*2` tam sayı olmalıdır. CHECK eklenmeden önce migration mevcut puanları en yakın 0,5'e yuvarlar (`UPDATE … round(rating*2)/2`); aksi halde CHECK mevcut veride hata verirdi. V6 ve V8'deki gibi SL010 için de mevcut veri önce bir DO bloğuyla denetlenir.

**Yazım sırası ve eşzamanlılık:**
- Düzeltmede maçın eski istatistikleri toplu JPQL DELETE ile silinir, yeniler eklenir. Hibernate flush sırasında INSERT'leri DELETE'lerden önce yazdığı için `repository.delete` yerine toplu silme (`@Modifying(flushAutomatically = true)`) kullanıldı; aksi halde aynı oyuncunun yeni satırı eskisiyle çakışırdı.
- 12a'daki maç satırı kilidi (`kilitliBul`, `FOR UPDATE`) istatistik yazımını da kapsar. Aynı maça eşzamanlı iki düzeltmede ikincisi bekler ve ilkinin sonucunun üzerine eksiksiz yazar; iki düzeltmenin satırları karışmaz.

**Seed:** 408 puanın 316'sı en yakın 0,5'e yuvarlandı. Form trendleri korunuyor: oyuncu 33 5,0 → 9,0 ve 68 5,0 → 8,5 yükselen, 58 9,0 → 4,5 düşen. Seed checksum'ı değiştiği için dev DB sıfırlandı (onaylıydı). Yuvarlama sonucunda bazı maçlarda en yüksek puan eşitlendi; detay sayfası eşit puanlı tüm oyuncuları "Maçın oyuncusu" olarak listeler.

**Ekranlar:**
- `/mac/{id}/sonuc`: skor kartı ve her takım için kadro tablosu (oynadı, forma no, oyuncu, gol/sayı, asist, puan). Futbol ve basketbolda canlı "Oyuncu toplamı: x / skor y" göstergesi var; bir alana değer yazılınca satır otomatik işaretlenir. Hata olursa girilen değerler korunur. Başarı mesajında kaydedilen istatistik sayısı yazar.
- `/mac/{id}`: OYNANDI maçta her takım için "Gol: Ali Yılmaz 2, Can Demir 1" (basketbol ve voleybolda "Sayı"), asistler ve en yüksek puanlı oyuncu. Özetler native SQL ile hesaplanır: `string_agg … FILTER` + GROUP BY takım; maçın oyuncusu için en yüksek puanlı satırlar.

**Test sonuçları:**
- JUnit: 306/306 geçti. `MatchResultServiceTest` 31: toplam kuralı ve takım bazlı fark mesajı, zorunlu istatistik, puan (eksik, aralık dışı, 0,5 adım dışı), kadro dışı oyuncu, transfer edilen oyuncunun maç tarihine göre takımı, voleybol muafiyeti, düzeltmede satırların yenilenmesi, değişiklik yapılmadan düzeltme, eşzamanlı giriş ve düzeltme. `MacSayfaTest` 12: form kadrosu (tarihten sonra katılan oyuncu görünmez), giriş, toplam hatası, puan hataları, hata sonrası değer koruma, voleybol, düzeltme. `TriggerHataCevirisiTest` 15 (+3): commit'te SL010, tutarsız ara adımın serbest olduğu ama sonraki tutarsız UPDATE'in reddedildiği senaryo, puan adımı.
- psql: 89/89 (80 eski + 9 yeni: 0,5 adım CHECK'i, SL010 INSERT/UPDATE/DELETE ve skor değişikliği, ertelenmiş ara adım, voleybol muafiyeti, tüm istatistiklerin silinmesi). Senaryo 73 farklı bir maça taşındı; SL010'a takılmaması için.
- Tarayıcı (dev seed, 8082): V9 ve yeniden yüklenen seed sorunsuz uygulandı (408 puan, hepsi 0,5 adımlı). Maç 17'nin (Anadolu FK 2-0 Toros Gençlik) detayında golcüler, asistler ve 7,5 puanla eşit üç "maçın oyuncusu" göründü. Düzeltme formu değişiklik yapılmadan kaydedildi; 18 istatistik satırının md5 özeti önce ve sonra aynıydı. Yalnızca skor 0-2 yapılınca SL010 mesajı çıktı ve değerler korundu. Goller de değiştirilince kayıt geçti: Anadolu FK 13 → 10, Toros Gençlik 4 → 7 puan. Ardından skor ve goller geri alındı; md5 yine aynı.

## Adım 13: G/B/M istatistikleri (V10: v_takim_mac_sonuclari VIEW'u)
Ekran: `/istatistikler` (varsayılan turnuvaya yönlendirir) ve `/turnuva/{id}/istatistikler`. Sayfada turnuva özeti, takım tablosu, form ve seriler, iki takım karşılaştırması var. Bütün sayılar `IstatistikRepository`'deki native SQL'den gelir. Java yalnızca form ve seri satırlarını takım id'sine göre yan yana koyar ve seri uzunluğunu metne çevirir; toplama yapmaz.

**VIEW kararı:**
- Puan tablosundaki `sonuc` CTE'si (Adım 7, satır 1–4) her maçı ev ve deplasman gözünden iki satıra çeviriyordu. İstatistik sorguları da aynı satırlara ihtiyaç duyuyor. Bu dönüşüm her sorguda kopyalansaydı bir kural değiştiğinde (ör. hangi maçlar sayılır) sorgular birbirinden ayrışabilirdi. V10 bu satırları bir kez `v_takim_mac_sonuclari` adıyla tanımlar.
- **Kolonlar:**
  - `tournament_id`: her sorgu turnuvaya göre süzer.
  - `match_id`: maç bağlantıları, ve sıralamada son ölçüt.
  - `match_date`, `match_time`: form ve seri sırası (tarih → saat → id).
  - `round_no`: yalnızca gösterim için. Ertelenen maç turu tarihten koparabildiği için sıralamada kullanılmaz.
  - `team_id`, `rakip_id`.
  - `ev_sahibi`: iç saha/deplasman ayrımı. `WHERE ev_sahibi` her maçı bir kez sayar.
  - `atilan`, `yenilen`.
  - `sonuc` ('G'/'B'/'M'): CASE'i tek yere toplar. Form ve gaps-and-islands bu kolonla çalışır.
  - Takım adı ve spor türü bilinçli olarak yok. İhtiyaç duyan sorgu JOIN ile alır; VIEW dar kalır ve `tournaments` bilgisi kopyalanmaz.
- **Filtre VIEW'da:** `status = 'OYNANDI'` ve `match_results` ile INNER JOIN. IPTAL, PLANLANDI ve TASLAK maçlar hiçbir istatistiğe giremez; bu koşulun bir sorguda unutulma riski kalmaz. VIEW veri saklamaz (materialized değildir); her sorguda tablolardan yeniden hesaplanır, bu yüzden bayatlamaz.
- **Puan tablosu da VIEW'u kullanıyor.** Turnuva koşulu `LEFT JOIN … ON s.tournament_id = tt.tournament_id` içinde. WHERE'e yazılsaydı maçı olmayan takımın NULL satırı elenirdi. PostgreSQL bu koşulu VIEW'un içindeki UNION ALL'ın iki koluna da indirir; plan eski CTE'li sorguyla aynı kalır. `PuanDurumuTest` (9) ve `StandingControllerTest` (4) hiç değiştirilmeden geçti.

**Sorgular:**
- **Takım tablosu:**
  - İç saha ve deplasman sayıları `COUNT(s.match_id) FILTER (WHERE s.ev_sahibi AND s.sonuc = 'G')` biçiminde hesaplanır. `FILTER`, `SUM(CASE …)` kalıbının PostgreSQL'deki okunaklı karşılığıdır.
  - Yüzde ve ortalamalar `ROUND(… / NULLIF(COUNT(s.match_id), 0), n)` ile hesaplanır. `NULLIF` sıfıra bölmeyi önler; maçı olmayan takımda sonuç NULL olur, ekranda "—" görünür.
  - Yüzde ve ortalamalar genel hesaplanır (onaylı plan).
- **Form:** `ROW_NUMBER() OVER (PARTITION BY team_id ORDER BY match_date DESC, match_time DESC, match_id DESC)` her takımın en yeni maçına 1 verir. `yenilik <= 5` koşulu LEFT JOIN'in ON'unda durur; maçı olmayan takım yine gelir. `string_agg(sonuc, '' ORDER BY yenilik DESC)` harfleri eskiden yeniye dizer, böylece en yeni harf sağda olur.
- **Turnuva özeti:** VIEW'dan `WHERE ev_sahibi` ile her maç bir kez sayılır. En farklı galibiyet ve en gollü maç `RANK() OVER (ORDER BY …)` ile seçilir. RANK eşit değerlere aynı sırayı verir; eşitlikte bütün maçlar listelenir. Beraberlik "galibiyet" sayılmaz, golsüz maç da "en gollü" sayılmaz.
- **Karşılaştırma:** VIEW'da 1. takımın satırları (`team_id = takım1 AND rakip_id = takım2`) alınır; sonuç doğrudan 1. takımın gözündendir. Maçlar seçili turnuvanın spor türündeki tüm turnuvalardan gelir (`JOIN tournaments secil ON secil.sport_type = tr.sport_type`). Basketbol skoru futbol golüyle karışmaz. Aynı takım ya da turnuvada onaylı olmayan takım seçilirse servis Türkçe hata verir.
- **Maçın oyuncusu (12b düzeltmesi):** `RANK() OVER (ORDER BY rating DESC, goals DESC, assists DESC) = 1`. Eşitliği önce gol, sonra asist bozar. Üçünde de eşit olanlar birlikte listelenir.

### Seri sorgusu (gaps-and-islands) satır satır
Sorun: her takımın tarih sırasındaki sonuç dizisinde (ör. G G B G G G M) ardışık aynı sonuçların oluşturduğu "adaları" bulmak. Ada uzunlukları en uzun galibiyet serisini ve şu anki seriyi verir.

**1. `sirali` CTE'si, `rn_tumu`:** `ROW_NUMBER() OVER (PARTITION BY team_id ORDER BY match_date, match_time, match_id)` takımın maçlarını 1, 2, 3… diye numaralar. `PARTITION BY` numaralamayı her takım için yeniden başlatır. Pencere fonksiyonu satırları GROUP BY gibi birleştirmez; her satıra bir değer ekler.

**2. `rn_sonuc`:** Aynı numaralama, bu kez `PARTITION BY team_id, sonuc` ile. Yani yalnızca aynı sonuçlu maçlar arasında sayar: takımın 1., 2., 3. galibiyeti gibi.

**3. Fark = ada kimliği.** Ardışık aynı-sonuçlu maçlarda iki numara birlikte birer artar, bu yüzden farkları sabit kalır. Araya başka bir sonuç girince `rn_tumu` artar ama `rn_sonuc` artmaz, fark değişir. Örnek, G G B G G G M dizisi:

| maç | sonuç | rn_tumu | rn_sonuc | fark |
|---|---|---|---|---|
| 1 | G | 1 | 1 | 0 |
| 2 | G | 2 | 2 | 0 |
| 3 | B | 3 | 1 | 2 |
| 4 | G | 4 | 3 | 1 |
| 5 | G | 5 | 4 | 1 |
| 6 | G | 6 | 5 | 1 |
| 7 | M | 7 | 1 | 6 |

`(G, 0)` 2 maçlık, `(G, 1)` 3 maçlık bir adadır. Fark tek başına benzersiz değildir (başka bir sonucun adası da aynı farkı alabilir), bu yüzden gruplama `(team_id, sonuc, fark)` üzerinden yapılır.

**4. `sonuc_adalari`:** `GROUP BY team_id, sonuc, rn_tumu - rn_sonuc` her adayı tek satıra indirir. `COUNT(*)` adanın uzunluğunu, `MAX(rn_tumu)` adanın bittiği maçı verir.

**5. `yenilmez_adalari` ve `kazanamama_adalari`:** Aynı yöntem, sonuç yerine ikili bir grupla. Grup `(sonuc <> 'M')` ise yenilmeyen / yenilen, `(sonuc <> 'G')` ise kazanamayan / kazanan maçlardır. Ayrı numaralar (`rn_yenilmez`, `rn_kazanamama`) bu gruplara göre verilir. `BOOL_AND(sonuc <> 'M')` adanın hangi türden olduğunu söyler (grup içinde değer zaten sabittir).

**6. `son_mac`:** Takımın en büyük `rn_tumu` değeri. Bu hem son maçın numarası hem de maç sayısıdır.

**7. `en_uzun`:** `WHERE sonuc = 'G'` olan adalarda `MAX(uzunluk)`, yani en uzun galibiyet serisi. Seri dizinin başında, ortasında ya da sonunda olabilir; hepsi aynı yolla bulunur.

**8. Ana sorgu:** Onaylı takımlardan başlar (`tournament_teams`), CTE'lere LEFT JOIN yapar. Şu anki seri, bitişi son maça eşit olan adadır (`sa.bitis = sm.bitis`); yenilmezlik ve galibiyetsizlik için de aynı koşul geçerlidir. Maçı olmayan takımda `son_mac` satırı yoktur. Böyle takım NULL değerlerle gelir; `COALESCE` maç sayısını ve en uzun seriyi 0 yapar.

**9. Metin:** Java (`TakimSeriSatiri.getSuankiSeriMetni`) yalnızca uzunlukları cümleye çevirir: "3 maçtır kazanıyor". Yenilmezlik veya galibiyetsizlik serisi aynı-sonuç serisinden uzunsa ek yapılır: "Son maç berabere · 4 maçtır yenilmiyor". İkisi birden uzun olamaz, çünkü bir beraberlik serisinden önceki maç ya G ya M'dir.

**Test sonuçları:**
- JUnit: 331/331 geçti.
  - `IstatistikServiceTest` 13: elle hesaplanmış 7 maçlık lig ile iç saha/deplasman ve oranlar, onaylı ama maçsız takım, son 5 form (7 maçta ilk ikisi dışarıda).
  - Seri sınırları: maç yok, tek maç, seri başta, sonda, ortada, hepsi galibiyet.
  - Turnuva özeti, maçsız turnuva, eşitlikli en farklı/en gollü maç, hepsi berabere biten turnuva.
  - Karşılaştırma: turnuvalar arası, ters bakış, başka spor karışmaz, hiç karşılaşmamış iki takım, hatalar.
  - PLANLANDI ve IPTAL maça sonuç satırı yazılsa bile sayılmaz; başka turnuvadaki maç sızmaz.
  - `IstatistikSayfaTest` 9 (MockMvc), `MacSayfaTest` +3 (maçın oyuncusu: gol, asist, tam eşitlik). `TasarimTest` artık 3 pasif menü bekliyor.
- `PuanDurumuTest` (9) ve `StandingControllerTest` (4) VIEW'a geçişten sonra değiştirilmeden geçti.
- psql: 95/95 (89 eski + VIEW 6 senaryo): her maç iki satır, PLANLANDI/IPTAL yok, ev/deplasman değerleri ters, skor güncellenince VIEW'un hemen değişmesi, IPTAL edilen maçın düşmesi.
- Tarayıcı (dev seed, 8082; V10 sorunsuz uygulandı, seed değişmediği için dev DB sıfırlanmadı):
  - Futbol: 20 maç, 56 gol, 2,80 gol/maç, 6 beraberlik (%30,0). Anadolu FK 4G 1B ile puan tablosundaki 13 puanla tutarlı; "Son maçı kazandı · 5 maçtır yenilmiyor".
  - Basketbol: beraberlik sütunu yok, birim "Sayı". Tıp Aslanları – Boğaziçi Spor karşılaştırması 1 maç, 69-77, M.
  - Mobilde tablolar yatay kayıyor.
  - Maç 17'deki üçlü 7,5 eşitliği asistle bozuldu: tek "maçın oyuncusu" kaldı (psql'deki sırayla aynı).

## Adım 14–15: Takım ve oyuncu yönetimi, transfer

### Adım 14: Takımlar ve oyuncular
- **Takım listesi tek native sorgu:** `TeamRepository.takimListesi`, `team_players` ve `tournament_teams` tablolarına LEFT JOIN yapar. İki JOIN satırları çoğalttığı için `COUNT(DISTINCT …) FILTER (WHERE …)` kullanılır: aktif oyuncu `left_at IS NULL`, turnuva `status = 'ONAYLANDI'`. Takım detayındaki son 5 maç V10 VIEW'undan (`v_takim_mac_sonuclari`) takımın gözünden okunur.
- **Ad tekilliği Türkçe kurallarla serviste:** `lower(name COLLATE "tr-TR-x-icu")` karşılaştırması "HUKUK KARTALLARI" ile "Hukuk Kartalları"yı aynı ad sayar. Eskiden 500 veren `uq_teams_name` (ve `uq_players_student_number`, kadro kısıtları) artık `DbErrorTranslator` ile formda Türkçe mesaja çevrilir. Eski `/takim-ekle` adresi `/takimlar/yeni` adresine yönlendirir.
- **Silme yalnızca bağımlılığı olmayan takımda:** `team_players` ve `tournament_teams` FK'leri `ON DELETE CASCADE` olduğundan DB kadro geçmişini ve başvuruları sessizce silerdi. Bu yüzden kural serviste (`TakimService.silmeEngeli`) uygulanır. Engel varsa buton pasif olur ve neden(ler) tek cümlede yazar.
- **Oyuncu sorguları:** Arama Türkçe büyük-küçük harf duyarsızdır (İ/i, I/ı) ve öğrenci no ile de yapılabilir. Filtreler NULL yerine `''`/`0` alır. Sezon toplamları `GROUP BY ROLLUP (sport_type, tournament_id)` ile hesaplanır, genel toplam `HAVING GROUPING(sport_type) = 0` ile atılır; böylece futbol golü ile basketbol sayısı toplanmaz. Ortalama puan `ROUND(AVG(rating), 1)` ile SQL'de hesaplanır. Sparkline için kart yer tutucu olarak bırakıldı (19. adım).
- **Şablon tuzağı:** Layout fragment'ının `aktif` (menü kodu) parametresi aynı adlı model değişkenini gölgeliyordu. Oyuncunun aktif kaydı bu yüzden `aktifKayit` adıyla taşınır.

### Adım 15: Transfer ve kadro güncelleme
- **Tek transaction, önce kapat sonra aç:** Eski kaydın `left_at` değeri D olur ve kayıt `saveAndFlush` ile yazılır; ardından yeni kayıt `joined_at = D` ile eklenir. Hibernate INSERT'leri UPDATE'lerden önce yazdığı için açık flush yapılmasa yeni kayıt `ux_team_players_active_player` kısıtına takılırdı. Hata olursa ikisi birlikte geri alınır.
- **Kurallar serviste, sırayla:** aktif takım var; hedef takım farklı; tarih katılıştan sonra ve bugünden (`Clock`) ileri değil; forma hedef takımda boş; D ve sonrasında eski takım adına istatistik yok. Son kural SL003 tutarlılığı içindir: DB, `team_players` güncellenirken eski istatistikleri yeniden denetlemez. Mesaj çelişen maçları tarih ve takım adıyla sayar ("05.12.2026 Hukuk Kartalları – Ege Kaplanları").
- **Eşzamanlılık:** Her kadro işlemi oyuncu satırını `SELECT … FOR UPDATE` (`PlayerRepository.kilitliBul`) ile kilitler. Aynı oyuncuya gelen ikinci transfer bekler, ardından yeni aktif kaydı görür ve kural hatası alır. Partial unique index'ler son savunmadır.
- **Formlar:** Transfer, kadroya ekleme ve kadrodan çıkarma oyuncu detayındadır. Hata olursa sayfa yeniden çizilir; mesaj ilgili formun üstünde görünür ve girilen değerler korunur. Biçim hatası ("Tarih geçersiz.") ile Bean Validation mesajları da Türkçedir.
- **Test sonuçları:**
  - JUnit: 380/380 geçti. Yeni testler: `TakimServiceTest` 11, `OyuncuServiceTest` 7, `TransferServiceTest` 13 (her kurala bir test ve eşzamanlı iki transfer), `TakimSayfaTest` 8, `OyuncuSayfaTest` 10. `TasarimTest` yeni adreslere uyarlandı.
  - psql testleri çalıştırılmadı (migration yok).
- **Tarayıcı (dev seed, 8083; 8082 başka bir süreçteydi):** Tolga Şahin (Ege Kaplanları #10) ile denendi.
  - Forma 10 dolu olduğu için reddedildi; 05.12.2026 tarihi o günkü maçın istatistiği yüzünden reddedildi. İki durumda da form değerleri korundu.
  - 10.12.2026'da forma 21 ile Hukuk Kartalları'na transfer edildi.
  - Ege Kaplanları'nda aktif kadro 10'a indi ve oyuncu kadro geçmişinde göründü. Hukuk Kartalları'nda aktif kadro 14'e çıktı. Liste sayıları ve oyuncu sayfası (ortalama puan 6,8) tutarlı.

## Adım 17–19: Bireysel sıralamalar, sahalar ve takvim, sparkline

### Adım 17: Krallar
- **Tek native sorgu, üç sıralama:** `IstatistikRepository.krallar` üç CTE'den oluşur. `pt` CTE'si oyuncu × takım toplamlarını ve takımdaki ilk maç gününü verir. `o` CTE'si bunları oyuncu başına tek satıra indirir. `siralar` CTE'si gol, asist ve ortalama puan için `UNION ALL` ile üç ayrı `RANK()` üretir. RANK eşitlere aynı sırayı verir (1, 2, 2, 4). "İlk 10" `sira <= 10` demektir; bu yüzden 10. sırada eşitlik varsa liste 10'u aşar.
- **Transferli oyuncu tek satır:** Takımlar `string_agg(t.name, ' → ' ORDER BY ilk_mac)` ile birleşir ("Mühendislik Yıldızları → Anadolu FK"). Ortalama puan, takım ortalamalarının ortalaması değil, bütün puanların ortalamasıdır (`SUM / NULLIF(COUNT, 0)`). Ortalama puan listesine girmek için en az 3 puanlı maç gerekir. Yalnızca OYNANDI maçlar sayılır.
- Başlık futbolda "Gol kralı", basketbol ve voleybolda "Sayı kralı". Her satırda takım, maç sayısı ve oyuncunun o turnuvadaki mini sparkline'ı var.

### Adım 18: Sahalar ve müsaitlik takvimi
- **CRUD:** `/sahalar` sayfasında liste ile ekleme, düzenleme ve silme var; uygun sporlar `venue_sports` kutucuklarıyla seçilir. Bunun için `Venue` entity'sine `@ElementCollection` eklendi; tablo V7'de zaten vardı, migration gerekmedi. Listede sporlar alt sorguda `string_agg` ile birleşir; maçlarla aynı JOIN'de olsaydı satırlar çoğalırdı. Maç sayıları `COUNT FILTER` ile sayılır.
- **Servis kuralları:**
  - Ad tekildir; Türkçe büyük-küçük harf farkı gözetilmez.
  - En az bir spor türü seçilmelidir.
  - Sahada iptal edilmemiş maçı olan bir spor türü kaldırılamaz. `trg_matches_venue_sport` (SL007) yalnızca maç yazılırken çalışır; `venue_sports` satırını silmek mevcut maçları sessizce kurala aykırı bırakırdı.
  - Silme yalnızca hiç maçı olmayan sahada yapılabilir; IPTAL maç da FK ile sahaya bağlıdır.
  - `uq_venues_name` ve `ck_venues_capacity` Türkçe mesaja çevrilir.
- **Izgara SQL'den gelir:**
  - Haftalık takvim: `generate_series` ile 7 gün CROSS JOIN saat dilimleri (09–21 ve o hafta bu aralığın dışında maç olan saatler, `UNION`), ardından `LEFT JOIN matches`. Boş slot da bir satır olarak gelir.
  - Günlük doluluk: sahalar CROSS JOIN saat dilimleri.
  - Maç, başladığı saatin dilimine düşer (`make_time(EXTRACT(hour …))`); iptal edilen maç slotu boşaltır. Java yalnızca düz satırları hücrelere dizer (`SahaService.diz`).
- Dolu hücre maç detayına bağlanır; spor rozeti ve turnuvaya göre sol kenar rengi taşır (`sl-turnuva-renk-{id % 6}`). Haftalar arasında ileri/geri gidilir, gün başlığı o günün doluluk tablosunu açar.

### Adım 19: Sparkline (ekstra)
- **Nasıl üretiliyor:**
  1. SQL (`PlayerRepository.formNoktalari`) oyuncunun puanlı maçlarını tarih sırasıyla verir; rakip, oyuncunun takımına göre `CASE` ile seçilir.
  2. `dto/Sparkline` saf Java'da yalnızca geometri hesaplar. x: maçlar eşit aralıklı. y: sabit 1–10 ölçeği; otomatik ölçek olmadığı için oyuncular karşılaştırılabilir.
  3. `fragments/sparkline.html` Thymeleaf ile inline `<svg>` üretir: `<polyline>` çizgi, her maç için `<circle>`, içinde `<title>` (tarih · rakip · puan; fare üzerine gelince tarayıcı ipucu). JavaScript ve kütüphane yok.
- **Transfer çizgisi:** Transfer gününden önceki son maç ile o gün veya sonraki ilk maçın tam ortasına kırmızı, kesikli, dikey bir çizgi çizilir. Transfer ilk maçtan önce ya da son maçtan sonraysa çizgi çizilmez. Sezon ortalaması noktalı yatay çizgidir.
- **Form özeti SQL'de (`formOzeti`):** `ROW_NUMBER()` maçları yeniden eskiye numaralar. Son 3 maç `AVG(rating) FILTER (WHERE rn <= 3)` ile alınır. Trend, son 3 maç ortalaması ile sezon ortalaması arasındaki farka göre belirlenir: fark ≥ 0,5 ise yükseliyor, ≤ −0,5 ise düşüyor, arasıysa sabit. 4 maçtan azında son 3 maç neredeyse bütün sezon olduğu için trend gösterilmez.
- Krallar tablosundaki mini sparkline'lar turnuvanın bütün noktalarını tek sorguyla alır (`turnuvaFormNoktalari`); Java noktaları yalnızca oyuncuya göre gruplar.

### Test sonuçları
- **JUnit:** 415/415 geçti. Yeni testler (35):
  - `BireyselIstatistikTest` 11: RANK eşitliği, transferli oyuncu, 3 maç şartı, OYNANDI/turnuva kapsamı, 10. sırada eşitlik, trend eşiği tam 0,5, yetersiz veri.
  - `SparklineTest` 6: koordinatlar, etiket, tek nokta, transfer konumu, aralık dışı transfer.
  - `SahaServiceTest` 10, `SahaSayfaTest` 6.
  - `IstatistikSayfaTest` +1, `OyuncuSayfaTest` +1.
  - `TasarimTest` artık hiç "yakında" menüsü beklemiyor.
- **Bağlantı havuzu:** Sabit saatli her test sınıfı ayrı bir Spring context'i ve havuzu açtığı için PostgreSQL'in "too many clients" sınırı aşıldı. Test profilinde Hikari havuzu 4 bağlantıya indirildi. psql testleri çalıştırılmadı (migration yok).
- **Tarayıcı (dev seed, 8083):**
  - Futbol gol krallığında Tolga Şahin 4 golle birinci; ardından üç oyuncu 3 golle 2. sırada, sonraki sıra 5.
  - Oyuncu 33: sezon 7,00, son 3 maç 8,00, yükseliyor. Oyuncu 58: 6,80 → 5,67, düşüyor. Oyuncu 72'nin grafiğinde transfer çizgisi 07.11 ile 11.11 maçlarının arasında.
  - Merkez Kampüs Stadı'nın 30.11–06.12 haftasında 05.12 Cumartesi 14:00 ve 16:00 slotları dolu. Aynı günün doluluk tablosunda 4 dolu slot var (39 slot).

## Adım 20: Giriş ve roller
- **Erişim kuralı tek yerde, varsayılanı kapalı (`GuvenlikAyarlari`):**
  - GET sayfaları herkese açık.
  - Yönetim formlarının GET adresleri (`YONETIM_FORMLARI`) ve listede olmayan bütün POST'lar ADMIN ister.
  - Yalnızca `/mac/*/sonuc` ADMIN ve REFEREE'ye açık.
  - Yeni bir POST eklendiğinde kural unutulursa uç nokta açık kalmaz, kapalı kalır. Her controller'a `@PreAuthorize` yazmak yerine bu yolu seçtim; kural, URL'lerle birlikte tek dosyada okunabiliyor.
- **Kullanıcılar `users` tablosunda (V11):**
  - Şifre BCrypt özetidir. `KullaniciDetayServisi`, DB'deki rolü `ROLE_ADMIN` / `ROLE_REFEREE` yetkisine çevirir.
  - Kullanıcı silinmez, `active = false` ile pasif yapılır; böylece sonuç giren hakemin kaydı korunur. Pasif hesap "Hesabınız pasif" mesajı alır, yanlış şifre ayrı mesaj alır.
  - Kullanıcı adı büyük-küçük harf gözetmeden tekildir (`ux_users_username_lower`). Kişi kendi hesabını pasif yapamaz; bu yüzden en az bir aktif yönetici hep kalır.
- **İlk yönetici dosyaya yazılmaz:** `users` tablosu boşsa açılışta `ADMIN_USERNAME` / `ADMIN_PASSWORD` ortam değişkenlerinden oluşturulur. Değişken yoksa ya da şifre 8 karakterden kısaysa yalnızca uyarı loglanır; uygulama salt okunur açılır. Şifre loglanmaz.
- **Arayüz:**
  - Yetkisi olmayan kullanıcı yönetim düğmelerini hiç görmez (`sec:authorize`). Turnuva detayındaki "silinemez" açıklaması gibi yönetim notları da gizlenir.
  - Adres elle yazılırsa girişsiz kullanıcı giriş sayfasına yönlendirilir; giriş yaptıktan sonra istediği sayfaya döner. Yetkisi yetmeyen kullanıcı Türkçe 403 sayfasını görür.
  - CSRF açık; Thymeleaf her `th:action` formuna `_csrf` alanını ekler, çıkış da CSRF'li POST'tur.
  - Navbar'da kullanıcı adı ve rol rozeti bir açılır menüde (Kullanıcılar, Çıkış). Menü sığmadığı için navbar 1200 px altında katlanıyor, 1200–1399 px arasında ana menü ikonları gizleniyor.
- **Testler:**
  - JUnit: 486/486 geçti (415 eski + 71 yeni).
  - `ErisimMatrisiTest`: 40 yönetim işleminin her biri için girişsiz → giriş sayfası, REFEREE → 403, ADMIN → erişim. Sonuç girişi için REFEREE ve ADMIN erişiyor. 18 görüntüleme sayfası girişsiz açılıyor. Ayrıca CSRF'siz ve geçersiz token'lı POST'un reddi ile rol bazlı düğme görünürlüğü test edildi.
  - `KullaniciSayfaTest`: gerçek BCrypt kullanıcılarıyla giriş, çıkış ve kullanıcı yönetimi ekranı. `KullaniciServiceTest`: kurallar ve ilk yönetici. `HataSayfasiTest` +2: gerçek portta Türkçe 403 sayfası.
  - Mevcut sayfa testlerine `@WithMockUser` (MacSayfaTest'te REFEREE, diğerlerinde ADMIN) ve her POST'a `.with(csrf())` eklendi.
  - psql kısıt testleri 95/95 geçti.
- **Tarayıcı:** Kontrolü, dev seed'i yüklenmiş `spor_ligi_test` veritabanında yaptım; dev veritabanının `users` tablosu boş kalsın ve senin `ADMIN_*` değişkenlerinle ilk yönetici oluşabilsin diye. İlk yönetici ortam değişkenlerinden oluştu. Yönetici Kullanıcılar sayfasından hakem ekledi. Hakemde planla/iptal düğmeleri yoktu, "Sonuç gir" vardı; `/turnuvalar/yeni` adresinde Türkçe 403 sayfası çıktı. Çıkıştan sonra yöneticide bütün düğmeler göründü. Girişsiz kullanıcı `/kullanicilar` adresinde giriş sayfasına yönlendirildi.

## Adım 21: README, rapor, sunum hazırlığı ve temizlik
- **Belgeler:** `README.md` kurulum kılavuzuna dönüştü (JDK, ICU'lu PostgreSQL, veritabanları, ortam değişkenleri tablosu, dev profili, testler, roller, ekran görüntüleri). `docs/rapor.md` bu notları düzenli bir rapora çevirir: gereksinim karşılama tablosu, Mermaid ER diyagramı (11 tablo), 19 CHECK, 12 UNIQUE/tekil indeks ve SL001–SL010 listesi, gerçek sorgulardan alınmış SQL örnekleri, eşzamanlılık, test dağılımı, kapsam dışı. `docs/sunum-hazirlik.md`: 15 soru-cevap ve 10 dakikalık demo akışı.
- **Ekran görüntüleri** uygulama içi tarayıcıyla, dev seed'i yüklenmiş `spor_ligi_test` üzerinde 1280×800 alındı (`docs/img`, 8 dosya). Giriş formu ve şifre alanları görüntülerde yok; yönetici görüntülerinde yalnızca kullanıcı adı görünüyor.
- **Temizlik:** kullanılmayan `HELP.md`, hiçbir yerden çağrılmayan `PlayerRepository.findActivePlayersByTeamId`, 18. adımdan beri kullanılmayan `menuYakinda` fragment'ı ve `.sl-rozet-yakinda` stili silindi. Kullanılmayan import taraması (tüm `src`) 0 sonuç verdi; `-Xlint` ile derlemede javac uyarısı yok.
- **Mobil (375 px):** 32 sayfada yatay taşma ölçüldü, hiçbirinde yok. İki kullanılabilirlik düzeltmesi: haftalık/günlük takvimde saat sütunu yana kaydırırken sabit kalıyor (`position: sticky`); Kullanıcılar tablosunda telefonda Rol ve Durum sütunları gizlenip rozetler kullanıcı adının altına alındı, işlem düğmeleri alt satıra kayabiliyor (kırpılmıyor).
- **Testler:** JUnit 486/486, psql 95/95 geçti. Migration yok.

## v1.1: Futbol teması
- **Renk sistemi değişkenlerle:** `--sl-ana` artık saha yeşili (düğmeler, bağlantılar), yeni `--sl-koyu` koyu çim yeşili (navbar, footer, başlıklar, tablo başlığı), `--sl-vurgu` sarı kart sarısı, `--sl-skorbord` skor kutuları. Eski lacivert/kehribar kullanımları tek seferde bu değişkenlere taşındı. Kontrast: koyu yeşil 12,4:1, saha yeşili 5,0:1, soluk metin 5,9:1; sarı yalnızca koyu zeminde ya da koyu metinle (8:1 üstü). Beraberlik rozetinin grisi AA için koyulaştırıldı (#6b7280).
- **Ana sayfa:** hero alanı (CSS `repeating-linear-gradient` çim şeritleri + inline SVG saha çizgileri + koyu katman); `static/img/stadyum.jpg` varsa controller bunu bir kez kontrol eder ve hero fotoğrafı kullanır. Altında "Sıradaki maç" ve "Son sonuçlar" kartları; ikisi de yeni native sorgular (`StandingRepository.siradakiMac`, `sonSonuclar`). Sıradaki maç önce gelecekteki en yakın maçı, yoksa sonucu bekleyen eski maçı gösterir; seed'de 12.12'deki maç "Sonuç bekleniyor" rozetiyle görünür.
- **Bileşenler `bilesenler.html`'de:** `topIkonu` (kendi çizimimiz logo), `sahaCizgileri`, `skorbordKarti`, `formRozetleri` (istatistik sayfası da artık bunu kullanıyor). Fikstür ve maç detayındaki skor kutusu yalnızca CSS ile skorborda döndü; şablon metinleri değişmedi.
- **Spora göre vurgu:** hero `sl-spor-<tür>` sınıfı alır; basketbolda turuncu, voleybolda mavi vurgu. Ana tema yeşil kalır.
- **Mobil:** hero 375 px'de kısalır; son sonuçlar şeridi telefonda yana kayan (scroll-snap) kartlara döner, takım adları kırpılmaz. Puan tablosunda form sütunu 576 px altında gizlenir. 23 sayfada yatay taşma ölçüldü: yok.
- **Testler:** `StandingControllerTest` +2 (hero, sıradaki maç, son sonuçlar skorbordu, form rozetleri; boş durum mesajları). Ekran görüntüleri yeni tasarımla yeniden alındı; yönetici oturumu gerektiren sonuç girişi görüntüsü yerine herkese açık maç detayı kullanıldı (ekranda şifre olmasın diye).
- **Sonuç:** JUnit 488/488 (`TurnuvaSayfaTest` başlık bağlantısı sınıf adı için güncellendi: `sl-baslik-link` → `sl-hero-baslik`), psql 95/95.

## v1.2: Hero fotoğrafı
- **Fotoğraf seçimi:** Unsplash'ten ücretsiz lisanslı, gece ışıklandırmalı bir kampüs futbol sahası (Brother Yoon). Sponsor panolu ve tanınabilir stadyum fotoğrafları elendi; seçilen görselde logo yok, kişiler seçilemeyecek kadar küçük siluetler. Kaynak README'nin "Görsel kaynakları" bölümünde.
- **İki boyut:** `stadyum.jpg` 1920 px (214 KB), `stadyum-mobil.jpg` 800 px (43 KB), ikisi de kalite 75. 767,98 px altında media query küçük dosyayı seçer; telefon 1920 px'lik dosyayı indirmez.
- **Okunabilirlik:** masaüstünde katman soldan sağa koyulaşır (metin solda: `rgba(11,61,46,.94)` → `.15`), fotoğrafın sağ tarafı açık kalır; mobilde metin tüm genişlikte olduğu için katman alttan yukarı. Odak `center 60%` (saha ortası).
- **Yedek:** `background` iki katmanlı: fotoğrafın altında CSS çim şeritleri; dosya yüklenemezse desen görünür. Dosya hiç yoksa controller `sl-hero-foto` sınıfını eklemez ve SVG saha çizgileri de görünür (v1.1 davranışı).
- **Testler:** `StandingControllerTest` beklentisi "fotoğraflı hero" olarak güncellendi. Genel arka plana ayrıca doku eklenmedi; v1.1'deki çok soluk çim şeritleri zaten var.
- **Sonuç:** JUnit 488/488 geçti. DB değişmediği için psql testleri çalıştırılmadı.

## Adım 22: Saha randevu sistemi
- **Tablo ve kural (V12):** `venue_reservations` (saha, tarih, tam saat 09–21, açıklama, kullanıcı, AKTIF/IPTAL, iptal zamanı). İptal edilen randevu silinmez, durumu IPTAL olur; geçmiş korunur ve slot boşalır. İki aktif randevu çakışmasını kısmi tekil indeks `ux_venue_reservations_slot` (`WHERE status = 'AKTIF'`) engeller. Randevu hemen kesinleşir (onay süreci yok); bu kullanıcının tercihi.
- **Maç–randevu çakışması iki yönlü trigger ile:** randevu yazılırken o dilimde iptal edilmemiş maç varsa SL011; maç planlanırken (saha, tarih, saat ya da durum değişince) o dilimde aktif randevu varsa SL012. Dilim, takvimle aynı biçimde maçın başladığı saattir (14:30 maçı 14:00 dilimini doldurur). İki trigger da aynı saha kilidini alır (`pg_advisory_xact_lock(4244, saha)`). Böylece aynı anda yazılan maç ve randevu birbirini görür; yöntem V3 ile aynıdır.
- **Servis:** `RandevuService` geçmiş saati (şimdiki zamana bağlı olduğu için yalnızca serviste), saat aralığını, açıklama uzunluğunu ve doluluğu DB'den önce denetler; mesajda dolduran maçı adıyla söyler ("Saha bu saatte dolu: A – B maçı var."). İptali randevuyu alan kişi ya da ADMIN yapar; başlamış randevu iptal edilmez (satır kilidi `FOR UPDATE`). `MatchService.planla` randevulu dilimi reddeder. Otomatik planlayıcı aktif randevuları dolu slot sayar. Randevusu olan saha silinemez (FK; kural serviste Türkçe mesajla).
- **Ekran:** haftalık ve günlük takvimde randevulu hücre ("Randevulu", açıklama; sahibinin adı yalnızca giriş yapmış kullanıcıya), boş ve ileri saatte "Randevu al" bağlantısı (yalnızca giriş yapmış kullanıcıya). `/sahalar/{id}/randevu` formu, navbar kullanıcı menüsünde "Randevularım" (`/randevular`; ADMIN herkesinkini görür). Yetki: `RANDEVU_ADRESLERI` → ADMIN ve REFEREE; girişsiz kullanıcı giriş sayfasına gider.
- **Takvim sorguları** randevuyu `LEFT JOIN venue_reservations` ile aynı native sorguda getirir; Java yalnızca hücreye dizer. Bir dilimde maç ve randevu birlikte olamayacağı için hücre ya maç listesi ya da tek randevu taşır.
- **Testler:** `RandevuServiceTest` 10 (kurallar, DB kısıtları ve SL011/SL012 çevirisi, iptal yetkisi, iki eşzamanlı senaryo: aynı slota iki randevu, aynı dilime maç + randevu), `RandevuSayfaTest` 5, `PlanlamaServiceTest` +1, `ErisimMatrisiTest` +4; psql +14 senaryo. Sonuç: JUnit 508/508, psql 109/109. Tarayıcıda 8083'te (`spor_ligi_test`) randevu alma, dolu saat hatası, Randevularım ve 375 px görünüm denetlendi; taşma yok.

## Adım 23: Öğrenci hesabı ve onaylı randevu isteği
- **Öğrenci kaydı:** `/kayit` (giriş sayfasında bağlantı) ile öğrenci kendisi hesap açar; rol her zaman `STUDENT` (V13'te `ck_users_role` genişletildi). Kullanıcı adı ve şifre kuralları yönetici/hakem hesaplarıyla aynı (BCrypt, en az 8 karakter), şifre tekrarı serviste denetlenir. Öğrenci yalnızca görüntüler ve randevu isteği gönderir; yönetim ekranları ve sonuç girişi 403 verir. Yönetici öğrenciyi Kullanıcılar sayfasından pasif yapabilir.
- **İstek ve onay:** Yöneticinin randevusu hemen `AKTIF`; hakem ve öğrencinin isteği `BEKLEMEDE` (kullanıcı tercihi). Bekleyen istek slotu doldurmaz: aynı saate birden çok kişi istek gönderebilir, aynı kişi ikinci kez gönderemez (`ux_venue_reservations_pending_user`). Dolu saate (maç ya da onaylı randevu) istek gönderilemez.
- **Onay anı:** satır `FOR UPDATE` ile kilitlenir; saat yeniden denetlenir (maç → adıyla mesaj; onaylı randevu → dolu). BEKLEMEDE→AKTIF geçişi V12'deki SL011 trigger'ından ve `ux_venue_reservations_slot` indeksinden de geçer; yani istekten sonra o saate maç planlanmışsa DB de onayı reddeder. Onaylanınca aynı dilimdeki diğer istekler tek UPDATE ile "Saat başka bir isteğe verildi." gerekçesiyle reddedilir. Ret gerekçesi isteğe bağlı (`ck_venue_reservations_review`: gerekçe yalnızca reddedilende, bekleyende karar zamanı yok).
- **Ekran:** Randevularım'da durum rozetleri (Onay bekliyor / Onaylandı / Reddedildi + gerekçe / İptal / Yanıtsız kaldı). Yöneticide üstte "Onay bekleyen istekler" bölümü: rakip istek sayısı ve "saat dolu" uyarısı (native SQL alt sorgularıyla), Onayla ve gerekçeli Reddet. Navbar'da bekleyen istek sayısı rozeti (`@ControllerAdvice`, yalnızca ADMIN için sorgu). Takvimde yalnızca onaylı randevu görünür; bağlantı yönetici için "Randevu al", diğerleri için "İstek gönder".
- **Testler:** `RandevuServiceTest` +5 (istek, onay ve otomatik ret, onayda maç, ret/iptal, öğrenci kaydı), `RandevuSayfaTest` +2 (öğrenci isteği ve onay akışı, kayıt sayfası ve öğrenci yetkileri); psql +9 senaryo (118/118).

## Adım 24: Öğrenci hesabını oyuncuya bağlama ve Profilim
- **Bağlantı modeli:** ayrı tablo yerine `users.player_id` + `player_link_status` (V14; BEKLEMEDE / ONAYLANDI / REDDEDILDI). Bir hesabın en fazla bir oyuncusu olur; bir oyuncunun tek onaylı hesabı olur (`ux_users_player_approved`, kısmi tekil indeks). Yalnızca STUDENT hesabı bağlanabilir (`ck_users_player_student`), oyuncusuz durum olmaz (`ck_users_player_link`).
- **Neden yönetici onayı:** öğrenci numarası gizli bilgi değildir; numarayı bilen herkes başkasının istatistiğini sahiplenmesin diye bağlantı yönetici onaylayınca kesinleşir (kullanıcı tercihi). Onaylanınca aynı oyuncuya ait diğer bekleyen istekler reddedilir.
- **Akış:** kayıt formunda isteğe bağlı öğrenci numarası (geçersizse hesap da açılmaz, tek transaction) ya da sonradan Profilim'den istek. Yönetici Kullanıcılar sayfasındaki "Oyuncu bağlantı istekleri" bölümünden onaylar/reddeder (oyuncunun aktif takımı native SQL alt sorgusuyla gelir); navbar rozeti randevu ve bağlantı isteklerinin toplamını gösterir.
- **Profilim (`/profilim`, yalnızca STUDENT):** onaylıysa takım, forma no, aktif kadro, takımın son maçları, form grafiği, sezon toplamları ve maç maç istatistikler. Kartlar oyuncu ve takım detay şablonlarından `th:fragment` olarak yeniden kullanılır; sorgular mevcut native SQL'lerdir (yeni aggregate yok). Takım kadrosunda ve oyuncu sayfasında "Öğrenci hesabı" rozeti, öğrencinin kendi sayfasında "Bu sizsiniz". Öğrenci istatistik giremez.
- **Giriş sonrası (ek):** öğrenci giriş yapınca doğrudan Profilim'e gider (korumalı bir adresten gelmediyse; `AuthenticationSuccessHandler`, diğer roller ana sayfaya). Profilim'in üstünde "Sıradaki maçlarım": takımın bütün turnuvalardaki en yakın 3 PLANLANDI maçı (tarih, gün, saat, saha, turnuva ve tur; native SQL `takimSiradakiMaclari`). Öğrencinin navbar'ında "Takımım" bağlantısı.
- **Testler:** `OyuncuBaglantiTest` 5 (servis kuralları, DB kısıtları, kayıt, uçtan uca ekran akışı, yetki); psql +5 senaryo (123/123). Ek test: öğrenci girişi Profilim'e yönlenir, sıradaki maç görünür (`OyuncuBaglantiTest` 6).

## Ek: Takım sayfasından kadro düzenleme
- **Neden:** Kadroya ekleme/çıkarma yalnızca oyuncu sayfasındaydı; takım yöneten kişi önce oyuncuyu bulmak zorundaydı. Takım detayındaki "Aktif kadro" kartına yöneticiye görünen bir "Kadroya oyuncu ekle" formu (takımsız oyuncular, forma, katılış tarihi; varsayılan bugün) ve satır başına "Çıkar" düğmesi eklendi.
- **Tek kural yeri:** iki yeni uç (`POST /takimlar/{id}/kadroya-ekle`, `/takimlar/{id}/kadrodan-cikar/{oyuncuId}`) mevcut `TransferService.kadroyaEkle/kadrodanCikar` metotlarını çağırır; forma çakışması, tek aktif kayıt, tarih kuralları ve kilitler aynen geçerli. Migration yok; POST'lar zaten yalnızca ADMIN.
- Liste "takımsız oyuncular" JPQL `NOT EXISTS` ile gelir; başka takımdaki oyuncu için oyuncu sayfasındaki "Transfer et" yönlendirmesi yapılır. Çıkarılan oyuncu silinmez, takım geçmişinde kalır.
- **Testler:** `TakimSayfaTest` +2 (ekleme, hata mesajları, çıkarma; hakem için görünmez ve 403).
- **Düzeltme (kullanıcı geri bildirimi):** Örnek veride bütün oyuncular bir takımda olduğu için "takımsız oyuncular" listesi boş kalıyordu. Liste artık bu takımda olmayan herkesi gösterir (`PlayerRepository.kadroAdaylari`, `KadroAdayi` projection): takımsızlar kadroya eklenir, başka takımdakiler aynı tarihle transfer edilir (`TransferService.kadroyaAl`, tek transaction). Kart başlığına "Oyuncu ekle" düğmesi eklendi.
- **Yeni oyuncu formu:** isteğe bağlı takım ve forma no. Takım seçilirse oyuncu bugünden kadroya eklenir; kadro kuralı geçmezse (ör. forma dolu) aynı transaction geri alınır ve oyuncu da oluşmaz. Takım sayfasındaki "yeni oyuncu" bağlantısı takımı önceden seçer (`/oyuncular/yeni?takim=`). `TakimSayfaTest` +1 (toplam 4 yeni test).
