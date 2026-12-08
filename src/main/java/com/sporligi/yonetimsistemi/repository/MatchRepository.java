package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Match;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface MatchRepository extends JpaRepository<Match, Long> {

    /**
     * Aynı turnuvada aynı gün kuralının servis tarafı (DB tarafı: trg_matches_same_day, SL001).
     * İki takımdan biri o turnuvada o gün iptal edilmemiş başka bir maçta var mı?
     * excludeMatchId: güncellenen maçın kendisi (yeni maç için 0).
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.tournament.id = :tournamentId
               AND m.matchDate = :matchDate
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.id <> :excludeMatchId
               AND (m.homeTeam.id IN (:homeTeamId, :awayTeamId)
                 OR m.awayTeam.id IN (:homeTeamId, :awayTeamId))
            """)
    boolean existsByTeamAndMatchDate(@Param("tournamentId") Long tournamentId,
                                     @Param("homeTeamId") Long homeTeamId,
                                     @Param("awayTeamId") Long awayTeamId,
                                     @Param("matchDate") LocalDate matchDate,
                                     @Param("excludeMatchId") long excludeMatchId);

    /**
     * Saha müsaitliği (DB tarafı: ux_matches_venue_slot). Aynı saha, tarih ve saatte
     * iptal edilmemiş başka bir maç var mı? Turnuvadan bağımsızdır.
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.venue.id = :venueId
               AND m.matchDate = :matchDate
               AND m.matchTime = :matchTime
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.id <> :excludeMatchId
            """)
    boolean existsVenueSlotTaken(@Param("venueId") Long venueId,
                                 @Param("matchDate") LocalDate matchDate,
                                 @Param("matchTime") LocalTime matchTime,
                                 @Param("excludeMatchId") long excludeMatchId);

    List<Match> findByTournamentId(Long tournamentId);

    long countByTournamentId(Long tournamentId);

    /** Turnuvada iptal edilmemiş maç var mı (fikstür oluşmuş mu)? DB tarafı: trg_tournament_teams_rules, SL004. */
    boolean existsByTournamentIdAndStatusNot(Long tournamentId, com.sporligi.yonetimsistemi.entity.MatchStatus status);

    /**
     * Turnuvanın tarih aralığı daraltılırken: iptal edilmemiş, tarihli bir maç yeni aralığın dışında kalıyor mu?
     * (MatchService maç tarihini turnuva aralığında tutar; düzenleme bu kuralı bozmamalı.)
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.tournament.id = :tournamentId
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.matchDate IS NOT NULL
               AND (m.matchDate < :baslangic OR m.matchDate > :bitis)
            """)
    boolean existsMatchOutsideRange(@Param("tournamentId") Long tournamentId,
                                    @Param("baslangic") LocalDate baslangic,
                                    @Param("bitis") LocalDate bitis);

    /** Turnuvada verilen durumlardan birinde maç var mı (ör. PLANLANDI/OYNANDI: fikstür yeniden oluşturulamaz)? */
    boolean existsByTournamentIdAndStatusIn(Long tournamentId, java.util.Collection<com.sporligi.yonetimsistemi.entity.MatchStatus> statuses);

    /**
     * Fikstür yeniden oluşturulurken turnuvanın tüm maçlarını siler (FixtureService yalnızca TASLAK/IPTAL
     * maç varken çağırır). Sonuç ve istatistik satırları FK'deki ON DELETE CASCADE ile gider.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM matches WHERE tournament_id = :tournamentId", nativeQuery = true)
    int turnuvaMaclariniSil(@Param("tournamentId") Long tournamentId);

    /**
     * Fikstür ekranı: turnuvanın maçları tur sırasıyla; ev ve deplasman takımı (teams'e iki JOIN),
     * saha (LEFT JOIN, TASLAK maçta yok) ve skor (LEFT JOIN, yalnızca oynanmış maçta var).
     */
    @Query(value = """
            SELECT m.id           AS "id",
                   m.round_no     AS "roundNo",
                   ev.name        AS "homeTeam",
                   dep.name       AS "awayTeam",
                   m.status       AS "status",
                   v.name         AS "venueName",
                   m.match_date   AS "matchDate",
                   m.match_time   AS "matchTime",
                   r.home_score   AS "homeScore",
                   r.away_score   AS "awayScore"
              FROM matches m
              JOIN teams ev  ON ev.id  = m.home_team_id
              JOIN teams dep ON dep.id = m.away_team_id
              LEFT JOIN venues v        ON v.id = m.venue_id
              LEFT JOIN match_results r ON r.match_id = m.id
             WHERE m.tournament_id = :tournamentId
             ORDER BY m.round_no, m.match_date NULLS LAST, m.match_time NULLS LAST, m.id
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.FiksturSatiri> fiksturListesi(@Param("tournamentId") Long tournamentId);

    /**
     * Bay geçen takımlar: turnuvanın her turu (maçlardaki farklı round_no değerleri) ile onaylı takımlar
     * CROSS JOIN ile eşlenir; o turda ev ya da deplasman olarak hiçbir maçı olmayan (NOT EXISTS) takım
     * o turda bay geçmiştir. İptal maçlar da sayılır: maçı iptal edilen takım bay değildir.
     * Ayrı bir tablo tutulmaz; fikstürden sonra onaylı takımlar değişemediği için (SL004) sonuç tutarlıdır.
     */
    @Query(value = """
            SELECT tur.round_no AS "roundNo",
                   t.name       AS "teamName"
              FROM (SELECT DISTINCT round_no FROM matches WHERE tournament_id = :tournamentId) AS tur
             CROSS JOIN tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
             WHERE tt.tournament_id = :tournamentId
               AND tt.status = 'ONAYLANDI'
               AND NOT EXISTS (SELECT 1
                                 FROM matches m
                                WHERE m.tournament_id = :tournamentId
                                  AND m.round_no = tur.round_no
                                  AND tt.team_id IN (m.home_team_id, m.away_team_id))
             ORDER BY tur.round_no, t.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.BaySatiri> bayGecenler(@Param("tournamentId") Long tournamentId);
}
