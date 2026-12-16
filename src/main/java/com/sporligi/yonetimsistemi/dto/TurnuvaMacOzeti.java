package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/** Turnuvanın oynanmış maçlarının özeti (IstatistikRepository.turnuvaOzeti). */
public interface TurnuvaMacOzeti {

    Long getMacSayisi();

    /** Toplam gol/sayı/set. */
    Long getToplamGol();

    /** Maç başına gol (iki ondalık); maç yoksa null. */
    BigDecimal getMacBasinaGol();

    Long getBeraberlik();

    /** Beraberlik oranı (0–100, bir ondalık); maç yoksa null. */
    BigDecimal getBeraberlikOrani();
}
