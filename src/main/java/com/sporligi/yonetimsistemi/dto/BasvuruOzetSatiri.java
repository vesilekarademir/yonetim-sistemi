package com.sporligi.yonetimsistemi.dto;

/**
 * Başvuru özeti sorgusunun bir satırı (TournamentTeamRepository.basvuruOzeti).
 * Durum başına bir satır; durum NULL olan satır GROUPING SETS ile SQL'de hesaplanan toplamdır.
 */
public interface BasvuruOzetSatiri {

    /** BEKLEMEDE | ONAYLANDI | REDDEDILDI; toplam satırında NULL */
    String getDurum();

    Long getSayi();
}
