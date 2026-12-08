package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/**
 * Maç tarihinde iki takımın kadrosundaki bir oyuncu ve (varsa) o maçtaki istatistiği
 * (PlayerMatchStatRepository.macKadrosu). İstatistik yoksa oynadi=false, diğerleri null.
 */
public interface KadroSatiri {

    Long getTeamId();

    Long getPlayerId();

    String getFirstName();

    String getLastName();

    Integer getJerseyNumber();

    Boolean getOynadi();

    Integer getGoals();

    Integer getAssists();

    BigDecimal getRating();

    default String getAd() {
        return getFirstName() + " " + getLastName();
    }
}
