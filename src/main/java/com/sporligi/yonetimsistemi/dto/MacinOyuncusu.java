package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/** Maçın oyuncusu: en yüksek puan, eşitlikte gol, sonra asist (PlayerMatchStatRepository.macinOyuncusu). */
public interface MacinOyuncusu {

    /** "Ali Yılmaz (Anadolu FK)"; üçünde de eşitlikte virgülle birden çok oyuncu. */
    String getAdlar();

    BigDecimal getPuan();
}
