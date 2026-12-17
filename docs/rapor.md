# Amatör Spor Ligi Yönetim Sistemi — Proje Raporu

"Web Veritabanı Uygulamaları" dersi · Java 17, Spring Boot 4, PostgreSQL 17, Thymeleaf

Bu rapor, geliştirme sırasında her adımda tutulan [rapor-notlari.md](rapor-notlari.md) dosyasının düzenlenmiş hâlidir. Adım adım kararlar, sorguların satır satır açıklamaları ve ara test sonuçları o dosyadadır.

## İçindekiler
1. [Giriş](#1-giriş)
2. [Gereksinim karşılama tablosu](#2-gereksinim-karşılama-tablosu)
3. [ER diyagramı](#3-er-diyagramı)
4. [Neden 8 yerine 12 tablo](#4-neden-8-yerine-12-tablo)
5. [Kısıtlar ve trigger'lar](#5-kısıtlar-ve-triggerlar)
6. [Önemli SQL sorguları](#6-önemli-sql-sorguları)
7. [Eşzamanlılık](#7-eşzamanlılık)
8. [Test özeti](#8-test-özeti)
9. [Kapsam dışı](#9-kapsam-dışı)
10. [Sonuç](#10-sonuç)

---

## 1. Giriş

Uygulama, üniversite içi futbol, basketbol ve voleybol turnuvalarını baştan sona yönetir:
- Turnuva açılır, takımlar başvurur ve yönetici başvuruları onaylar.
- Onaylı takımlardan round-robin fikstür üretilir. Maçlara saha, tarih ve saat elle ya da otomatik atanır.
- Hakem maç sonucunu ve oyuncu istatistiklerini (gol/sayı, asist, performans puanı) girer.
- Puan durumu, G/B/M istatistikleri, seriler, krallar ve oyuncu form grafiği bu verilerden SQL ile hesaplanır.

**Temel tasarım ilkeleri:**
- **Veri kuralları veritabanında.** Önemli iş kuralları hem serviste (kullanıcıya erken ve anlaşılır Türkçe mesaj için) hem de PostgreSQL'de (CHECK, UNIQUE, kısmi indeks, trigger) uygulanır. Servis atlansa ya da iki işlem aynı anda gelse bile veri tutarlı kalır. DB hataları `DbErrorTranslator` ile kısıt adına göre Türkçe mesaja çevrilir.
- **Hesaplamalar SQL'de.** Puan tablosu ve bütün istatistikler native SQL ile JOIN, GROUP BY ve pencere fonksiyonlarıyla hesaplanır. Java tarafında toplama yapılmaz; Java yalnızca satırları ekrana dizer.
- **Şema sürümlü.** Şema yalnızca Flyway migration'larıyla (V1–V11) kurulur. Hibernate yalnızca doğrular (`ddl-auto=validate`). Uygulanmış migration düzenlenmez.
- **Gerçek veritabanında test.** Testler H2 ile değil, gerçek PostgreSQL'de (`spor_ligi_test`) çalışır; trigger ve eşzamanlılık davranışı da böylece test edilir.

**Katmanlar:** `entity` (JPA) → `repository` (Spring Data, native SQL) → `service` (iş kuralları, transaction) → `controller` (Thymeleaf, Türkçe URL'ler). Arayüz ortak bir layout ve `app.css` bileşenleriyle yazıldı; 375 px mobil genişlikte bütün sayfalar kontrol edildi.

**Tasarım (v1.1, futbol teması).** Koyu çim yeşili (`#0b3d2e`) navbar, footer ve tablo başlıkları; saha yeşili (`#15803d`) düğmeler; sarı kart sarısı (`#facc15`) aktif menü çizgisi, skorlar ve puan sütunu; skorbord koyusu (`#111827`) skor kutuları. Başlıklarda Oswald, gövdede Inter. Ana sayfanın üstünde CSS çim şeritleri ve SVG saha çizgilerinden oluşan bir hero alanı, altında "Sıradaki maç" ve skorbord tarzı "Son sonuçlar" kartları var. Puan tablosunda son 5 maç form rozetleri gösterilir. Logo projeye özel çizilmiş bir top ikonudur; gerçek bir kulüp veya lig tasarımı kullanılmadı. Renkler WCAG AA metin kontrastını karşılar.

---

## 2. Gereksinim karşılama tablosu

Proje tanımındaki ([proje-tanimi.md](proje-tanimi.md)) her madde:

| Tanımdaki madde | Tablolar | Sorgu / DB nesnesi | Ekran |
|---|---|---|---|
| Turnuva oluşturma ve takımların başvuru/kayıt işlemleri | `tournaments`, `tournament_teams` | `turnuvaListesi` (LEFT JOIN + `COUNT DISTINCT FILTER`), `basvuruOzeti` (`GROUPING SETS`); `trg_tournament_teams_rules` (SL004, SL005), `uq_tournament_teams`, `ux_tournaments_name` | `/turnuvalar`, `/turnuvalar/yeni`, `/turnuvalar/{id}` |
| Fikstür oluşturma; maçlara saha ve tarih ataması | `matches`, `venues`, `venue_sports` | `RoundRobin` (circle yöntemi), `bayGecenler` (CROSS JOIN + NOT EXISTS); `ck_matches_scheduling`, `ux_matches_venue_slot`, SL006, SL007 | `/turnuva/{id}/fikstur`, `…/mac/{id}/planla`, `…/fikstur/otomatik` |
| Maç sonucu girişi ve puan durumunun otomatik hesaplanması | `match_results`, `player_match_stats` | `StandingRepository.puanDurumu` (VIEW + LEFT JOIN + GROUP BY + CASE puan kuralı); SL008, SL009, SL010; ana sayfada `siradakiMac`, `sonSonuclar` (JOIN + ORDER BY + LIMIT) ve puan tablosunda `formlar` (ROW_NUMBER + string_agg) | `/mac/{id}/sonuc`, `/`, `/turnuva/{id}/puan-durumu` |
| JOIN ve aggregate sorgularla G/B/M istatistikleri | `matches`, `match_results` | `v_takim_mac_sonuclari` VIEW; `IstatistikRepository` (FILTER, NULLIF, ROW_NUMBER, RANK, gaps-and-islands) | `/turnuva/{id}/istatistikler` |
| Bir takımın aynı gün iki maçının olmamasını denetleyen kısıt | `matches` | `trg_matches_same_day` (SL001) + advisory lock 4242; serviste `existsByTeamAndMatchDate` | planlama ekranları (Türkçe hata) |
| Oyuncu transferi ve kadro güncelleme | `team_players`, `players` | `ux_team_players_active_player`, `ux_team_players_active_jersey`, `ck_team_players_period`; `TransferService` (FOR UPDATE kilidi) | `/oyuncular/{id}`, `/takimlar/{id}` |
| Gol/sayı kralı gibi bireysel istatistik sıralamaları | `player_match_stats`, `team_players` | `IstatistikRepository.krallar` (CTE + `string_agg` + `UNION ALL` ile üç `RANK()`) | `/turnuva/{id}/istatistikler#bireysel` |
| Saha (venue) müsaitlik takviminin yönetilmesi; saha randevusu | `venues`, `venue_sports`, `matches`, `venue_reservations` | `generate_series` × saat dilimleri + LEFT JOIN matches + LEFT JOIN venue_reservations; `ux_matches_venue_slot`, `ux_venue_reservations_slot`, SL011, SL012 | `/sahalar`, `/sahalar/{id}/takvim`, `/sahalar/takvim`, `/sahalar/{id}/randevu`, `/randevular` |
| **Ekstra:** performans puanı ve form grafiği (sparkline) | `player_match_stats` | `formNoktalari`, `formOzeti` (ROW_NUMBER + `AVG FILTER`); `ck_player_match_stats_rating_step` | `/oyuncular/{id}` (inline SVG) |
| Şema ipucu: `users` tablosu | `users` | BCrypt, `ux_users_username_lower`, `ck_users_role` | `/giris`, `/kullanicilar` (ADMIN, REFEREE rolleri) |
| İlişkiler: Tournament 1:N Match, Team N:N Player, Team 1:N Match (iki FK), Venue 1:N Match | hepsi | `fk_matches_tournament`, `team_players`, `fk_matches_home_team` / `fk_matches_away_team`, `fk_matches_venue` | — |

---

## 3. ER diyagramı

12 tablo. `v_takim_mac_sonuclari` bir VIEW olduğu için diyagramda yok.

```mermaid
erDiagram
    users {
        bigint id PK
        varchar username UK "3-50, lower() tekil"
        varchar password "BCrypt"
        varchar role "ADMIN | REFEREE | STUDENT"
        boolean active
        timestamp created_at
        bigint player_id FK
        varchar player_link_status "BEKLEMEDE | ONAYLANDI | REDDEDILDI"
    }
    teams {
        bigint id PK
        varchar name UK
        varchar faculty_or_city
    }
    players {
        bigint id PK
        varchar first_name
        varchar last_name
        varchar student_number UK
    }
    team_players {
        bigint id PK
        bigint team_id FK
        bigint player_id FK
        int jersey_number "0-99"
        date joined_at
        date left_at "NULL = aktif"
    }
    tournaments {
        bigint id PK
        varchar name UK "lower() tekil"
        varchar sport_type "FUTBOL | BASKETBOL | VOLEYBOL"
        date start_date
        date end_date
    }
    tournament_teams {
        bigint id PK
        bigint tournament_id FK
        bigint team_id FK
        varchar status "BEKLEMEDE | ONAYLANDI | REDDEDILDI"
        timestamp applied_at
        timestamp reviewed_at
        varchar review_note
    }
    venues {
        bigint id PK
        varchar name UK
        varchar campus_location
        int capacity
    }
    venue_sports {
        bigint venue_id PK,FK
        varchar sport_type PK
    }
    matches {
        bigint id PK
        bigint tournament_id FK
        bigint home_team_id FK
        bigint away_team_id FK
        bigint venue_id FK "TASLAK'ta NULL"
        date match_date
        time match_time
        int round_no
        varchar status "TASLAK | PLANLANDI | OYNANDI | IPTAL"
    }
    match_results {
        bigint id PK
        bigint match_id FK,UK
        int home_score
        int away_score
    }
    player_match_stats {
        bigint id PK
        bigint match_id FK
        bigint player_id FK
        bigint team_id FK
        int goals "gol veya sayı"
        int assists
        numeric rating "1-10, 0,5 adım"
    }
    venue_reservations {
        bigint id PK
        bigint venue_id FK
        date reservation_date
        time start_time "tam saat 09-21"
        varchar purpose
        bigint user_id FK
        varchar status "BEKLEMEDE | AKTIF | REDDEDILDI | IPTAL"
        timestamp reviewed_at
        bigint reviewed_by FK
        varchar review_note
        timestamp created_at
        timestamp cancelled_at
    }

    tournaments ||--o{ matches : "1:N"
    tournaments ||--o{ tournament_teams : "başvurular"
    teams ||--o{ tournament_teams : "başvurur"
    teams ||--o{ team_players : "kadro"
    players ||--o{ team_players : "takım geçmişi"
    teams ||--o{ matches : "ev sahibi"
    teams ||--o{ matches : "deplasman"
    venues ||--o{ matches : "1:N"
    venues ||--o{ venue_sports : "uygun sporlar"
    matches ||--o| match_results : "sonuç"
    matches ||--o{ player_match_stats : "istatistikler"
    players ||--o{ player_match_stats : "oynar"
    teams ||--o{ player_match_stats : "adına"
    venues ||--o{ venue_reservations : "randevular"
    users ||--o{ venue_reservations : "alır"
    players |o--o{ users : "öğrenci hesabı"
```

---

## 4. Neden 8 yerine 12 tablo

Proje tanımı "yaklaşık 8 tablo" öneriyor: `users`, `teams`, `players`, `team_players`, `tournaments`, `matches`, `match_results`, `venues`. Şemada bunlara ek dört tablo var. İlk üçü bir N:N ilişkiyi ya da çok değerli bir özelliği taşır; 8 tabloya ancak normal formu bozarak sığarlardı. Dördüncüsü (`venue_reservations`) sonradan eklenen saha randevusu özelliğinin kendi varlığıdır.

- **`tournament_teams` (takım × turnuva).** Tanımdaki "turnuvaya başvuru/kayıt" bir N:N ilişkidir: bir takım birçok turnuvaya katılır, bir turnuvada birçok takım vardır. Başvurunun durumu, karar zamanı ve ret gerekçesi ne takıma ne turnuvaya aittir; ilişkinin kendi özellikleridir. `uq_tournament_teams` aynı başvurunun iki kez yapılmasını engeller. Puan tablosu da bu tablodaki ONAYLANDI takımlardan başlar; böylece henüz maç oynamamış takım 0'larla görünür.
- **`player_match_stats` (oyuncu × maç).** Gol kralı ve form grafiği maç başına oyuncu verisi ister. `match_results` yalnızca takım skorunu tutar. Gol, asist ve performans puanı oyuncu ile maç arasındaki N:N ilişkinin özellikleridir.
- **`venue_sports` (saha × spor türü).** Bir saha birden çok spora uygun olabilir (Kapalı Spor Salonu: basketbol + voleybol). `venues` tablosunda virgüllü bir sütun 1NF'i bozardı. Ayrı tablo, saha-spor uyumunun trigger'la (SL007) denetlenmesini ve JOIN ile sorgulanmasını sağlar.
- **`venue_reservations` (saha randevusu, 22. adım).** Maç dışı kullanım (antrenman vb.) için bir sahanın bir saatlik dilimi bir kullanıcı adına ayrılır. Maç değildir: takımı, turnuvası, sonucu yoktur; bu yüzden `matches` tablosuna sahte bir durumla eklenmedi. İptal edilen randevu silinmez (IPTAL + iptal zamanı), geçmiş korunur. 23. adımda öğrenci (STUDENT) ve hakem istekleri `BEKLEMEDE` olarak eklenir ve yalnızca yönetici onayıyla (`AKTIF`) slotu doldurur; istek ayrı bir tablo değil, aynı satırın durumudur.

**Tablosu olmayanlar.** Tur, `matches.round_no` sütunudur; turun tarihleri maçlardan GROUP BY ile türetilir. Bay geçen takım, turun maçlarında yer almayan onaylı takımdır (`bayGecenler`). Puan durumu da hiçbir tabloda saklanmaz; her istekte hesaplanır. Türetilebilen veriyi ayrıca saklamak tutarsızlık riski doğururdu (ör. sonuç düzeltilince puan tablosu eski kalırdı).

**Normalizasyon.** Tablolar 3NF'tedir:
- Her tablonun tek bir anahtarı vardır; anahtar olmayan sütunlar yalnızca anahtara bağlıdır.
- Takım adı, spor türü gibi bilgiler tek yerde durur ve JOIN ile alınır. VIEW bile takım adını kopyalamaz.
- Bilinçli tek tekrar: `player_match_stats.team_id`. Oyuncunun o maçta hangi takım adına oynadığı kadro geçmişinden türetilebilir, ama transfer edilen oyuncunun eski maçlarını doğru takıma bağlamak için saklanır. Tutarlılığı SL002 ve SL003 trigger'larıyla denetlenir.

---

## 5. Kısıtlar ve trigger'lar

Bütün kısıtlar adlandırılmıştır (`pk_`, `fk_`, `uq_`, `ux_`, `ck_`). Bu sayede `DbErrorTranslator` hatanın hangi kuraldan geldiğini adından anlayıp Türkçe mesaj gösterir.

### 5.1 CHECK kısıtları

| Kısıt | Tablo | Kural |
|---|---|---|
| `ck_users_role` | users | Rol `ADMIN`, `REFEREE` ya da `STUDENT` (V13) |
| `ck_users_player_link`, `ck_users_player_student`, `ck_users_player_link_status` | users | Oyuncu bağlantısı ile durumu birlikte; yalnızca öğrenci hesabı; durum BEKLEMEDE/ONAYLANDI/REDDEDILDI (V14) |
| `ck_users_username` | users | Kullanıcı adı 3–50 karakter, `[A-Za-z0-9._-]` |
| `ck_team_players_jersey` | team_players | Forma numarası 0–99 |
| `ck_team_players_period` | team_players | `left_at` boş ya da `joined_at`'ten sonra/aynı gün |
| `ck_venues_capacity` | venues | Kapasite > 0 |
| `ck_tournaments_sport_type` | tournaments | `FUTBOL`, `BASKETBOL`, `VOLEYBOL` |
| `ck_tournaments_dates` | tournaments | Bitiş tarihi başlangıçtan önce olamaz |
| `ck_matches_teams_differ` | matches | Takım kendisiyle oynayamaz |
| `ck_matches_status` | matches | `TASLAK`, `PLANLANDI`, `OYNANDI`, `IPTAL` |
| `ck_matches_scheduling` | matches | TASLAK veya IPTAL değilse saha, tarih ve saat zorunlu |
| `ck_matches_round_no` | matches | Tur numarası > 0 |
| `ck_match_results_scores` | match_results | Skorlar negatif olamaz |
| `ck_tournament_teams_status` | tournament_teams | `BEKLEMEDE`, `ONAYLANDI`, `REDDEDILDI` |
| `ck_tournament_teams_review` | tournament_teams | Bekleyen başvuruda karar zamanı yok; gerekçe yalnızca reddedilende |
| `ck_player_match_stats_goals` / `_assists` | player_match_stats | Negatif olamaz |
| `ck_player_match_stats_rating` | player_match_stats | Puan 1–10 |
| `ck_player_match_stats_rating_step` | player_match_stats | Puan 0,5 adımlı (`rating * 2` tam sayı) |
| `ck_venue_sports_sport_type` | venue_sports | Üç spor türünden biri |
| `ck_venue_reservations_status` | venue_reservations | `AKTIF` veya `IPTAL` |
| `ck_venue_reservations_hour` | venue_reservations | Başlangıç tam saat ve 09:00–21:00 arası (takvim dilimleri) |
| `ck_venue_reservations_purpose` | venue_reservations | Açıklama (kırpılmış) 3–100 karakter |
| `ck_venue_reservations_cancel` | venue_reservations | İptal zamanı yalnızca ve her zaman IPTAL randevuda dolu |
| `ck_venue_reservations_review` | venue_reservations | Ret gerekçesi yalnızca reddedilen istekte; bekleyen istekte karar zamanı yok (V13) |

### 5.2 UNIQUE kısıtları ve tekil indeksler

| Kısıt | Kural |
|---|---|
| `uq_users_username`, `ux_users_username_lower` | Kullanıcı adı tekil; büyük-küçük harf farkı gözetilmez |
| `uq_teams_name` | Takım adı tekil |
| `uq_players_student_number` | Öğrenci numarası tekil |
| `uq_venues_name` | Saha adı tekil |
| `ux_tournaments_name` | Turnuva adı tekil (`lower(name)` üzerinde) |
| `uq_tournament_teams` | Bir takım bir turnuvaya bir kez başvurur |
| `uq_match_results_match` | Bir maçın tek sonucu olur (1:0..1) |
| `uq_player_match_stats` | Bir oyuncunun bir maçta tek istatistik satırı olur |
| `ux_team_players_active_player` | Kısmi indeks (`WHERE left_at IS NULL`): oyuncunun tek aktif takımı olur |
| `ux_team_players_active_jersey` | Kısmi indeks: aktif kadroda forma numarası takım içinde tekil |
| `ux_matches_venue_slot` | Kısmi indeks (`WHERE status <> 'IPTAL'`): aynı saha, tarih ve saatte tek maç |
| `ux_venue_reservations_slot` | Kısmi indeks (`WHERE status = 'AKTIF'`): aynı saha, tarih ve saatte tek aktif randevu |
| `ux_venue_reservations_pending_user` | Kısmi indeks (`WHERE status = 'BEKLEMEDE'`): bir kullanıcı aynı saate tek bekleyen istek gönderir (V13) |
| `ux_users_player_approved` | Kısmi indeks (`WHERE player_link_status = 'ONAYLANDI'`): bir oyuncunun tek onaylı öğrenci hesabı olur (V14) |

Kısmi indeks, kuralın yalnızca ilgili satırlara uygulanmasını sağlar: oyuncunun geçmiş kadro kayıtları ya da iptal edilmiş maçlar tekilliği bozmaz.

**Yabancı anahtarlar:** Bütün ilişkiler FK'dir. `team_players`, `match_results`, `player_match_stats`, `venue_sports` ve `tournament_teams` ana kayıtla birlikte silinir (`ON DELETE CASCADE`). Turnuva, takım ve saha silme kuralları bu yüzden serviste de denetlenir: maçı veya başvurusu olan kayıt silinmez, başvurular sessizce kaybolmaz.

### 5.3 Trigger'lar (SL001–SL012)

| Kod | Trigger | Migration | Ne yapar |
|---|---|---|---|
| SL001 | `trg_matches_same_day` | V3 | Takım aynı turnuvada aynı gün ikinci maça çıkamaz (ev/deplasman fark etmez). INSERT ve UPDATE'te; tarihsiz ve IPTAL maçlar kontrol dışı. |
| SL002 | `trg_player_match_stats_check` | V3 | İstatistik satırındaki takım o maçta oynamıyorsa reddeder. |
| SL003 | `trg_player_match_stats_check` | V3 | Oyuncu maç tarihinde o takımın kadrosunda değilse (ya da maçın tarihi yoksa) reddeder. |
| SL004 | `trg_tournament_teams_rules` | V5 | Fikstürü oluşmuş (iptal edilmemiş maçı olan) turnuvada yeni başvuru ve durum değişikliği yok. |
| SL005 | `trg_tournament_teams_rules` | V5 | Başvuru durumu yalnızca izinli geçişlerle değişir: BEKLEMEDE→ONAYLANDI/REDDEDILDI, ONAYLANDI→REDDEDILDI, REDDEDILDI→BEKLEMEDE. |
| SL006 | `trg_matches_same_round` | V6 | Takım aynı turnuvanın aynı turunda iptal edilmemiş ikinci maça çıkamaz (TASLAK dahil). |
| SL007 | `trg_matches_venue_sport` | V7 | Maçın sahası turnuvanın spor türüne uygun olmalı (`venue_sports`). |
| SL008 | `trg_match_results_rules` | V8 | Basketbol maçı berabere bitemez. |
| SL009 | `trg_match_results_rules` | V8 | Voleybol skoru set sayısıdır: yalnızca 3-0, 3-1, 3-2 ve tersleri. |
| SL010 | `trg_player_match_stats_tutarlilik`, `trg_match_results_tutarlilik` | V9 | Futbol ve basketbolda oyuncu gol/sayı toplamı takım skoruna eşit olmalı. |
| SL011 | `trg_venue_reservations_slot` | V12 | Aktif randevu, iptal edilmemiş bir maçın saat dilimine yazılamaz (14:30 maçı 14:00 dilimini doldurur). |
| SL012 | `trg_matches_reservation` | V12 | İptal edilmemiş maç, aktif randevulu dilime planlanamaz (INSERT ve saha/tarih/saat/durum UPDATE'i). |

**Neden CHECK değil trigger?** CHECK yalnızca aynı satıra bakabilir; UNIQUE ve EXCLUDE ise aynı sütunu satırlar arasında karşılaştırır. SL001'de bir maçın `home_team_id`'si başka bir maçın `away_team_id`'siyle karşılaştırılmalıdır. SL002–SL010 de başka tablolara (kadro, turnuvanın spor türü, saha sporları, skor) bakar. Bu kurallar ancak trigger ile yazılabilir.

**DEFERRABLE constraint trigger (SL010).** Skor ve oyuncu istatistikleri aynı formdan, aynı transaction'da, birden çok INSERT ile yazılır. Kontrol her satırdan sonra çalışsaydı ilk oyuncu satırı eklendiğinde toplam henüz skora eşit olmayacağı için hata verirdi. `DEFERRABLE INITIALLY DEFERRED` trigger kontrolü commit anına erteler; o anda bütün satırlar yazılmıştır. Servis, hatayı yakalayıp Türkçeye çevirebilmek için yazımdan sonra `SET CONSTRAINTS … IMMEDIATE` çalıştırır. Voleybol muaftır: skor set sayısıdır, oyuncu sayılarıyla karşılaştırılamaz.

**Yalnızca serviste olan kurallar (bilinçli):**
- Takımın turnuvada ONAYLANDI olması ve maç tarihinin turnuva aralığında olması (iş akışına bağlı, birden çok tabloya bakar).
- Tamamlanmış turnuvaya başvuru yok ve tarihi gelmemiş maça sonuç girilmez. Bu kurallar bugünün tarihine bağlıdır; DB'de olsalardı aynı satır bir gün geçerli, ertesi gün geçersiz olurdu.
- Silme engelleri (CASCADE nedeniyle).

---

## 6. Önemli SQL sorguları

Hepsi native SQL'dir ve repository sınıflarında durur. Satır satır açıklamalar `rapor-notlari.md` dosyasındadır.

### 6.1 VIEW: `v_takim_mac_sonuclari` (V10)
Her OYNANDI maçı iki satıra çevirir: ev sahibinin ve deplasmanın gözünden (`team_id`, `rakip_id`, `atilan`, `yenilen`, `sonuc` = G/B/M).

```sql
CREATE VIEW v_takim_mac_sonuclari AS
SELECT m.tournament_id, m.id AS match_id, m.match_date, m.match_time, m.round_no,
       m.home_team_id AS team_id, m.away_team_id AS rakip_id, TRUE AS ev_sahibi,
       r.home_score AS atilan, r.away_score AS yenilen,
       CASE WHEN r.home_score > r.away_score THEN 'G'
            WHEN r.home_score = r.away_score THEN 'B' ELSE 'M' END AS sonuc
  FROM matches m JOIN match_results r ON r.match_id = m.id
 WHERE m.status = 'OYNANDI'
UNION ALL
SELECT …  -- aynı maçlar deplasman gözünden (takımlar ve skorlar ters)
```

- Puan tablosu ve bütün istatistik sorguları bu satırları kullanır. "Hangi maçlar sayılır" kuralı tek yerde durur.
- `UNION ALL` kullanıldı: `UNION` aynı görünen iki satırı (ör. iki ayrı 1-0 galibiyet) tek satıra indirirdi.
- VIEW veri saklamaz; her sorguda yeniden hesaplanır ve bayatlamaz.

### 6.2 Puan tablosu: `StandingRepository.puanDurumu`
```sql
SELECT t.id AS "teamId", t.name AS "teamName", t.faculty_or_city AS "facultyOrCity",
       COUNT(s.team_id)                               AS "played",
       SUM(CASE WHEN s.sonuc = 'G' THEN 1 ELSE 0 END) AS "won",    -- "drawn", "lost" aynı kalıpla
       COALESCE(SUM(s.atilan), 0)                     AS "goalsFor",
       COALESCE(SUM(s.yenilen), 0)                    AS "goalsAgainst",
       COALESCE(SUM(s.atilan - s.yenilen), 0)         AS "goalDifference",
       SUM(CASE
             WHEN s.sonuc = 'G' THEN CASE tr.sport_type WHEN 'BASKETBOL' THEN 2 ELSE 3 END
             WHEN s.sonuc = 'B' THEN CASE tr.sport_type WHEN 'FUTBOL'    THEN 1 ELSE 0 END
             WHEN s.sonuc = 'M' THEN CASE tr.sport_type WHEN 'BASKETBOL' THEN 1 ELSE 0 END
             ELSE 0   -- hiç maçı olmayan takımın LEFT JOIN satırı (s.* NULL)
           END)                                       AS "points"
  FROM tournament_teams tt
  JOIN tournaments tr ON tr.id = tt.tournament_id
  JOIN teams t        ON t.id  = tt.team_id
  LEFT JOIN v_takim_mac_sonuclari s
         ON s.team_id = tt.team_id
        AND s.tournament_id = tt.tournament_id
 WHERE tt.tournament_id = :turnuvaId
   AND tt.status = 'ONAYLANDI'
 GROUP BY t.id, t.name, t.faculty_or_city
 ORDER BY "points" DESC, "goalDifference" DESC, "goalsFor" DESC,
          t.name COLLATE "tr-TR-x-icu"
```
- Sorgu, onaylı takımlardan başlayan bir **LEFT JOIN** ile kurulur; maç oynamamış takım 0'larla görünür. `COUNT(s.team_id)` NULL'u saymaz.
- Turnuva koşulu LEFT JOIN'in ON kısmındadır; WHERE'de olsaydı maçsız takımın NULL satırı elenirdi.
- Puan kuralı (futbol 3/1/0, basketbol 2/1, voleybol 3/0) sorgunun içindeki iç içe CASE'tedir.
- Takım adı Türkçe alfabeyle sıralanır (ICU collation).

### 6.3 Seriler: gaps-and-islands (`IstatistikRepository`)
Bir takımın tarih sıralı sonuç dizisindeki (G G B G G G M) ardışık aynı sonuçlardan oluşan "adaları" bulur:
```sql
WITH sirali AS (
  SELECT team_id, sonuc,
         ROW_NUMBER() OVER (PARTITION BY team_id ORDER BY match_date, match_time, match_id) AS rn_tumu,
         ROW_NUMBER() OVER (PARTITION BY team_id, sonuc ORDER BY match_date, match_time, match_id) AS rn_sonuc
    FROM v_takim_mac_sonuclari WHERE tournament_id = :turnuvaId),
sonuc_adalari AS (
  SELECT team_id, sonuc, COUNT(*) AS uzunluk, MAX(rn_tumu) AS bitis
    FROM sirali GROUP BY team_id, sonuc, rn_tumu - rn_sonuc)
…
```
- Ardışık aynı sonuçlarda iki numara birlikte artar ve farkları sabit kalır. Araya başka bir sonuç girince fark değişir. `(takım, sonuç, fark)` bir adadır.
- En uzun galibiyet serisi = `MAX(uzunluk)`. Şu anki seri, bitişi son maça eşit olan adadır.
- Aynı yöntem ikili gruplarla (`sonuc <> 'M'`, `sonuc <> 'G'`) yenilmezlik ve galibiyetsizlik serilerini verir.

### 6.4 Form, takım tablosu, turnuva özeti
- **Takım tablosu:** `COUNT(s.match_id) FILTER (WHERE ev_sahibi AND sonuc = 'G')` ile iç saha ve deplasman ayrımı. Yüzdeler `ROUND(… / NULLIF(COUNT(…), 0), 1)` ile; `NULLIF` sıfıra bölmeyi önler.
- **Son 5 maç formu:** `ROW_NUMBER() OVER (PARTITION BY team_id ORDER BY match_date DESC …)` ve `string_agg(sonuc, '' ORDER BY yenilik DESC)`.
- **En farklı galibiyet / en gollü maç:** `RANK() OVER (ORDER BY …)`. Eşitlikte bütün maçlar listelenir.

### 6.5 Bay geçen takımlar: `MatchRepository.bayGecenler`
```sql
SELECT tur.round_no AS "roundNo", t.name AS "teamName"
  FROM (SELECT DISTINCT round_no FROM matches WHERE tournament_id = :tournamentId) AS tur
 CROSS JOIN tournament_teams tt
  JOIN teams t ON t.id = tt.team_id
 WHERE tt.tournament_id = :tournamentId
   AND tt.status = 'ONAYLANDI'
   AND NOT EXISTS (SELECT 1
                     FROM matches m
                    WHERE m.tournament_id = :tournamentId
                      AND m.round_no = tur.round_no
                      AND tt.team_id IN (m.home_team_id, m.away_team_id))
 ORDER BY tur.round_no, t.name COLLATE "tr-TR-x-icu"
```
Turlar × onaylı takımlar (`CROSS JOIN`), ardından o turda ev ya da deplasman olarak maçı olmayanlar (`NOT EXISTS`). İptal maç da sayılır: maçı iptal edilen takım bay değildir. Bay bilgisi saklanmaz, türetilir.

### 6.6 Krallar: `IstatistikRepository.krallar`
- **`pt` CTE'si:** oyuncu × takım toplamları (gol, asist, puan toplamı, puanlı maç sayısı) ve takımdaki ilk maç günü.
- **`o` CTE'si:** oyuncu başına tek satır. Transfer edilen oyuncunun takımları `string_agg(t.name, ' → ' ORDER BY ilk_mac)` ile "Eski → Yeni" olarak birleşir.
- **`siralar` CTE'si:** `UNION ALL` ile üç sıralama (gol, asist, ortalama puan). Her biri kendi `RANK() OVER (ORDER BY …)` değerini alır.
  - Eşitler aynı sırayı alır (1, 2, 2, 4). "İlk 10" `sira <= 10` demektir.
  - Ortalama puan listesine girmek için en az 3 puanlı maç gerekir. Ortalama, bütün puanların ortalamasıdır (`SUM / NULLIF(COUNT, 0)`), takım ortalamalarının ortalaması değil.

### 6.7 Sparkline: `PlayerRepository.formNoktalari` ve `formOzeti`
- `formNoktalari`: oyuncunun puanlı maçları tarih sırasıyla. Rakip, oyuncunun takımına göre `CASE` ile seçilir.
- `formOzeti`:
  ```sql
  WITH p AS (
      SELECT s.rating,
             ROW_NUMBER() OVER (ORDER BY m.match_date DESC, m.match_time DESC, m.id DESC) AS rn
        FROM player_match_stats s
        JOIN matches m ON m.id = s.match_id AND m.status = 'OYNANDI'
       WHERE s.player_id = :oyuncuId
         AND s.rating IS NOT NULL
  ),
  o AS (
      SELECT COUNT(*) AS mac, AVG(rating) AS sezon, AVG(rating) FILTER (WHERE rn <= 3) AS son3
        FROM p
  )
  SELECT mac, ROUND(sezon, 2) AS "sezonOrtalamasi", ROUND(son3, 2) AS "son3Ortalamasi",
         CASE WHEN mac < 4              THEN 'YETERSIZ'
              WHEN son3 - sezon >= 0.5  THEN 'YUKSELIYOR'
              WHEN son3 - sezon <= -0.5 THEN 'DUSUYOR'
              ELSE 'SABIT' END AS "trend"
    FROM o
  ```
  Trend: son 3 maç ortalaması − sezon ortalaması ≥ 0,5 ise yükseliyor, ≤ −0,5 ise düşüyor.
- Grafik, Java'da hesaplanan koordinatlarla Thymeleaf'in ürettiği inline `<svg>` (polyline, noktalar, transfer günü için dikey çizgi). JavaScript veya grafik kütüphanesi yoktur.

### 6.8 Diğerleri
- **Saha takvimi:** `generate_series(:pazartesi, :pazartesi + 6, '1 day')` CROSS JOIN saat dilimleri, ardından LEFT JOIN matches. Boş slotlar da satır olarak gelir.
- **Turnuva listesi:** iki LEFT JOIN (başvuru × maç) satırları çoğalttığı için `COUNT(DISTINCT …) FILTER (WHERE …)`.
- **Başvuru özeti:** `VALUES` listesi + LEFT JOIN + `GROUP BY GROUPING SETS ((durum), ())`. Toplam satırı da SQL'den gelir.
- **Oyuncu sezon toplamları:** `GROUP BY ROLLUP` ile spor türüne göre ara toplamlar.
- **Ana sayfa kartları (v1.1):** `siradakiMac` turnuvanın PLANLANDI maçlarını `ORDER BY (match_date < :bugun), match_date, match_time` ile sıralar: önce bugünden sonraki en yakın maç, yoksa tarihi geçmiş ama sonucu girilmemiş en eski maç ("Sonuç bekleniyor"). `sonSonuclar` son 4 OYNANDI maçı `match_results`, `teams` ve `venues` JOIN'leriyle getirir. Puan tablosundaki form rozetleri 13. adımdaki `formlar` sorgusunu yeniden kullanır.

---

## 7. Eşzamanlılık

**Sorun.** "Aynı gün iki maç yok" gibi satırlar arası kurallar, READ COMMITTED seviyesinde yarış durumuna açıktır. İki işlem aynı anda kontrol yaparsa ikisi de diğerinin henüz commit edilmemiş satırını göremez. İkisi de geçer, kural bozulur.

**Çözüm: transaction-level advisory lock.** Trigger, kontrol sorgusundan önce `pg_advisory_xact_lock(alan, id)` ile kilit alır.
- Aynı kilidi isteyen ikinci işlem, birincisi commit veya rollback yapana kadar bekler. Kilit transaction bitince kendiliğinden bırakılır.
- READ COMMITTED'da her ifade yeni bir snapshot görür. Bu yüzden kilitten sonra çalışan kontrol sorgusu birinci işlemin commit ettiği satırı görür ve SL001 verir.

| Anahtar alanı | Kilitlenen | Kullananlar |
|---|---|---|
| 4242 | takım id'si | SL001 (aynı gün), SL006 (aynı tur) |
| 4243 | turnuva id'si | başvurular (SL004), fikstür üretimi, toplu otomatik planlama kaydı |
| 4244 | saha id'si | SL011 ve SL012: aynı dilime aynı anda yazılan maç ve randevu birbirini görür |

- **Deadlock önlemi:** Bir maç iki takımı kilitler; her zaman önce küçük id kilitlenir (`LEAST`, sonra `GREATEST`). İki işlem kilitleri aynı sırayla istediği için birbirini döngüsel olarak bekleyemez.
- **Tablo kilidi yerine advisory lock:** Yalnızca aynı takımlara dokunan işlemler birbirini bekler; başka takımların maçları paralel yazılır.
- **Satır kilidi (`SELECT … FOR UPDATE`):** Sonuç girişinde maç satırı, transferde oyuncu satırı kilitlenir. Eşzamanlı ikinci sonuç girişi "yalnızca planlanmış maça" hatası alır; eşzamanlı iki transferde `ux_team_players_active_player` korunur.
- **Doğrulama:** İki psql oturumuyla ikinci oturumun beklediği ve ardından SL001 aldığı gösterildi. JUnit'te iki thread ile commit edilen eşzamanlı INSERT ve UPDATE test edildi; ikinci işlemin kilitte en az 1,2 saniye beklediği ölçüldü.

---

## 8. Test özeti

| Test türü | Sayı | Çalıştığı yer |
|---|---|---|
| JUnit (servis, repository, MockMvc, gerçek port) | **508** | `spor_ligi_test` (PostgreSQL 17) |
| psql şema/kısıt/trigger senaryoları | **109** | `spor_ligi_test`; tek transaction, sonunda ROLLBACK |

JUnit testlerinin dağılımı (38 sınıf):

| Alan | Sınıflar | Örnek kapsam |
|---|---|---|
| Maç kuralları ve eşzamanlılık | `MatchServiceTest`, `EsZamanlilikTest`, `TriggerHataCevirisiTest` | 5 izinli + 11 yasak durum geçişi, SL001–SL010 çevirisi (SL011–SL012: `RandevuServiceTest`), eşzamanlı INSERT/UPDATE |
| Turnuva ve başvuru | `TournamentServiceTest`, `TurnuvaListesiTest`, `RegistrationServiceTest`, `TurnuvaSayfaTest`, `BasvuruSayfaTest` | ad tekilliği, silme engelleri, geçiş tablosu, fikstürden sonra kapanma |
| Fikstür ve planlama | `RoundRobinTest` (parametreli, 54 durum), `FixtureServiceTest`, `OtomatikPlanlayiciTest`, `PlanlamaServiceTest`, `FiksturSayfaTest`, `PlanlamaSayfaTest` | tek ve çift takım sayıları, bay, ev/deplasman dengesi, sığmayan plan, önizleme sonrası değişiklik |
| Sonuç ve istatistik | `MatchResultServiceTest`, `MacSayfaTest`, `PuanDurumuTest`, `StandingControllerTest`, `IstatistikServiceTest`, `IstatistikSayfaTest`, `BireyselIstatistikTest`, `SparklineTest` | üç sporun puan kuralı, seri sınırları, RANK eşitliği, transfer çizgisi |
| Takım, oyuncu, transfer, saha | `TakimServiceTest`, `OyuncuServiceTest`, `TransferServiceTest`, `TakimSayfaTest`, `OyuncuSayfaTest`, `SahaServiceTest`, `SahaSayfaTest`, `RandevuServiceTest`, `RandevuSayfaTest` | forma çakışması, transfer günü kuralı, takvim ızgarası, randevu doluluğu ve eşzamanlı randevu |
| Güvenlik ve arayüz | `ErisimMatrisiTest` (66 durum), `KullaniciServiceTest`, `KullaniciSayfaTest`, `HataSayfasiTest`, `TasarimTest` | 40 yönetim işlemi × 3 rol, CSRF, Türkçe 403/404/500 |
| Ortam | `VeritabaniOrtamiTest`, `YonetimSistemiApplicationTests` | ICU collation, context açılışı |

- Test veritabanı güvencesi: veritabanı adı `_test` ile bitmiyorsa test context'i açılmaz; `TRUNCATE`'ten önce `current_database()` ayrıca kontrol edilir.
- Sabit saat: tarihe bağlı kurallar `Clock` bean'iyle sabit bir günde test edilir.
- psql senaryoları her kısıt ve trigger için hem izin verilen hem yasak durumu dener (INSERT ve UPDATE). Advisory lock beklemesi iki oturumla ayrıca gösterildi.
- Tarayıcı: bütün sayfalar masaüstünde ve 375 px mobilde kontrol edildi (32 sayfa, yatay taşma yok); roller üç kullanıcıyla denendi.

---

## 9. Kapsam dışı

- **Eleme usulü turnuva (kupa ağacı).** Yalnızca lig (round-robin) usulü var.
- **Kendi kalesine gol.** Oyuncu gollerinin toplamı takım skoruna eşit olmalıdır (SL010); kendi kalesine gol için ayrı bir kayıt türü yok.
- **Karar geçmişi tablosu.** Başvuru yeniden değerlendirildiğinde eski gerekçe silinir; denetim kaydı tutulmaz.
- **Maç içi olaylar.** Dakika, kart, oyuncu değişikliği yok. Voleybolda set skorları ayrı ayrı tutulmaz; skor set sayısıdır.
- **Takım kaptanı / takım yöneticisi rolü.** Başvuruları yönetici adına girer; takımların kendi hesabı yok.
- **Şifremi unuttum / e-posta.** Şifreyi yönetici sıfırlar.
- **Çoklu dil ve saat dilimi.** Arayüz Türkçe, saatler yerel saattir.

---

## 10. Sonuç

Proje tanımındaki sekiz temel özelliğin hepsi ve ekstra puanlık sparkline grafiği tamamlandı. Bunlara giriş/roller, otomatik planlama, seriler ve karşılaştırma eklendi.

- **Veritabanının rolü.** Veritabanı yalnızca veri saklamıyor, kuralları da uyguluyor: 27 CHECK, 15 UNIQUE/tekil indeks, 12 trigger hata kodu ve bir VIEW. Kural ihlali, uygulamadan da psql'den de yapılsa aynı biçimde reddediliyor; kullanıcı her durumda Türkçe bir mesaj görüyor.
- **Hesaplamalar.** Puan tablosu ve bütün istatistikler tek SQL sorgularıyla hesaplanıyor. JOIN, GROUP BY, FILTER, ROLLUP/GROUPING SETS, pencere fonksiyonları ve gaps-and-islands gibi PostgreSQL özellikleri kullanıldı. Türetilebilen hiçbir veri (puan, tur, bay) saklanmadığı için tutarsızlık oluşamıyor.
- **Süreç.** Şema 11 Flyway migration'ıyla adım adım büyüdü. Her adım kendi testleriyle kapandı; son durumda 488 JUnit ve 95 psql testinin hepsi gerçek PostgreSQL'de geçiyor.
- **Öğrenilenler.** Satırlar arası kuralların CHECK ile değil trigger ile yazılması gerekti. Bu kurallar eşzamanlılıkta advisory lock olmadan güvenli değil. Çok satırlı tutarlılık kuralları ancak DEFERRABLE trigger ile kurulabildi. Hibernate'in otomatik flush'ı, hatanın servis tarafından yakalanabilmesi için yazma sırasını önemli kılıyor.
