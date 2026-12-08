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
}
