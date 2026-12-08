package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDateTime;

/** Turnuva detayındaki başvuru listesinin bir satırı (TournamentTeamRepository.basvuruListesi). */
public interface BasvuruSatiri {

    Long getId();

    Long getTeamId();

    String getTeamName();

    String getFacultyOrCity();

    /** BEKLEMEDE | ONAYLANDI | REDDEDILDI */
    String getStatus();

    LocalDateTime getAppliedAt();

    LocalDateTime getReviewedAt();

    String getReviewNote();
}
