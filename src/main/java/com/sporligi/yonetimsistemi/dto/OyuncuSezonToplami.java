package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/**
 * Oyuncunun turnuva (sezon) bazında toplamları ve her spor türü için toplam satırı (GROUP BY ROLLUP)
 * (PlayerRepository.sezonToplamlari).
 */
public interface OyuncuSezonToplami {

    /** Spor toplamı satırında null. */
    Long getTurnuvaId();

    /** Spor toplamı satırında "Toplam". */
    String getTurnuva();

    String getSporTuru();

    Boolean getToplamSatiri();

    Long getMac();

    Long getGol();

    Long getAsist();

    /** Ortalama puan (bir ondalık); puanı olmayan maçlar ortalamaya girmez. */
    BigDecimal getOrtalamaPuan();
}
