package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;

/** Oyuncunun form özeti (PlayerRepository.formOzeti): ortalamalar ve trend SQL'de hesaplanır. */
public interface FormOzeti {

    /** Puanı olan maç sayısı. */
    Long getMac();

    BigDecimal getSezonOrtalamasi();

    BigDecimal getSon3Ortalamasi();

    /** son 3 ortalaması − sezon ortalaması. */
    BigDecimal getFark();

    /** YUKSELIYOR | DUSUYOR | SABIT | YETERSIZ (4 maçtan az). */
    String getTrend();
}
