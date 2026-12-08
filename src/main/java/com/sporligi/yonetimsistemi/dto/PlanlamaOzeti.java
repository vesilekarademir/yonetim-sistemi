package com.sporligi.yonetimsistemi.dto;

/**
 * Fikstür sayfasındaki planlama ilerlemesi (MatchRepository.planlamaOzeti).
 * toplam: iptal edilmemiş maçlar; planlanan: PLANLANDI + OYNANDI; taslak: henüz saha/tarih atanmamış.
 */
public interface PlanlamaOzeti {

    long getToplam();

    long getPlanlanan();

    long getTaslak();

    long getOynanan();

    long getIptal();

    /** 0–100, toplam 0 ise 0. */
    default int getYuzde() {
        return getToplam() == 0 ? 0 : (int) (getPlanlanan() * 100 / getToplam());
    }

    /** "27 maçtan 23'ü planlandı" */
    default String getMetin() {
        return getToplam() + " maçtan " + getPlanlanan() + "'" + iyelikEki(getPlanlanan()) + " planlandı";
    }

    /** Sayının okunuşuna göre 3. tekil iyelik eki: 1'i, 2'si, 3'ü, 6'sı, 9'u, 10'u, 40'ı, 100'ü, 0'ı ... */
    static String iyelikEki(long n) {
        if (n == 0) {
            return "ı";                                       // sıfır
        }
        String[] birler = {null, "i", "si", "ü", "ü", "i", "sı", "si", "i", "u"};
        String[] onlar = {null, "u", "si", "u", "ı", "si", "ı", "i", "i", "ı"};
        if (n % 10 != 0) {
            return birler[(int) (n % 10)];
        }
        if (n % 100 != 0) {
            return onlar[(int) (n % 100 / 10)];
        }
        return n % 1000 != 0 ? "ü" : "i";                    // yüz / bin
    }
}
