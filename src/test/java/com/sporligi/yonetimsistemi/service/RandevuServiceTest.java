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
 * Kullanıcılar: 1 hakem1 (REFEREE), 2 hakem2 (REFEREE), 3 yonetici (ADMIN). Şifre sütunu sınamada kullanılmaz.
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
                    ('hakem1', '-', 'REFEREE'), ('hakem2', '-', 'REFEREE'), ('yonetici', '-', 'ADMIN')""");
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
        VenueReservation r = service.randevuAl(SAHA1, GUN, SAAT14, "  Basket   antrenmanı ", "hakem1");
        assertThat(r.getStatus()).isEqualTo(VenueReservation.AKTIF);
        assertThat(r.getPurpose()).isEqualTo("Basket antrenmanı");

        List<RandevuSatiri> liste = service.liste("hakem1", false);
        assertThat(liste).singleElement().satisfies(s -> {
            assertThat(s.getSaha()).isEqualTo("Saha 1");
            assertThat(s.getSaat()).isEqualTo(SAAT14);
            assertThat(s.getGecmis()).isFalse();
        });
        assertThat(service.liste("hakem2", false)).isEmpty();
        assertThat(service.liste("yonetici", true)).hasSize(1);

        Takvim t = sahaService.haftalik(SAHA1, SahaService.haftaBasi(GUN));
        Takvim.Hucre h = t.satirlar().stream().filter(s -> s.saat().equals(SAAT14)).findFirst().orElseThrow()
                .hucreler().stream().filter(x -> x.sutun().gun().equals(GUN)).findFirst().orElseThrow();
        assertThat(h.bos()).isFalse();
        assertThat(h.maclar()).isEmpty();
        assertThat(h.randevu().getRandevuAmac()).isEqualTo("Basket antrenmanı");
        assertThat(h.randevu().getRandevuSahibi()).isEqualTo("hakem1");
    }

    @Test
    @DisplayName("Kural: geçmiş saat, 09–21 dışı ya da buçuklu saat, kısa açıklama reddedilir")
    void girdiKurallari() {
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN.minusDays(1), SAAT14, "Antrenman", "hakem1"))
                .hasMessage(RandevuService.GECMIS_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(8, 0), "Antrenman", "hakem1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(22, 0), "Antrenman", "hakem1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, LocalTime.of(14, 30), "Antrenman", "hakem1"))
                .hasMessage(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, " a ", "hakem1"))
                .hasMessage(DbErrorTranslator.RANDEVU_AMAC_MESAJ);
        assertThat(aktifRandevu()).isZero();
    }

    @Test
    @DisplayName("Doluluk: maçlı saat (14:30 maçı 14:00 dilimini doldurur) ve randevulu saat verilmez; başka saha/saat serbest")
    void doluSaat() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, LocalTime.of(14, 30));
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "hakem1"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Saha bu saatte dolu: Takim A – Takim B maçı var.");

        service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "hakem1");
        assertThatThrownBy(() -> service.randevuAl(SAHA1, GUN, SAAT16, "Başka", "hakem2"))
                .hasMessage(DbErrorTranslator.RANDEVU_DOLU_MESAJ);

        service.randevuAl(SAHA2, GUN, SAAT14, "Antrenman", "hakem2");
        service.randevuAl(SAHA1, GUN, LocalTime.of(15, 0), "Antrenman", "hakem2");
        assertThat(aktifRandevu()).isEqualTo(3);
    }

    @Test
    @DisplayName("İptal edilen maç slotu boşaltır")
    void iptalMacSlotuBosaltir() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", mac);
        service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "hakem1");
        assertThat(aktifRandevu()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ maç planlama ile etkileşim

    @Test
    @DisplayName("Randevulu saate maç planlanamaz (servis ve DB: SL012); randevu iptal edilince planlanır")
    void randevuluSaateMacYok() {
        VenueReservation r = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "hakem1");
        long mac = matchService.fikstureEkle(LIG, A, B, 1).getId();

        assertThatThrownBy(() -> matchService.planla(mac, SAHA1, GUN, LocalTime.of(14, 45)))
                .hasMessage(DbErrorTranslator.SL012_MESAJ);
        assertThat(durum(mac)).isEqualTo("TASLAK");
        // DB trigger'ı servisten bağımsız
        assertThat(dbHatasi(() -> planliMacEkleSql(LIG, C, D, SAHA1, GUN, SAAT14))).isEqualTo(DbErrorTranslator.SL012_MESAJ);

        service.iptal(r.getId(), "hakem1", false);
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
        long r1 = service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "hakem1").getId();
        long r2 = service.randevuAl(SAHA1, GUN, SAAT16, "Antrenman", "hakem1").getId();

        assertThatThrownBy(() -> service.iptal(r1, "hakem2", false)).hasMessage(RandevuService.YETKI_MESAJ);
        assertThat(service.iptal(r1, "HAKEM1", false).getStatus()).isEqualTo(VenueReservation.IPTAL);
        assertThatThrownBy(() -> service.iptal(r1, "hakem1", false)).hasMessage(RandevuService.IPTAL_EDILMIS_MESAJ);
        assertThat(service.iptal(r2, "yonetici", true).getCancelledAt()).isNotNull();

        jdbc.update("""
                INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id)
                VALUES (1, '2027-01-09', '14:00', 'Dünkü', 1)""");
        long gecmis = jdbc.queryForObject("SELECT max(id) FROM venue_reservations", Long.class);
        assertThatThrownBy(() -> service.iptal(gecmis, "hakem1", false)).hasMessage(RandevuService.BASLAMIS_MESAJ);
        assertThat(service.liste("hakem1", false)).filteredOn(s -> s.getId() == gecmis).singleElement()
                .satisfies(s -> assertThat(s.getGecmis()).isTrue());
    }

    @Test
    @DisplayName("Randevusu olan saha silinemez (iptal edilenler dahil)")
    void sahaSilinemez() {
        long r = service.randevuAl(SAHA2, GUN, SAAT14, "Antrenman", "hakem1").getId();
        service.iptal(r, "hakem1", false);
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
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "Birinci", "hakem1"),
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "İkinci", "hakem2"));
        assertThat(hatalar).containsExactly(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        assertThat(aktifRandevu()).isEqualTo(1);
    }

    @Test
    @DisplayName("Eşzamanlı: aynı dilime maç planlama ve randevu → yalnızca biri yazılır (saha kilidi 4244)")
    void eszamanliMacVeRandevu() throws Exception {
        long mac = matchService.fikstureEkle(LIG, A, B, 1).getId();
        List<String> hatalar = ayniAnda(
                () -> matchService.planla(mac, SAHA1, GUN, LocalTime.of(14, 30)),
                () -> service.randevuAl(SAHA1, GUN, SAAT14, "Antrenman", "hakem1"));
        assertThat(hatalar).hasSize(1).first().satisfies(m -> assertThat(m).isIn(
                DbErrorTranslator.SL011_MESAJ, DbErrorTranslator.SL012_MESAJ,
                "Saha bu saatte dolu: Takim A – Takim B maçı var."));
        long planli = jdbc.queryForObject("SELECT count(*) FROM matches WHERE status = 'PLANLANDI'", Long.class);
        assertThat(planli + aktifRandevu()).isEqualTo(1);
    }
}
