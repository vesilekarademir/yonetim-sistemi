package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import com.sporligi.yonetimsistemi.entity.Tournament;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Native SQL puan tablosu (StandingRepository) spor_ligi_test üzerinde.
 * Temel veri için VeritabaniTestiTemel'e bakın: Lig'de A–D ONAYLANDI, E BEKLEMEDE; Kupa'da A, B.
 */
class PuanDurumuTest extends VeritabaniTestiTemel {

    @Autowired
    private StandingService service;

    /** Her maç ayrı bir günde oynanır; böylece SL001 ve saha slotu kısıtlarına takılmaz. */
    private int gunSayaci;

    @BeforeEach
    void sayaciSifirla() {
        gunSayaci = 0;
    }

    /** Servisi atlayarak OYNANDI bir maç ve sonucunu SQL ile ekler. */
    private long oynanmisMac(long turnuva, long ev, long dep, int evSkor, int depSkor) {
        long id = planliMacEkleSql(turnuva, ev, dep, SAHA1, GUN.plusDays(gunSayaci++), SAAT14);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", id);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, ?, ?)", id, evSkor, depSkor);
        return id;
    }

    private long turnuvaEkle(String ad, String spor, long... onayliTakimlar) {
        long id = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, ?, '2027-01-01', '2027-01-31') RETURNING id""", Long.class, ad, spor);
        for (long takim : onayliTakimlar) {
            jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, ?, 'ONAYLANDI')", id, takim);
        }
        return id;
    }

    /** "ad O G B M AG YG Av P" biçiminde tek satır; karşılaştırmayı okunur kılar. */
    private static String satir(PuanSatiri s) {
        return String.join(" ", s.getTeamName(),
                String.valueOf(s.getPlayed()), String.valueOf(s.getWon()), String.valueOf(s.getDrawn()),
                String.valueOf(s.getLost()), String.valueOf(s.getGoalsFor()), String.valueOf(s.getGoalsAgainst()),
                String.valueOf(s.getGoalDifference()), String.valueOf(s.getPoints()));
    }

    private List<String> tablo(long turnuvaId) {
        return service.puanDurumu(turnuvaId).stream().map(PuanDurumuTest::satir).toList();
    }

    @Test
    @DisplayName("Futbol: galibiyet 3, beraberlik 1, mağlubiyet 0; O/G/B/M/AG/YG/Av doğru")
    void futbol() {
        oynanmisMac(LIG, A, B, 2, 1);
        oynanmisMac(LIG, C, D, 1, 1);
        oynanmisMac(LIG, A, C, 0, 0);
        oynanmisMac(LIG, B, D, 3, 0);

        assertThat(tablo(LIG)).containsExactly(
                "Takim A 2 1 1 0 2 1 1 4",
                "Takim B 2 1 0 1 4 2 2 3",
                "Takim C 2 0 2 0 1 1 0 2",
                "Takim D 2 0 1 1 1 4 -3 1");
    }

    @Test
    @DisplayName("Sıralama: puan, sonra averaj, sonra atılan gol")
    void siralamaPuanAverajGol() {
        oynanmisMac(LIG, A, B, 2, 0);   // A: 3 puan, +2, 2 gol
        oynanmisMac(LIG, C, D, 3, 1);   // C: 3 puan, +2, 3 gol → atılan golle A'nın önünde
        oynanmisMac(LIG, B, D, 1, 0);   // B: 3 puan, −1 → averajla A ve C'nin arkasında

        assertThat(service.puanDurumu(LIG)).extracting(PuanSatiri::getTeamName)
                .containsExactly("Takim C", "Takim A", "Takim B", "Takim D");
    }

    @Test
    @DisplayName("Sıralama: her şey eşitse takım adı Türkçe alfabeye göre (tr-TR-x-icu)")
    void siralamaTurkceAd() {
        // C collation bu adları Toros, Tıp, Ziraat, İİBF diye sıralardı
        jdbc.update("UPDATE teams SET name = 'Ziraat' WHERE id = 1");
        jdbc.update("UPDATE teams SET name = 'Toros' WHERE id = 2");
        jdbc.update("UPDATE teams SET name = 'Tıp' WHERE id = 3");
        jdbc.update("UPDATE teams SET name = 'İİBF' WHERE id = 4");

        assertThat(service.puanDurumu(LIG)).extracting(PuanSatiri::getTeamName)
                .containsExactly("İİBF", "Tıp", "Toros", "Ziraat");
    }

    @Test
    @DisplayName("Basketbol: galibiyet 2, mağlubiyet 1")
    void basketbol() {
        long basket = turnuvaEkle("Basket", "BASKETBOL", A, B, C);
        oynanmisMac(basket, A, B, 70, 60);
        oynanmisMac(basket, A, C, 80, 70);
        oynanmisMac(basket, B, C, 60, 50);

        assertThat(tablo(basket)).containsExactly(
                "Takim A 2 2 0 0 150 130 20 4",
                "Takim B 2 1 0 1 120 120 0 3",
                "Takim C 2 0 0 2 120 140 -20 2");
    }

    @Test
    @DisplayName("Voleybol: galibiyet 3, mağlubiyet 0")
    void voleybol() {
        long voley = turnuvaEkle("Voley", "VOLEYBOL", A, B, C);
        oynanmisMac(voley, A, B, 3, 1);
        oynanmisMac(voley, B, C, 3, 2);

        assertThat(tablo(voley)).containsExactly(
                "Takim A 1 1 0 0 3 1 2 3",
                "Takim B 2 1 0 1 4 5 -1 3",
                "Takim C 1 0 0 1 2 3 -1 0");
    }

    @Test
    @DisplayName("ONAYLANDI ama maçı olmayan takım 0 değerlerle listede; BEKLEMEDE takım listede yok")
    void macsizTakimVeOnaysizTakim() {
        oynanmisMac(LIG, A, B, 1, 0);

        assertThat(tablo(LIG)).containsExactly(
                "Takim A 1 1 0 0 1 0 1 3",
                "Takim C 0 0 0 0 0 0 0 0",
                "Takim D 0 0 0 0 0 0 0 0",
                "Takim B 1 0 0 1 0 1 -1 0");
        assertThat(service.puanDurumu(LIG)).extracting(PuanSatiri::getTeamName).doesNotContain("Takim E");
    }

    @Test
    @DisplayName("IPTAL, PLANLANDI ve sonucu girilmemiş OYNANDI maçlar hesaba katılmaz")
    void sayilmayanMaclar() {
        // IPTAL ve PLANLANDI maça (veri hatası olarak) sonuç bile girilmiş olsa sayılmamalı
        long iptal = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, 5, 0)", iptal);

        long planli = planliMacEkleSql(LIG, C, D, SAHA1, GUN.plusDays(1), SAAT14);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, 4, 0)", planli);

        long sonucsuz = planliMacEkleSql(LIG, A, C, SAHA1, GUN.plusDays(2), SAAT14);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", sonucsuz);

        assertThat(service.puanDurumu(LIG)).allSatisfy(s -> {
            assertThat(s.getPlayed()).isZero();
            assertThat(s.getPoints()).isZero();
            assertThat(s.getGoalsFor()).isZero();
        });
    }

    @Test
    @DisplayName("İki turnuva birbirine karışmaz")
    void turnuvalarKarismaz() {
        oynanmisMac(LIG, A, B, 2, 0);
        oynanmisMac(KUPA, B, A, 3, 0);

        assertThat(tablo(LIG)).startsWith("Takim A 1 1 0 0 2 0 2 3").contains("Takim B 1 0 0 1 0 2 -2 0");
        assertThat(tablo(KUPA)).containsExactly(
                "Takim B 1 1 0 0 3 0 3 3",
                "Takim A 1 0 0 1 0 3 -3 0");
    }

    @Test
    @DisplayName("Varsayılan turnuva: aktif olan; yoksa en son başlayan; o da yoksa boş")
    void varsayilanTurnuva() {
        jdbc.update("UPDATE tournaments SET start_date = '2027-01-05' WHERE id = 2");   // Kupa daha geç başlar

        assertThat(service.varsayilanTurnuva(LocalDate.of(2027, 1, 3))).map(Tournament::getName).hasValue("Lig");
        assertThat(service.varsayilanTurnuva(LocalDate.of(2027, 1, 10))).map(Tournament::getName).hasValue("Lig");
        assertThat(service.varsayilanTurnuva(LocalDate.of(2027, 3, 1))).map(Tournament::getName).hasValue("Kupa");
        assertThat(service.varsayilanTurnuva(LocalDate.of(2026, 6, 1))).isEmpty();
    }
}
