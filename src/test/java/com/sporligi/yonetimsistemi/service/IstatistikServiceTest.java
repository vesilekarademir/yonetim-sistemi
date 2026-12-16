package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KarsilasmaMaci;
import com.sporligi.yonetimsistemi.dto.KarsilasmaOzeti;
import com.sporligi.yonetimsistemi.dto.OneCikanMac;
import com.sporligi.yonetimsistemi.dto.TakimFormSatiri;
import com.sporligi.yonetimsistemi.dto.TakimIstatistikSatiri;
import com.sporligi.yonetimsistemi.dto.TakimSeriSatiri;
import com.sporligi.yonetimsistemi.dto.TurnuvaMacOzeti;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * İstatistik sorguları (IstatistikRepository, V10 VIEW) elle hesaplanmış küçük veriyle.
 *
 * Lig (FUTBOL; A–D onaylı, E beklemede), maçlar tarih sırasıyla:
 *   1. A 2-0 B   2. C 1-1 A   3. A 3-1 D   4. B 0-1 C   5. D 0-2 A   6. B 2-2 D   7. A 0-1 C
 *   Sayılmayanlar: PLANLANDI A–B ve IPTAL C–D (ikisine de sonuç satırı yazıldı), Kupa'daki A 5-0 B.
 *
 *   A: G(ev) B(dep) G(ev) G(dep) M(ev)  → ev 3: 2G 1M 5-2, dep 2: 1G 1B 3-1; %60,0; 1,60 / 0,60
 *   B: M(dep) M(ev) B(ev)               → ev 2: 1B 1M 2-3, dep 1: 1M 0-2;    %0,0;  0,67 / 1,67
 *   C: B(ev) G(dep) G(dep)              → ev 1: 1B 1-1,    dep 2: 2G 2-0;    %66,7; 1,00 / 0,33
 *   D: M(dep) M(ev) B(dep)              → ev 1: 1M 0-2,    dep 2: 1B 1M 3-5; %0,0;  1,00 / 2,33
 *   Özet: 7 maç, 16 gol, 2,29; 2 beraberlik (%28,6). En farklı (2): maç 1, 3, 5. En gollü (4): maç 3, 6.
 */
class IstatistikServiceTest extends VeritabaniTestiTemel {

    @Autowired
    private IstatistikService service;

    /** Her maç ayrı bir günde oynanır (tarih sırası = ekleme sırası; SL001 ve saha slotuna takılmaz). */
    private int gunSayaci;

    private long mac1, mac3, mac5, mac6;

    @BeforeEach
    void sayaciSifirla() {
        gunSayaci = 0;
    }

