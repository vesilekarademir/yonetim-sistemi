package com.sporligi.yonetimsistemi.dto;

/** Takım listesinin bir satırı (TeamRepository.takimListesi; LEFT JOIN + COUNT). */
public interface TakimListeSatiri {

    Long getId();

    String getAd();

    String getFakulte();

    /** Aktif kadrodaki oyuncu sayısı (left_at IS NULL). */
    Long getAktifOyuncu();

    /** Onaylı başvurusu olan turnuva sayısı. */
    Long getTurnuvaSayisi();
}
