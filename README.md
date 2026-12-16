# Amatör Spor Ligi Yönetim Sistemi

Üniversite içi futbol, basketbol ve voleybol turnuvalarını yöneten bir web uygulaması.
Spring Boot, PostgreSQL ve Thymeleaf ile yazıldı. Resmi proje tanımı: [docs/proje-tanimi.md](docs/proje-tanimi.md).

## Kurulum

### Gereksinimler
- Java 17. Maven gerekmez; proje Maven Wrapper (`mvnw.cmd`) ile gelir.
- PostgreSQL 17, **ICU desteğiyle kurulmuş olmalı.**
  - Puan tablosu takım adlarını Türkçe alfabeye göre sıralamak için `tr-TR-x-icu` collation'ını kullanır. Bu collation yoksa sorgu hata verir.
  - Windows'taki resmi (EDB) kurulumda ICU varsayılan olarak gelir.
  - Kontrol:
    ```sql
    SELECT collname FROM pg_collation WHERE collname = 'tr-TR-x-icu';   -- 1 satır dönmeli
    ```
  - Test takımındaki `VeritabaniOrtamiTest` testi de collation yoksa anlaşılır bir mesajla başarısız olur.

### Veritabanı
```sql
CREATE DATABASE spor_ligi_db;
CREATE DATABASE spor_ligi_test;   -- testler için
```
Tablolar uygulama ilk açıldığında Flyway migration'larıyla kurulur (`src/main/resources/db/migration`).

Veritabanı şifresi dosyalara yazılmaz; `DB_PASSWORD` ortam değişkeninden okunur:
```powershell
setx DB_PASSWORD "<postgres şifresi>"   # ardından terminali yeniden açın
```

### İlk yönetici (giriş)
Sayfaları görüntülemek için giriş gerekmez. Yönetim işlemleri için kullanıcılar `users` tablosundadır (şifreler BCrypt ile saklanır):
- **ADMIN** her şeyi yönetir (turnuva, başvuru, fikstür, planlama, takım, oyuncu, saha, transfer, kullanıcılar).
- **REFEREE** (hakem) yalnızca maç sonucu ve oyuncu istatistiği girer/düzeltir.

İlk yönetici dosyaya yazılmaz. Uygulama açılırken `users` tablosu **boşsa**, `ADMIN_USERNAME` ve `ADMIN_PASSWORD` ortam değişkenlerinden bir ADMIN oluşturulur. Değişkenler tanımlı değilse uygulama yine açılır ve log'a bir uyarı yazılır.
```powershell
setx ADMIN_USERNAME "admin"
setx ADMIN_PASSWORD "<en az 8 karakterlik şifre>"   # ardından terminali ve VS Code'u yeniden açın
```
- Kullanıcı adı: 3–50 karakter; harf (Türkçe karakter olmadan), rakam, `.`, `_`, `-`.
- Değişkenler yalnızca ilk açılışta (tablo boşken) okunur. Sonradan değiştirmek bir şey yapmaz; şifre, yönetici olarak girildikten sonra **Kullanıcılar** sayfasından sıfırlanır.
- Hakemler **Kullanıcılar** sayfasından eklenir. Kullanıcılar silinmez, pasif yapılır; pasif kullanıcı giriş yapamaz.
- Değişkenleri yalnızca o terminal için tanımlamak isterseniz: `$env:ADMIN_USERNAME = "admin"`, `$env:ADMIN_PASSWORD = "..."`.

### Çalıştırma
```powershell
.\mvnw.cmd spring-boot:run                                    # http://localhost:8081
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"   # örnek veriyle
.\mvnw.cmd test                                               # spor_ligi_test üzerinde
```
- `dev` profili, `db/seed/R__ornek_veri.sql` dosyasındaki örnek veriyi yükler. **Seed dosyası her değiştiğinde dev veritabanı sıfırlanır.**
- Testler yalnızca adı `_test` ile biten bir veritabanında çalışır; aksi halde başlamaz.