    private long oynanmisMac(long turnuva, long ev, long dep, int evSkor, int depSkor) {
        long id = planliMacEkleSql(turnuva, ev, dep, SAHA1, GUN.plusDays(gunSayaci++), SAAT14);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", id);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, ?, ?)", id, evSkor, depSkor);
        return id;
    }

    private long turnuvaEkle(String ad, String spor, long... onayliTakimlar) {
        long id = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, ?, '2027-01-01', '2027-01-31') RETURNING id""", Long.class, ad, spor);
        for (long takim : onayliTakimlar) {
            jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, ?, 'ONAYLANDI')", id, takim);
        }
        return id;
    }

    /** A'nın B'ye karşı sonuç dizisi (A hep ev sahibi): G 1-0, B 1-1, M 0-1. */
    private long diziTurnuvasi(String ad, String dizi) {
        long t = turnuvaEkle(ad, "FUTBOL", A, B);
        for (char c : dizi.toCharArray()) {
            switch (c) {
                case 'G' -> oynanmisMac(t, A, B, 1, 0);
                case 'B' -> oynanmisMac(t, A, B, 1, 1);
                default -> oynanmisMac(t, A, B, 0, 1);
            }
        }
        return t;
    }

    private void ligVerisi() {
        mac1 = oynanmisMac(LIG, A, B, 2, 0);
        oynanmisMac(LIG, C, A, 1, 1);
        mac3 = oynanmisMac(LIG, A, D, 3, 1);
        oynanmisMac(LIG, B, C, 0, 1);
        mac5 = oynanmisMac(LIG, D, A, 0, 2);
        mac6 = oynanmisMac(LIG, B, D, 2, 2);
        oynanmisMac(LIG, A, C, 0, 1);
        // Sayılmaması gerekenler: sonuç satırı olsa bile PLANLANDI ve IPTAL maç; başka turnuvadaki maç
        long planli = planliMacEkleSql(LIG, A, B, SAHA1, GUN.plusDays(gunSayaci++), SAAT14);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, 9, 0)", planli);
        long iptal = planliMacEkleSql(LIG, C, D, SAHA1, GUN.plusDays(gunSayaci++), SAAT14);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, 0, 9)", iptal);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        oynanmisMac(KUPA, A, B, 5, 0);
    }

    private static String d(BigDecimal b) {
        return b == null ? "-" : b.toPlainString();
    }

    /** "ad | ev O G B M AG YG | dep O G B M AG YG | O % ortA ortY" */
    private static String satir(TakimIstatistikSatiri s) {
        return s.getTeamName()
                + " | " + s.getEvO() + " " + s.getEvG() + " " + s.getEvB() + " " + s.getEvM() + " " + s.getEvAg() + " " + s.getEvYg()
                + " | " + s.getDepO() + " " + s.getDepG() + " " + s.getDepB() + " " + s.getDepM() + " " + s.getDepAg() + " " + s.getDepYg()
                + " | " + s.getO() + " " + d(s.getGalibiyetYuzdesi()) + " " + d(s.getAtilanOrt()) + " " + d(s.getYenilenOrt());
    }

    /** "ad enUzunG | şu anki seri metni" */
    private static String seri(TakimSeriSatiri s) {
        return s.getTeamName() + " " + s.getEnUzunGalibiyet() + " | " + s.getSuankiSeriMetni();
    }

    private TakimSeriSatiri seriA(long turnuva) {
        return service.seriler(turnuva).stream().filter(s -> s.getTeamId() == A).findFirst().orElseThrow();
    }

    private String formA(long turnuva) {
        return service.formlar(turnuva).stream().filter(s -> s.getTeamId() == A).findFirst().orElseThrow().getForm();
    }

    // ------------------------------------------------------------------ takım tablosu

    @Test
    @DisplayName("Takım tablosu: iç saha ve deplasman ayrı; yüzde ve ortalamalar SQL'de; sıra % → O → ad")
    void takimTablosu() {
        ligVerisi();
        assertThat(service.takimIstatistikleri(LIG)).extracting(IstatistikServiceTest::satir).containsExactly(
                "Takim C | 1 0 1 0 1 1 | 2 2 0 0 2 0 | 3 66.7 1.00 0.33",
                "Takim A | 3 2 0 1 5 2 | 2 1 1 0 3 1 | 5 60.0 1.60 0.60",
                "Takim B | 2 0 1 1 2 3 | 1 0 0 1 0 2 | 3 0.0 0.67 1.67",
                "Takim D | 1 0 0 1 0 2 | 2 0 1 1 3 5 | 3 0.0 1.00 2.33");
    }

    @Test
    @DisplayName("Takım tablosu: maçı olmayan onaylı takım sıfırlarla, oranları boş; beklemedeki takım yok")
    void macsizTakim() {
        long t = turnuvaEkle("Bos", "FUTBOL", A, B);
        assertThat(service.takimIstatistikleri(t)).extracting(IstatistikServiceTest::satir).containsExactly(
                "Takim A | 0 0 0 0 0 0 | 0 0 0 0 0 0 | 0 - - -",
                "Takim B | 0 0 0 0 0 0 | 0 0 0 0 0 0 | 0 - - -");
        ligVerisi();
        assertThat(service.takimIstatistikleri(LIG)).extracting(TakimIstatistikSatiri::getTeamName)
                .doesNotContain("Takim E");
    }

    // ------------------------------------------------------------------ form

    @Test
    @DisplayName("Form: son 5 maç, en yeni sağda; 5'ten az maçta hepsi; maçsız takımda boş")
    void form() {
        ligVerisi();
        assertThat(service.formlar(LIG)).extracting(TakimFormSatiri::getTeamName, TakimFormSatiri::getForm)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Takim A", "GBGGM"),
                        org.assertj.core.groups.Tuple.tuple("Takim B", "MMB"),
                        org.assertj.core.groups.Tuple.tuple("Takim C", "BGG"),
                        org.assertj.core.groups.Tuple.tuple("Takim D", "MMB"));

        long uzun = diziTurnuvasi("Uzun", "GGGMBGM");
        assertThat(formA(uzun)).isEqualTo("GMBGM");   // ilk iki maç (G, G) dışarıda
        assertThat(service.formlar(uzun).get(0).getFormListesi()).containsExactly("G", "M", "B", "G", "M");

        long bos = turnuvaEkle("Bos", "FUTBOL", A);
        assertThat(formA(bos)).isNull();
        assertThat(service.formlar(bos).get(0).getFormListesi()).isEmpty();
    }

    // ------------------------------------------------------------------ seriler

    @Test
    @DisplayName("Seriler: en uzun galibiyet serisi ve şu anki seri; yenilmezlik / galibiyetsizlik eki")
    void seriler() {
        ligVerisi();
        assertThat(service.seriler(LIG)).extracting(IstatistikServiceTest::seri).containsExactly(
                "Takim A 2 | Son maçı kaybetti",
                "Takim B 0 | Son maç berabere · 3 maçtır kazanamıyor",
                "Takim C 2 | 2 maçtır kazanıyor · 3 maçtır yenilmiyor",
                "Takim D 0 | Son maç berabere · 3 maçtır kazanamıyor");
        TakimSeriSatiri a = seriA(LIG);
        assertThat(a.getMacSayisi()).isEqualTo(5);
        assertThat(a.getSuankiSonuc()).isEqualTo("M");
        assertThat(a.getYenilmezlik()).isNull();
        assertThat(a.getGalibiyetsizlik()).isEqualTo(1);
    }

    @Test
    @DisplayName("Seri sınırları: hiç maç yok, tek maç")
    void seriMacsizVeTekMac() {
        long bos = turnuvaEkle("Bos", "FUTBOL", A, B);
        TakimSeriSatiri s = seriA(bos);
        assertThat(s.getMacSayisi()).isZero();
        assertThat(s.getEnUzunGalibiyet()).isZero();
        assertThat(s.getSuankiSonuc()).isNull();
        assertThat(s.getSuankiSeriMetni()).isEqualTo("—");

        long tek = diziTurnuvasi("Tek", "G");
        assertThat(service.seriler(tek)).extracting(IstatistikServiceTest::seri)
                .containsExactly("Takim A 1 | Son maçı kazandı", "Takim B 0 | Son maçı kaybetti");
    }

    @Test
    @DisplayName("Seri sınırları: en uzun seri başta; en uzun seri sonda (şu anki seriyle aynı); ortada")
    void seriBastaSondaOrtada() {
        assertThat(seri(seriA(diziTurnuvasi("Basta", "GGGMB"))))
                .isEqualTo("Takim A 3 | Son maç berabere · 2 maçtır kazanamıyor");
        assertThat(seri(seriA(diziTurnuvasi("Sonda", "MBGGG"))))
                .isEqualTo("Takim A 3 | 3 maçtır kazanıyor · 4 maçtır yenilmiyor");
        assertThat(seri(seriA(diziTurnuvasi("Ortada", "GMGGGMM"))))
                .isEqualTo("Takim A 3 | 2 maçtır kaybediyor");
        assertThat(seri(seriA(diziTurnuvasi("Hepsi", "GGGG"))))
                .isEqualTo("Takim A 4 | 4 maçtır kazanıyor");
    }

    // ------------------------------------------------------------------ turnuva özeti

    @Test
    @DisplayName("Turnuva özeti: maç, gol, maç başına gol, beraberlik oranı; PLANLANDI/IPTAL/başka turnuva yok")
    void ozet() {
        ligVerisi();
        TurnuvaMacOzeti o = service.turnuvaOzeti(LIG);
        assertThat(o.getMacSayisi()).isEqualTo(7);
        assertThat(o.getToplamGol()).isEqualTo(16);
        assertThat(o.getMacBasinaGol()).isEqualByComparingTo("2.29");
        assertThat(o.getBeraberlik()).isEqualTo(2);
        assertThat(o.getBeraberlikOrani()).isEqualByComparingTo("28.6");
    }

    @Test
    @DisplayName("Turnuva özeti: maçsız turnuvada sıfır, oranlar boş; öne çıkan maç yok")
    void ozetMacsiz() {
        long t = turnuvaEkle("Bos", "FUTBOL", A, B);
        TurnuvaMacOzeti o = service.turnuvaOzeti(t);
        assertThat(o.getMacSayisi()).isZero();
        assertThat(o.getToplamGol()).isZero();
        assertThat(o.getMacBasinaGol()).isNull();
        assertThat(o.getBeraberlikOrani()).isNull();
        assertThat(service.oneCikanMaclar(t)).isEmpty();
    }

    @Test
    @DisplayName("Öne çıkan maçlar: en farklı galibiyet ve en gollü maçta eşitlerin hepsi, tarih sırasıyla")
    void oneCikanMaclar() {
        ligVerisi();
        List<OneCikanMac> maclar = service.oneCikanMaclar(LIG);
        assertThat(maclar).filteredOn(m -> m.getTur().equals("FARK")).extracting(OneCikanMac::getMatchId)
                .containsExactly(mac1, mac3, mac5);
        assertThat(maclar).filteredOn(m -> m.getTur().equals("GOL")).extracting(OneCikanMac::getMatchId)
                .containsExactly(mac3, mac6);
        OneCikanMac ilk = maclar.get(0);
        assertThat(ilk.getEvTakim() + " " + ilk.getEvSkor() + "-" + ilk.getDepSkor() + " " + ilk.getDepTakim())
                .isEqualTo("Takim A 2-0 Takim B");
    }

    @Test
    @DisplayName("Öne çıkan maçlar: hepsi berabere biten turnuvada 'en farklı galibiyet' yok; golsüz maç 'en gollü' değil")
    void oneCikanBeraberlik() {
        long t = turnuvaEkle("Berabere", "FUTBOL", A, B);
        oynanmisMac(t, A, B, 0, 0);
        assertThat(service.oneCikanMaclar(t)).isEmpty();
        long gollu = oynanmisMac(t, B, A, 2, 2);
        assertThat(service.oneCikanMaclar(t)).extracting(OneCikanMac::getTur, OneCikanMac::getMatchId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("GOL", gollu));
    }

    // ------------------------------------------------------------------ karşılaştırma

    @Test
    @DisplayName("Karşılaştırma: aynı spordaki tüm turnuvalar, 1. takımın gözünden; başka spor karışmaz; en yeni üstte")
    void karsilastirma() {
        ligVerisi();                                       // Lig: A 2-0 B; Kupa: A 5-0 B
        long kupaRovans = oynanmisMac(KUPA, B, A, 1, 1);
        long basket = turnuvaEkle("Basket", "BASKETBOL", A, B);
        oynanmisMac(basket, A, B, 80, 70);

        IstatistikService.Karsilasma k = service.karsilastir(LIG, A, B);
        KarsilasmaOzeti o = k.ozet();
        assertThat(List.of(o.getO(), o.getG(), o.getB(), o.getM(), o.getAg(), o.getYg()))
                .containsExactly(3L, 2L, 1L, 0L, 8L, 1L);
        assertThat(k.maclar()).extracting(KarsilasmaMaci::getMatchId).first().isEqualTo(kupaRovans);
        assertThat(k.maclar()).extracting(m -> m.getTurnuva() + ": " + m.getEvTakim() + " " + m.getEvSkor() + "-"
                        + m.getDepSkor() + " " + m.getDepTakim() + " " + m.getSonuc())
                .containsExactly("Kupa: Takim B 1-1 Takim A B", "Kupa: Takim A 5-0 Takim B G", "Lig: Takim A 2-0 Takim B G");

        IstatistikService.Karsilasma ters = service.karsilastir(LIG, B, A);
        assertThat(List.of(ters.ozet().getG(), ters.ozet().getB(), ters.ozet().getM(), ters.ozet().getAg(), ters.ozet().getYg()))
                .containsExactly(0L, 1L, 2L, 1L, 8L);
        assertThat(ters.maclar()).extracting(KarsilasmaMaci::getSonuc).containsExactly("B", "M", "M");

        // Basketbol turnuvasından bakınca yalnızca basketbol maçı görünür
        assertThat(service.karsilastir(basket, A, B).maclar()).extracting(KarsilasmaMaci::getEvSkor).containsExactly(80);
    }

    @Test
    @DisplayName("Karşılaştırma: hiç karşılaşmamış iki takımda sıfırlar ve boş liste")
    void karsilastirmaMacsiz() {
        IstatistikService.Karsilasma k = service.karsilastir(LIG, C, D);
        assertThat(k.maclar()).isEmpty();
        assertThat(Objects.requireNonNull(k.ozet()).getO()).isZero();
        assertThat(k.ozet().getAg()).isZero();
    }

    @Test
    @DisplayName("Karşılaştırma: aynı takım ve turnuvada onaylı olmayan takım reddedilir")
    void karsilastirmaHatalari() {
        assertThatThrownBy(() -> service.karsilastir(LIG, A, A)).hasMessage(IstatistikService.AYNI_TAKIM);
        assertThatThrownBy(() -> service.karsilastir(LIG, A, E)).hasMessage(IstatistikService.TAKIM_TURNUVADA_YOK);
        assertThatThrownBy(() -> service.karsilastir(LIG, 99L, A)).hasMessage(IstatistikService.TAKIM_TURNUVADA_YOK);
    }
}
