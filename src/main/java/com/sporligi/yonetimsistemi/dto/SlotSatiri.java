package com.sporligi.yonetimsistemi.dto;

import java.time.LocalTime;

/** Planlama formunda bir dolu slot ya da o günün bir maçı (VenueRepository.doluSaatler, gununMaclari). */
public interface SlotSatiri {

    Long getMatchId();

    LocalTime getMatchTime();

    String getVenueName();

    String getTournamentName();

    String getHomeTeam();

    String getAwayTeam();
}
