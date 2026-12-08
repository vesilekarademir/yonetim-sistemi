package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.Atama;
import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.Ayarlar;
import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.Mac;
import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.Slot;
import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.Sonuc;
import com.sporligi.yonetimsistemi.service.OtomatikPlanlayici.TakimGunu;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** OtomatikPlanlayici: saf Java, veritabanı yok. */
class OtomatikPlanlayiciTest {

    /** 2027-03-06 Cumartesi. */
    private static final LocalDate CMT = LocalDate.of(2027, 3, 6);
    private static final LocalDate PAZ = CMT.plusDays(1);
    private static final LocalTime S14 = LocalTime.of(14, 0);
    private static final LocalTime S16 = LocalTime.of(16, 0);
    private static final long SAHA1 = 1, SAHA2 = 2;

    private static Ayarlar ayar(LocalDate bitis, Set<DayOfWeek> gunler, List<LocalTime> saatler, List<Long> sahalar) {
        return new Ayarlar(CMT, bitis, gunler, saatler, sahalar);
    }

    private static Ayarlar hafta_sonu(LocalDate bitis, List<Long> sahalar) {
        return ayar(bitis, EnumSet.of(SATURDAY, SUNDAY), List.of(S14, S16), sahalar);
    }

    /** RoundRobin'den TASLAK maç listesi (id 1'den). */
    private static List<Mac> fikstur(int takimSayisi, boolean cift) {
        List<Long> takimlar = new ArrayList<>();
        for (long i = 1; i <= takimSayisi; i++) {
            takimlar.add(i);
        }
        List<Mac> maclar = new ArrayList<>();
        long id = 1;
        for (RoundRobin.Tur tur : RoundRobin.uret(takimlar, cift)) {
            for (RoundRobin.Eslesme e : tur.maclar()) {
                maclar.add(new Mac(id++, e.tur(), e.ev(), e.deplasman()));
            }
        }
        return maclar;
    }

    private static Sonuc planla(List<Mac> maclar, Ayarlar ayar) {
        return OtomatikPlanlayici.planla(maclar, ayar, Set.of(), Set.of(), Map.of());
    }

    /** Değişmezler: slot tekil, takım bir günde tek maç, turlar tarih sırasında, tarihler aralıkta ve seçili günlerde. */
    private static void ozellikler(List<Mac> maclar, Ayarlar ayar, Sonuc s, Set<Slot> dolu, Set<TakimGunu> takimGunleri) {
        Map<Long, Mac> macMap = maclar.stream().collect(Collectors.toMap(Mac::id, m -> m));
        Set<Slot> slotlar = new HashSet<>(dolu);
        Set<TakimGunu> gunler = new HashSet<>(takimGunleri);
        for (Atama a : s.atamalar()) {
            assertThat(slotlar.add(new Slot(a.sahaId(), a.tarih(), a.saat()))).as("slot tekil: %s", a).isTrue();
            Mac m = macMap.get(a.macId());
            assertThat(gunler.add(new TakimGunu(m.ev(), a.tarih()))).as("ev aynı gün: %s", a).isTrue();
            assertThat(gunler.add(new TakimGunu(m.deplasman(), a.tarih()))).as("deplasman aynı gün: %s", a).isTrue();
            assertThat(a.tarih()).isBetween(ayar.baslangic(), ayar.bitis());
            assertThat(ayar.gunler()).contains(a.tarih().getDayOfWeek());
            assertThat(ayar.saatler()).contains(a.saat());
            assertThat(ayar.sahalar()).contains(a.sahaId());
            assertThat(a.tur()).isEqualTo(m.tur());
        }
        // Tur r'nin son günü < tur r+1'in ilk günü
        Map<Integer, List<LocalDate>> turTarihleri = s.atamalar().stream()
                .collect(Collectors.groupingBy(Atama::tur, java.util.TreeMap::new,
                        Collectors.mapping(Atama::tarih, Collectors.toList())));
        LocalDate oncekiSon = null;
        for (List<LocalDate> t : turTarihleri.values()) {
            LocalDate ilk = t.stream().min(LocalDate::compareTo).orElseThrow();
            if (oncekiSon != null) {
                assertThat(ilk).as("turlar sırayla").isAfter(oncekiSon);
            }
            oncekiSon = t.stream().max(LocalDate::compareTo).orElseThrow();
        }
    }

