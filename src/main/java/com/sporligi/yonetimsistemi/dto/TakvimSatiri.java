package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Takvim ızgarasının bir hücre satırı (VenueRepository.haftalikTakvim / gunlukTakvim). Izgara generate_series
 * ile SQL'de kurulur: her (gün veya saha) × saat için en az bir satır gelir; boş slotta maç alanları null'dur.
 * Aynı saat dilimine düşen iki maç (ör. 14:00 ve 14:30) aynı hücrenin iki satırıdır.
 */
public interface TakvimSatiri {

    LocalDate getGun();

    /** Saat dilimi (tam saat). */
    LocalTime getSaat();

    Long getSahaId();

    String getSaha();

    Long getMatchId();

    LocalTime getMatchTime();

    String getDurum();

    Long getTurnuvaId();

    String getTurnuva();

    String getSporTuru();

    String getEvTakim();

    String getDepTakim();

    Integer getEvSkor();

    Integer getDepSkor();

    /** Slottaki aktif randevu (22. adım); yoksa null. Bir dilimde maç ve randevu birlikte olamaz (SL011/SL012). */
    Long getRandevuId();

    String getRandevuAmac();

    String getRandevuSahibi();
}
