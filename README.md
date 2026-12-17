# Amatör Spor Ligi Yönetim Sistemi

**Proje adı:** Amatör Spor Ligi Yönetim Sistemi · **Ders:** Web Veritabanı Uygulamaları

| Grup üyesi | Öğrenci no |
|---|---|
| Vesile Karademir | 230304034 |
| Fatma Nisanur Harman | 230304014 |

Üniversite içi futbol, basketbol ve voleybol turnuvalarını yöneten bir web uygulaması. "Web Veritabanı Uygulamaları" dersi projesidir.

- Takımlar turnuvalara başvurur ve onaylanır. Fikstür otomatik üretilir, maçlara saha ve tarih atanır.
- Maç sonuçları ve oyuncu istatistikleri girilir. Puan durumu ve bütün istatistikler PostgreSQL'de JOIN ve aggregate sorgularla hesaplanır.
- En önemli iş kuralları (ör. "bir takım aynı turnuvada aynı gün iki maç oynayamaz") veritabanında trigger ve kısıtlarla da güvence altındadır.

Resmi proje tanımı: [docs/proje-tanimi.md](docs/proje-tanimi.md). Ayrıntılı rapor: [docs/rapor.md](docs/rapor.md). Kısa rapor (tablolar, güvenlik önlemleri, API): [docs/guvenlik-raporu.md](docs/guvenlik-raporu.md) ([PDF](docs/guvenlik-raporu.pdf)). Sunum hazırlığı: [docs/sunum-hazirlik.md](docs/sunum-hazirlik.md).

**Teknolojiler:** Java 17, Spring Boot 4 (Web MVC, Data JPA, Security, Thymeleaf), PostgreSQL 17, Flyway, Bootstrap 5.

## Özellikler

| # | Özellik | Ekran |
|---|---|---|
| 1 | Turnuva oluşturma; takımların başvurusu, onay/red ve yeniden değerlendirme | `/turnuvalar`, `/turnuvalar/{id}` |
| 2 | Round-robin fikstür (tek/çift devre, bay); elle ve otomatik saha/tarih/saat planlama | `/turnuva/{id}/fikstur` |
| 3 | Maç sonucu ve oyuncu istatistiği girişi; puan durumu otomatik | `/mac/{id}/sonuc`, `/` |
| 4 | G/B/M istatistikleri: iç saha/deplasman, form, seriler, iki takım karşılaştırması | `/turnuva/{id}/istatistikler` |
| 5 | Aynı turnuvada aynı gün iki maç yok (PostgreSQL trigger + servis) | planlama ekranları |
| 6 | Oyuncu transferi, kadroya ekleme/çıkarma, kadro geçmişi | `/oyuncular/{id}`, `/takimlar/{id}` |
| 7 | Gol/sayı kralı, asist kralı, en yüksek ortalama puan | `/turnuva/{id}/istatistikler#bireysel` |
| 8 | Saha yönetimi; haftalık saha takvimi ve günlük doluluk | `/sahalar`, `/sahalar/{id}/takvim` |
| Ekstra | Maç sonrası performans puanı ve oyuncunun form grafiği (sparkline) | `/oyuncular/{id}` |
| + | Giriş ve roller (ADMIN, REFEREE), Türkçe 403/404/500 sayfaları, mobil uyumlu arayüz | `/giris`, `/kullanicilar` |
| + | Ana sayfa: turnuva hero alanı, "Sıradaki maç" ve skorbord tarzı "Son sonuçlar" kartları | `/` |
| + | Saha randevusu: öğrenci kendisi kaydolur ve istek gönderir, yönetici onaylayınca kesinleşir; dolu saate (maç ya da onaylı randevu) istek/randevu verilmez, randevulu saate maç planlanmaz | `/sahalar/{id}/takvim`, `/randevular` |
| + | Öğrenci profili: öğrenci hesabı öğrenci numarası ve yönetici onayıyla oyuncuya bağlanır; Profilim'de takım, kadro, son maçlar, form grafiği ve kendi istatistikleri |

## Ekran görüntüleri

