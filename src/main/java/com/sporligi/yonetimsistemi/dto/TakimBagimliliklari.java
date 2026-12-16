package com.sporligi.yonetimsistemi.dto;

/** Takımın silinmesini engelleyen kayıtların sayıları (TeamRepository.bagimliliklar). */
public interface TakimBagimliliklari {

    Long getMacSayisi();

    Long getBasvuruSayisi();

    /** Aktif ve geçmiş bütün kadro kayıtları. */
    Long getKadroKaydi();
}
