package com.sporligi.yonetimsistemi.dto;

/** Takımın başvurduğu bir turnuva ve başvurunun durumu (TeamRepository.turnuvalari). */
public interface TakimTurnuvasi {

    Long getTurnuvaId();

    String getTurnuva();

    String getSporTuru();

    /** BEKLEMEDE | ONAYLANDI | REDDEDILDI */
    String getDurum();

    String getGerekce();
}
