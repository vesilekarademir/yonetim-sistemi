package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/** Takımın oynadığı bir maç, takımın gözünden (TeamRepository.sonMaclar, v_takim_mac_sonuclari). */
public interface TakimMaci {

    Long getMatchId();

    String getTurnuva();

    LocalDate getMatchDate();

    String getRakip();

    Boolean getEvSahibi();

    Integer getAtilan();

    Integer getYenilen();

    /** G | B | M */
    String getSonuc();
}
