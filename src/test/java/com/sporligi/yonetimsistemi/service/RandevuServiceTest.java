package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.RandevuSatiri;
import com.sporligi.yonetimsistemi.dto.Takvim;
import com.sporligi.yonetimsistemi.entity.VenueReservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * RandevuService (22. adım) ve V12 kuralları. "Şimdi" = GUN (10.01.2027) 00:00.
 * Kullanıcılar: 1 yonetici1, 2 yonetici2, 3 yonetici (ADMIN: randevusu hemen AKTIF), 4 ogrenci1, 5 ogrenci2 (STUDENT), 6 hakem3 (REFEREE).
 */
class RandevuServiceTest extends VeritabaniTestiTemel {

    @TestConfiguration
    static class SabitSaat {
        @Bean
        @Primary
        Clock sabitSaat() {
            return Clock.fixed(GUN.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    @Autowired
    private RandevuService service;

    @Autowired
    private MatchService matchService;

    @Autowired
    private SahaService sahaService;

    @Autowired
    private DbErrorTranslator dbErrorTranslator;

    @BeforeEach
    void kullanicilar() {
        jdbc.update("""
                INSERT INTO users (username, password, role) VALUES
                    ('yonetici1', '-', 'ADMIN'), ('yonetici2', '-', 'ADMIN'), ('yonetici', '-', 'ADMIN'),
                    ('ogrenci1', '-', 'STUDENT'), ('ogrenci2', '-', 'STUDENT'), ('hakem3', '-', 'REFEREE')""");
    }

    private long aktifRandevu() {
        return jdbc.queryForObject("SELECT count(*) FROM venue_reservations WHERE status = 'AKTIF'", Long.class);
    }

    private String dbHatasi(Runnable r) {
        DataAccessException e = catchThrowableOfType(DataAccessException.class, r::run);
        assertThat(e).as("DB işlemi reddetmeli").isNotNull();
        return dbErrorTranslator.translate(e).orElseThrow().getMessage();
    }

    // ------------------------------------------------------------------ randevu alma

    @Test
    @DisplayName("Boş saate randevu: hemen AKTIF; açıklama kırpılır; listede ve takvimde görünür")
    void randevuAl() {
        VenueReservation r = service.randevuAl(SAHA1, GUN, SAAT14, "  Basket   antrenmanı ", "yonetici1");
        assertThat(r.getStatus()).isEqualTo(VenueReservation.AKTIF);
        assertThat(r.getPurpose()).isEqualTo("Basket antrenmanı");

        List<RandevuSatiri> liste = service.liste("yonetici1", false);
        assertThat(liste).singleElement().satisfies(s -> {
            assertThat(s.getSaha()).isEqualTo("Saha 1");
            assertThat(s.getSaat()).isEqualTo(SAAT14);
            assertThat(s.getGecmis()).isFalse();
        });
        assertThat(service.liste("yonetici2", false)).isEmpty();
        assertThat(service.liste("yonetici", true)).hasSize(1);

        Takvim t = sahaService.haftalik(SAHA1, SahaService.haftaBasi(GUN));
        Takvim.Hucre h = t.satirlar().stream().filter(s -> s.saat().equals(SAAT14)).findFirst().orElseThrow()
                .hucreler().stream().filter(x -> x.sutun().gun().equals(GUN)).findFirst().orElseThrow();
        assertThat(h.bos()).isFalse();
        assertThat(h.maclar()).isEmpty();
        assertThat(h.randevu().getRandevuAmac()).isEqualTo("Basket antrenmanı");
        assertThat(h.randevu().getRandevuSahibi()).isEqualTo("yonetici1");
    }

    @Test
    @DisplayName("Kural: geçmiş saat, 09–21 dışı ya da buçuklu saat, kısa açıklama reddedilir")
    void girdiKurallari() {
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN.minusDays(1), SAAT14, "Antrenman", "yonetici1"))
                .hasMessage(RandevuService.GECMIS_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(8, 0), "Antrenman", "yonetici1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(22, 0), "Antrenman", "yonetici1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(14, 30), "Antrenman", "yonetici1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, " a ", "yonetici1"))
                .hasMessage(DbErrorTranslator.RANDEVU_AMAC_MESAJ);
        assertThat(aktifRandevu()).isZero();
    }

    @Test
    @DisplayName("Doluluk: maçlı saat (14:30 maçı 14:00 dilimini doldurur) ve randevulu saat verilmez; başka saha/saat serbest")
    void doluSaat() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, LocalTime.of(14, 30));
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "yonetici1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Saha bu saatte dolu: Takim A – Takim B maçı var.");

