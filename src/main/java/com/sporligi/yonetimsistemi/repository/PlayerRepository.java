package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Player;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    // Bir takıma ait aktif oyuncuları N:N TeamPlayer ara tablosu üzerinden çeker
    @Query("SELECT tp.player FROM TeamPlayer tp WHERE tp.team.id = :teamId AND tp.isActive = true")
    List<Player> findActivePlayersByTeamId(@Param("teamId") Long teamId);
}