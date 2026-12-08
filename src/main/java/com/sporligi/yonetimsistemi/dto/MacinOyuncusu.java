package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/** Maçta en yüksek performans puanını alan oyuncu(lar) (PlayerMatchStatRepository.macinOyuncusu). */
public interface MacinOyuncusu {

    /** "Ali Yılmaz (Anadolu FK)"; eşitlikte virgülle birden çok oyuncu. */
    String getAdlar();

    BigDecimal getPuan();
}
