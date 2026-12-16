# Sunum Hazırlığı

İki bölüm var: hocanın sorabileceği 15 soru ve kısa cevapları, ardından 10 dakikalık demo senaryosu.

---

## A. Olası sorular ve kısa cevaplar

**1. Trigger nedir, neden CHECK kısıtı yerine trigger kullandınız?**
Trigger, bir tabloda INSERT/UPDATE olduğunda veritabanının kendiliğinden çalıştırdığı fonksiyondur. CHECK yalnızca aynı satırın sütunlarına bakabilir. "Takım aynı gün iki maç oynayamaz" kuralında bir maçın ev sahibi takımı başka bir maçın deplasman takımıyla karşılaştırılmalı. Bu satırlar arası ve sütunlar arası bir karşılaştırma olduğu için UNIQUE veya EXCLUDE ile de yazılamaz. Trigger ihlalde kendi hata kodumuzu (SL001) verir; servis bunu yakalayıp Türkçe mesaja çevirir.

**2. Kural hem serviste hem trigger'da. Bu tekrar değil mi?**
Bilinçli bir tekrar, ikisinin görevi farklı. Servis kontrolü kullanıcıya erken ve anlaşılır bir mesaj verir. Trigger ise son güvencedir: psql'den, başka bir uygulamadan ya da aynı anda gelen iki istekten gelen ihlali de durdurur. Servis atlansa bile veri bozulmaz; testlerde servisi bilerek atlayıp DB'nin tek başına reddettiğini gösterdik.

**3. Advisory lock nedir, neden gerekti?**
READ COMMITTED seviyesinde iki işlem aynı anda kontrol yaparsa ikisi de diğerinin commit edilmemiş maçını göremez ve ikisi de geçer. Trigger kontrolden önce `pg_advisory_xact_lock(4242, takım_id)` alır. Aynı takıma dokunan ikinci işlem birincisi bitene kadar bekler, sonra yeni snapshot'la birincinin maçını görür ve SL001 alır. Kilit transaction bitince kendiliğinden bırakılır. Tablo kilidi yerine bunu seçtik, çünkü yalnızca aynı takımlar birbirini bekler.

**4. Deadlock olmaz mı?**
Bir maç iki takımı kilitler. Her zaman önce küçük id'yi kilitliyoruz (`LEAST`, sonra `GREATEST`). Bütün işlemler kilitleri aynı sırayla istediği için döngüsel bekleme oluşamaz.

**5. DEFERRABLE (ertelenmiş) trigger nedir, nerede kullandınız?**
Normal trigger her satırdan hemen sonra çalışır. SL010'da oyuncu gollerinin toplamı skora eşit olmalı. Skor ve 20 oyuncu satırı tek transaction'da sırayla yazıldığı için ilk satırdan sonra toplam henüz eşit değildir; normal trigger hemen hata verirdi. `DEFERRABLE INITIALLY DEFERRED` constraint trigger kontrolü commit anına erteler; o anda bütün satırlar yazılmıştır. Servis hatayı yakalayabilmek için yazımdan sonra `SET CONSTRAINTS … IMMEDIATE` çalıştırır.

**6. VIEW mı, native query mi? Neden ikisini birden kullandınız?**
Önce puan tablosunu repository'de native query olarak yazdık. İstatistik sorguları da aynı "her maç iki satır: ev ve deplasman gözünden" dönüşümüne ihtiyaç duyunca bu dönüşümü V10'da `v_takim_mac_sonuclari` VIEW'una taşıdık. "Yalnızca OYNANDI ve sonucu olan maçlar sayılır" kuralı artık tek yerde. Sorguların kendisi (GROUP BY, puan kuralı, sıralama) parametre aldığı için repository'de native query olarak kaldı. VIEW veri saklamaz, her sorguda yeniden hesaplanır; materialized view olmadığı için bayatlamaz.

**7. Gaps-and-islands nedir?**
Ardışık aynı değerlerin oluşturduğu grupları ("adaları") bulma tekniğidir; seriler için kullandık. Her maça iki numara verilir: takımın bütün maçları içinde sıra (`rn_tumu`) ve aynı sonuçlu maçlar içinde sıra (`rn_sonuc`). Ardışık galibiyetlerde iki numara birlikte artar, farkları sabit kalır; araya beraberlik girince fark değişir. `GROUP BY takım, sonuç, fark` her seriyi tek satıra indirir: `COUNT(*)` seri uzunluğudur. Şu anki seri, son maçla biten adadır.

