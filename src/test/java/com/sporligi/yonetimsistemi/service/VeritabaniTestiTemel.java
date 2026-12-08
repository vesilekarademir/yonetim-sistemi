package com.sporligi.yonetimsistemi.service;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * spor_ligi_test üzerinde çalışan testlerin ortak temeli.
 *
 * Testler transaction'a sarılmaz: servis gerçekten commit eder (eşzamanlılık testleri için şart).
 * Bu yüzden her testten önce tablolar TRUNCATE edilir ve küçük, sabit bir veri kurulur.
 * TRUNCATE'ten önce bağlı veritabanının adı kontrol edilir (TestDatabaseGuard'a ek ikinci güvence).
 *
 * Kurulan veri (RESTART IDENTITY sayesinde id'ler sabittir):
 *   Takımlar 1..5 (A..E). Sahalar 1, 2.
 *   Turnuva 1 "Lig"  (2027-01-01 – 2027-01-31): A, B, C, D ONAYLANDI; E BEKLEMEDE.
 *   Turnuva 2 "Kupa" (2027-01-01 – 2027-01-31): A, B ONAYLANDI.
 *   Oyuncu 1: A takımında 2026-12-01 – 2027-01-05 (GUN'de artık kadroda değil).
 *   Oyuncu 2: A takımında 2026-12-01'den beri aktif.
 */
@SpringBootTest
@ActiveProfiles("test")
abstract class VeritabaniTestiTemel {

    protected static final long LIG = 1, KUPA = 2;
    protected static final long A = 1, B = 2, C = 3, D = 4, E = 5;
    protected static final long SAHA1 = 1, SAHA2 = 2;
    protected static final long OYUNCU_AYRILMIS = 1, OYUNCU_AKTIF = 2;
    protected static final LocalDate GUN = LocalDate.of(2027, 1, 10);
    protected static final LocalTime SAAT14 = LocalTime.of(14, 0);
    protected static final LocalTime SAAT16 = LocalTime.of(16, 0);

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    protected TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    @BeforeEach
    void veritabaniniSifirla() {
        String db = jdbc.queryForObject("SELECT current_database()", String.class);
        if (db == null || !db.endsWith("_test")) {
            throw new IllegalStateException("TRUNCATE yalnızca '_test' veritabanında yapılır; bağlı veritabanı: " + db);
        }
        jdbc.execute("""
                TRUNCATE player_match_stats, match_results, matches, tournament_teams, team_players,
                         tournaments, venues, players, teams, users
                    RESTART IDENTITY CASCADE""");

        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B'), ('Takim C'), ('Takim D'), ('Takim E')");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100), ('Saha 2', 100)");
        // Saha-spor uyumu (V7, SL007): test sahaları her spora uygun
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) SELECT v.id, s FROM venues v CROSS JOIN unnest(ARRAY['FUTBOL', 'BASKETBOL', 'VOLEYBOL']) AS s");
        jdbc.update("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES
                    ('Lig',  'FUTBOL', '2027-01-01', '2027-01-31'),
                    ('Kupa', 'FUTBOL', '2027-01-01', '2027-01-31')""");
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES
                    (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI'), (1, 3, 'ONAYLANDI'), (1, 4, 'ONAYLANDI'),
                    (1, 5, 'BEKLEMEDE'),
                    (2, 1, 'ONAYLANDI'), (2, 2, 'ONAYLANDI')""");
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Ali', 'Ayrilmis', 'T1'), ('Veli', 'Aktif', 'T2')");
        jdbc.update("""
                INSERT INTO team_players (team_id, player_id, jersey_number, joined_at, left_at) VALUES
                    (1, 1, 7, '2026-12-01', '2027-01-05'),
                    (1, 2, 9, '2026-12-01', NULL)""");
    }

    protected String durum(long macId) {
        return jdbc.queryForObject("SELECT status FROM matches WHERE id = ?", String.class, macId);
    }

    protected long macSayisi() {
        return jdbc.queryForObject("SELECT count(*) FROM matches", Long.class);
    }

    /**
     * Servisi atlayarak, doğrudan SQL ile PLANLANDI bir maç ekler (trigger'ı doğrudan sınamak için).
     * Her maç turnuvada yeni bir tura yazılır; böylece testler aynı tur kuralına (SL006) istemeden takılmaz.
     */
    protected long planliMacEkleSql(long turnuva, long ev, long dep, long saha, LocalDate tarih, LocalTime saat) {
        return jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                SELECT ?, COALESCE(MAX(round_no), 0) + 1, ?, ?, ?, ?, ?, 'PLANLANDI' FROM matches WHERE tournament_id = ?
                RETURNING id""",
                Long.class, turnuva, ev, dep, saha, tarih, saat, turnuva);
    }
}
