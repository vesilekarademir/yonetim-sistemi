package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.TurnuvaOzeti;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Turnuva listesi native sorgusu (LEFT JOIN + COUNT + GROUP BY) ve durum hesabı.
 * Temel veri: Lig (4 ONAYLANDI + 1 BEKLEMEDE, 2027-01-01 – 2027-01-31), Kupa (2 ONAYLANDI, aynı tarihler).
 */
class TurnuvaListesiTest extends VeritabaniTestiTemel {

    @Autowired
    private TournamentRepository repo;

    private long bos;

    @BeforeEach
    void ekVeri() {
        bos = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Bos Turnuva', 'VOLEYBOL', '2027-03-01', '2027-03-31') RETURNING id""", Long.class);
        // Lig'e her durumdan birer maç (farklı günlerde; aynı gün trigger'ına takılmaz)
        long oynandi = planliMacEkleSql(LIG, A, B, SAHA1, LocalDate.of(2027, 1, 5), SAAT14);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", oynandi);
        planliMacEkleSql(LIG, C, D, SAHA1, LocalDate.of(2027, 1, 12), SAAT14);
        long iptal = planliMacEkleSql(LIG, A, C, SAHA1, LocalDate.of(2027, 1, 19), SAAT14);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 99, ?, ?, 'TASLAK')",
                LIG, B, D);
    }

    private TurnuvaOzeti ozet(long id, LocalDate bugun) {
        return repo.turnuvaOzeti(id, bugun).orElseThrow();
    }

    @Test
    @DisplayName("Sayılar: yalnızca ONAYLANDI takım sayılır, iptal maç toplam maça girmez, durumlar ayrı sayılır")
    void sayilar() {
        TurnuvaOzeti lig = ozet(LIG, GUN);
        assertThat(lig.getOnayliTakim()).isEqualTo(4);
        assertThat(lig.getBasvuru()).isEqualTo(5);
        assertThat(lig.getTumMac()).isEqualTo(4);
        assertThat(lig.getToplamMac()).isEqualTo(3);
        assertThat(lig.getOynananMac()).isEqualTo(1);
        assertThat(lig.getPlanliMac()).isEqualTo(1);
        assertThat(lig.getTaslakMac()).isEqualTo(1);
        assertThat(lig.getIptalMac()).isEqualTo(1);

        TurnuvaOzeti kupa = ozet(KUPA, GUN);
        assertThat(kupa.getOnayliTakim()).isEqualTo(2);
        assertThat(kupa.getToplamMac()).isZero();
    }

    @Test
    @DisplayName("Takımı ve maçı olmayan turnuva LEFT JOIN sayesinde listede 0 sayılarla görünür")
    void takimsizTurnuvaGorunur() {
        List<TurnuvaOzeti> liste = repo.turnuvaListesi(GUN);
        assertThat(liste).extracting(TurnuvaOzeti::getId).containsExactlyInAnyOrder(LIG, KUPA, bos);

        TurnuvaOzeti b = liste.stream().filter(t -> t.getId() == bos).findFirst().orElseThrow();
        assertThat(b.getName()).isEqualTo("Bos Turnuva");
        assertThat(b.getSportType()).isEqualTo("VOLEYBOL");
        assertThat(b.getStartDate()).isEqualTo(LocalDate.of(2027, 3, 1));
        assertThat(List.of(b.getOnayliTakim(), b.getBasvuru(), b.getTumMac(), b.getToplamMac(), b.getOynananMac()))
                .containsOnly(0L);
    }

    @Test
    @DisplayName("Durum bugünün tarihine göre: başlamadan önce Yaklaşan, sınır günleri dahil Devam ediyor, sonra Tamamlandı")
    void durumHesabi() {
        assertThat(ozet(LIG, LocalDate.of(2026, 12, 31)).getDurum()).isEqualTo("YAKLASAN");
        assertThat(ozet(LIG, LocalDate.of(2027, 1, 1)).getDurum()).isEqualTo("DEVAM_EDIYOR");
        assertThat(ozet(LIG, LocalDate.of(2027, 1, 31)).getDurum()).isEqualTo("DEVAM_EDIYOR");
        assertThat(ozet(LIG, LocalDate.of(2027, 2, 1)).getDurum()).isEqualTo("TAMAMLANDI");
    }

    @Test
    @DisplayName("Tarihi NULL olan taraf sınırsız sayılır")
    void nullTarih() {
        long acik = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Acik Uclu', 'FUTBOL', '2027-01-01', NULL) RETURNING id""", Long.class);
        assertThat(ozet(acik, LocalDate.of(2030, 1, 1)).getDurum()).isEqualTo("DEVAM_EDIYOR");
        assertThat(ozet(acik, LocalDate.of(2026, 1, 1)).getDurum()).isEqualTo("YAKLASAN");
    }

    @Test
    @DisplayName("Sıralama: devam edenler, yaklaşanlar, tamamlananlar (en yeni biten üstte)")
    void siralama() {
        long eski = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Eski', 'FUTBOL', '2026-01-01', '2026-02-01') RETURNING id""", Long.class);
        long dahaEski = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Daha Eski', 'FUTBOL', '2025-01-01', '2025-02-01') RETURNING id""", Long.class);

        assertThat(repo.turnuvaListesi(GUN)).extracting(TurnuvaOzeti::getId)
                .containsExactly(LIG, KUPA, bos, eski, dahaEski);
    }

    @Test
    @DisplayName("Olmayan turnuvanın özeti boş döner")
    void olmayanTurnuva() {
        assertThat(repo.turnuvaOzeti(999L, GUN)).isEmpty();
    }
}
