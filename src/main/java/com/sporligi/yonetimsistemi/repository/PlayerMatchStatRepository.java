package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.PlayerMatchStat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlayerMatchStatRepository extends JpaRepository<PlayerMatchStat, Long> {
    List<PlayerMatchStat> findByMatchId(Long matchId);
}
