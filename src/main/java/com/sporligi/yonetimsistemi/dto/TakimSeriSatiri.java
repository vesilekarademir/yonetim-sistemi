package com.sporligi.yonetimsistemi.dto;

/**
 * Bir takımın serileri (IstatistikRepository.seriler, gaps-and-islands).
 * Seri uzunlukları SQL'de hesaplanır; burada yalnızca metne çevrilir.
 */
public interface TakimSeriSatiri {

    Long getTeamId();

    String getTeamName();

    Long getMacSayisi();

    /** En uzun galibiyet serisi (maç yoksa 0). */
    Long getEnUzunGalibiyet();

    /** Son maçın sonucu: G | B | M; maç yoksa null. */
    String getSuankiSonuc();

    /** Son maçı içeren aynı-sonuç serisinin uzunluğu. */
    Long getSuankiUzunluk();

    /** Son maç M değilse şu anki yenilmezlik serisi (G veya B), yoksa null. */
    Long getYenilmezlik();

    /** Son maç G değilse şu anki galibiyetsizlik serisi (B veya M), yoksa null. */
    Long getGalibiyetsizlik();

    /**
     * "3 maçtır kazanıyor", "Son maç berabere · 4 maçtır yenilmiyor" gibi.
     * Yenilmezlik veya galibiyetsizlik serisi aynı-sonuç serisinden uzunsa ek olarak yazılır
     * (ikisi birden uzun olamaz: B serisinden önceki maç ya G ya M'dir).
     */
    default String getSuankiSeriMetni() {
        String sonuc = getSuankiSonuc();
        if (sonuc == null) {
            return "—";
        }
        long n = getSuankiUzunluk();
        String metin = switch (sonuc) {
            case "G" -> n == 1 ? "Son maçı kazandı" : n + " maçtır kazanıyor";
            case "B" -> n == 1 ? "Son maç berabere" : n + " maçtır berabere";
            default -> n == 1 ? "Son maçı kaybetti" : n + " maçtır kaybediyor";
        };
        if (getYenilmezlik() != null && getYenilmezlik() > n) {
            metin += " · " + getYenilmezlik() + " maçtır yenilmiyor";
        } else if (getGalibiyetsizlik() != null && getGalibiyetsizlik() > n) {
            metin += " · " + getGalibiyetsizlik() + " maçtır kazanamıyor";
        }
        return metin;
    }
}
