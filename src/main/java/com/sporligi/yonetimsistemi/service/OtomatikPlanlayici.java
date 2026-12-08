package com.sporligi.yonetimsistemi.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Toplu otomatik planlama: TASLAK maçlara gün, saat ve saha atar. Veritabanına bağlı değildir;
 * dolu slotlar ve takımların maç günleri PlanlamaService tarafından SQL ile okunup verilir.
 *
 * Kurallar:
 *   - Turlar sırayla yerleşir. Bir tur, önceki turların (planlanmış/oynanmış maçları ve bu planlamada
 *     yerleşen maçları dahil) son tarihinden sonraki ilk maç gününde başlar; başlangıç tarihinden önce olmaz.
 *   - Turun maçları o güne, sığmazsa ardışık maç günlerine yerleşir.
 *   - Her maç için saatler, sonra sahalar sırasıyla ilk uygun slot seçilir. Uygun slot:
 *       saha o tarih ve saatte boş (tüm turnuvalar, ux_matches_venue_slot) ve
 *       iki takımın da o gün bu turnuvada başka maçı yok (SL001).
 *   - Bitiş tarihine kadar yer kalmazsa sonuç eksik döner; hiçbir şey kaydedilmez (servis hata verir).
 */
public final class OtomatikPlanlayici {

    /** Planlanacak maç. */
    public record Mac(long id, int tur, long ev, long deplasman) {}

    /** Bir atama: maç → tarih, saat, saha. */
    public record Atama(long macId, int tur, LocalDate tarih, LocalTime saat, long sahaId) {}

    /** Dolu saha slotu. */
    public record Slot(long sahaId, LocalDate tarih, LocalTime saat) {}

    /** Takımın maçı olan gün. */
    public record TakimGunu(long takimId, LocalDate tarih) {}

    /** Planlama ayarları. */
    public record Ayarlar(LocalDate baslangic, LocalDate bitis, Set<DayOfWeek> gunler,
                          List<LocalTime> saatler, List<Long> sahalar) {}

    /** Sonuç: atamalar ve yerleştirilemeyen maçlar (boşsa plan tamam). */
    public record Sonuc(List<Atama> atamalar, List<Mac> yerlesmeyen) {
        public boolean tamam() {
            return yerlesmeyen.isEmpty();
        }
    }

    private OtomatikPlanlayici() {
    }