    @Test
    @DisplayName("Voleybol örneği: 3 takım çift devre, 6 maç; Cmt/Paz, 14:00/16:00, tek saha → 6–7, 13–14, 20–21 Mart")
    void voleybolOrnegi() {
        List<Mac> maclar = fikstur(3, true);
        assertThat(maclar).hasSize(6);
        Ayarlar ayar = hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1));
        Sonuc s = planla(maclar, ayar);

        assertThat(s.tamam()).isTrue();
        assertThat(s.atamalar()).hasSize(6);
        // 3 takımda her turda tek maç (bir takım bay): her tur ayrı bir maç günü
        assertThat(s.atamalar()).extracting(Atama::tarih).containsExactly(
                CMT, PAZ, CMT.plusDays(7), PAZ.plusDays(7), CMT.plusDays(14), PAZ.plusDays(14));
        assertThat(s.atamalar()).extracting(Atama::saat).containsOnly(S14);
        ozellikler(maclar, ayar, s, Set.of(), Set.of());
    }

    @Test
    @DisplayName("Turun maçları aynı güne sığarsa aynı gün: 4 takım, iki saha × iki saat → her tur tek gün")
    void turAyniGun() {
        List<Mac> maclar = fikstur(4, false);
        Ayarlar ayar = hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1, SAHA2));
        Sonuc s = planla(maclar, ayar);

        assertThat(s.tamam()).isTrue();
        Map<Integer, Set<LocalDate>> gunler = s.atamalar().stream().collect(Collectors.groupingBy(Atama::tur,
                Collectors.mapping(Atama::tarih, Collectors.toSet())));
        assertThat(gunler).containsEntry(1, Set.of(CMT)).containsEntry(2, Set.of(PAZ)).containsEntry(3, Set.of(CMT.plusDays(7)));
        // İlk uygun slot: önce saat, sonra saha (14:00 Saha 1, 14:00 Saha 2)
        assertThat(s.atamalar().subList(0, 2)).extracting(Atama::saat, Atama::sahaId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(S14, SAHA1), org.assertj.core.groups.Tuple.tuple(S14, SAHA2));
        ozellikler(maclar, ayar, s, Set.of(), Set.of());
    }

    @Test
    @DisplayName("Güne sığmayan maç sonraki maç gününe taşar; sonraki tur ondan sonra başlar")
    void tasma() {
        List<Mac> maclar = fikstur(6, false);         // turda 3 maç
        Ayarlar ayar = ayar(LocalDate.of(2027, 6, 30), EnumSet.of(SATURDAY), List.of(S14, S16), List.of(SAHA1));
        Sonuc s = planla(maclar, ayar);

        assertThat(s.tamam()).isTrue();
        List<Atama> tur1 = s.atamalar().stream().filter(a -> a.tur() == 1).toList();
        assertThat(tur1).extracting(Atama::tarih).containsExactly(CMT, CMT, CMT.plusDays(7));
        assertThat(s.atamalar().stream().filter(a -> a.tur() == 2).map(Atama::tarih).min(LocalDate::compareTo))
                .contains(CMT.plusDays(14));
        ozellikler(maclar, ayar, s, Set.of(), Set.of());
    }

    @Test
    @DisplayName("Dolu saha slotları (başka turnuva / planlanmış maç) atlanır")
    void doluSlotAtlanir() {
        List<Mac> maclar = List.of(new Mac(1, 1, 1, 2));
        Set<Slot> dolu = Set.of(new Slot(SAHA1, CMT, S14), new Slot(SAHA1, CMT, S16));
        Ayarlar ayar = hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1, SAHA2));
        Sonuc s = OtomatikPlanlayici.planla(maclar, ayar, dolu, Set.of(), Map.of());

        assertThat(s.atamalar()).containsExactly(new Atama(1, 1, CMT, S14, SAHA2));
        ozellikler(maclar, ayar, s, dolu, Set.of());
    }

    @Test
    @DisplayName("Aynı gün kuralı (SL001): takımın o gün planlanmış maçı varsa maç sonraki güne gider")
    void ayniGunKurali() {
        List<Mac> maclar = List.of(new Mac(1, 1, 1, 2), new Mac(2, 1, 3, 4));
        Set<TakimGunu> takimGunleri = Set.of(new TakimGunu(2, CMT));   // takım 2'nin Cumartesi maçı var
        Ayarlar ayar = hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1));
        Sonuc s = OtomatikPlanlayici.planla(maclar, ayar, Set.of(), takimGunleri, Map.of());

        assertThat(s.atamalar()).containsExactlyInAnyOrder(
                new Atama(2, 1, CMT, S14, SAHA1),     // 3–4 Cumartesi ilk slota
                new Atama(1, 1, PAZ, S14, SAHA1));    // 1–2 Pazar'a kayar
        ozellikler(maclar, ayar, s, Set.of(), takimGunleri);
    }

    @Test
    @DisplayName("Mevcut planlı turdan sonra başlar: tur 1 bir sonraki hafta planlıysa tur 2 ondan sonra")
    void oncekiTurunTarihi() {
        List<Mac> maclar = List.of(new Mac(5, 2, 1, 2));
        Map<Integer, LocalDate> turSon = Map.of(1, CMT.plusDays(7));
        Sonuc s = OtomatikPlanlayici.planla(maclar, hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1)),
                Set.of(), Set.of(), turSon);
        assertThat(s.atamalar()).containsExactly(new Atama(5, 2, PAZ.plusDays(7), S14, SAHA1));
    }

    @Test
    @DisplayName("Sonraki turun planlı tarihi önceki turu kısıtlamaz (yalnızca küçük numaralı turlar)")
    void sonrakiTurKisitlamaz() {
        List<Mac> maclar = List.of(new Mac(1, 1, 1, 2));
        Sonuc s = OtomatikPlanlayici.planla(maclar, hafta_sonu(LocalDate.of(2027, 4, 30), List.of(SAHA1)),
                Set.of(), Set.of(), Map.of(2, CMT.plusDays(21)));
        assertThat(s.atamalar()).containsExactly(new Atama(1, 1, CMT, S14, SAHA1));
    }

    @Test
    @DisplayName("Sığmıyor: bitiş tarihine kadar yer yoksa yerleşmeyen maçlar döner")
    void sigmiyor() {
        List<Mac> maclar = fikstur(4, true);             // 6 tur × 2 maç
        Ayarlar ayar = hafta_sonu(PAZ.plusDays(7), List.of(SAHA1)); // 4 maç günü × 2 saat
        Sonuc s = planla(maclar, ayar);

        assertThat(s.tamam()).isFalse();
        assertThat(s.atamalar().size() + s.yerlesmeyen().size()).isEqualTo(12);
        assertThat(s.atamalar()).extracting(Atama::tarih).allMatch(t -> !t.isAfter(ayar.bitis()));
        // Sığmayan turdan sonraki turların hepsi yerleşmeyen listesinde
        int ilkSigmayanTur = s.yerlesmeyen().stream().mapToInt(Mac::tur).min().orElseThrow();
        assertThat(s.atamalar()).allMatch(a -> a.tur() <= ilkSigmayanTur);
        ozellikler(maclar, ayar, s, Set.of(), Set.of());
    }

    @Test
    @DisplayName("Başlangıç maç günü değilse ilk seçili güne atlanır (Çarşamba başlangıç → Cumartesi)")
    void baslangicMacGunuDegil() {
        Ayarlar ayar = new Ayarlar(CMT.minusDays(3), LocalDate.of(2027, 4, 30), EnumSet.of(SATURDAY), List.of(S14), List.of(SAHA1));
        Sonuc s = planla(List.of(new Mac(1, 1, 1, 2)), ayar);
        assertThat(s.atamalar()).extracting(Atama::tarih).containsExactly(CMT);
    }

    @Test
    @DisplayName("Saatler sıralanır ve tekrarlar atılır")
    void saatSirasi() {
        Ayarlar ayar = ayar(LocalDate.of(2027, 4, 30), EnumSet.of(SATURDAY), List.of(S16, S14, S16), List.of(SAHA1));
        Sonuc s = planla(List.of(new Mac(1, 1, 1, 2), new Mac(2, 1, 3, 4)), ayar);
        assertThat(s.atamalar()).extracting(Atama::saat).containsExactly(S14, S16);
    }

    @Test
    @DisplayName("Gün, saat ya da saha boşsa IllegalArgumentException")
    void bosAyar() {
        List<Mac> m = List.of(new Mac(1, 1, 1, 2));
        LocalDate bit = LocalDate.of(2027, 4, 30);
        assertThatThrownBy(() -> planla(m, ayar(bit, EnumSet.noneOf(DayOfWeek.class), List.of(S14), List.of(SAHA1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> planla(m, ayar(bit, EnumSet.of(SATURDAY), List.of(), List.of(SAHA1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> planla(m, ayar(bit, EnumSet.of(SATURDAY), List.of(S14), List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "{0} takım, çift devre={1}, {2} saha")
    @CsvSource({"3,false,1", "4,true,1", "5,true,2", "6,false,1", "7,true,2", "8,true,3", "10,false,2"})
    @DisplayName("Değişmezler farklı boyutlarda korunur")
    void degismezler(int n, boolean cift, int sahaSayisi) {
        List<Mac> maclar = fikstur(n, cift);
        List<Long> sahalar = new ArrayList<>();
        for (long i = 1; i <= sahaSayisi; i++) {
            sahalar.add(i);
        }
        Set<Slot> dolu = Set.of(new Slot(1, CMT, S14), new Slot(1, PAZ.plusDays(7), S16));
        Ayarlar ayar = ayar(LocalDate.of(2027, 12, 31), EnumSet.of(SATURDAY, SUNDAY, DayOfWeek.WEDNESDAY),
                List.of(S14, S16, LocalTime.of(18, 0)), sahalar);
        Sonuc s = OtomatikPlanlayici.planla(maclar, ayar, dolu, Set.of(), Map.of());
        assertThat(s.tamam()).isTrue();
        assertThat(s.atamalar()).extracting(Atama::macId).doesNotHaveDuplicates().hasSize(maclar.size());
        ozellikler(maclar, ayar, s, dolu, Set.of());
    }
}
