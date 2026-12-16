package com.sporligi.yonetimsistemi.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Sparkline geometrisi (saf Java, veritabanı yok). Ölçü: 100 × 50, kenar boşluğu 5. */
class SparklineTest {

    private static FormNoktasi nokta(int gun, String puan) {
        return new FormNoktasi() {
            public Long getPlayerId() { return 1L; }
            public Long getMatchId() { return (long) gun; }
            public LocalDate getMatchDate() { return LocalDate.of(2027, 1, gun); }
            public String getRakip() { return "Rakip " + gun; }
            public BigDecimal getPuan() { return new BigDecimal(puan); }
        };
    }

    private static Sparkline ciz(List<FormNoktasi> n, List<Sparkline.Transfer> t, String ortalama) {
        return Sparkline.olustur(n, t, ortalama == null ? null : new BigDecimal(ortalama), 100, 50, 5);
    }

    @Test
    @DisplayName("x eşit aralıklı (kenar boşluklu), y sabit 1–10 ölçeğinde: 10 üstte, 1 altta")
    void koordinatlar() {
        Sparkline s = ciz(List.of(nokta(1, "10"), nokta(2, "5.5"), nokta(3, "1")), List.of(), null);
        assertThat(s.cizgi()).isEqualTo("5.0,5.0 50.0,25.0 95.0,45.0");
        assertThat(s.noktalar()).extracting(Sparkline.Nokta::x).containsExactly("5.0", "50.0", "95.0");
        assertThat(s.son().y()).isEqualTo("45.0");
    }

    @Test
    @DisplayName("Etiket (SVG title): tarih · rakip · puan (virgüllü, bir ondalık)")
    void etiket() {
        assertThat(ciz(List.of(nokta(5, "7.5")), List.of(), null).noktalar().get(0).etiket())
                .isEqualTo("05.01.2027 · Rakip 5 · 7,5");
    }

    @Test
    @DisplayName("Tek maçta nokta ortada; nokta yoksa sparkline yok")
    void tekVeBos() {
        Sparkline s = ciz(List.of(nokta(1, "7")), List.of(), null);
        assertThat(s.noktalar().get(0).x()).isEqualTo("50.0");
        assertThat(ciz(new ArrayList<>(), List.of(), null)).isNull();
    }

    @Test
    @DisplayName("Transfer çizgisi: transferden önceki son maç ile sonraki ilk maçın ortasında; transfer günü maç varsa o maç sonrakidir")
    void transferCizgisi() {
        List<FormNoktasi> n = List.of(nokta(1, "6"), nokta(3, "6"), nokta(5, "6"));   // x: 5, 50, 95
        Sparkline s = ciz(n, List.of(new Sparkline.Transfer(LocalDate.of(2027, 1, 2), "Yeni"),
                new Sparkline.Transfer(LocalDate.of(2027, 1, 5), "Sonraki")), null);
        assertThat(s.transferler()).extracting(Sparkline.Dikey::x).containsExactly("27.5", "72.5");
        assertThat(s.transferler().get(0).etiket()).isEqualTo("Transfer: 02.01.2027 → Yeni");
    }

    @Test
    @DisplayName("İlk maçtan önceki veya son maçtan sonraki transfer çizilmez")
    void aralikDisiTransfer() {
        List<FormNoktasi> n = List.of(nokta(3, "6"), nokta(5, "6"));
        Sparkline s = ciz(n, List.of(new Sparkline.Transfer(LocalDate.of(2027, 1, 1), "Önce"),
                new Sparkline.Transfer(LocalDate.of(2027, 1, 3), "İlk maç günü"),
                new Sparkline.Transfer(LocalDate.of(2027, 1, 9), "Sonra")), null);
        assertThat(s.transferler()).isEmpty();
    }

    @Test
    @DisplayName("Ortalama çizgisi aynı ölçekte; verilmezse çizilmez")
    void ortalama() {
        assertThat(ciz(List.of(nokta(1, "6")), List.of(), "5.5").ortalamaY()).isEqualTo("25.0");
        assertThat(ciz(List.of(nokta(1, "6")), List.of(), null).ortalamaY()).isNull();
    }
}
