package com.sporligi.yonetimsistemi.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Servis kontrolleri atlanarak (doğrudan SQL) DB trigger'ları ve kısıtları tetiklenir;
 * gelen hatanın DbErrorTranslator ile doğru Türkçe mesaja çevrildiği doğrulanır.
 */
class TriggerHataCevirisiTest extends VeritabaniTestiTemel {

    @Autowired
    private DbErrorTranslator translator;

    private Optional<BusinessRuleException> cevir(Runnable sql) {
        Throwable hata = catchThrowable(sql::run);
        assertThat(hata).as("DB hatası bekleniyordu").isNotNull();
        return translator.translate(hata);
    }

    private long istatistikMaci() {
        return planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
    }

    @Test
    @DisplayName("SL001 – INSERT: takım aynı turnuvada aynı gün ikinci maça çıkıyor")
    void sl001Insert() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        assertThat(cevir(() -> planliMacEkleSql(LIG, C, A, SAHA2, GUN, SAAT16)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL001_MESAJ));
        assertThat(macSayisi()).isEqualTo(1);
    }

    @Test
    @DisplayName("SL001 – UPDATE: TASLAK maça çakışan tarih atanıyor")
    void sl001Update() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        long taslak = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                VALUES (1, 2, 2, 3, 'TASLAK') RETURNING id""", Long.class);
        assertThat(cevir(() -> jdbc.update("""
                UPDATE matches SET venue_id = 2, match_date = ?, match_time = ?, status = 'PLANLANDI'
                 WHERE id = ?""", GUN, SAAT16, taslak)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL001_MESAJ));
        assertThat(durum(taslak)).isEqualTo("TASLAK");
    }

    @Test
    @DisplayName("SL002: istatistik satırındaki takım o maçta oynamıyor")
    void sl002() {
        long mac = istatistikMaci();
        assertThat(cevir(() -> jdbc.update(
                "INSERT INTO player_match_stats (match_id, player_id, team_id, goals) VALUES (?, ?, ?, 1)",
                mac, OYUNCU_AKTIF, C)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL002_MESAJ));
    }

    @Test
    @DisplayName("SL003: oyuncu maç tarihinde takımın kadrosunda değil")
    void sl003KadrodaDegil() {
        long mac = istatistikMaci();
        assertThat(cevir(() -> jdbc.update(
                "INSERT INTO player_match_stats (match_id, player_id, team_id, goals) VALUES (?, ?, ?, 1)",
                mac, OYUNCU_AYRILMIS, A)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL003_MESAJ));
        // Kadrodaki oyuncu için aynı satır kabul edilir
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals) VALUES (?, ?, ?, 1)",
                mac, OYUNCU_AKTIF, A);
    }

    @Test
    @DisplayName("SL003: tarihi atanmamış maça istatistik girilemez")
    void sl003TarihsizMac() {
        long taslak = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                VALUES (1, 1, 1, 2, 'TASLAK') RETURNING id""", Long.class);
        assertThat(cevir(() -> jdbc.update(
                "INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (?, ?, ?)",
                taslak, OYUNCU_AKTIF, A)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL003_MESAJ));
    }

    @Test
    @DisplayName("ux_matches_venue_slot: aynı saha, tarih ve saat (farklı turnuvalar)")
    void sahaSlotu() {
        planliMacEkleSql(LIG, C, D, SAHA1, GUN, SAAT14);
        assertThat(cevir(() -> planliMacEkleSql(KUPA, A, B, SAHA1, GUN, SAAT14)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SAHA_DOLU_MESAJ));
    }

    @Test
    @DisplayName("Tanınmayan DB hatası çevrilmez (ör. ck_matches_teams_differ)")
    void taninmayanHata() {
        assertThat(cevir(() -> planliMacEkleSql(LIG, A, A, SAHA1, GUN, SAAT14))).isEmpty();
    }
}
