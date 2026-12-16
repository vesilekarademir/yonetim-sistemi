package com.sporligi.yonetimsistemi.dto;

/** Saha listesinin bir satırı (VenueRepository.sahaListesi). */
public interface SahaListeSatiri {

    Long getId();

    String getAd();

    String getKonum();

    Integer getKapasite();

    /** Uygun spor türleri, virgülle ayrılmış (string_agg); hiç yoksa null. */
    String getSporlar();

    /** İptal edilmemiş maç sayısı. */
    Long getAktifMac();

    /** Bugün veya sonrasına planlanmış maç sayısı. */
    Long getYaklasanMac();

    /** Bütün maçlar (IPTAL dahil; fk_matches_venue silmeyi engeller). */
    Long getTumMac();
}