        service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "yonetici1");
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT16, "Başka", "yonetici2"))
                .hasMessage(DbErrorTranslator.RANDEVU_DOLU_MESAJ);

        service.randevuAl(SAHA2, GUN, SAAT14, "Antrenman", "yonetici2");
        service.randevuAl(SAHA1, GUN, LocalTime.of(15, 0), "Antrenman", "yonetici2");
        assertThat(aktifRandevu()).isEqualTo(3);
    }

    @Test
    @DisplayName("İptal edilen maç slotu boşaltır")
    void iptalMacSlotuBosaltir() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", mac);
        service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "yonetici1");
        assertThat(aktifRandevu()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ maç planlama ile etkileşim

    @Test
    @DisplayName("Randevulu saate maç planlanamaz (servis ve DB: SL012); randevu iptal edilince planlanır")
    void randevuluSaateMacYok() {
        VenueReservation r = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "yonetici1");
        long mac = matchService.fikstureEkle(LIG, A, B, 1).getId();

        assertThatThrownBy(() -> matchService.planla(mac, SAHA1, GUN, LocalTime.of(14, 45)))
                .hasMessage(DbErrorTranslator.SL012_MESAJ);
        assertThat(durum(mac)).isEqualTo("TASLAK");
        // DB trigger'ı servisten bağımsız
        assertThat(dbHatasi(() -> planliMacEkleSql(LIG, C, D, SAHA1, GUN, SAAT14))).isEqualTo(DbErrorTranslator.SL012_MESAJ);

        service.iptal(r.getId(), "yonetici1", false);
        matchService.planla(mac, SAHA1, GUN, SAAT14);
        assertThat(durum(mac)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("DB: maçlı dilime randevu (SL011) ve iki aktif randevu (ux_venue_reservations_slot) yazılamaz; CHECK'ler")
    void dbKurallari() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, LocalTime.of(10, 15));
        String ekle = """
                INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id)
                VALUES (?, ?, ?, ?, 1)""";
        assertThat(dbHatasi(() -> jdbc.update(ekle, SAHA1, GUN, LocalTime.of(10, 0), "Antrenman")))
                .isEqualTo(DbErrorTranslator.SL011_MESAJ);

        jdbc.update(ekle, SAHA1, GUN, SAAT14, "Antrenman");
        assertThat(dbHatasi(() -> jdbc.update(ekle, SAHA1, GUN, SAAT14, "Başka")))
                .isEqualTo(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        assertThat(dbHatasi(() -> jdbc.update(ekle, SAHA1, GUN, LocalTime.of(14, 30), "Antrenman")))
                .isEqualTo(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThat(dbHatasi(() -> jdbc.update(ekle, SAHA1, GUN, LocalTime.of(7, 0), "Antrenman")))
                .isEqualTo(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThat(dbHatasi(() -> jdbc.update(ekle, SAHA1, GUN, SAAT16, "  ")))
                .isEqualTo(DbErrorTranslator.RANDEVU_AMAC_MESAJ);
        // İptal edilmiş randevu dilimi tutmaz: aynı saate yeni randevu yazılabilir
        jdbc.update("UPDATE venue_reservations SET status = 'IPTAL', cancelled_at = now()");
        jdbc.update(ekle, SAHA1, GUN, SAAT14, "Yeni");
        assertThat(aktifRandevu()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ iptal

    @Test
    @DisplayName("İptal: yalnızca alan kişi ya da ADMIN; iki kez iptal edilmez; geçmiş randevu iptal edilmez")
    void iptal() {
        long r1 = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "yonetici1").getId();
        long r2 = service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "yonetici1").getId();

        assertThatThrownBy(() -> service.iptal(r1, "yonetici2", false)).hasMessage(RandevuService.YETKI_MESAJ);
        assertThat(service.iptal(r1, "YONETICI1", false).getStatus()).isEqualTo(VenueReservation.IPTAL);
        assertThatThrownBy(() -> service.iptal(r1, "yonetici1", false)).hasMessage(RandevuService.IPTAL_EDILMIS_MESAJ);
        assertThat(service.iptal(r2, "yonetici", true).getCancelledAt()).isNotNull();

        jdbc.update("""
                INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id)
                VALUES (1, '2027-01-09', '14:00', 'Dünkü', 1)""");
        long gecmis = jdbc.queryForObject("SELECT max(id) FROM venue_reservations", Long.class);
        assertThatThrownBy(() -> service.iptal(gecmis, "yonetici1", false)).hasMessage(RandevuService.BASLAMIS_MESAJ);
        assertThat(service.liste("yonetici1", false)).filteredOn(s -> s.getId() == gecmis).singleElement()
                .satisfies(s -> assertThat(s.getGecmis()).isTrue());
    }

    @Test
    @DisplayName("Randevusu olan saha silinemez (iptal edilenler dahil)")
    void sahaSilinemez() {
        long r = service.randevuAl(SAHA2, GUN, SAAT14, "Antrenman", "yonetici1").getId();
        service.iptal(r, "yonetici1", false);
        assertThat(sahaService.silmeEngeli(SAHA2)).hasValue("Sahanın 1 randevusu (iptal edilenler dahil) olduğu için silinemez.");
    }

    // ------------------------------------------------------------------ eşzamanlılık

    private List<String> ayniAnda(Runnable a, Runnable b) throws Exception {
        List<String> hatalar = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch basla = new CountDownLatch(1);
        ExecutorService havuz = Executors.newFixedThreadPool(2);
        for (Runnable is : List.of(a, b)) {
            havuz.submit(() -> {
                try {
                    basla.await();
                    is.run();
                } catch (BusinessRuleException e) {
                    hatalar.add(e.getMessage());
                } catch (Throwable e) {
                    hatalar.add("BEKLENMEYEN: " + e);
                }
            });
        }
        basla.countDown();
        havuz.shutdown();
        assertThat(havuz.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        return hatalar;
    }

    @Test
    @DisplayName("Eşzamanlı: aynı slota iki randevu → biri kazanır, diğeri Türkçe hata")
    void eszamanliIkiRandevu() throws Exception {
        List<String> hatalar = ayniAnda(
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "Birinci", "yonetici1"),
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "İkinci", "yonetici2"));
        assertThat(hatalar).containsExactly(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        assertThat(aktifRandevu()).isEqualTo(1);
    }

    @Test
    @DisplayName("Eşzamanlı: aynı dilime maç planlama ve randevu → yalnızca biri yazılır (saha kilidi 4244)")
    void eszamanliMacVeRandevu() throws Exception {
        long mac = matchService.fikstureEkle(LIG, A, B, 1).getId();
        List<String> hatalar = ayniAnda(
                () -> matchService.planla(mac, SAHA1, GUN, LocalTime.of(14, 30)),
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "yonetici1"));
        assertThat(hatalar).hasSize(1).first().satisfies(m -> assertThat(m).isIn(
                DbErrorTranslator.SL011_MESAJ, DbErrorTranslator.SL012_MESAJ,
                "Saha bu saatte dolu: Takim A – Takim B maçı var."));
        long planli = jdbc.queryForObject("SELECT count(*) FROM matches WHERE status = 'PLANLANDI'", Long.class);
        assertThat(planli + aktifRandevu()).isEqualTo(1);
    }
    // ------------------------------------------------------------------ 23. adım: öğrenci ve hakem istekleri, yönetici onayı

    @Autowired
    private KullaniciService kullaniciService;

    private String durumu(long id) {
        return jdbc.queryForObject("SELECT status FROM venue_reservations WHERE id = ?", String.class, id);
    }

    @Test
    @DisplayName("Öğrenci ve hakem isteği BEKLEMEDE; slotu doldurmaz; aynı kişi aynı saate ikinci istek gönderemez")
    void istekBekler() {
        long o1 = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "ogrenci1").getId();
        long h = service.randevuAl(SAHA1, GUN, SAAT14, "Hakem antrenmanı", "hakem3").getId();
        assertThat(durumu(o1)).isEqualTo("BEKLEMEDE");
        assertThat(durumu(h)).isEqualTo("BEKLEMEDE");
        assertThat(aktifRandevu()).isZero();
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, "Tekrar", "ogrenci1"))
                .hasMessage(DbErrorTranslator.ISTEK_VAR_MESAJ);
        assertThat(service.bekleyenSayisi()).isEqualTo(2);
        assertThat(service.bekleyenler()).hasSize(2).allSatisfy(s -> {
            assertThat(s.getRakipIstek()).isEqualTo(1);
            assertThat(s.getSlotDolu()).isFalse();
        });

        Takvim t = sahaService.haftalik(SAHA1, SahaService.haftaBasi(GUN));
        assertThat(t.satirlar().stream().filter(s -> s.saat().equals(SAAT14)).findFirst().orElseThrow()
                .hucreler().stream().filter(x -> x.sutun().gun().equals(GUN)).findFirst().orElseThrow().bos())
                .as("bekleyen istek slotu doldurmaz").isTrue();
    }

    @Test
    @DisplayName("Onay: istek AKTIF olur, aynı saatin diğer istekleri 'başka isteğe verildi' gerekçesiyle reddedilir")
    void onay() {
        long o1 = service.randevuAl(SAHA1, GUN, SAAT14, "Birinci", "ogrenci1").getId();
        long o2 = service.randevuAl(SAHA1, GUN, SAAT14, "İkinci", "ogrenci2").getId();
        long baska = service.randevuAl(SAHA1, GUN, SAAT16, "Başka saat", "ogrenci2").getId();

        service.onayla(o1, "yonetici");
        assertThat(durumu(o1)).isEqualTo("AKTIF");
        assertThat(durumu(o2)).isEqualTo("REDDEDILDI");
        assertThat(durumu(baska)).isEqualTo("BEKLEMEDE");
        assertThat(jdbc.queryForObject("SELECT review_note FROM venue_reservations WHERE id = ?", String.class, o2))
                .isEqualTo(RandevuService.BASKA_ISTEGE_VERILDI);
        assertThat(jdbc.queryForObject("SELECT reviewed_by FROM venue_reservations WHERE id = ?", Long.class, o1)).isEqualTo(3);
        assertThatThrownBy(() -> service.onayla(o1, "yonetici")).hasMessage(RandevuService.BEKLEMIYOR_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, "Geç", "hakem3"))
                .hasMessage(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        assertThat(service.liste("ogrenci2", false)).extracting(RandevuSatiri::getDurum)
                .containsExactlyInAnyOrder("BEKLEMEDE", "REDDEDILDI");
    }

    @Test
    @DisplayName("Onay: istekten sonra o saate maç planlandıysa onaylanmaz (servis ve DB SL011)")
    void onaydaMacVar() {
        long o1 = service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "ogrenci1").getId();
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT16);
        assertThat(service.bekleyenler()).singleElement().satisfies(s -> assertThat(s.getSlotDolu()).isTrue());
        assertThatThrownBy(() -> service.onayla(o1, "yonetici")).hasMessage("Saha bu saatte dolu: Takim A – Takim B maçı var.");
        assertThat(durumu(o1)).isEqualTo("BEKLEMEDE");
        assertThat(dbHatasi(() -> jdbc.update("UPDATE venue_reservations SET status = 'AKTIF' WHERE id = ?", o1)))
                .isEqualTo(DbErrorTranslator.SL011_MESAJ);
    }

    @Test
    @DisplayName("Ret: gerekçe kaydedilir; reddedilen istek iptal edilmez; öğrenci bekleyen isteğini iptal edebilir")
    void retVeIptal() {
        long o1 = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "ogrenci1").getId();
        long o2 = service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "ogrenci1").getId();
        service.reddet(o1, "yonetici", "  Saha bakımda  ");
        assertThat(service.liste("ogrenci1", false)).filteredOn(s -> s.getId() == o1).singleElement()
                .satisfies(s -> assertThat(s.getGerekce()).isEqualTo("Saha bakımda"));
        assertThatThrownBy(() -> service.iptal(o1, "ogrenci1", false)).hasMessage(RandevuService.REDDEDILMIS_MESAJ);
        assertThatThrownBy(() -> service.reddet(o1, "yonetici", null)).hasMessage(RandevuService.BEKLEMIYOR_MESAJ);
        service.iptal(o2, "ogrenci1", false);
        assertThat(durumu(o2)).isEqualTo("IPTAL");
        assertThat(service.bekleyenSayisi()).isZero();
    }

    @Test
    @DisplayName("Öğrenci kaydı: rol STUDENT, şifre BCrypt; şifreler aynı değilse ve ad kuralına uymazsa kayıt yok")
    void ogrenciKaydi() {
        assertThat(kullaniciService.ogrenciKaydi("ogr.yeni", "gizli-sifre-1", "gizli-sifre-1").getRole()).isEqualTo("STUDENT");
        assertThat(jdbc.queryForObject("SELECT password FROM users WHERE username = 'ogr.yeni'", String.class)).startsWith("$2");
        assertThatThrownBy(() -> kullaniciService.ogrenciKaydi("ogr2", "gizli-sifre-1", "baska-sifre-1"))
                .hasMessage(KullaniciService.SIFRE_ESLESMIYOR);
        assertThatThrownBy(() -> kullaniciService.ogrenciKaydi("ÖĞR", "gizli-sifre-1", "gizli-sifre-1"))
                .hasMessage(KullaniciService.AD_KURALI);
        assertThatThrownBy(() -> kullaniciService.ogrenciKaydi("OGR.YENI", "gizli-sifre-1", "gizli-sifre-1"))
                .hasMessage(KullaniciService.AD_KULLANILIYOR);
    }
}
