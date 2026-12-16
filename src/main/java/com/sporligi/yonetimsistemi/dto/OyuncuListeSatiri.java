package com.sporligi.yonetimsistemi.dto;

/** Oyuncu listesinin bir satırı (PlayerRepository.oyuncuListesi). Takımı yoksa takım alanları null. */
public interface OyuncuListeSatiri {

    Long getId();

    String getAd();

    String getOgrenciNo();

    Long getTakimId();

    String getTakim();

    Integer getForma();

    /** İstatistik satırı olan maç sayısı. */
    Long getMacSayisi();
}
