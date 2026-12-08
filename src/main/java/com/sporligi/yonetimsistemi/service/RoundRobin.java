package com.sporligi.yonetimsistemi.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * Round-robin (herkes herkesle) eşleştirme: circle / Berger yöntemi. Veritabanına bağlı değildir.
 *
 * Takım sayısı n tek ise listeye "BAY" yer tutucusu (null) eklenir ve sayı çifte tamamlanır (n').
 * Yer tutucu sabit konumdadır (dizinin son elemanı); diğer n'−1 konum her turda bir adım döner.
 *   - Tur sayısı n'−1, turda n'/2 eşleşme. BAY ile eşleşen takım o turda bay geçer (maç kaydı yok).
 *   - r. turda (0'dan): sabit konum, r. konumdaki takımla eşleşir; diğer eşleşmeler
 *     (r+k) mod (n'−1) ile (r−k) mod (n'−1) konumlarıdır (k = 1 .. n'/2−1).
 *
 * Ev/deplasman: (r+k) konumundaki takım ev sahibidir. Böylece sabit olmayan her takım k'li
 * eşleşmelerde n'/2−1 kez ev, n'/2−1 kez deplasman oynar. Sabit konumla eşleşmesinde r çiftse
 * dönen takım, r tekse sabit takım ev sahibidir. Sonuç: tek devrede her takımın ev ve deplasman
 * sayısı arasındaki fark en fazla 1; takım sayısı tekse (sabit konum BAY) fark 0.
 *
 * Çift devre: 2. yarının her turu, 1. yarıdaki karşılığının ev/deplasman ters çevrilmiş hâlidir;
 * tur numaraları kaldığı yerden devam eder. Bay geçen takım da aynı kalır.
 */
public final class RoundRobin {

    /** Bir maç: tur numarası 1'den başlar. */
    public record Eslesme(int tur, long ev, long deplasman) {}

    /** Bir tur: maçları ve (takım sayısı tekse) bay geçen takım, yoksa null. */
    public record Tur(int no, List<Eslesme> maclar, Long bay) {}

    private RoundRobin() {
    }

    /** takimlar: sıralı takım id'leri (sıra fikstürü belirler; aynı girdi aynı fikstürü verir). */
    public static List<Tur> uret(List<Long> takimlar, boolean ciftDevre) {
        if (takimlar.size() < 2) {
            throw new IllegalArgumentException("En az 2 takım gerekir.");
        }
        if (new HashSet<>(takimlar).size() != takimlar.size() || takimlar.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("Takım listesinde tekrar eden ya da boş değer var.");
        }
        List<Long> dizi = new ArrayList<>(takimlar);
        if (dizi.size() % 2 == 1) {
            dizi.add(null);                       // BAY yer tutucusu, sabit konumda
        }
        int n = dizi.size();
        int donen = n - 1;                        // dönen konum sayısı = ilk devredeki tur sayısı
        Long sabit = dizi.get(n - 1);

        List<Tur> turlar = new ArrayList<>();
        for (int r = 0; r < donen; r++) {
            int turNo = r + 1;
            List<Eslesme> maclar = new ArrayList<>();
            Long bay = null;

            Long rakip = dizi.get(r);
            if (sabit == null) {
                bay = rakip;
            } else if (r % 2 == 0) {
                maclar.add(new Eslesme(turNo, rakip, sabit));
            } else {
                maclar.add(new Eslesme(turNo, sabit, rakip));
            }
            for (int k = 1; k < n / 2; k++) {
                long ev = dizi.get((r + k) % donen);
                long dep = dizi.get((r - k + donen) % donen);
                maclar.add(new Eslesme(turNo, ev, dep));
            }
            turlar.add(new Tur(turNo, List.copyOf(maclar), bay));
        }

        if (ciftDevre) {
            List<Tur> ikinci = new ArrayList<>();
            for (Tur t : turlar) {
                int turNo = donen + t.no();
                List<Eslesme> ters = t.maclar().stream()
                        .map(m -> new Eslesme(turNo, m.deplasman(), m.ev()))
                        .toList();
                ikinci.add(new Tur(turNo, ters, t.bay()));
            }
            turlar.addAll(ikinci);
        }
        return List.copyOf(turlar);
    }

    /** Takım sırasını verilen seed ile karıştırır; aynı seed aynı sırayı verir. Girdi değişmez. */
    public static List<Long> karistir(List<Long> takimlar, long seed) {
        List<Long> kopya = new ArrayList<>(takimlar);
        Collections.shuffle(kopya, new Random(seed));
        return List.copyOf(kopya);
    }

    /** Önizleme için: takım sayısına göre tur sayısı (2'den az takımda 0). */
    public static int turSayisi(int takim, boolean ciftDevre) {
        if (takim < 2) {
            return 0;
        }
        int tek = takim % 2 == 0 ? takim - 1 : takim;
        return ciftDevre ? 2 * tek : tek;
    }

    /** Önizleme için: takım sayısına göre maç sayısı, n(n−1)/2 (çift devrede iki katı). */
    public static int macSayisi(int takim, boolean ciftDevre) {
        if (takim < 2) {
            return 0;
        }
        int tek = takim * (takim - 1) / 2;
        return ciftDevre ? 2 * tek : tek;
    }
}
