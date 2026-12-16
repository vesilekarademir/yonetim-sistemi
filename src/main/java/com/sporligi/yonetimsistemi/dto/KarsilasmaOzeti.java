package com.sporligi.yonetimsistemi.dto;

/** İki takım arasındaki maçların özeti, 1. takımın gözünden (IstatistikRepository.karsilasmaOzeti). */
public interface KarsilasmaOzeti {

    Long getO();

    Long getG();

    Long getB();

    Long getM();

    Long getAg();

    Long getYg();
}
