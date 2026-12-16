package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/**
 * Turnuva özetinde öne çıkan maç (IstatistikRepository.oneCikanMaclar).
 * Tür FARK: en farklı galibiyet; GOL: en gollü maç. Eşitlikte hepsi gelir.
 */
public interface OneCikanMac {

    /** FARK | GOL */
    String getTur();

    Long getMatchId();

    LocalDate getMatchDate();

    Integer getRoundNo();

    String getEvTakim();

    String getDepTakim();

    Integer getEvSkor();

    Integer getDepSkor();
}
