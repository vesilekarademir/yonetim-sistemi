package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/** Bir turun özeti (MatchRepository.turBilgileri): iptal edilmemiş maçların ilk/son tarihi ve maç sayısı. */
public interface TurBilgisi {

    Integer getRoundNo();

    LocalDate getIlkTarih();

    LocalDate getSonTarih();

    long getMacSayisi();
}
