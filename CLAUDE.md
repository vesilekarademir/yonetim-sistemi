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
- Spring Boot 4.0.8: `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-thymeleaf`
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
Tablolar: `users`, `teams`, `players`, `team_players`, `tournaments`, `tournament_teams`, `matches`, `match_results`, `venues`, `player_match_stats`

Migration'lar:
- `V1__init.sql`: temel şema
- `V2__schema_completion.sql`: transfer geçmişi, turnuva başvurusu, maç planlama, saha slotu, oyuncu istatistikleri
- `V3__same_day_trigger.sql`: iş kuralı trigger'ları

Önemli şema kuralları:
- **Maç durumları** (`MatchStatus` enum'u): `TASLAK`, `PLANLANDI`, `OYNANDI`, `IPTAL`. Fikstür önce TASLAK olarak oluşturulur; saha, tarih ve saat sonradan atanır. TASLAK veya IPTAL olmayan bir maçta saha, tarih ve saat zorunludur (`ck_matches_scheduling`). Her maçın bir `round_no` (hafta/tur) değeri vardır.
- **Saha müsaitliği:** Aynı saha, aynı tarih ve saatte iptal edilmemiş tek maç alabilir (`ux_matches_venue_slot`, tam slot eşitliği).
- **Kadro:** Aktif kayıt `left_at IS NULL` olan kayıttır. Bir oyuncunun tek aktif kaydı olabilir. `left_at` ayrılış günüdür ve o gün oyuncu artık takımda sayılmaz. Transfer şöyle yapılır: eski kaydın `left_at` değeri D olur, yeni kaydın `joined_at` değeri D olur.
- **Turnuva başvurusu** (`RegistrationStatus` enum'u): `BEKLEMEDE`, `ONAYLANDI`, `REDDEDILDI`. Bir takım bir turnuvaya bir kez başvurabilir.
- `player_match_stats.goals` futbolda gol, basketbol ve voleybolda sayı anlamına gelir. `rating` 1–10 arasıdır (NUMERIC(3,1) → `BigDecimal`).
- **Trigger hata kodları** (servis bu kodları yakalayıp Türkçe mesaja çevirir):
  - `SL001`: Takım aynı turnuvada aynı gün ikinci maça çıkıyor. TASLAK maçlar tarih atandıkları anda kontrol edilir; tarihsiz ve IPTAL maçlar kontrol dışıdır.
  - `SL002`: İstatistik satırındaki takım o maçta oynamıyor.
  - `SL003`: Oyuncu maç tarihinde o takımın kadrosunda değil ya da maçın tarihi yok.
- Turnuvada ONAYLANDI olma şartı ve maç tarihinin turnuva tarih aralığında olması **DB'de değil, serviste** kontrol edilir (yol haritası 5. adım).
- Şema ve trigger testleri: `src/test/resources/sql/sema_kisit_testleri.sql`. Tek transaction içinde çalışır ve `ROLLBACK` ile biter. Çalıştırma: `psql … -q -f src/test/resources/sql/sema_kisit_testleri.sql`.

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
- Arayüz metinleri Türkçe yazılır; Thymeleaf + Bootstrap 5 kullanılır.
- Her değişiklik küçük adımlarla yapılır. Büyük değişikliklerden önce plan sunulur ve her adım için ayrı onay alınır. Veri silen işlemlerden (DROP/TRUNCATE/DELETE) önce ayrıca onay istenir.
- Şifre veya gizli bilgi hiçbir dosyaya yazılmaz. Veritabanı şifresi `DB_PASSWORD` ortam değişkeninden okunur.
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
- Şema V1–V3 migration'larıyla kuruluyor. Kısıtlar isimlendirilmiş (`pk_`, `fk_`, `uq_`, `ux_`, `ck_`, `ix_`).
  - `tournaments.sport_type` değerleri büyük harfli kodlardır: `FUTBOL`, `BASKETBOL`, `VOLEYBOL`.
  - Takım ve saha adları tekildir.
- Puan tablosu hâlâ `StandingService` içinde Java döngüsüyle hesaplanıyor (6. adımda native SQL'e taşınacak).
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
- [ ] 5. `MatchService`:
  - Aynı gün kontrolü: `existsByTeamAndMatchDate` sorgusuna turnuva filtresi eklenir; SL001/SL002/SL003 hataları Türkçe mesaja çevrilir.
  - Serviste kontrol edilecek kurallar: takımın turnuvada ONAYLANDI olması ve maç tarihinin turnuva tarih aralığında olması.
  - JUnit testleri `spor_ligi_test` veritabanında: commit edilen eşzamanlı INSERT ve UPDATE ile birlikte.
- [ ] 6. Turnuva bazlı, native SQL ile hesaplanan puan tablosu (`/turnuva/{id}/puan-durumu`)
