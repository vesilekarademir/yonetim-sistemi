package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.SahaForm;
import com.sporligi.yonetimsistemi.dto.SahaListeSatiri;
import com.sporligi.yonetimsistemi.dto.Takvim;
import com.sporligi.yonetimsistemi.entity.Venue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * SahaService (18. adım): saha CRUD kuralları ve takvim ızgaraları. "Bugün" GUN = 10.01.2027 (pazar).
 * Temel veri: Saha 1 ve Saha 2 her spora uygun; Lig ve Kupa FUTBOL.
 */
class SahaServiceTest extends VeritabaniTestiTemel {

    @TestConfiguration
    static class SabitSaat {
        @Bean
        @Primary
        Clock sabitSaat() {
            return Clock.fixed(GUN.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    @Autowired
    private SahaService sahaService;

    @Autowired
    private DbErrorTranslator dbErrorTranslator;

    private static SahaForm form(String ad, Integer kapasite, String... sporlar) {
        SahaForm f = new SahaForm();
        f.setAd(ad);
        f.setKapasite(kapasite);
        f.setSporlar(List.of(sporlar));
        return f;
    }

    private List<String> sporlar(long saha) {
        return jdbc.queryForList("SELECT sport_type FROM venue_sports WHERE venue_id = ? ORDER BY sport_type", String.class, saha);
    }

    // ------------------------------------------------------------------ CRUD

    @Test
    @DisplayName("Ekleme: ad kırpılır, seçilen sporlar venue_sports'a yazılır")
    void ekleme() {
        Venue v = sahaService.olustur(form("  Yeni   Salon ", 200, "BASKETBOL", "VOLEYBOL"));
        assertThat(v.getName()).isEqualTo("Yeni Salon");
        assertThat(sporlar(v.getId())).containsExactly("BASKETBOL", "VOLEYBOL");
    }

    @Test
    @DisplayName("Kural: en az bir spor türü (geçersiz kodlar yok sayılır)")
    void sporZorunlu() {
        assertThatThrownBy(() -> sahaService.olustur(form("Salon", null))).hasMessage(SahaService.SPOR_SECIN);
        assertThatThrownBy(() -> sahaService.olustur(form("Salon", null, "TENIS"))).hasMessage(SahaService.SPOR_SECIN);
    }

    @Test
    @DisplayName("Kural: saha adı tekil (Türkçe büyük-küçük harf farkı gözetmeden); DB kısıtı da Türkçe mesaja çevrilir")
    void adTekil() {
        sahaService.olustur(form("Işık Salonu", null, "VOLEYBOL"));
        assertThatThrownBy(() -> sahaService.olustur(form("IŞIK SALONU", null, "VOLEYBOL")))
                .hasMessage(DbErrorTranslator.SAHA_ADI_MESAJ);
        assertThatThrownBy(() -> sahaService.guncelle(SAHA2, form("saha 1", null, "FUTBOL")))
                .hasMessage(DbErrorTranslator.SAHA_ADI_MESAJ);
        DataAccessException e = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO venues (name) VALUES ('Saha 1')"));
        assertThat(dbErrorTranslator.translate(e).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.SAHA_ADI_MESAJ);
        DataAccessException k = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO venues (name, capacity) VALUES ('X', 0)"));
        assertThat(dbErrorTranslator.translate(k).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.SAHA_KAPASITE_MESAJ);
    }

    @Test
    @DisplayName("Düzenleme: spor kutucukları venue_sports satırlarını günceller")
    void duzenleme() {
        sahaService.guncelle(SAHA2, form("Saha 2", 50, "VOLEYBOL"));
        assertThat(sporlar(SAHA2)).containsExactly("VOLEYBOL");
        assertThat(jdbc.queryForObject("SELECT capacity FROM venues WHERE id = 2", Integer.class)).isEqualTo(50);
    }

    @Test
    @DisplayName("Kural: sahada iptal edilmemiş maçı olan spor türü kaldırılamaz (SL007 tutarlılığı); iptal maç engel değil")
    void sporKaldirma() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        assertThatThrownBy(() -> sahaService.guncelle(SAHA1, form("Saha 1", 100, "BASKETBOL")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Sahada Futbol turnuvalarına ait 1 iptal edilmemiş maç var; bu spor türü kaldırılamaz.");
        assertThat(sporlar(SAHA1)).contains("FUTBOL");

        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", mac);
        sahaService.guncelle(SAHA1, form("Saha 1", 100, "BASKETBOL"));
        assertThat(sporlar(SAHA1)).containsExactly("BASKETBOL");
    }

    @Test
    @DisplayName("Silme: maçı olmayan saha silinir (sporları CASCADE); iptal maçı olan bile silinemez")
    void silme() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", mac);
        assertThat(sahaService.silmeEngeli(SAHA1)).contains("Sahaya atanmış 1 maç (iptal edilenler dahil) olduğu için silinemez.");
        assertThatThrownBy(() -> sahaService.sil(SAHA1)).isInstanceOf(BusinessRuleException.class);

        sahaService.sil(SAHA2);
        assertThat(sahaService.bul(SAHA2)).isEmpty();
        assertThat(sporlar(SAHA2)).isEmpty();
    }

    @Test
    @DisplayName("Liste: sporlar string_agg ile, maç sayıları (iptal hariç, yaklaşan, tümü) LEFT JOIN + COUNT FILTER ile")
    void liste() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);                       // bugün: yaklaşan
        planliMacEkleSql(LIG, C, D, SAHA1, GUN.minusDays(2), SAAT14);          // geçmiş
        long iptal = planliMacEkleSql(LIG, A, C, SAHA1, GUN.plusDays(3), SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        jdbc.update("DELETE FROM venue_sports WHERE venue_id = 2 AND sport_type <> 'VOLEYBOL'");

        List<SahaListeSatiri> l = sahaService.liste();
        SahaListeSatiri s1 = l.get(0);
        assertThat(s1.getSporlar()).isEqualTo("BASKETBOL,FUTBOL,VOLEYBOL");
        assertThat(List.of(s1.getAktifMac(), s1.getYaklasanMac(), s1.getTumMac())).containsExactly(2L, 1L, 3L);
        assertThat(l.get(1).getSporlar()).isEqualTo("VOLEYBOL");
        assertThat(l.get(1).getTumMac()).isZero();
    }

    // ------------------------------------------------------------------ takvim

    @Test
    @DisplayName("Haftalık takvim: pazartesi–pazar × 09–21 saatleri (generate_series); boş slotlar dahil, bugün işaretli")
    void haftalikIzgara() {
        Takvim t = sahaService.haftalik(SAHA1, GUN);   // 10.01.2027 pazar → hafta 04–10.01
        assertThat(t.sutunlar()).extracting(Takvim.Sutun::gun).first().isEqualTo(LocalDate.of(2027, 1, 4));
        assertThat(t.sutunlar()).hasSize(7).extracting(Takvim.Sutun::baslik).containsExactly("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz");
        assertThat(t.sutunlar().get(6).bugun()).isTrue();
        assertThat(t.satirlar()).hasSize(13).extracting(Takvim.Satir::saat).first().isEqualTo(LocalTime.of(9, 0));
        assertThat(t.doluSlot()).isZero();
        assertThat(t.toplamSlot()).isEqualTo(91);
    }

    @Test
    @DisplayName("Haftalık takvim: maç başladığı saatin dilimine düşer, aralık dışı saat eklenir, iptal ve başka saha görünmez")
    void haftalikMaclar() {
        planliMacEkleSql(LIG, A, B, SAHA1, LocalDate.of(2027, 1, 5), LocalTime.of(14, 30));
        planliMacEkleSql(LIG, C, D, SAHA1, LocalDate.of(2027, 1, 5), LocalTime.of(14, 0));
        planliMacEkleSql(KUPA, A, B, SAHA1, LocalDate.of(2027, 1, 8), LocalTime.of(22, 15));
        long iptal = planliMacEkleSql(LIG, A, C, SAHA1, LocalDate.of(2027, 1, 7), SAAT16);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        planliMacEkleSql(LIG, B, D, SAHA2, LocalDate.of(2027, 1, 7), SAAT16);
        planliMacEkleSql(LIG, A, D, SAHA1, LocalDate.of(2027, 1, 12), SAAT14);   // sonraki hafta

        Takvim t = sahaService.haftalik(SAHA1, LocalDate.of(2027, 1, 6));
        assertThat(t.satirlar()).extracting(Takvim.Satir::saat).last().isEqualTo(LocalTime.of(22, 0));
        Takvim.Satir s14 = t.satirlar().stream().filter(s -> s.saat().equals(LocalTime.of(14, 0))).findFirst().orElseThrow();
        assertThat(s14.hucreler().get(1).maclar()).extracting(m -> m.getMatchTime().toString())
                .containsExactly("14:00", "14:30");
        assertThat(t.doluSlot()).isEqualTo(2);   // salı 14:00 (iki maç tek hücre) ve cuma 22:00
    }

    @Test
    @DisplayName("Günlük doluluk: bütün sahalar × saatler; her sahanın kendi maçı kendi sütununda")
    void gunluk() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        planliMacEkleSql(KUPA, A, B, SAHA2, GUN, SAAT16);   // başka turnuva: aynı gün olabilir

        Takvim t = sahaService.gunluk(GUN);
        assertThat(t.sutunlar()).extracting(Takvim.Sutun::baslik).containsExactly("Saha 1", "Saha 2");
        assertThat(t.toplamSlot()).isEqualTo(26);
        assertThat(t.satirlar()).filteredOn(s -> s.hucreler().stream().anyMatch(h -> !h.bos()))
                .extracting(s -> s.saat() + ":" + (s.hucreler().get(0).bos() ? "-" : "1") + (s.hucreler().get(1).bos() ? "-" : "2"))
                .containsExactly("14:00:1-", "16:00:-2");
    }
}
