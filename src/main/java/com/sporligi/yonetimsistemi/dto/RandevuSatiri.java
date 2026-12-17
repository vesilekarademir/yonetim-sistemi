package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** Randevu listesinin bir satırı (VenueReservationRepository.liste). */
public interface RandevuSatiri {

    Long getId();

    Long getSahaId();

    String getSaha();

    LocalDate getTarih();

    LocalTime getSaat();

    String getAmac();

    String getKullanici();

    String getDurum();

    /** Kullanıcının rolü (ADMIN, REFEREE, STUDENT). */
    String getRol();

    /** Ret gerekçesi (yalnızca REDDEDILDI). */
    String getGerekce();

    /** Aynı dilimdeki diğer bekleyen istek sayısı. */
    Long getRakipIstek();

    /** Dilim maç ya da onaylı başka bir randevuyla dolu mu (onaylanamaz). */
    Boolean getSlotDolu();

    LocalDateTime getOlusturma();

    /** Randevunun başlangıcı geçti mi (SQL'de verilen ana göre). */
    Boolean getGecmis();
}
