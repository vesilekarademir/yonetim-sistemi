package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/** Otomatik planlamada bir takımın turnuvada maçı olan günü (MatchRepository.takimGunleri). */
public interface TakimGunu {

    Long getTeamId();

    LocalDate getMatchDate();
}
