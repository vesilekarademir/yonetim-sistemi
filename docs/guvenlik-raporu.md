# Kısa Rapor: Veritabanı, Güvenlik ve API

Amatör Spor Ligi Yönetim Sistemi · Spring Boot 4 + PostgreSQL 17 · v1.1

## 1. Veritabanı tabloları

Şema yalnızca Flyway migration'larıyla kurulur (V1–V14); uygulama `ddl-auto=validate` ile açılır, yani Hibernate tabloya dokunmaz, yalnızca uyumu denetler.

| Tablo | İçerik | Önemli kısıtlar |
|---|---|---|
| `users` | Kullanıcılar (ADMIN, REFEREE, STUDENT) | Kullanıcı adı büyük-küçük harf gözetmeden tekil; `active` (pasif kullanıcı giriş yapamaz); şifre yalnızca BCrypt özeti |
| `teams` | Takımlar | Ad tekil |
| `players` | Oyuncular | Öğrenci no tekil |
| `team_players` | Kadro ve transfer geçmişi (`joined_at`, `left_at`) | Oyuncunun tek aktif kaydı; aktif kadroda forma no tekil |
| `tournaments` | Turnuvalar (FUTBOL / BASKETBOL / VOLEYBOL) | Ad tekil; başlangıç ≤ bitiş |
| `tournament_teams` | Başvurular (BEKLEMEDE / ONAYLANDI / REDDEDILDI) | Takım başına tek başvuru; durum geçişleri trigger ile (SL004, SL005) |
| `matches` | Fikstür (TASLAK / PLANLANDI / OYNANDI / IPTAL) | Saha+tarih+saat tekil; aynı gün ve aynı turda ikinci maç yok (SL001, SL006); saha spora uygun (SL007) |
| `match_results` | Skorlar | Basketbolda beraberlik yok, voleybolda 3-0/3-1/3-2 (SL008, SL009) |
| `player_match_stats` | Oyuncu gol/sayı, asist, performans puanı | Puan 1–10, 0,5 adım; oyuncu toplamı skora eşit (SL010) |
| `venues` | Sahalar | Ad tekil; kapasite > 0 |
| `venue_sports` | Saha × uygun spor türü | Bileşik anahtar |
| `venue_reservations` | Saha randevuları ve istekleri (BEKLEMEDE / AKTIF / REDDEDILDI / IPTAL) | Aktif randevu dilimde tekil; maçlı dilime randevu, randevulu dilime maç yok (SL011, SL012) |

Ayrıca bir VIEW var: `v_takim_mac_sonuclari` (her oynanmış maç için ev ve deplasman gözünden iki satır). Puan tablosu ve istatistikler bu VIEW üzerinden JOIN + GROUP BY ile hesaplanır.

## 2. Güvenlik önlemleri

### Şifre hashleme
- Şifreler **BCrypt** ile özetlenir (`BCryptPasswordEncoder`, her şifreye ayrı rastgele salt, varsayılan maliyet 10). Düz şifre veritabanında, logda ya da kodda bulunmaz.
- En kısa şifre 8 karakterdir. Şifreyi yalnızca ADMIN sıfırlayabilir. Pasif yapılan kullanıcı giriş yapamaz; ADMIN kendini pasif yapamaz, böylece en az bir aktif yönetici kalır.
- Gizli bilgiler dosyada tutulmaz: veritabanı şifresi `DB_PASSWORD`, ilk yöneticinin bilgileri `ADMIN_USERNAME` / `ADMIN_PASSWORD` ortam değişkenlerinden okunur. Her commit'ten önce dosyalar gerçek şifre için taranır.

