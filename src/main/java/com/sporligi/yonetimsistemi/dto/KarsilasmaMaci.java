package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/** İki takım arasındaki bir maç (IstatistikRepository.karsilasmaMaclari). Sonuç 1. takımın gözünden. */
public interface KarsilasmaMaci {

    Long getMatchId();

    Long getTournamentId();

    String getTurnuva();

    Integer getRoundNo();

    LocalDate getMatchDate();

    String getEvTakim();

    String getDepTakim();

    Integer getEvSkor();

    Integer getDepSkor();

    /** G | B | M (1. takımın gözünden) */
    String getSonuc();
}
