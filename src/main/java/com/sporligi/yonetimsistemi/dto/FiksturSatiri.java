package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/** Fikstür ekranındaki bir maç (MatchRepository.fiksturListesi). Saha, tarih, saat ve skor boş olabilir. */
public interface FiksturSatiri {

    Long getId();

    Integer getRoundNo();

    String getHomeTeam();

    String getAwayTeam();

    Long getHomeTeamId();

    Long getAwayTeamId();

    /** TASLAK | PLANLANDI | OYNANDI | IPTAL */
    String getStatus();

    Long getVenueId();

    String getVenueName();

    LocalDate getMatchDate();

    LocalTime getMatchTime();

    Integer getHomeScore();

    Integer getAwayScore();
}
