package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/**
 * Bireysel sıralamanın bir satırı (IstatistikRepository.krallar). tur: GOL | ASIST | PUAN.
 * Transfer olan oyuncu tek satırdır; takimlar "Eski → Yeni" biçiminde (string_agg, ilk maç sırasıyla).
 */
public interface KralSatiri {

    String getTur();

    /** RANK(): eşit değerdeki oyuncular aynı sırayı alır (1, 2, 2, 4 …). */
    Long getSira();

    Long getPlayerId();

    String getOyuncu();

    String getTakimlar();

    Long getTakimSayisi();

    Long getMac();

    /** Gol/sayı veya asist toplamı (tam sayı) ya da ortalama puan (iki ondalık). */
    BigDecimal getDeger();
}
