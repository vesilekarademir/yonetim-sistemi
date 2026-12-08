package com.sporligi.yonetimsistemi.dto;

import java.util.List;

/**
 * Bir turnuvanın başvuru sayıları. Sayılar SQL'de hesaplanır (GROUP BY + GROUPING SETS);
 * burada yalnızca satırlar adlandırılmış alanlara yerleştirilir, toplama yapılmaz.
 */
public record BasvuruOzeti(long toplam, long beklemede, long onaylandi, long reddedildi) {

    public static BasvuruOzeti from(List<BasvuruOzetSatiri> satirlar) {
        long toplam = 0, beklemede = 0, onaylandi = 0, reddedildi = 0;
        for (BasvuruOzetSatiri s : satirlar) {
            if (s.getDurum() == null) {
                toplam = s.getSayi();
            } else {
                switch (s.getDurum()) {
                    case "BEKLEMEDE" -> beklemede = s.getSayi();
                    case "ONAYLANDI" -> onaylandi = s.getSayi();
                    case "REDDEDILDI" -> reddedildi = s.getSayi();
                    default -> { }
                }
            }
        }
        return new BasvuruOzeti(toplam, beklemede, onaylandi, reddedildi);
    }
}
