package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Oyuncunun bir maçtaki istatistiği (PlayerRepository.macIstatistikleri), tarih sırasıyla. */
public interface OyuncuMacIstatistigi {

    Long getMatchId();

    LocalDate getMatchDate();

    String getTurnuva();

    String getSporTuru();

    /** Oyuncunun o maçta oynadığı takım. */
    String getTakim();

    String getEvTakim();

    String getDepTakim();

    Integer getEvSkor();

    Integer getDepSkor();

    Integer getGol();

    Integer getAsist();

    BigDecimal getPuan();
}
