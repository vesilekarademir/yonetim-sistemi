Resmi proje tanımı: docs/proje-tanimi.md — tüm kararlar buna göre verilir

# Amatör Spor Ligi Yönetim Sistemi

"Web Veritabanı Uygulamaları" dersi projesi. Üniversite içi futbol, basketbol ve voleybol turnuvalarının yönetildiği bir web uygulaması.

## Özellikler (hedef)
1. Turnuva oluşturma; takımların turnuvaya başvurusu ve kaydı
2. Fikstür oluşturma; maçlara saha ve tarih ataması
3. Maç sonucu girişi; puan durumunun (lig tablosu) JOIN ve aggregate sorgularla otomatik hesaplanması
4. Galibiyet/beraberlik/mağlubiyet istatistikleri (JOIN + aggregate)
5. Bir takımın aynı turnuvada aynı gün iki maç oynamasını engelleyen kısıt (veritabanı seviyesinde)
6. Oyuncu transferi ve kadro güncelleme
7. Gol/sayı kralı gibi bireysel istatistik sıralamaları
8. Saha (venue) müsaitlik takvimi
9. Ekstra: Maç sonrası oyuncu performans puanları ve oyuncunun sezon içi form değişimini gösteren sparkline grafiği

## Teknoloji yığını
- Java 17 (Temurin 17.0.20)
- Spring Boot 4.0.8: `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-thymeleaf`, `spring-boot-starter-security` (+ `thymeleaf-extras-springsecurity6`)
- PostgreSQL 17 (JDBC sürücüsünün sürümünü Boot BOM yönetir)
- Lombok, Thymeleaf, Bootstrap 5.3.3 (CDN)
- Maven Wrapper (Maven 3.10.0)
- Flyway (`spring-boot-starter-flyway` + `flyway-database-postgresql`; sürümleri Boot BOM yönetir), `ddl-auto=validate`

## Paket yapısı
Ana paket: `com.sporligi.yonetimsistemi`
- `entity/`: JPA entity'leri
- `repository/`: Spring Data repository'leri (istatistikler için native SQL)
- `service/`: iş kuralları
- `controller/`: Thymeleaf controller'ları (URL'ler Türkçe, ör. `/takim-ekle`)
- `dto/`: ekrana taşınan veri nesneleri ve projection'lar

Kaynaklar:
- `src/main/resources/db/migration/`: Flyway versiyonlu migration'ları (`V<n>__aciklama.sql`)
- `src/main/resources/db/seed/`: yalnızca dev profilinde yüklenen örnek veri (`R__ornek_veri.sql`)
- `src/main/resources/templates/`: Thymeleaf şablonları

## Veritabanı
Tablolar: `users`, `teams`, `players`, `team_players`, `tournaments`, `tournament_teams`, `matches`, `match_results`, `venues`, `player_match_stats`, `venue_sports`, `venue_reservations`

Migration'lar:
- `V1__init.sql`: temel şema
- `V2__schema_completion.sql`: transfer geçmişi, turnuva başvurusu, maç planlama, saha slotu, oyuncu istatistikleri
- `V3__same_day_trigger.sql`: iş kuralı trigger'ları
- `V4__tournament_name_unique.sql`: turnuva adı tekil, büyük-küçük harf farkı gözetilmez (`ux_tournaments_name`, `lower(name)` üzerinde)
- `V5__registration_review.sql`: başvuru değerlendirmesi (`review_note`, `reviewed_at`, `ck_tournament_teams_review`) ve `trg_tournament_teams_rules` (SL004, SL005)
- `V6__same_round_trigger.sql`: `trg_matches_same_round` (SL006, takım kilidi 4242)
- `V7__venue_sports.sql`: `venue_sports` (saha × uygun spor türü) ve `trg_matches_venue_sport` (SL007)
- `V8__match_result_rules.sql`: `trg_match_results_rules` (SL008, SL009)
- `V9__match_stats_rules.sql`: `ck_player_match_stats_rating_step` (puan 0,5 adım; mevcut puanlar yuvarlanır) ve ertelenmiş (`DEFERRABLE INITIALLY DEFERRED`) constraint trigger'lar `trg_player_match_stats_tutarlilik`, `trg_match_results_tutarlilik` (SL010)
- `V10__v_takim_mac_sonuclari.sql`: `v_takim_mac_sonuclari` VIEW'u (her OYNANDI maç için ev ve deplasman gözünden iki satır: atılan, yenilen, sonuç G/B/M). Puan tablosu ve istatistik sorguları bunu kullanır.
- `V11__users_active.sql`: `users.active` (pasif kullanıcı giriş yapamaz), `created_at`, `ux_users_username_lower` (kullanıcı adı büyük-küçük harf gözetmeden tekil), `ck_users_username` (3–50 karakter, `[A-Za-z0-9._-]`).
- `V12__venue_reservations.sql`: `venue_reservations` (saha randevusu: tam saat 09–21, AKTIF/IPTAL), `ux_venue_reservations_slot` (kısmi tekil, aktif randevu), `ck_venue_reservations_hour`/`_purpose`/`_cancel`, trigger'lar `trg_venue_reservations_slot` (SL011) ve `trg_matches_reservation` (SL012), saha kilidi 4244.
- `V13__student_reservation_requests.sql`: `users.role` += `STUDENT` (öğrenci kendisi kaydolur, `/kayit`); randevu durumları `BEKLEMEDE`/`AKTIF`/`REDDEDILDI`/`IPTAL`, karar sütunları (`reviewed_at`, `reviewed_by`, `review_note`), `ck_venue_reservations_review`, `ux_venue_reservations_pending_user`. Yalnızca AKTIF randevu slotu doldurur.
- `V14__student_player_link.sql`: `users.player_id` + `player_link_status` (BEKLEMEDE/ONAYLANDI/REDDEDILDI): öğrenci hesabı, öğrenci numarası ve yönetici onayıyla bir oyuncuya bağlanır. `ux_users_player_approved` (oyuncunun tek onaylı hesabı), `ck_users_player_link`, `ck_users_player_student`, `ck_users_player_link_status`.

