package com.sporligi.yonetimsistemi.dto;

/** Onay bekleyen öğrenci–oyuncu bağlantısı (24. adım, native SQL projection). */
public interface BaglantiIstegi {

    Long getKullaniciId();

    String getKullanici();

    Long getOyuncuId();

    String getOyuncu();

    String getOgrenciNo();

    /** Oyuncunun aktif takımı (yoksa null). */
    String getTakim();

    /** Oyuncu zaten başka bir onaylı hesaba bağlı mı (onaylanamaz). */
    Boolean getBaskaHesapta();
}
