package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.service.RoundRobin.Eslesme;
import com.sporligi.yonetimsistemi.service.RoundRobin.Tur;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** RoundRobin algoritması: veritabanı gerektirmez. */
class RoundRobinTest {

    private static List<Long> takimlar(int n) {
        return LongStream.rangeClosed(1, n).boxed().toList();
    }

    private static List<Eslesme> maclar(List<Tur> turlar) {
        return turlar.stream().flatMap(t -> t.maclar().stream()).toList();
    }

    /** Tüm özellikleri birlikte denetler: ikililer, turda tek maç, ev/deplasman dengesi, bay, sayılar. */
    private static void ozellikleriDenetle(List<Long> liste, boolean cift) {
        int n = liste.size();
        List<Tur> turlar = RoundRobin.uret(liste, cift);
        List<Eslesme> maclar = maclar(turlar);

        // Tur ve maç sayıları formülle tutar; tur numaraları 1..T ardışık
        assertThat(turlar).hasSize(RoundRobin.turSayisi(n, cift));
        assertThat(maclar).hasSize(RoundRobin.macSayisi(n, cift));
        assertThat(turlar.stream().map(Tur::no).toList())
                .isEqualTo(IntStream.rangeClosed(1, turlar.size()).boxed().toList());

        // Bir takım aynı turda en fazla bir maça çıkar; bay geçen takımın o turda maçı yok
        for (Tur t : turlar) {
            Set<Long> oynayan = new HashSet<>();
            for (Eslesme m : t.maclar()) {
                assertThat(m.tur()).isEqualTo(t.no());
                assertThat(m.ev()).isNotEqualTo(m.deplasman());
                assertThat(oynayan.add(m.ev())).as("tur %d, takım %d", t.no(), m.ev()).isTrue();
                assertThat(oynayan.add(m.deplasman())).as("tur %d, takım %d", t.no(), m.deplasman()).isTrue();
            }
            if (t.bay() != null) {
                assertThat(oynayan).doesNotContain(t.bay());
                assertThat(oynayan.size() + 1).isEqualTo(n);
            } else {
                assertThat(oynayan).hasSize(n);
            }
        }

        // Her sıralı (ev, deplasman) çifti: tek devrede her ikili tam bir kez (iki yönden biri),
        // çift devrede iki kez ve ikinci maçta ev/deplasman ters
        Map<String, Integer> yonlu = new HashMap<>();
        Map<String, Integer> ikili = new HashMap<>();
        for (Eslesme m : maclar) {
            yonlu.merge(m.ev() + ">" + m.deplasman(), 1, Integer::sum);
            ikili.merge(Math.min(m.ev(), m.deplasman()) + "-" + Math.max(m.ev(), m.deplasman()), 1, Integer::sum);
        }
        assertThat(ikili).hasSize(n * (n - 1) / 2);
        assertThat(ikili.values()).allMatch(s -> s == (cift ? 2 : 1));
        assertThat(yonlu.values()).allMatch(s -> s == 1);   // çift devrede de aynı yön iki kez yok

        // Ev/deplasman dengesi: tek devrede fark ≤ 1, çift devrede 0
        Map<Long, Integer> ev = new HashMap<>();
        Map<Long, Integer> dep = new HashMap<>();
        for (Eslesme m : maclar) {
            ev.merge(m.ev(), 1, Integer::sum);
            dep.merge(m.deplasman(), 1, Integer::sum);
        }
        for (Long takim : liste) {
            int fark = Math.abs(ev.getOrDefault(takim, 0) - dep.getOrDefault(takim, 0));
            assertThat(fark).as("takım %d ev/deplasman farkı", takim).isLessThanOrEqualTo(cift ? 0 : 1);
        }

        // Bay: tek sayıda takımda her takım her devrede tam 1 kez; çift sayıda hiç
        Map<Long, Integer> bay = new HashMap<>();
        turlar.stream().filter(t -> t.bay() != null).forEach(t -> bay.merge(t.bay(), 1, Integer::sum));
        if (n % 2 == 1) {
            assertThat(bay.keySet()).containsExactlyInAnyOrderElementsOf(liste);
            assertThat(bay.values()).allMatch(s -> s == (cift ? 2 : 1));
        } else {
            assertThat(bay).isEmpty();
        }

        // Çift devre: 2. yarı, 1. yarının ayna görüntüsü
        if (cift) {
            int yari = turlar.size() / 2;
            for (int i = 0; i < yari; i++) {
                Tur ilk = turlar.get(i);
                Tur ayna = turlar.get(i + yari);
                assertThat(ayna.bay()).isEqualTo(ilk.bay());
                assertThat(ayna.maclar().stream().map(m -> m.deplasman() + ">" + m.ev()).toList())
                        .isEqualTo(ilk.maclar().stream().map(m -> m.ev() + ">" + m.deplasman()).toList());
            }
        }
    }

