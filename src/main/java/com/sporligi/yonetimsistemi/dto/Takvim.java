package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Ekrandaki takvim ızgarası: sütunlar (haftalıkta günler, günlükte sahalar) × satırlar (saat dilimleri).
 * SQL'den gelen düz satırlar (TakvimSatiri) SahaService'te bu yapıya dizilir; sayım veya toplama yoktur.
 */
public record Takvim(List<Sutun> sutunlar, List<Satir> satirlar) {

    /** gun haftalık, sahaId günlük takvimde doludur; bugun: sütun bugünün günü mü. */
    public record Sutun(LocalDate gun, Long sahaId, String baslik, boolean bugun) {}

    public record Satir(LocalTime saat, List<Hucre> hucreler) {}

    /** Bir slot; maç ve randevu yoksa slot boştur. randevu: slottaki aktif randevu (22. adım) ya da null. */
    public record Hucre(Sutun sutun, List<TakvimSatiri> maclar, TakvimSatiri randevu) {

        public boolean bos() {
            return maclar.isEmpty() && randevu == null;
        }
    }

    /** Dolu slot sayısı (hücre bazında; ekrandaki özet için). */
    public long doluSlot() {
        return satirlar.stream().flatMap(s -> s.hucreler().stream()).filter(h -> !h.bos()).count();
    }

    public long toplamSlot() {
        return (long) satirlar.size() * sutunlar.size();
    }
}
