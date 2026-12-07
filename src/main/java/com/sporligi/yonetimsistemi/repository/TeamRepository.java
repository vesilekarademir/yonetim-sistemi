package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Team;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamRepository extends JpaRepository<Team, Long> {
}