### Oturum (session) yönetimi
- Kimlik doğrulama Spring Security form girişiyle yapılır (`/giris`). Oturum sunucuda tutulur, tarayıcıda yalnızca `JSESSIONID` çerezi bulunur.
- Oturum **yalnızca çerezle** izlenir (`server.servlet.session.tracking-modes=cookie`); oturum kimliği URL'e (`;jsessionid=…`) hiç eklenmez, bu sayede link paylaşılarak sızamaz.
- Girişte oturum kimliği yenilenir (Spring Security'nin varsayılan **session fixation** koruması). Çerez `HttpOnly`'dir, JavaScript okuyamaz.
- Çıkış yalnızca POST ile yapılır (`/cikis`); oturum geçersiz kılınır ve güvenlik bağlamı temizlenir.
- Rol tabanlı yetki: girişsiz kullanıcı yalnızca okur, REFEREE sonuç ve istatistik girer, STUDENT (kendisi kaydolur) saha randevusu ister ve yönetici onayıyla bir oyuncuya bağlanıp kendi istatistiklerini görür; hakem ve öğrenci istekleri ADMIN onaylayınca kesinleşir, ADMIN her şeyi yapar. Kural "varsayılan kapalı"dır: listede olmayan her POST ADMIN ister. Yetkisiz istek Türkçe 403 sayfasına gider. 66 senaryoluk `ErisimMatrisiTest` her adres × rol birleşimini denetler.

### SQL injection önlemi
- Kodda kullanıcı girdisiyle birleştirilen (string concatenation) **hiçbir SQL yok**. 64 native SQL sorgusunun tamamı Spring Data `@Query` içinde **adlandırılmış parametrelerle** (`:turnuvaId`) yazılır; değerler PostgreSQL'e `PreparedStatement` parametresi olarak gider ve SQL metninin parçası olamaz.
- Diğer erişimler JPA/Hibernate repository metotlarıyla yapılır (yine parametreli).
- Tek elle yazılmış ifade (`SET CONSTRAINTS … IMMEDIATE`) sabit bir metindir, kullanıcı girdisi içermez.
- Ek katman: veri kuralları DB'de de korunur (CHECK, UNIQUE, FK, trigger); uygulama atlanılsa bile hatalı veri yazılamaz.

### CSRF önlemi
- Spring Security'nin **CSRF koruması açıktır**. Durum değiştiren her istek POST'tur ve geçerli bir CSRF token ister; token olmayan istek 403 alır.
- Thymeleaf `th:action` kullanan her forma gizli `_csrf` alanını otomatik ekler. Çıkış da bu yüzden GET değil POST'tur.
- Testlerde her POST `.with(csrf())` ile gönderilir; token'sız isteğin reddedildiği de test edilir.

### Diğer
- **XSS:** Şablonlarda yalnızca `th:text` kullanılır (otomatik HTML kaçışı); `th:utext` hiç yok.
- **Clickjacking:** Spring Security `X-Frame-Options: DENY` başlığını gönderir; sayfalar başka bir sitede iframe içinde açılamaz.
- **Hata sayfaları:** 403/404/500 için Türkçe sayfalar; yığın izi (stack trace) kullanıcıya gösterilmez. Veritabanı hataları `DbErrorTranslator` ile Türkçe, teknik ayrıntı içermeyen mesajlara çevrilir.

## 3. REST API endpoint'leri

Projede **REST API'ye dönüştürülmüş bir endpoint yoktur.** Uygulama sunucu tarafında HTML üreten bir Spring MVC + Thymeleaf uygulamasıdır: bütün controller'lar `@Controller`'dır ve görünüm (HTML sayfası) döndürür; `@RestController`, `@ResponseBody` veya JSON döndüren bir adres bulunmaz. Formlar klasik POST → yönlendirme (Post/Redirect/Get) akışıyla çalışır.

İleride bir mobil uygulama ya da ayrı bir ön yüz gerekirse, mevcut servis katmanı (`MatchService`, `StandingService`, `IstatistikService` vb.) değiştirilmeden üstüne `@RestController` sınıfları eklenebilir; iş kuralları controller'da değil serviste ve veritabanında olduğu için tekrar yazılmaları gerekmez.