Önemli şema kuralları:
- **Maç durumları** (`MatchStatus` enum'u): `TASLAK`, `PLANLANDI`, `OYNANDI`, `IPTAL`. Fikstür önce TASLAK olarak oluşturulur; saha, tarih ve saat sonradan atanır. TASLAK veya IPTAL olmayan bir maçta saha, tarih ve saat zorunludur (`ck_matches_scheduling`). Her maçın bir `round_no` (hafta/tur) değeri vardır.
- **Saha müsaitliği:** Aynı saha, aynı tarih ve saatte iptal edilmemiş tek maç alabilir (`ux_matches_venue_slot`, tam slot eşitliği).
- **Kadro:** Aktif kayıt `left_at IS NULL` olan kayıttır. Bir oyuncunun tek aktif kaydı olabilir. `left_at` ayrılış günüdür ve o gün oyuncu artık takımda sayılmaz. Transfer şöyle yapılır: eski kaydın `left_at` değeri D olur, yeni kaydın `joined_at` değeri D olur.
- **Turnuva başvurusu** (`RegistrationStatus` enum'u): `BEKLEMEDE`, `ONAYLANDI`, `REDDEDILDI`. Bir takım bir turnuvaya bir kez başvurabilir.
  - Geçişler: BEKLEMEDE→ONAYLANDI/REDDEDILDI; ONAYLANDI→REDDEDILDI; REDDEDILDI→BEKLEMEDE (yeniden değerlendirme; gerekçe ve karar zamanı temizlenir). Tek yerde: `RegistrationService.GECISLER`, DB'de `fn_tournament_teams_rules`.
  - Gerekçe (`review_note`, isteğe bağlı) yalnızca REDDEDILDI başvuruda; BEKLEMEDE başvuruda `reviewed_at` boştur.
  - Turnuvada iptal edilmemiş maç varsa (fikstür oluşmuşsa) yeni başvuru alınmaz ve durum değiştirilemez. "Maçı olan onaylı takım reddedilemez" kuralı bunun özel hâlidir.
  - Tamamlanmış turnuvaya (bitiş tarihi geçmiş) başvuru yapılamaz; kural bugünün tarihine bağlı olduğu için yalnızca serviste.
  - Test verisinde başvurular maçlardan **önce** eklenmelidir; aksi halde trigger SL004 verir.
- `player_match_stats.goals` futbolda gol, basketbol ve voleybolda sayı anlamına gelir. `rating` 1–10 arasıdır ve 0,5 adımlıdır (NUMERIC(3,1) → `BigDecimal`).
- **Trigger hata kodları** (servis bu kodları yakalayıp Türkçe mesaja çevirir):
  - `SL001`: Takım aynı turnuvada aynı gün ikinci maça çıkıyor. TASLAK maçlar tarih atandıkları anda kontrol edilir; tarihsiz ve IPTAL maçlar kontrol dışıdır.
  - `SL002`: İstatistik satırındaki takım o maçta oynamıyor.
  - `SL003`: Oyuncu maç tarihinde o takımın kadrosunda değil ya da maçın tarihi yok.
  - `SL004`: Fikstürü oluşmuş turnuvada başvuru eklenmesi ya da durum değişikliği.
  - `SL005`: Geçiş tablosunda olmayan başvuru durum değişikliği.
  - `SL006`: Takım aynı turnuvada aynı turda (`round_no`) iptal edilmemiş ikinci maça çıkıyor (TASLAK dahil; IPTAL kontrol dışı).
  - `SL007`: İptal edilmemiş maçın sahası turnuvanın spor türüne uygun değil (`venue_sports`). Sahasız maç kontrol dışı.
  - `SL008`: Basketbol maçının sonucu berabere.
  - `SL009`: Voleybol sonucu 3-0, 3-1, 3-2 ya da tersi değil (skor set sayısıdır).
  - `SL010`: Futbol/basketbolda oyuncu gol/sayı toplamı takım skoruna eşit değil. Ertelenmiş trigger; yalnızca sonucu ve en az bir istatistik satırı olan maçta denetlenir (istatistik zorunluluğu yalnızca serviste). Servis, hatayı çevirebilmek için yazımdan sonra `SET CONSTRAINTS … IMMEDIATE` çalıştırır.
  - `SL011`: Aktif randevu, iptal edilmemiş bir maçın saat dilimine yazılıyor (maç başladığı saatin dilimine düşer: 14:30 → 14:00).
  - `SL012`: İptal edilmemiş maç, aktif randevulu saat dilimine planlanıyor.
  - Advisory lock anahtar alanları: 4242 takım (SL001, SL006), 4243 turnuva (başvurular, fikstür üretimi ve toplu otomatik planlama kaydı). 4244 saha (SL011, SL012: maç ve randevu yazımı). Elle tek maç planlama turnuva kilidi almaz.
- Turnuvada ONAYLANDI olma şartı ve maç tarihinin turnuva tarih aralığında olması **DB'de değil, serviste** kontrol edilir (yol haritası 5. adım).
- **Kısıt hataları** da `DbErrorTranslator` ile Türkçe mesaja çevrilir; mesaj kısıt adına göre seçilir. Tanınan kısıtlar ve kodlar: SL001–SL012, `ck_player_match_stats_rating_step`, `ux_matches_venue_slot`, `ux_tournaments_name`, `ck_tournaments_dates`, `ck_tournaments_sport_type`, `fk_matches_tournament`, `uq_tournament_teams`, `ck_tournament_teams_review`, `uq_teams_name`, `uq_players_student_number`, `ux_team_players_active_jersey`, `ux_team_players_active_player`, `ck_team_players_period`, `ck_team_players_jersey`, `uq_venues_name`, `ck_venues_capacity`, `ux_venue_reservations_slot`, `ck_venue_reservations_hour`, `ck_venue_reservations_purpose`, `ux_venue_reservations_pending_user`, `ux_users_player_approved`. Yeni bir kısıt kullanıcıya gösterilecekse bu listeye eklenir.
- **Turnuva silme:** `tournament_teams` FK'si `ON DELETE CASCADE` olduğu için başvurular DB'de sessizce silinirdi. Bu yüzden "maçı veya başvurusu olan turnuva silinemez" kuralı serviste uygulanır (`TournamentService.silmeEngeli`). Maçı olan turnuvada spor türü değiştirilemez.
- Şema ve trigger testleri: `src/test/resources/sql/sema_kisit_testleri.sql` (123 senaryo). Tek transaction içinde çalışır ve `ROLLBACK` ile biter. Çalıştırma: `psql … -q -f src/test/resources/sql/sema_kisit_testleri.sql`.

İlişkiler:
- Tournament 1:N Match
- Team N:N Player (`team_players` üzerinden; transfer geçmişi `joined_at` / `left_at` ile tutulur)
- Team 1:N Match (`home_team_id` ve `away_team_id` ile iki FK)
- Venue 1:N Match

## Kurallar
- Şema değişiklikleri **yalnızca Flyway migration** dosyalarıyla yapılır (`ddl-auto=validate`). Uygulanmış bir migration dosyası düzenlenmez; değişiklik için yeni bir sürüm dosyası eklenir. psql yalnızca okuma ve test için kullanılır.
- Bir migration, onu kullanan entity, repository ve servis değişikliğiyle **aynı adımda** yapılır. Her adımın sonunda uygulama `ddl-auto=validate` ile açılabilmelidir.
- Örnek veri yalnızca `db/seed/R__ornek_veri.sql` dosyasında tutulur ve sadece `dev` profilinde yüklenir. Dosya tekrar çalıştırılabilir olmalıdır: önce `TRUNCATE … RESTART IDENTITY CASCADE`, ardından ID'leri sabit `INSERT`'ler; mükerrer kayıt oluşturmaz. ID'ler elle verildiği için sequence'ler kendiliğinden ilerlemez. Bu yüzden dosyanın sonunda her tablo için `SELECT setval(pg_get_serial_sequence('<tablo>', 'id'), COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM <tablo>;` çalıştırılır. Seed'den sonra uygulamadan yeni kayıt eklendiğinde duplicate key hatası alınmamalıdır; bu durum test edilir. Örnek veri Java koduyla eklenmez.
  - **Uyarı:** Seed bir Flyway repeatable migration'ıdır. Dosya her değiştiğinde (checksum) dev profiliyle ilk açılışta yeniden çalışır ve dev veritabanını sıfırlar; arayüzden girilen veriler gider. `users` tablosuna dokunulmaz.
  - Profilsiz açılışta seed dosyası görünmez; bu yüzden `application.properties` içinde `spring.flyway.ignore-migration-patterns=*:future,repeatable:missing` vardır.
- İstatistik ve lig tablosu sorguları **native SQL** ile yazılır ve JOIN ile GROUP BY içerir. Aggregate işlemleri Java tarafında yapılmaz.
- "Aynı turnuvada aynı gün iki maç yok" kısıtı bir **PostgreSQL trigger** ile uygulanır ve serviste de kontrol edilir.
  - Trigger hem INSERT'te hem UPDATE'te çalışır: tarih, takımlar, turnuva veya durum değiştiğinde. UPDATE'te maçın kendisi kontrol dışında tutulur.
  - Eşzamanlı kayıtlara karşı her iki takım için `pg_advisory_xact_lock` alınır; önce küçük id kilitlenir.
  - Bu yöntem varsayılan izolasyon seviyesini (READ COMMITTED) varsayar.
- Trigger'lar hem INSERT hem UPDATE senaryolarıyla, eşzamanlılık dahil test edilir.
- Testler H2 ile **değil**, gerçek PostgreSQL'de (`spor_ligi_test` veritabanı) çalışır.
- **Hızlı mod (test sıklığı):** Geliştirme sırasında yalnızca değişen ve yeni test sınıfları çalıştırılır (`./mvnw test -Dtest='A,B'`; PowerShell'de `mvnw.cmd` virgülü böldüğü için Bash'ten). Tüm JUnit paketi ve psql testleri tur sonunda bir kez çalıştırılır; psql yalnızca DB (migration, trigger, VIEW) değiştiyse.
- Arayüz metinleri Türkçe yazılır; Thymeleaf + Bootstrap 5 kullanılır.
- Yeni her sayfa ortak layout'u (`fragments/layout :: sayfa(~{::title}, ~{::main}, '<menü kodu>')`) ve `app.css` bileşenlerini (`sl-kart`, `sl-tablo`, `sl-form`, flash mesajları) kullanır; sayfaya özel stil yazılmaz. Yeni menü öğesi navbar'a doğrudan bağlantı olarak eklenir (pasif "yakında" öğeleri 18. adımda kalktı).
- **Yetki:**
  - Yönetim düğmeleri `sec:authorize="hasRole('ADMIN')"` ile gizlenir; sonuç girişi `hasAnyRole('ADMIN','REFEREE')`.
  - `sec:authorize`, `th:replace` ile aynı öğede kullanılmaz (replace önce çalışır); `th:block` ile sarılır.
  - Saha randevusu adresleri (`GuvenlikAyarlari.RANDEVU_ADRESLERI`: `/sahalar/*/randevu`, `/randevular/**`) ADMIN, REFEREE ve STUDENT içindir; onay/ret (`/randevular/*/onayla`, `/reddet`) yalnızca ADMIN. `/kayit` herkese açık. `/profilim` ve `/profilim/**` yalnızca STUDENT; bağlantı onayı/reddi (`/kullanicilar/*/baglanti-onayla`, `-reddet`) ADMIN.
  - Yeni bir yönetim formunun GET adresi `GuvenlikAyarlari.YONETIM_FORMLARI` listesine ve `ErisimMatrisiTest` matrisine eklenir. Bütün POST'lar zaten ADMIN ister (`/mac/*/sonuc` hariç).
  - MockMvc POST testleri `.with(csrf())` ve bir kullanıcıyla (`@WithMockUser`) yazılır.
- Her değişiklik küçük adımlarla yapılır. Büyük değişikliklerden önce plan sunulur ve her adım için ayrı onay alınır. Veri silen işlemlerden (DROP/TRUNCATE/DELETE) önce ayrıca onay istenir.
- Şifre veya gizli bilgi hiçbir dosyaya yazılmaz. Veritabanı şifresi `DB_PASSWORD` ortam değişkeninden okunur.
- Her adımın sonunda `docs/rapor-notlari.md` dosyasına o adımın tasarım kararlarını (gerekçesiyle) ve test sonuçlarını 3-6 madde olarak ekle.
- **Git:** Her adımın sonunda, uygulamanın açıldığı doğrulandıktan sonra `Adım <n>: <özet>` mesajıyla commit atılır. Commit'ten önce, commit'e girecek dosyalar gerçek şifre için grep ile taranır. `target/`, `*.dump`, `*.sql.bak` ve `.env` ignore edilir; yedekler proje klasörünün dışında tutulur.

## Çalıştırma
Komutlar PowerShell'de, proje kökünden çalıştırılır:
```powershell
.\mvnw.cmd spring-boot:run                                    # http://localhost:8081
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"   # örnek veriyle (seed değiştiyse DB'yi sıfırlar)
.\mvnw.cmd test
```
`DB_PASSWORD` ortam değişkeni tanımlı olmalıdır. `setx` ile tanımlandıysa terminal ve VS Code yeniden açılmalıdır.

## Veritabanı bağlantısı
- Host: `localhost:5432`
- Veritabanı: `spor_ligi_db` (testler için: `spor_ligi_test`)
- Kullanıcı: `postgres`
- Şifre: `DB_PASSWORD` ortam değişkeninden okunur (bu dosyaya yazılmaz)
- psql: `"C:\Program Files\PostgreSQL\17\bin\psql.exe" -h localhost -U postgres -d spor_ligi_db`
  (PATH'teki `PostgreSQL\16\bin` yolu geçersiz olduğu için tam yol kullanılmalıdır.)

## Mevcut durum ve yol haritası
Güncel durum:
- Şema V1–V9 migration'larıyla kuruluyor. Kısıtlar isimlendirilmiş (`pk_`, `fk_`, `uq_`, `ux_`, `ck_`, `ix_`).
  - `tournaments.sport_type` değerleri büyük harfli kodlardır: `FUTBOL`, `BASKETBOL`, `VOLEYBOL`.
  - Takım, saha ve turnuva adları tekildir (turnuvada büyük-küçük harf farkı gözetilmez).
- Puan tablosu turnuva bazında, tek bir native SQL sorgusuyla hesaplanıyor: `StandingRepository.puanDurumu`. Ev/deplasman satırları `v_takim_mac_sonuclari` VIEW'undan gelir (V10); sorgu LEFT JOIN ve GROUP BY kullanıyor. İstatistikler: `IstatistikRepository` (FILTER, ROW_NUMBER, RANK, gaps-and-islands).
  - Puan kuralı sorgudaki CASE ifadesindedir: FUTBOL 3/1/0, BASKETBOL 2/1, VOLEYBOL 3/0.
  - Takım adı `COLLATE "tr-TR-x-icu"` ile sıralanır; PostgreSQL ICU desteğiyle kurulmuş olmalıdır (README).
- Ekranlar: `/` (varsayılan turnuvanın puan tablosu ve turnuva seçimi), `/turnuva/{id}/puan-durumu`, `/turnuvalar` (liste, `/yeni`, `/{id}` başvuru bölümüyle ve `?durum=` filtresiyle, `/{id}/duzenle`, `/{id}/sil`, `/{id}/basvurular/…`, `/{id}/fikstur` POST), `/fikstur`, `/turnuva/{id}/fikstur` (`?tur=` ve `?durum=` filtreleri, planlama ilerlemesi), `/turnuva/{tid}/fikstur/mac/{macId}/planla` (GET/POST) ve `/iptal` (POST), `/turnuva/{id}/fikstur/otomatik` (form, önizleme POST, `/kaydet` POST), `/mac/{id}` (maç detayı; fikstürde skor/"vs" buraya bağlanır), `/mac/{id}/sonuc` (GET/POST; PLANLANDI maçta giriş, OYNANDI maçta düzeltme), `/istatistikler` ve `/turnuva/{id}/istatistikler` (`?takim1=&takim2=` karşılaştırma) , `/takimlar` (liste, `/yeni`, `/{id}` aktif kadro, kadro geçmişi, turnuvalar, son 5 maç; yöneticiye kadroya oyuncu ekleme (takımsız oyuncu eklenir, başka takımdaki transfer edilir) ve satırdan çıkarma (POST `/{id}/kadroya-ekle`, `/{id}/kadrodan-cikar/{oyuncuId}`); `/{id}/duzenle`, `/{id}/sil`; eski `/takim-ekle` buraya yönlenir), `/oyuncular` (`?arama=&takim=`; `/yeni` (isteğe bağlı takım + forma; `?takim=` ön seçim), `/{id}` takım geçmişi, maç maç istatistik, sezon toplamları, form grafiği (sparkline); `/{id}/duzenle`; POST `/{id}/kadroya-ekle`, `/{id}/kadrodan-cikar`, `/{id}/transfer`), `/sahalar` (liste, `/yeni`, `/{id}/duzenle`, `/{id}/sil`; `/{id}/takvim?hafta=` haftalık takvim; `/takvim?tarih=` günlük doluluk). İstatistik sayfasında "Bireysel" bölümü (krallar). Hepsi ortak layout'u kullanır; ortak rozetler (spor türü, turnuva durumu, başvuru durumu, maç durumu, tarih aralığı) `fragments/bilesenler.html` dosyasındadır. Türkçe 404/500 sayfaları `templates/error/` altındadır. Giriş: Spring Security + `users` (BCrypt), `/giris`, çıkış POST `/cikis`, `/kullanicilar` (yalnızca ADMIN: hakem ekle, şifre sıfırla, pasif/aktif). Girişsiz kullanıcı bütün GET sayfalarını açar; korumalı adreste giriş sayfasına, yetkisi yetmeyen kullanıcı Türkçe 403 sayfasına (`error/403.html`) gider. İlk ADMIN, tablo boşsa `ADMIN_USERNAME` / `ADMIN_PASSWORD` ortam değişkenlerinden oluşur (`IlkYoneticiOlusturucu`; testlerde `sporligi.ilk-yonetici.etkin=false`).
- Windows'ta bash'ten psql/curl ile Türkçe karakter gönderirken kodlama bozulabilir. Testlerde UTF-8 percent-encoding ya da ASCII veri kullanılmalı.

Adımlar:
- [x] 0. CLAUDE.md
- [x] 1. DB şifresini `${DB_PASSWORD}` ortam değişkenine taşıma (değişken tanımlı değilse uygulama "password authentication failed for user postgres" hatasıyla kapanır)
- [x] 2. Temiz V1 ile Flyway kurulumu: eski şema `C:\Users\LENOVO\Downloads\yedek\spor_ligi_db_2026-12-07.dump` dosyasına yedeklendi ve silindi; `V1__init.sql` eklendi, `ddl-auto=validate` yapıldı, `DataInitializer` silindi
- [x] 3. Şema tamamlama: `V2__schema_completion.sql` + `V3__same_day_trigger.sql`, ilgili entity'ler ve enum'lar. 40/40 kısıt/trigger testi geçti; advisory lock beklemesi iki oturumla gösterildi
- [x] 4. Dev seed: `application-dev.properties` + `db/seed/R__ornek_veri.sql`. Tüm veri trigger'lardan geçerek yüklendi; `/takim-ekle` sonrası yeni id 9 oldu, duplicate key hatası alınmadı.
  - 8 takım: eski verideki 5 takım (Anadolu FK, Boğaziçi Spor, Ege Kaplanları, Toros Gençlik, Hukuk Kartalları) ile 3 fakülte takımı (Mühendislik Yıldızları, Tıp Aslanları, İİBF Şimşekleri). 3 saha var.
  - 96 oyuncu (takım başına 12). 3 transfer var: oyuncu 72, 2026-11-10'da; 36, 2026-11-20'de; 96, 2026-11-25'te.
  - Turnuva 1, Güz Futbol Ligi: 8 takım. 1–5. turlar OYNANDI, 6. tur PLANLANDI (5–8 maçı IPTAL), 7. tur TASLAK.
  - Turnuva 2, Basketbol: 4 takım ONAYLANDI, 1 takım BEKLEMEDE; 2 tur OYNANDI. Turnuva 3, Voleybol: yalnızca başvurular (BEKLEMEDE/REDDEDILDI).
  - `player_match_stats` 408 satır. Her maçta oyuncu gol/sayı toplamı takım skoruna eşittir. Form trendi olan oyuncular: 33 ve 68 yükselen, 58 düşen.
  - Puan tablosu: Anadolu FK 13 puanla lider. 6 beraberlik var. Boğaziçi Spor ve Mühendislik Yıldızları 7'şer puanda, averajla ayrışıyor.
  - Mevcut `contextLoads` testi hâlâ `spor_ligi_db`'ye bağlanıyor; `spor_ligi_test` ayarı 5. adımda yapılacak.
- [x] 5. `MatchService`. 44/44 test `spor_ligi_test` üzerinde geçti. Testler, veritabanı adı `_test` ile bitmiyorsa başlamaz (`TestDatabaseGuard`).
  - Aynı gün kontrolü: `existsByTeamAndMatchDate` sorgusuna turnuva filtresi eklenir; SL001/SL002/SL003 hataları Türkçe mesaja çevrilir.
  - Serviste kontrol edilecek kurallar: takımın turnuvada ONAYLANDI olması ve maç tarihinin turnuva tarih aralığında olması.
  - Durum geçişleri: TASLAK→PLANLANDI→OYNANDI; TASLAK veya PLANLANDI→IPTAL; IPTAL→PLANLANDI (tüm kontrollerden yeniden geçerek). OYNANDI maçın tarihi, saati, sahası ve takımları değiştirilemez.
  - JUnit testleri `spor_ligi_test` veritabanında: commit edilen eşzamanlı INSERT ve UPDATE ile birlikte.

Kalan adımlar tanımdaki eksiklere göre sıralandı. Her adımda yalnızca kendi servis, controller, şablon ve testleri yazılır; her adım tek başına test edilebilir. Numaralar korunur; **uygulama sırası listedeki sıradır**. Ekranlar kullanıcı akışına göre yapılır. 7, 8, 9, 10, 6 ve 11 tamamlandı; 12 (12a ve 12b), 13, 14, 15, 17, 18, 19 ve 20 tamamlandı. 16. adım 12 ile birleştirildi. 21 tamamlandı; proje v1.0.
- [x] 7. Puan tablosu native SQL'e taşındı: `/turnuva/{id}/puan-durumu`. Ana sayfada turnuva seçimi var; Java döngüsü ve karışık turnuva hatası kaldırıldı.
  - 58/58 test geçti.
  - Seed ile futbol tablosu 4. adımdaki psql sonucuyla aynı çıktı; basketbol tablosu elle hesaplanan sonuçla aynı.
  - Kararlar ve sorgunun satır satır açıklaması: `docs/rapor-notlari.md`.
- [x] 8. Ortak tasarım temeli: layout fragment'ları (head, navbar, içerik, footer), `static/css/app.css` (ana ve vurgu rengi CSS değişkenleri), ortak tablo, form ve flash mesaj bileşenleri, Türkçe 404/500 sayfaları. Navbar'da henüz olmayan sayfalar "yakında" rozetiyle pasif görünür.
  - Renkler `--sl-ana: #14213d`, `--sl-vurgu: #fca311`. Lider ve küme düşme (son sıra, en az 3 takım) vurgusu yalnızca maç oynanmışsa yapılır.
  - `/takim-ekle` sonrası flash başarı mesajı. 67/67 test geçti (58 eski + `TasarimTest` 6 + `HataSayfasiTest` 3).
- [x] 9. Turnuvalar: `TournamentService`, liste (`/turnuvalar`, sayılar tek native SQL sorgusuyla), oluşturma (`/turnuvalar/yeni`), detay (`/turnuvalar/{id}`), düzenleme ve silme. Doğrulama formda (Bean Validation) ve DB'de; kısıt hataları Türkçe mesajla gösterilir.
  - Liste sorgusu: `TournamentRepository.turnuvaListesi(bugun)`, LEFT JOIN + `COUNT(DISTINCT …) FILTER` + GROUP BY. Durum (YAKLASAN / DEVAM_EDIYOR / TAMAMLANDI) SQL'de verilen güne göre hesaplanır.
  - Formda tarihler zorunludur; DB sütunları NULL olabilir. Düzenlemede tarih aralığı, iptal edilmemiş bir maçı dışarıda bırakacak şekilde daraltılamaz.
  - 99/99 test geçti (67 eski + `TurnuvaListesiTest` 6 + `TournamentServiceTest` 12 + `TurnuvaSayfaTest` 14).
- [x] 10. Turnuvaya başvuru ve kayıt: takım başvurusu ve onay/red (`RegistrationService`). Aynı takım ikinci kez başvuramaz (`uq_tournament_teams`). Turnuva detay ekranında başvuru listesi gösterilir.
  - V5: `review_note`, `reviewed_at`, `ck_tournament_teams_review`, `trg_tournament_teams_rules` (SL004/SL005, turnuva kilidi 4243). Seed'e karar zamanları ve bir ret gerekçesi eklendi.
  - Detay sayfası: durum filtresi (sayılar `basvuruOzeti`: VALUES + LEFT JOIN + GROUP BY GROUPING SETS), başvuru ekleme (yalnızca başvurmamış takımlar), Onayla / Reddet (gerekçeli) / Yeniden değerlendir.
  - 129/129 JUnit testi (`RegistrationServiceTest` 21, `BasvuruSayfaTest` 9) ve 53/53 psql kısıt testi geçti.
- [x] 6. Otomatik round-robin fikstür: `RoundRobin` (circle/Berger, saf Java) + `FixtureService` + turnuva detayında "Fikstür" bölümü + `/turnuva/{id}/fikstur` (navbar'da Fikstür → `/fikstur`, varsayılan turnuva). Migration yok.
  - ONAYLANDI takımlardan TASLAK maçlar ve `round_no` üretilir; tek veya çift devre (2. yarı ev/deplasman ters). Tek devrede ev/deplasman farkı ≤ 1. Varsayılan sıra Türkçe alfabe; isteğe bağlı karıştırma seed ile (testte sabit seed).
  - Bay tablosu yok: `MatchRepository.bayGecenler` (turlar CROSS JOIN onaylı takımlar + NOT EXISTS maç; iptal maç bay sayılmaz).
  - Üretim önce `pg_advisory_xact_lock(4243, turnuvaId)` alır; maç sayısı ve onaylı takımlar bu kilitten sonra okunur. Maç varsa yalnızca "yeniden oluştur" ile ve PLANLANDI/OYNANDI maç yoksa devam edilir; TASLAK ve IPTAL maçların hepsi silinir. Formda başvuruların kapanacağına dair zorunlu onay kutusu var.
  - 207/207 JUnit testi (`RoundRobinTest` 54, `FixtureServiceTest` 14, `FiksturSayfaTest` 10) ve 53/53 psql testi geçti.
- [x] 11. Fikstür planlama: elle planlama (`PlanlamaController`, `MatchService.planla`), iptal, toplu otomatik planlama (`OtomatikPlanlayici` saf Java + `PlanlamaService`), fikstür sayfasında tur/durum filtresi ve ilerleme. V6 (SL006) ve V7 (`venue_sports`, SL007).
  - Otomatik planlama: turlar sırayla, her tur önceki turun son gününden sonraki ilk maç gününe; ilk uygun slot (saat, sonra saha); dolu slotlar (tüm turnuvalar) ve SL001 günleri atlanır. Sığmazsa hiçbir şey kaydedilmez.
  - Önizleme yalnızca okur; kayıt önizlenen atamaları (`macId|tarih|saat|sahaId`) 4243 kilidi altında `MatchService.planla` ile yeniden doğrular; biri geçmezse tamamı geri alınır ("Önizlemeden sonra fikstür değişti; önizlemeyi yenileyin.").
  - Test yardımcıları her maçı yeni bir tura yazar (SL006); test sahaları her spora uygundur (`venue_sports`).
  - 258/258 JUnit testi (`OtomatikPlanlayiciTest` 18, `PlanlamaServiceTest` 13, `PlanlamaSayfaTest` 12, ek SL006/SL007 testleri) ve 69/69 psql testi geçti.
- [x] 12. Maç sonucu ve oyuncu istatistiği girişi (16. adım bununla birleşti). İki alt adım; aradaki onay beklenir.
  - [x] 12a. Skor girişi: `MatchResultService` (`sonucGir`, `sonucDuzelt`), `MacController`, `/mac/{id}` ve `/mac/{id}/sonuc`, V8 (SL008 basketbolda beraberlik yok, SL009 voleybolda yalnızca 3-0/3-1/3-2 ve tersleri).
    - Sonuç yalnızca PLANLANDI maça girilir; INSERT ve OYNANDI geçişi tek transaction. Düzeltme yalnızca OYNANDI maçta. Tarihi gelmemiş maça sonuç girilmez (yalnızca serviste, `Clock` bean'i; testlerde `@Primary` sabit saat).
    - Maç satırı `MatchRepository.kilitliBul` (FOR UPDATE) ile kilitlenir; eşzamanlı ikinci giriş "yalnızca planlanmış maça" hatası alır.
    - 291/291 JUnit testi (`MatchResultServiceTest` 22, `MacSayfaTest` 9, `TriggerHataCevirisiTest` +2) ve 80/80 psql testi geçti.
  - [x] 12b. Oyuncu istatistikleri: aynı formda maç tarihindeki kadrolar (`joined_at <= tarih AND (left_at IS NULL OR left_at > tarih)`), oyuncu başına oynadı / gol-sayı / asist / puan (1–10, 0,5 adım; oynayana zorunlu).
    - Futbol ve basketbolda oyuncu toplamı takım skoruna eşit (voleybol muaf): V9'da DEFERRABLE constraint trigger (SL010) + serviste aynı kontrol + maç kilidi. Kendi kalesine gol kapsam dışı.
    - V9'da `rating * 2` tam sayı CHECK'i; seed puanları 0,5 adıma yuvarlanır (form trendleri korunur; dev DB sıfırlanır).
    - Skor ve istatistik tek transaction. Detayda "Gol: …" (basketbol/voleybolda "Sayı"), asistler ve en yüksek puanlı oyuncu. Seed maçının düzeltme formu değişiklik yapılmadan kaydedilebilmeli.
    - Düzeltmede eski istatistikler toplu JPQL DELETE ile silinir, yenileri eklenir (Hibernate flush'ta INSERT'i DELETE'ten önce yazar).
    - 306/306 JUnit testi (`MatchResultServiceTest` 31, `MacSayfaTest` 12, `TriggerHataCevirisiTest` 15) ve 89/89 psql testi geçti. Seed'deki 408 puanın 316'sı yuvarlandı; trendler korundu.
- [x] 13. G/B/M istatistikleri: `/istatistikler` (turnuva seçimli; takım detay sayfası 14. adıma kaldı). V10 VIEW `v_takim_mac_sonuclari`; puan tablosu da bu VIEW'u kullanıyor.
  - Takım tablosu (iç saha/deplasman O/G/B/M/AG/YG, genel G% ve ortalamalar; FILTER + NULLIF), form (ROW_NUMBER, son 5, en yeni sağda), seriler (gaps-and-islands: en uzun G, şu anki seri, yenilmezlik/galibiyetsizlik), turnuva özeti (RANK ile eşitlikte tüm maçlar), karşılaştırma (aynı spordaki tüm turnuvalar).
  - "Maçın oyuncusu" eşitliği: puan → gol → asist (RANK); tam eşitlikte hepsi.
  - 331/331 JUnit testi (`IstatistikServiceTest` 13, `IstatistikSayfaTest` 9, `MacSayfaTest` +3) ve 95/95 psql testi geçti.
- [x] 14. Takım ve oyuncu yönetimi: takım listeleme/düzenleme, oyuncu ekleme, aktif kadro görüntüleme. `TeamPlayerRepository` eklenir.
  - `/takimlar` ve `/oyuncular` ekranları. Liste tek native sorguyla (LEFT JOIN + COUNT DISTINCT FILTER) gelir; sezon toplamları ROLLUP ile spor türüne göre hesaplanır. Aynı ad ve aynı öğrenci no Türkçe kurallarla serviste yakalanır, formda Türkçe hata gösterilir (eskiden 500). Takım yalnızca maçı, başvurusu ve kadro kaydı yoksa silinir (CASCADE yüzünden kural serviste).
- [x] 15. Transfer ve kadro güncelleme: `TransferService`.
  - Eski kaydın `left_at` değeri D, yeni kaydın `joined_at` değeri D olur; ikisi tek transaction'da yapılır.
  - Forma numarası çakışması kontrol edilir. Ekran ve testler; eşzamanlı iki transferde `ux_team_players_active_player` korunur.
  - Oyuncu satırı FOR UPDATE ile kilitlenir. Eski kayıt flush edildikten sonra yeni kayıt eklenir. Transfer günü ve sonrasında eski takım adına istatistik varsa transfer engellenir; mesaj maçları sayar. Aynı ekranda kadroya ekleme ve kadrodan çıkarma da var.
  - 380/380 JUnit testi geçti (`TakimServiceTest` 11, `OyuncuServiceTest` 7, `TransferServiceTest` 13, `TakimSayfaTest` 8, `OyuncuSayfaTest` 10). Migration yok.
- [x] 16. 12. adımla birleştirildi (12b: oyuncu maç istatistiği girişi).
- [x] 17. Bireysel sıralamalar (native SQL): turnuva bazında gol/sayı kralı, asist ve ortalama performans puanı (minimum maç şartıyla). Ekran: `/turnuva/{id}/krallik`.
  - `IstatistikRepository.krallar`: oyuncu × takım CTE'si, string_agg ile tek satır (transferli oyuncu "Eski → Yeni"), UNION ALL ile üç RANK(). Ekran ayrı sayfa değil, `/turnuva/{id}/istatistikler` içindeki "Bireysel" bölümü (mini sparkline'lı).
- [x] 18. Saha yönetimi ve müsaitlik takvimi: saha CRUD. Takvim ekranı saha × gün × saat görünümünde, dolu ve boş slotları gösterir (native SQL, `generate_series`).
  - `Venue.sporlar` (`@ElementCollection`, venue_sports). Maçlı spor türü kaldırılamaz, maçlı saha silinemez. Izgaralar SQL'de: generate_series + CROSS JOIN + LEFT JOIN matches; Java yalnızca hücrelere dizer (`SahaService.diz`).
- [x] 19. Ekstra: oyuncu sayfasında performans puanı sparkline'ı (inline SVG). Veri maç tarihine göre sıralı, native SQL ile gelir.
  - `dto/Sparkline` (yalnızca geometri) + `fragments/sparkline.html` (inline SVG, nokta başına `<title>`, transfer dikey çizgisi). Form özeti SQL'de (`formOzeti`: ROW_NUMBER + AVG FILTER, trend eşiği ±0,5).
  - 415/415 JUnit testi geçti (`BireyselIstatistikTest` 11, `SparklineTest` 6, `SahaServiceTest` 10, `SahaSayfaTest` 6, +2 sayfa testi). Test profilinde Hikari havuzu 4 (çok context'li testlerde "too many clients" hatası).
- [x] 20. Giriş ve roller: Spring Security, `users` tablosu ve BCrypt.
  - ADMIN tüm yönetimi yapar; REFEREE yalnızca sonuç ve istatistik girer; giriş yapmamış kullanıcı yalnızca okur.
  - Turnuva oluşturma, düzenleme ve silme yalnızca ADMIN içindir (9. adımda bu ekranlar herkese açık bırakıldı).
  - Başvuru ekleme, onay, ret ve yeniden değerlendirme (`/turnuvalar/{id}/basvurular/…`) yalnızca ADMIN içindir (10. adımda herkese açık bırakıldı).
  - Fikstür oluşturma ve yeniden oluşturma (`POST /turnuvalar/{id}/fikstur`) yalnızca ADMIN içindir (6. adımda herkese açık bırakıldı).
  - Maç planlama, iptal ve otomatik planlama (`/turnuva/{id}/fikstur/mac/…`, `/turnuva/{id}/fikstur/otomatik…`) yalnızca ADMIN içindir (11. adımda herkese açık bırakıldı).
  - Maç sonucu ve oyuncu istatistiği girişi/düzeltmesi (`/mac/{id}/sonuc`) yalnızca ADMIN ve REFEREE içindir (12. adımda herkese açık bırakıldı).
  - İlk ADMIN, ortam değişkenindeki şifreyle oluşturulur; şifre dosyaya yazılmaz. Rol testleri yazılır.
  - Uygulandı: `GuvenlikAyarlari` (GET herkese açık; yönetim formları ve bütün POST'lar ADMIN; `/mac/*/sonuc` ADMIN+REFEREE; varsayılan kapalı), `KullaniciDetayServisi`, `KullaniciService`, `IlkYoneticiOlusturucu`, V11. CSRF açık. Navbar'da kullanıcı adı + rol rozeti açılır menüsü (Kullanıcılar, Çıkış); navbar 1200 px altında katlanır.
  - 486/486 JUnit testi geçti (415 eski + 71 yeni: `ErisimMatrisiTest` 62, `KullaniciServiceTest` 5, `KullaniciSayfaTest` 3, `HataSayfasiTest` +2; eski sayfa testleri kullanıcı ve CSRF ile güncellendi). psql 95/95.
- [x] 21. README ve rapor: `README.md` (özellikler, ekran görüntüleri `docs/img`, kurulum, roller), `docs/rapor.md` (gereksinim tablosu, Mermaid ER, 11 tablo gerekçesi, kısıtlar ve SL001–SL010, sorgular, eşzamanlılık, testler), `docs/sunum-hazirlik.md` (15 soru, 10 dakikalık demo).
  - Temizlik: `HELP.md`, ölü `findActivePlayersByTeamId`, kullanılmayan `menuYakinda` fragment'ı ve `.sl-rozet-yakinda` stili silindi. Mobil (375 px) 32 sayfa: taşma yok; takvimde saat sütunu sabit, kullanıcı listesinde rol/durum telefonda ad altında.
  - 486/486 JUnit ve 95/95 psql testi geçti. Etiket: `v1.0`.
- [x] v1.1 Futbol teması: `app.css` değişkenleri `--sl-koyu` (#0b3d2e), `--sl-ana` (#15803d), `--sl-vurgu` (#facc15), `--sl-skorbord` (#111827); Oswald + Inter. Ana sayfada hero (Unsplash fotoğrafı `static/img/stadyum.jpg` + mobilde `stadyum-mobil.jpg`, koyu yeşil katman; dosya yoksa CSS çim + SVG saha), "Sıradaki maç" ve "Son sonuçlar" (`StandingRepository.siradakiMac`, `sonSonuclar`), puan tablosunda form rozetleri. Yeni bileşenler `bilesenler.html`: `topIkonu`, `sahaCizgileri`, `skorbordKarti`, `formRozetleri`. Etiket: `v1.1`.
- [x] 22. Saha randevu sistemi (V12): giriş yapmış kullanıcı (ADMIN/REFEREE) takvimde boş saati bir saatliğine ayırır, hemen kesinleşir. Dolu saate (maç ya da aktif randevu) randevu verilmez; randevulu saate maç planlanmaz (servis + SL011/SL012 trigger'ları, saha kilidi 4244). `RandevuService`, `RandevuController`, `/sahalar/{id}/randevu`, `/randevular` (navbar kullanıcı menüsünde "Randevularım"; ADMIN herkesinkini görür ve iptal eder). Otomatik planlayıcı randevulu slotları atlar; randevusu olan saha silinemez. 508/508 JUnit (`RandevuServiceTest` 10, `RandevuSayfaTest` 5, `PlanlamaServiceTest` +1, `ErisimMatrisiTest` +4) ve 109/109 psql testi geçti.
- [x] 23. Öğrenci hesabı ve onaylı randevu (V13): öğrenci `/kayit` ile kaydolur (STUDENT). Yönetici randevusu hemen AKTIF; hakem ve öğrenci isteği BEKLEMEDE, slotu doldurmaz. Yönetici Randevularım'daki "Onay bekleyen istekler" bölümünden onaylar (aynı saatin diğer istekleri otomatik reddedilir) ya da gerekçeyle reddeder; navbar'da bekleyen sayısı rozeti.
- [x] 24. Öğrenciyi oyuncuya bağlama (V14): kayıtta ya da Profilim'de öğrenci numarası; yönetici Kullanıcılar'da onaylar. `/profilim`: takım, kadro, son maçlar, form grafiği ve kendi istatistikleri (oyuncu/takım detayındaki kartlar `th:fragment`). Kadroda "Öğrenci hesabı" rozeti. Öğrenci girişten sonra doğrudan Profilim'e gider; üstte takımın sıradaki 3 maçı ("Sıradaki maçlarım"), navbar'da "Takımım".
