package com.sporligi.yonetimsistemi.dto;

/**
 * Puan tablosunun bir satırı. StandingRepository'deki native sorgunun sonucu bu arayüze eşlenir
 * (Spring Data interface projection). Getter adları sorgudaki tırnaklı takma adlarla aynıdır.
 */
public interface PuanSatiri {

    Long getTeamId();

    String getTeamName();

    String getFacultyOrCity();

    /** O: oynanan maç */
    Long getPlayed();

    /** G: galibiyet */
    Long getWon();

    /** B: beraberlik */
    Long getDrawn();

    /** M: mağlubiyet */
    Long getLost();

    /** AG: atılan gol / sayı / set */
    Long getGoalsFor();

    /** YG: yenilen gol / sayı / set */
    Long getGoalsAgainst();

    /** Av: averaj (AG − YG) */
    Long getGoalDifference();

    /** P: puan (spor türüne göre) */
    Long getPoints();
}
