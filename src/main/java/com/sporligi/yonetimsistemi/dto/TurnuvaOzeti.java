package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/**
 * Turnuva listesi ve detay sayfasındaki özet. TournamentRepository'deki native sorgunun
 * (LEFT JOIN + COUNT + GROUP BY) bir satırı; getter adları sorgudaki tırnaklı takma adlarla aynıdır.
 */
public interface TurnuvaOzeti {

    Long getId();

    String getName();

    /** FUTBOL | BASKETBOL | VOLEYBOL */
    String getSportType();

    LocalDate getStartDate();

    LocalDate getEndDate();

    /** YAKLASAN | DEVAM_EDIYOR | TAMAMLANDI (sorguya verilen güne göre SQL'de hesaplanır) */
    String getDurum();

    /** ONAYLANDI durumundaki takım sayısı */
    Long getOnayliTakim();

    /** Her durumdaki başvuru sayısı (silme kuralı için) */
    Long getBasvuru();

    /** İptaller dahil tüm maçlar (silme ve spor türü kilidi için) */
    Long getTumMac();

    /** İptal edilmemiş maçlar ("oynanan / toplam" gösterimindeki toplam) */
    Long getToplamMac();

    Long getOynananMac();

    Long getPlanliMac();

    Long getTaslakMac();

    Long getIptalMac();
}
