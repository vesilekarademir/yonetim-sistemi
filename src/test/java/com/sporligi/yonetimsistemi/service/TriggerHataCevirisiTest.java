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

    private long taslakEkle(long turnuva, int tur, long ev, long dep) {
        return jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                VALUES (?, ?, ?, ?, 'TASLAK') RETURNING id""", Long.class, turnuva, tur, ev, dep);
    }

    @Test
    @DisplayName("SL006 – INSERT: takım aynı turnuvada aynı turda ikinci maça çıkıyor (TASLAK bile)")
    void sl006Insert() {
        taslakEkle(LIG, 1, A, B);
        assertThat(cevir(() -> taslakEkle(LIG, 1, C, B)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL006_MESAJ));
        assertThat(macSayisi()).isEqualTo(1);
        // Başka tur, başka turnuva ve aynı turda farklı takımlar serbest
        taslakEkle(LIG, 2, C, B);
        taslakEkle(KUPA, 1, A, B);
        taslakEkle(LIG, 1, C, D);
        assertThat(macSayisi()).isEqualTo(4);
    }

    @Test
    @DisplayName("SL006 – UPDATE: tur değiştirilerek dolu tura taşınıyor; IPTAL maç kural dışı, geri alınınca denetlenir")
    void sl006Update() {
        taslakEkle(LIG, 1, A, B);
        long ac = taslakEkle(LIG, 2, A, C);
        assertThat(cevir(() -> jdbc.update("UPDATE matches SET round_no = 1 WHERE id = ?", ac)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL006_MESAJ));

        long iptal = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                VALUES (1, 1, 1, 4, 'IPTAL') RETURNING id""", Long.class);     // A aynı turda ama IPTAL: serbest
        assertThat(cevir(() -> jdbc.update("UPDATE matches SET status = 'TASLAK' WHERE id = ?", iptal)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL006_MESAJ));
        assertThat(durum(iptal)).isEqualTo("IPTAL");
    }

    @Test
    @DisplayName("SL007: saha turnuvanın spor türüne uygun değil (INSERT ve UPDATE)")
    void sl007() {
        jdbc.update("DELETE FROM venue_sports WHERE venue_id = 2 AND sport_type = 'FUTBOL'");
        assertThat(cevir(() -> planliMacEkleSql(LIG, A, B, SAHA2, GUN, SAAT14)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL007_MESAJ));
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        assertThat(cevir(() -> jdbc.update("UPDATE matches SET venue_id = 2 WHERE id = ?", mac)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL007_MESAJ));
        // TASLAK maçta saha yok: kural dışı
        taslakEkle(LIG, 50, C, D);
    }

    /** Verilen spor türünde, A ve B'nin onaylı olduğu turnuvada GUN tarihli PLANLANDI maç. */
    private long sporMaci(String spor) {
        long t = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, ?, '2027-01-01', '2027-01-31') RETURNING id""", Long.class, "T-" + spor, spor);
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI')", t, t);
        return planliMacEkleSql(t, A, B, SAHA1, GUN, SAAT14);
    }

    private int sonucEkle(long mac, int ev, int dep) {
        return jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, ?, ?)", mac, ev, dep);
    }

    @Test
    @DisplayName("SL008: basketbolda beraberlik (INSERT ve UPDATE); futbolda beraberlik serbest")
    void sl008() {
        long basket = sporMaci("BASKETBOL");
        assertThat(cevir(() -> sonucEkle(basket, 70, 70)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL008_MESAJ));
        sonucEkle(basket, 71, 70);
        assertThat(cevir(() -> jdbc.update("UPDATE match_results SET away_score = 71 WHERE match_id = ?", basket)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL008_MESAJ));

        long futbol = planliMacEkleSql(LIG, C, D, SAHA1, GUN, SAAT16);
        assertThat(sonucEkle(futbol, 1, 1)).isEqualTo(1);
    }

    @Test
    @DisplayName("SL009: voleybolda geçersiz set skoru (INSERT ve UPDATE)")
    void sl009() {
        long voley = sporMaci("VOLEYBOL");
        for (int[] skor : new int[][]{{3, 3}, {2, 1}, {4, 0}, {0, 0}}) {
            assertThat(cevir(() -> sonucEkle(voley, skor[0], skor[1])))
                    .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL009_MESAJ));
        }
        sonucEkle(voley, 2, 3);
        assertThat(cevir(() -> jdbc.update("UPDATE match_results SET home_score = 3 WHERE match_id = ?", voley)))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL009_MESAJ));
    }

    @Test
    @DisplayName("Tanınmayan DB hatası çevrilmez (ör. ck_matches_teams_differ)")
    void taninmayanHata() {
        assertThat(cevir(() -> planliMacEkleSql(LIG, A, A, SAHA1, GUN, SAAT14))).isEmpty();
    }
}
