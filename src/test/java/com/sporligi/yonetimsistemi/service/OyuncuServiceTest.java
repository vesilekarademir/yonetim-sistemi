package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.OyuncuForm;
import com.sporligi.yonetimsistemi.dto.OyuncuListeSatiri;
import com.sporligi.yonetimsistemi.dto.OyuncuSezonToplami;
import com.sporligi.yonetimsistemi.entity.Player;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** OyuncuService ve oyuncu sorguları (14. adım). Temel veri: VeritabaniTestiTemel. */
class OyuncuServiceTest extends VeritabaniTestiTemel {

    @Autowired
    private OyuncuService oyuncuService;

    @Autowired
    private DbErrorTranslator dbErrorTranslator;

    private static OyuncuForm form(String ad, String soyad, String no) {
        OyuncuForm f = new OyuncuForm();
        f.setAd(ad);
        f.setSoyad(soyad);
        f.setOgrenciNo(no);
        return f;
    }

    private void istatistik(long mac, long oyuncu, long takim, int gol, int asist, String puan) {
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals, assists, rating) VALUES (?, ?, ?, ?, ?, ?)",
                mac, oyuncu, takim, gol, asist, new BigDecimal(puan));
    }

    @Test
    @DisplayName("Liste: Türkçe büyük-küçük harf duyarsız arama (İ/i, I/ı) ve öğrenci no ile arama")
    void arama() {
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('İsmail', 'Işık', '2023001')");
        assertThat(oyuncuService.liste("ismail", null)).extracting(OyuncuListeSatiri::getAd).containsExactly("İsmail Işık");
        assertThat(oyuncuService.liste("IŞIK", null)).hasSize(1);
        assertThat(oyuncuService.liste("2023", null)).hasSize(1);
        assertThat(oyuncuService.liste("  ", null)).hasSize(3);
        assertThat(oyuncuService.liste("yok-boyle", null)).isEmpty();
    }

    @Test
    @DisplayName("Liste: takım filtresi aktif kadroya bakar (ayrılan oyuncu çıkmaz); takımsız oyuncunun takımı boş")
    void takimFiltresi() {
        List<OyuncuListeSatiri> a = oyuncuService.liste(null, A);
        assertThat(a).extracting(o -> o.getAd() + "#" + o.getForma()).containsExactly("Veli Aktif#9");
        OyuncuListeSatiri ayrilmis = oyuncuService.liste("Ayrilmis", null).get(0);
        assertThat(ayrilmis.getTakimId()).isNull();
        assertThat(ayrilmis.getMacSayisi()).isZero();
    }

    @Test
    @DisplayName("Ekleme: boş öğrenci no NULL saklanır; birden çok oyuncu numarasız olabilir")
    void numarasiz() {
        Player p1 = oyuncuService.olustur(form("Ayse", "Kara", " "));
        oyuncuService.olustur(form("Fatma", "Ak", null));
        assertThat(jdbc.queryForObject("SELECT student_number FROM players WHERE id = ?", String.class, p1.getId())).isNull();
    }

    @Test
    @DisplayName("Öğrenci numarası tekil: ekleme ve düzenlemede Türkçe hata, kendi numarasını koruyabilir")
    void ogrenciNoTekil() {
        assertThatThrownBy(() -> oyuncuService.olustur(form("X", "Y", "T1")))
                .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.OGRENCI_NO_MESAJ);
        assertThatThrownBy(() -> oyuncuService.guncelle(OYUNCU_AKTIF, form("Veli", "Aktif", "T1")))
                .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.OGRENCI_NO_MESAJ);
        oyuncuService.guncelle(OYUNCU_AKTIF, form("Veli", "Aktifoglu", "T2"));
        assertThat(jdbc.queryForObject("SELECT last_name FROM players WHERE id = 2", String.class)).isEqualTo("Aktifoglu");
    }

    @Test
    @DisplayName("Kadro kısıtları (servisi atlayan kayıt) Türkçe mesaja çevrilir")
    void kadroKisitlariCevrilir() {
        DataAccessException no = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('a', 'b', 'T2')"));
        assertThat(dbErrorTranslator.translate(no).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.OGRENCI_NO_MESAJ);

        DataAccessException aktif = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (2, 2, 1, '2027-01-01')"));
        assertThat(dbErrorTranslator.translate(aktif).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.AKTIF_KAYIT_MESAJ);

        DataAccessException forma = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (1, 1, 9, '2027-01-06')"));
        assertThat(dbErrorTranslator.translate(forma).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.FORMA_DOLU_MESAJ);

        DataAccessException donem = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("UPDATE team_players SET left_at = '2026-11-01' WHERE player_id = 2"));
        assertThat(dbErrorTranslator.translate(donem).orElseThrow().getMessage()).isEqualTo(DbErrorTranslator.KADRO_TARIH_MESAJ);
    }

    @Test
    @DisplayName("Takım geçmişi katılış sırasıyla; aktif kayıt ayrılışsız")
    void takimGecmisi() {
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (2, 1, 4, '2027-01-05')");
        assertThat(oyuncuService.takimGecmisi(OYUNCU_AYRILMIS)).extracting(k -> k.getTakim() + ":" + k.getJoinedAt() + "-" + k.getLeftAt())
                .containsExactly("Takim A:2026-12-01-2027-01-05", "Takim B:2027-01-05-null");
    }

    @Test
    @DisplayName("Maç maç istatistik tarih sırasıyla; sezon toplamları turnuva ve spor türü bazında (ROLLUP), gol ile sayı toplanmaz")
    void istatistiklerVeToplamlar() {
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Basket', 'BASKETBOL', '2027-01-01', '2027-01-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (3, 1, 'ONAYLANDI'), (3, 2, 'ONAYLANDI')");
        long lig2 = planliMacEkleSql(LIG, A, B, SAHA1, LocalDate.of(2027, 1, 8), SAAT14);
        long lig1 = planliMacEkleSql(LIG, B, A, SAHA1, LocalDate.of(2027, 1, 3), SAAT14);
        long kupa = planliMacEkleSql(KUPA, A, B, SAHA1, LocalDate.of(2027, 1, 5), SAAT14);
        long basket = planliMacEkleSql(3, A, B, SAHA1, LocalDate.of(2027, 1, 6), SAAT14);
        istatistik(lig1, OYUNCU_AKTIF, A, 1, 0, "6.5");
        istatistik(lig2, OYUNCU_AKTIF, A, 2, 1, "8.0");
        istatistik(kupa, OYUNCU_AKTIF, A, 0, 2, "7.0");
        istatistik(basket, OYUNCU_AKTIF, A, 18, 4, "9.0");

        assertThat(oyuncuService.macIstatistikleri(OYUNCU_AKTIF)).extracting(m -> m.getMatchDate().getDayOfMonth() + ":" + m.getGol())
                .containsExactly("3:1", "5:0", "6:18", "8:2");

        List<OyuncuSezonToplami> t = oyuncuService.sezonToplamlari(OYUNCU_AKTIF);
        assertThat(t).extracting(s -> s.getSporTuru() + "|" + s.getTurnuva() + "|" + s.getMac() + "|" + s.getGol() + "|"
                        + s.getAsist() + "|" + s.getOrtalamaPuan() + "|" + s.getToplamSatiri())
                .containsExactly(
                        "BASKETBOL|Basket|1|18|4|9.0|false",
                        "BASKETBOL|Toplam|1|18|4|9.0|true",
                        "FUTBOL|Lig|2|3|1|7.3|false",       // (6,5 + 8,0) / 2 = 7,25 → 7,3
                        "FUTBOL|Kupa|1|0|2|7.0|false",
                        "FUTBOL|Toplam|3|3|3|7.2|true");    // 21,5 / 3 = 7,17 → 7,2
    }
}