    @ParameterizedTest(name = "{0} takım: tek devre {1} tur/{2} maç, çift devre {3} tur/{4} maç")
    @CsvSource({
            "2, 1, 1, 2, 2",
            "3, 3, 3, 6, 6",
            "4, 3, 6, 6, 12",
            "7, 7, 21, 14, 42",
            "8, 7, 28, 14, 56"})
    @DisplayName("İstenen takım sayıları: sayılar ve tüm özellikler")
    void istenenSayilar(int n, int tekTur, int tekMac, int ciftTur, int ciftMac) {
        assertThat(RoundRobin.uret(takimlar(n), false)).hasSize(tekTur);
        assertThat(maclar(RoundRobin.uret(takimlar(n), false))).hasSize(tekMac);
        assertThat(RoundRobin.uret(takimlar(n), true)).hasSize(ciftTur);
        assertThat(maclar(RoundRobin.uret(takimlar(n), true))).hasSize(ciftMac);
        ozellikleriDenetle(takimlar(n), false);
        ozellikleriDenetle(takimlar(n), true);
    }

    static Stream<Arguments> ikidenYirmiye() {
        return IntStream.rangeClosed(2, 20).boxed()
                .flatMap(n -> Stream.of(Arguments.of(n, false), Arguments.of(n, true)));
    }

    @ParameterizedTest(name = "{0} takım, çift devre: {1}")
    @MethodSource("ikidenYirmiye")
    @DisplayName("2–20 takımın hepsinde özellikler korunur")
    void tumSayilar(int n, boolean cift) {
        ozellikleriDenetle(takimlar(n), cift);
    }

    @ParameterizedTest(name = "{0} takım, seed {1}")
    @CsvSource({"3, 1", "4, 7", "5, 42", "7, 2026", "8, -5", "9, 123456789", "12, 99", "15, 314"})
    @DisplayName("Karıştırılmış sırada da özellikler korunur (tek ve çift devre)")
    void karistirilmisSira(int n, long seed) {
        List<Long> karisik = RoundRobin.karistir(takimlar(n), seed);
        assertThat(karisik).containsExactlyInAnyOrderElementsOf(takimlar(n));
        ozellikleriDenetle(karisik, false);
        ozellikleriDenetle(karisik, true);
    }

    @Test
    @DisplayName("Aynı seed aynı sırayı ve aynı fikstürü verir; girdi listesi değişmez")
    void seedTekrarlanabilir() {
        List<Long> liste = new ArrayList<>(takimlar(8));
        List<Long> a = RoundRobin.karistir(liste, 2026L);
        List<Long> b = RoundRobin.karistir(liste, 2026L);
        assertThat(a).isEqualTo(b);
        assertThat(liste).isEqualTo(takimlar(8));
        assertThat(RoundRobin.uret(a, true)).isEqualTo(RoundRobin.uret(b, true));
        assertThat(a).isNotEqualTo(liste);   // bu seed sırayı gerçekten değiştiriyor
    }

    @Test
    @DisplayName("Aynı sıralı girdi her zaman aynı fikstürü verir (deterministik)")
    void deterministik() {
        assertThat(RoundRobin.uret(takimlar(7), true)).isEqualTo(RoundRobin.uret(takimlar(7), true));
    }

    @Test
    @DisplayName("Geçersiz girdi: 2'den az takım ya da tekrar eden takım")
    void gecersizGirdi() {
        assertThatThrownBy(() -> RoundRobin.uret(List.of(1L), false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoundRobin.uret(List.of(), true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoundRobin.uret(List.of(1L, 2L, 1L), false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(RoundRobin.turSayisi(1, true)).isZero();
        assertThat(RoundRobin.macSayisi(0, false)).isZero();
    }
}