**8. Şemanız hangi normal formda? Neden 8 değil 11 tablo?**
3NF. Ek üç tablo N:N ilişkileri taşıyor: `tournament_teams` (başvuru durumu ilişkinin özelliği), `player_match_stats` (gol, asist ve puan oyuncu × maç ilişkisinin özelliği), `venue_sports` (bir saha birden çok spora uygun; virgüllü sütun 1NF'i bozardı). Türetilebilen veri saklanmıyor: puan tablosu, tur, bay geçen takım SQL ile hesaplanıyor. Bilinçli tek tekrar `player_match_stats.team_id`; transfer olan oyuncunun eski maçını doğru takıma bağlamak için. Tutarlılığını SL002/SL003 trigger'ları denetliyor.

**9. Neden Flyway? `ddl-auto=update` yetmez miydi?**
`ddl-auto=update` trigger, kısmi indeks, VIEW, adlandırılmış CHECK üretemez; sütun silmez ve geçmiş tutmaz. Flyway ile şema sürümlü SQL dosyalarından (V1–V11) kurulur: her veritabanında aynı sırayla, tekrar üretilebilir biçimde. Hibernate yalnızca entity'lerin şemayla uyuştuğunu doğrular (`validate`). Uygulanmış migration düzenlenmez; değişiklik yeni sürüm dosyasıyla yapılır. Flyway bunu checksum ile denetler.

**10. Puan tablosu nasıl hesaplanıyor? Neden bir tabloda saklamıyorsunuz?**
Tek bir native SQL sorgusu: onaylı takımlardan başlayıp VIEW'a LEFT JOIN, GROUP BY takım, SUM/COUNT ile O-G-B-M-AG-YG, CASE ile spora göre puan (futbol 3/1/0, basketbol 2/1, voleybol 3/0). LEFT JOIN, maç oynamamış takımı da 0'larla gösterir. Saklasaydık her sonuç girişinde ve düzeltmesinde güncellemek gerekirdi; unutulan bir güncelleme tabloyu yanlış bırakırdı. Hesaplamak tutarsızlığı imkânsız kılıyor.

**11. Kısmi (partial) indeks nedir?**
`WHERE` koşullu tekil indeks. `ux_team_players_active_player` yalnızca `left_at IS NULL` olan satırlarda tekildir: oyuncunun tek aktif takımı olur ama geçmiş kayıtları sınırsızdır. `ux_matches_venue_slot` iptal edilmemiş maçlarda saha-tarih-saati tekil tutar; iptal edilen maç slotu boşaltır.

**12. Transfer nasıl yapılıyor, yarış durumu var mı?**
Tek transaction'da eski kaydın `left_at` değeri D, yeni kaydın `joined_at` değeri D olur. Önce oyuncu satırı `SELECT … FOR UPDATE` ile kilitlenir. Eşzamanlı iki transferde ikinci işlem bekler; ikisi de geçse bile `ux_team_players_active_player` ikinci aktif kaydı reddeder. Transfer gününden sonra eski takım adına istatistik varsa transfer engellenir.

**13. SQL injection'a karşı ne yaptınız? Güvenlik nasıl?**
Bütün sorgular parametreli (`:turnuvaId`); kullanıcı girdisi SQL metnine eklenmez. Şifreler BCrypt özeti olarak saklanıyor; hiçbir şifre dosyaya yazılmıyor (DB şifresi ve ilk yönetici ortam değişkenlerinden geliyor). Spring Security'de varsayılan kapalı: yeni bir POST eklenip kural unutulursa uç nokta ADMIN ister. CSRF açık. Yetkisiz kullanıcı düğmeleri görmez, adresi elle yazarsa 403 alır.

**14. Testleri nasıl yazdınız? Neden H2 değil?**
486 JUnit testi ve 95 psql senaryosu gerçek PostgreSQL'de (`spor_ligi_test`) çalışıyor. H2'de trigger, PL/pgSQL, advisory lock, ICU collation ve pencere fonksiyonlarının bir kısmı yok ya da farklı davranıyor; testler gerçeği göstermezdi. Eşzamanlılık iki thread'in commit ettiği işlemlerle test edildi. Veritabanı adı `_test` ile bitmiyorsa testler başlamıyor, böylece gerçek veri yanlışlıkla silinemiyor.

**15. Sparkline nasıl çiziliyor?**
SQL oyuncunun puanlı maçlarını tarih sırasıyla verir. Java yalnızca koordinatları hesaplar (sabit 1–10 ölçeği, böylece oyuncular karşılaştırılabilir). Thymeleaf inline bir `<svg>` üretir: çizgi, her maç için bir nokta (üzerine gelince tarih, rakip, puan) ve transfer gününde kırmızı dikey çizgi. JavaScript veya kütüphane yok. Trend (yükseliyor/düşüyor) SQL'de `AVG … FILTER (WHERE rn <= 3)` ile hesaplanıyor.

**Yedek sorular (kısa):**
- *Neden `UNION ALL`, `UNION` değil?* `UNION` aynı görünen iki satırı (iki ayrı 1-0 galibiyet) tek satıra indirir ve gereksiz sıralama yapar.
- *`RANK` ile `ROW_NUMBER` farkı?* RANK eşitlere aynı sırayı verir (1, 2, 2, 4); krallarda eşit gol atanlar aynı sırada. ROW_NUMBER her satıra farklı numara verir; form ve serilerde sıralama için.
- *`COUNT(*)` yerine neden `COUNT(s.team_id)`?* LEFT JOIN'de maçsız takımın tek satırı NULL'dur; `COUNT(*)` onu 1 sayardı.
- *Aynı gün kuralı READ COMMITTED'a bağlı mı?* Evet. SERIALIZABLE'da snapshot transaction başında alınır, kilitten sonra bile commit edilen satır görünmez (o seviyede PostgreSQL serileştirme hatası verir). Varsayılan seviye READ COMMITTED'dır.

---

## B. 10 dakikalık demo senaryosu

**Hazırlık (sunumdan önce):**
- Uygulamayı dev profiliyle açın: `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"`.
- Tarayıcıda iki sekme açın: birinde yönetici olarak giriş yapın, diğeri girişsiz (gizli pencere) kalsın.
- Bir hakem hesabı önceden ekli olsun (Kullanıcılar → Hakem ekle).
- pgAdmin veya psql açık olsun (trigger'ı doğrudan göstermek için).
- Örnek veride Güz Futbol Ligi 2026'nın 1–5. turları oynanmış, 6. tur planlı, 7. tur taslak.

| Süre | Sayfa | Ne gösterilecek, ne söylenecek |
|---|---|---|
| 0:00–0:45 | `/` (girişsiz sekme) | Puan durumu. "Bu tablo hiçbir yerde saklanmıyor; tek SQL sorgusuyla, VIEW + LEFT JOIN + GROUP BY ile hesaplanıyor." Lider ve küme düşme vurgusu. Turnuva seçiciyle basketbola geçin: puan kuralı değişiyor (2/1), beraberlik sütunu yok. |
| 0:45–1:45 | `/turnuvalar/3` (yönetici) | Voleybol turnuvasında başvurular: bir başvuruyu onaylayın, birini gerekçeyle reddedin, reddedileni "Yeniden değerlendir" ile geri alın. "Geçiş kuralları serviste ve trigger'da (SL005)." |
| 1:45–3:00 | `/turnuvalar/3` → Fikstür oluştur | Onaylı takımlardan round-robin fikstür üretin (tek devre). Fikstür sayfasında turlar ve bay geçen takımlar. "Bay ayrı tabloda değil; CROSS JOIN + NOT EXISTS ile hesaplanıyor." Turnuva detayına dönün: fikstür oluştuğu için başvurular kapandı (SL004). |
| 3:00–4:30 | `/turnuva/1/fikstur?tur=7` | Tur 7'deki bir taslak maçı **Planla** ile, aynı gün başka maçı olan bir takımın tarihine atayın → Türkçe hata ("aynı gün başka bir maça çıkıyor"). Sonra geçerli bir tarih verin. Ardından **Otomatik planla** → önizleme → kaydet. İlerleme çubuğu güncellenir. |
| 4:30–5:30 | psql / pgAdmin | Aynı kuralı servisi atlayarak gösterin: bir maçın tarihini, takımının aynı gün başka maçı olan bir güne `UPDATE` ile çekin → `SL001` hatası. "Kural veritabanında da var; uygulamayı atlasanız bile geçemezsiniz." (İsterseniz iki psql oturumuyla advisory lock beklemesini gösterin.) |
| 5:30–7:00 | `/mac/21/sonuc` (hakem hesabıyla) | Hakem olarak giriş yapın; navbar'da rol rozeti, planla/iptal düğmeleri yok. Sonuç girin ve oyuncu gollerini bilerek skordan farklı yazın → SL010 Türkçe hatası. Düzeltip kaydedin. Puan durumuna dönün: tablo anında değişti. Hakemle `/turnuvalar/yeni` adresini yazın → Türkçe 403. |
| 7:00–8:15 | `/turnuva/1/istatistikler` | Takım tablosu (iç saha/deplasman, FILTER), son 5 form, seriler ("5 maçtır yenilmiyor": gaps-and-islands). İki takımı seçip karşılaştırın. Aşağıda **Bireysel**: gol kralı, asist, ortalama puan; RANK eşitliği (2, 2, 2, 5) ve mini sparkline'lar. |
| 8:15–9:15 | `/oyuncular/72` | Transferli oyuncu: takım geçmişi (joined_at/left_at), form grafiğinde kırmızı transfer çizgisi, trend "Yükseliyor". Yönetici olarak transfer formunu gösterin (aktif kadroda aynı forma numarası varsa uyarı). Oyuncu 58'de düşen trend. |
| 9:15–10:00 | `/sahalar/1/takvim?hafta=2026-12-05` | Haftalık saha takvimi (generate_series ızgarası): dolu slotlar maç detayına bağlı. Telefon görünümüne geçip (tarayıcı geliştirici araçları, 375 px) saat sütununun sabit kaldığını gösterin. Kapanış: "11 tablo, 11 migration, 10 trigger kuralı, 486 + 95 test, hepsi gerçek PostgreSQL'de." |

**Zaman kalırsa:** `/kullanicilar` (hakem ekleme, pasif yapma), `/olmayan-sayfa` (Türkçe 404), `docs/rapor.md` içindeki ER diyagramı.

**Dikkat:**
- Demo sırasında seed dosyasını değiştirmeyin; dev veritabanı sıfırlanır.
- Ekranda şifre görünmesin: giriş formunu sunumdan önce doldurun.
- Demo verileri değiştirir. Sunumdan önce veritabanının yedeğini alın (`pg_dump`, proje klasörünün dışına); gerekirse yedekten dönersiniz.