    /**
     * @param maclar          TASLAK maçlar (tur, id sırasıyla)
     * @param doluSlotlar     iptal edilmemiş maçların saha slotları (tüm turnuvalar)
     * @param takimGunleri    bu turnuvada takımların maç günleri (iptal hariç)
     * @param turSonTarihleri bu turnuvada her turun mevcut (iptal edilmemiş, tarihli) son maç tarihi
     */
    public static Sonuc planla(List<Mac> maclar, Ayarlar ayar, Set<Slot> doluSlotlar,
                               Set<TakimGunu> takimGunleri, Map<Integer, LocalDate> turSonTarihleri) {
        if (ayar.gunler().isEmpty() || ayar.saatler().isEmpty() || ayar.sahalar().isEmpty()) {
            throw new IllegalArgumentException("Maç günü, saat ve saha en az birer tane olmalı.");
        }
        Set<Slot> slotlar = new HashSet<>(doluSlotlar);
        Set<TakimGunu> takimlar = new HashSet<>(takimGunleri);
        List<LocalTime> saatler = ayar.saatler().stream().distinct().sorted().toList();

        // Turlara göre grupla (tur sırası korunur)
        Map<Integer, List<Mac>> turlar = new TreeMap<>();
        for (Mac m : maclar) {
            turlar.computeIfAbsent(m.tur(), k -> new ArrayList<>()).add(m);
        }
        // Her turun bilinen son tarihi: mevcut maçlar + bu planlamada yerleşenler
        Map<Integer, LocalDate> turSon = new HashMap<>(turSonTarihleri);

        List<Atama> atamalar = new ArrayList<>();
        List<Mac> yerlesmeyen = new ArrayList<>();

        for (Map.Entry<Integer, List<Mac>> tur : turlar.entrySet()) {
            int turNo = tur.getKey();
            if (!yerlesmeyen.isEmpty()) {          // önceki tur sığmadıysa sonrakiler de sığmaz
                yerlesmeyen.addAll(tur.getValue());
                continue;
            }
            LocalDate gun = ilkMacGunu(enErkenBaslangic(turNo, turSon, ayar.baslangic()), ayar.gunler());
            List<Mac> bekleyen = new ArrayList<>(tur.getValue());
            Map<Long, Atama> yerlesen = new LinkedHashMap<>();

            while (!bekleyen.isEmpty() && !gun.isAfter(ayar.bitis())) {
                for (var it = bekleyen.iterator(); it.hasNext(); ) {
                    Mac m = it.next();
                    if (takimlar.contains(new TakimGunu(m.ev(), gun)) || takimlar.contains(new TakimGunu(m.deplasman(), gun))) {
                        continue;
                    }
                    Slot bos = bosSlot(gun, saatler, ayar.sahalar(), slotlar);
                    if (bos == null) {
                        break;                     // bu gün doldu, sonraki maç gününe geç
                    }
                    slotlar.add(bos);
                    takimlar.add(new TakimGunu(m.ev(), gun));
                    takimlar.add(new TakimGunu(m.deplasman(), gun));
                    yerlesen.put(m.id(), new Atama(m.id(), turNo, gun, bos.saat(), bos.sahaId()));
                    it.remove();
                }
                if (!bekleyen.isEmpty()) {
                    gun = ilkMacGunu(gun.plusDays(1), ayar.gunler());
                }
            }
            yerlesmeyen.addAll(bekleyen);
            atamalar.addAll(yerlesen.values());
            yerlesen.values().stream().map(Atama::tarih).max(LocalDate::compareTo)
                    .ifPresent(son -> turSon.merge(turNo, son, (a, b) -> a.isAfter(b) ? a : b));
        }
        atamalar.sort((a, b) -> a.tur() != b.tur() ? Integer.compare(a.tur(), b.tur())
                : a.tarih().equals(b.tarih()) ? a.saat().compareTo(b.saat()) : a.tarih().compareTo(b.tarih()));
        return new Sonuc(List.copyOf(atamalar), List.copyOf(yerlesmeyen));
    }

    /** Turun en erken başlangıcı: önceki turların son tarihinden sonraki gün, başlangıç tarihinden önce değil. */
    private static LocalDate enErkenBaslangic(int turNo, Map<Integer, LocalDate> turSon, LocalDate baslangic) {
        LocalDate enGec = null;
        for (Map.Entry<Integer, LocalDate> e : turSon.entrySet()) {
            if (e.getKey() < turNo && e.getValue() != null && (enGec == null || e.getValue().isAfter(enGec))) {
                enGec = e.getValue();
            }
        }
        LocalDate aday = enGec == null ? baslangic : enGec.plusDays(1);
        return aday.isBefore(baslangic) ? baslangic : aday;
    }

    /** Verilen günden itibaren haftanın seçili günlerinden ilki (en fazla 7 gün ileride). */
    private static LocalDate ilkMacGunu(LocalDate gun, Set<DayOfWeek> gunler) {
        LocalDate g = gun;
        while (!gunler.contains(g.getDayOfWeek())) {
            g = g.plusDays(1);
        }
        return g;
    }

    /** O gün saat, sonra saha sırasıyla ilk boş slot; yoksa null. */
    private static Slot bosSlot(LocalDate gun, List<LocalTime> saatler, List<Long> sahalar, Set<Slot> dolu) {
        for (LocalTime saat : saatler) {
            for (Long saha : sahalar) {
                Slot s = new Slot(saha, gun, saat);
                if (!dolu.contains(s)) {
                    return s;
                }
            }
        }
        return null;
    }
}
