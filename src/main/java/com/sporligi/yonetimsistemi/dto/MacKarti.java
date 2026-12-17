package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Ana sayfadaki "Sıradaki maç" ve "Son sonuçlar" kartlarının bir maçı
 * (StandingRepository.siradakiMac / sonSonuclar native sorguları).
 */
public interface MacKarti {

    Long getMatchId();

    Integer getRoundNo();

    String getEvTakim();

    String getDepTakim();

    /** Sonuç yoksa null. */
    Integer getEvSkor();

    Integer getDepSkor();

    LocalDate getMatchDate();

    LocalTime getMatchTime();

    String getSaha();

    /** Sıradaki maç için: tarihi geçmiş ama sonucu henüz girilmemiş. */
    Boolean getGecikti();

    /** Yalnızca takimSiradakiMaclari doldurur (Profilim: maç hangi turnuvada). */
    String getTurnuva();
}
