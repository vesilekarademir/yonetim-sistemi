package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/**
 * İstatistik sayfasındaki takım tablosunun bir satırı (IstatistikRepository.takimIstatistikleri).
 * İç saha (ev*) ve deplasman (dep*) ayrı; yüzde ve ortalamalar genel. Hepsi SQL'de hesaplanır.
 * Maçı olmayan takımda sayılar 0, yüzde ve ortalamalar null.
 */
public interface TakimIstatistikSatiri {

    Long getTeamId();

    String getTeamName();

    Long getEvO();

    Long getEvG();

    Long getEvB();

    Long getEvM();

    Long getEvAg();

    Long getEvYg();

    Long getDepO();

    Long getDepG();

    Long getDepB();

    Long getDepM();

    Long getDepAg();

    Long getDepYg();

    /** Toplam oynanan maç. */
    Long getO();

    /** Galibiyet yüzdesi (0–100, bir ondalık); maç yoksa null. */
    BigDecimal getGalibiyetYuzdesi();

    /** Maç başına atılan gol/sayı/set (iki ondalık); maç yoksa null. */
    BigDecimal getAtilanOrt();

    /** Maç başına yenilen gol/sayı/set (iki ondalık); maç yoksa null. */
    BigDecimal getYenilenOrt();
}
