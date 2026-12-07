package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Match;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface MatchRepository extends JpaRepository<Match, Long> {

    // Kılavuzdaki kritik kural: Bir takımın aynı gün iki maçı olamaz kontrolü
    @Query("SELECT COUNT(m) > 0 FROM Match m WHERE m.matchDate = :matchDate AND (m.homeTeam.id = :teamId OR m.awayTeam.id = :teamId)")
    boolean existsByTeamAndMatchDate(@Param("teamId") Long teamId, @Param("matchDate") LocalDate matchDate);

    List<Match> findByTournamentId(Long tournamentId);
}