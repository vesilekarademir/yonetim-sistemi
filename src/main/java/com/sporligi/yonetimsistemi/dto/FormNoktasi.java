package com.sporligi.yonetimsistemi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Sparkline'ın bir noktası: oyuncunun bir maçtaki performans puanı, maç tarihi sırasıyla. */
public interface FormNoktasi {

    Long getPlayerId();

    Long getMatchId();

    LocalDate getMatchDate();

    /** Oyuncunun takımının o maçtaki rakibi. */
    String getRakip();

    BigDecimal getPuan();
}
