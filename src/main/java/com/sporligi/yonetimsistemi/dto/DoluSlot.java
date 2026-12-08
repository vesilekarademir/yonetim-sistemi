package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/** Otomatik planlamada dolu sayılan saha slotu (MatchRepository.doluSlotlar). */
public interface DoluSlot {

    Long getVenueId();

    LocalDate getMatchDate();

    LocalTime getMatchTime();
}
