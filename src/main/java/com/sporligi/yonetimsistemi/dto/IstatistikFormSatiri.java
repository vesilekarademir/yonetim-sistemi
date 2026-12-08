package com.sporligi.yonetimsistemi.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Sonuç formundaki bir oyuncu satırı. Değerler metin olarak tutulur: hatalı girişte
 * kullanıcının yazdığı aynen geri gösterilir.
 */
@Getter
@AllArgsConstructor
public class IstatistikFormSatiri {

    private final Long oyuncuId;
    private final Long takimId;
    private final String ad;
    private final Integer forma;
    private final boolean oynadi;
    private final String gol;
    private final String asist;
    private final String puan;
}
