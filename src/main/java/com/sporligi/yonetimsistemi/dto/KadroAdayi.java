package com.sporligi.yonetimsistemi.dto;

/**
 * Takım sayfasındaki "Kadroya oyuncu ekle" listesinin bir satırı: bu takımda olmayan oyuncu.
 * takim boşsa oyuncu takımsızdır (kadroya eklenir); doluysa o takımdan transfer edilir.
 */
public interface KadroAdayi {
    Long getId();
    String getAd();
    String getOgrenciNo();
    String getTakim();
}