| | |
|---|---|
| ![Ana sayfa](docs/img/ana-sayfa.jpg) Ana sayfa: hero, sıradaki maç, son sonuçlar | ![Puan durumu](docs/img/puan-durumu.jpg) Puan durumu ve son 5 maç formu |
| ![Fikstür](docs/img/fikstur.jpg) Fikstür: skorbord tarzı maç kartları | ![Maç detayı](docs/img/mac-detayi.jpg) Maç detayı |
| ![İstatistikler](docs/img/istatistikler.jpg) G/B/M istatistikleri | ![Krallar](docs/img/krallar.jpg) Bireysel sıralamalar (mini sparkline'lı) |
| ![Oyuncu sparkline](docs/img/oyuncu-sparkline.jpg) Oyuncu detayı: transfer çizgili form grafiği | ![Saha takvimi](docs/img/saha-takvimi.jpg) Haftalık saha takvimi |
| ![Mobil](docs/img/mobil-ana-sayfa.jpg) Mobil görünüm (375 px) | |

## Tasarım

Futbol temalı arayüz (v1.1). Gerçek bir kulüp, lig veya marka tasarımı kullanılmadı; logo projeye özel çizilmiş basit bir top ikonudur (inline SVG).

- **Renkler** (`static/css/app.css` değişkenleri): koyu çim yeşili `#0b3d2e` (navbar, footer, başlıklar, tablo başlığı), saha yeşili `#15803d` (düğmeler, bağlantılar), açık çim tonu `#dcfce7` (zemin dokuları), sarı kart sarısı `#facc15` (aktif menü çizgisi, skor, P sütunu), skorbord koyusu `#111827`. Metin kontrastı WCAG AA'yı karşılar (sarı yalnızca koyu zemin ya da koyu metinle kullanılır).
- **Yazı tipleri:** başlıklarda Oswald, gövdede Inter (Google Fonts).
- **Ana sayfa hero:** CSS çim şeritleri (`repeating-linear-gradient`) ve SVG saha çizgileri üzerinde koyu yarı saydam katman. Hero arka planı gece ışıkları altındaki bir futbol sahası fotoğrafıdır (`static/img/stadyum.jpg`, 1920 px, 214 KB; telefonda 800 px'lik `stadyum-mobil.jpg`, 43 KB). Üzerinde metnin okunması için koyu yeşilden şeffafa giden bir katman var; fotoğraf yüklenemezse CSS çim deseni görünür.
- **Bileşenler:** skorbord tarzı skor kutuları (eş genişlikli rakamlar), yeşil üst kenarlıklı kartlar, puan tablosunda lider (yeşil) ve küme düşme (kırmızı) şeritleri ile son 5 maç form rozetleri. Basketbol ve voleybol turnuvalarında hero vurgusu turuncu / mavi olur.
- Bütün stiller tek dosyada (`app.css`); ortak parçalar `fragments/layout.html` ve `fragments/bilesenler.html`. Sayfaya özel stil yok. 375 px mobil genişlikte bütün sayfalar kontrol edildi.

## Kurulum

### 1. JDK
- Java 17 gerekir (geliştirmede Temurin 17 kullanıldı). Kontrol: `java -version`.
- Maven kurmanız gerekmez; proje Maven Wrapper (`mvnw.cmd`) ile gelir.

### 2. PostgreSQL (ICU desteğiyle)
- PostgreSQL 17 kurun. Windows'taki resmi (EDB) kurulumda ICU varsayılan olarak gelir.
- Puan tablosu takım adlarını Türkçe alfabeye göre sıralamak için `tr-TR-x-icu` collation'ını kullanır. Bu collation yoksa sorgu hata verir. Kontrol:
  ```sql
  SELECT collname FROM pg_collation WHERE collname = 'tr-TR-x-icu';   -- 1 satır dönmeli
  ```
- Test paketindeki `VeritabaniOrtamiTest` de collation yoksa anlaşılır bir mesajla başarısız olur.

### 3. Veritabanları
```sql
CREATE DATABASE spor_ligi_db;     -- uygulama
CREATE DATABASE spor_ligi_test;   -- testler
```
Tablolar uygulama ilk açıldığında Flyway migration'larıyla kurulur (`src/main/resources/db/migration`, V1–V11). Elle tablo oluşturmayın.

### 4. Ortam değişkenleri
Şifreler hiçbir dosyaya yazılmaz; ortam değişkenlerinden okunur.

| Değişken | Ne için | Ne zaman gerekir |
|---|---|---|
| `DB_PASSWORD` | `postgres` kullanıcısının şifresi | Her zaman. Yoksa uygulama "password authentication failed" hatasıyla kapanır. |
| `ADMIN_USERNAME` | İlk yöneticinin kullanıcı adı | `users` tablosu boşken, ilk açılışta |
| `ADMIN_PASSWORD` | İlk yöneticinin şifresi (en az 8 karakter) | `users` tablosu boşken, ilk açılışta |

Kalıcı tanımlama (ardından terminali ve VS Code'u yeniden açın):
```powershell
setx DB_PASSWORD "<postgres şifresi>"
setx ADMIN_USERNAME "admin"
setx ADMIN_PASSWORD "<en az 8 karakterlik şifre>"
```
Yalnızca o terminal için: `$env:DB_PASSWORD = "..."`, `$env:ADMIN_USERNAME = "admin"`, `$env:ADMIN_PASSWORD = "..."`.

- `ADMIN_*` değişkenleri yalnızca `users` tablosu **boşken** okunur. Tanımlı değillerse uygulama yine açılır, log'a uyarı yazılır ve yalnızca görüntüleme yapılabilir.
- Kullanıcı adı: 3–50 karakter; harf (Türkçe karakter olmadan), rakam, `.`, `_`, `-`.
- Sonradan şifre değiştirmek için değişkeni değil, yönetici olarak girip **Kullanıcılar** sayfasını kullanın.

### 5. Çalıştırma
```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"   # örnek veriyle, http://localhost:8081
.\mvnw.cmd spring-boot:run                                    # örnek veri olmadan
```
- `dev` profili `db/seed/R__ornek_veri.sql` dosyasındaki örnek veriyi yükler: 8 takım, 96 oyuncu, 3 transfer, 3 turnuva (futbol, basketbol, voleybol), 32 maç, 408 oyuncu istatistiği, 3 saha.
- **Uyarı:** Seed dosyası her değiştiğinde dev profiliyle ilk açılışta dev veritabanı sıfırlanır (arayüzden girilen veriler gider). `users` tablosuna dokunulmaz.

### 6. Testler
```powershell
.\mvnw.cmd test
```
- 488 JUnit testi gerçek PostgreSQL'de, `spor_ligi_test` veritabanında çalışır (H2 kullanılmaz). Testler veritabanı adı `_test` ile bitmiyorsa başlamaz; her test tabloları temizler.
- Tüm paket yaklaşık 9 dakika sürer. Tek sınıf: `.\mvnw.cmd test "-Dtest=PuanDurumuTest"`.
- Şema, kısıt ve trigger testleri (95 senaryo; tek transaction, sonunda `ROLLBACK`):
  ```powershell
  & "C:\Program Files\PostgreSQL\17\bin\psql.exe" -h localhost -U postgres -d spor_ligi_test -q -f src/test/resources/sql/sema_kisit_testleri.sql
  ```

## Roller

| Rol | Neler yapabilir |
|---|---|
| Girişsiz ziyaretçi | Bütün sayfaları görüntüler (puan durumu, fikstür, istatistikler, takımlar, oyuncular, sahalar). Takvimde randevulu saatleri görür, randevu alamaz. Yönetim düğmelerini görmez. |
| **REFEREE** (hakem) | Görüntüleme + maç sonucu ve oyuncu istatistiği girişi/düzeltmesi (`/mac/{id}/sonuc`), saha randevusu isteği (yönetici onayıyla) ve kendi randevusunu iptal etme (`/randevular`). |
| **STUDENT** (öğrenci) | `/kayit` ile kendisi kaydolur. Görüntüleme + saha randevusu isteği gönderme; istek yönetici onaylayınca kesinleşir (`/randevular`). Öğrenci numarasıyla bir oyuncuya bağlanır (yönetici onayı); `/profilim`de takımını, kadrosunu, maçlarını ve kendi istatistiklerini görür. Giriş yapınca doğrudan bu sayfa açılır; en üstte takımının sıradaki maçları (tarih, saat, saha) görünür. |
| **ADMIN** (yönetici) | Her şey: turnuva, başvuru, fikstür, planlama, takım, oyuncu, transfer, saha, kullanıcı yönetimi, randevu isteklerini onaylama/reddetme; yöneticinin kendi randevusu hemen kesinleşir. |

- Yetkisiz bir yönetim adresi elle açılırsa girişsiz kullanıcı giriş sayfasına, yetkisi yetmeyen kullanıcı Türkçe 403 sayfasına gider.
- Hakemler **Kullanıcılar** sayfasından eklenir. Kullanıcılar silinmez, pasif yapılır; pasif kullanıcı giriş yapamaz. Şifreler BCrypt ile saklanır. CSRF koruması açıktır.

## Proje yapısı
```
src/main/java/com/sporligi/yonetimsistemi/
  entity/       JPA entity'leri ve enum'lar
  repository/   Spring Data repository'leri; istatistikler native SQL
  service/      iş kuralları, DB hatalarının Türkçe çevirisi
  controller/   Thymeleaf controller'ları (Türkçe URL'ler)
  dto/          ekran verileri ve projection'lar
  config/       güvenlik ve uygulama ayarları
src/main/resources/
  db/migration/ Flyway migration'ları (V1–V11)
  db/seed/      dev örnek verisi (R__ornek_veri.sql)
  templates/    Thymeleaf şablonları (ortak layout: fragments/layout.html)
  static/css/   app.css
docs/           proje tanımı, rapor, sunum hazırlığı, ekran görüntüleri
```

## Bilinen eksikler ve sınırlamalar

- **REST API yok.** Uygulama sunucuda HTML üreten bir Spring MVC + Thymeleaf uygulamasıdır; JSON döndüren endpoint bulunmaz.
- **Kendi kalesine gol** kaydedilemez: futbolda oyuncuların gol toplamı takım skoruna eşit olmak zorundadır (SL010).
- Bazı kurallar yalnızca **serviste** denetlenir, veritabanında değil: takımın turnuvada onaylı olması, maç tarihinin turnuva aralığında olması ve bitmiş turnuvaya başvuru yasağı (bugünün tarihine bağlı).
- **dev profili:** örnek veri dosyası (`R__ornek_veri.sql`) her değiştiğinde dev veritabanı sıfırlanır; arayüzden girilen veriler silinir (`users` hariç).
- **Saha randevusu** bir saatlik tam saat dilimidir (09:00–21:00); tekrarlayan (haftalık) randevu yoktur. Öğrenci hesabı e-posta doğrulaması olmadan açılır; kötüye kullanımda yönetici hesabı pasif yapar. Randevusu olan saha (iptal edilenler dahil) silinemez.
- PostgreSQL **ICU desteğiyle** kurulmuş olmalıdır (Türkçe sıralama için `tr-TR-x-icu`).
- Yazı tipleri (Google Fonts) ve Bootstrap CDN'den yüklenir; internet yoksa sayfa sistem yazı tipleriyle görünür.

## Görsel kaynakları

- **Hero arka planı** (`src/main/resources/static/img/stadyum.jpg`, `stadyum-mobil.jpg`): "A soccer field is lit up at night", fotoğrafçı **Brother Yoon** ([@brother_yoon](https://unsplash.com/@brother_yoon)), kaynak: Unsplash, [fotoğraf sayfası](https://unsplash.com/photos/a-soccer-field-is-lit-up-at-night-y6A3qPIQo3w). [Unsplash Lisansı](https://unsplash.com/license) ile ücretsiz kullanılır; fotoğraf 1920 ve 800 px genişliğe küçültüldü (kalite 75).
- Logo (top ikonu) ve saha çizgileri projeye özel çizilmiş SVG'lerdir.
