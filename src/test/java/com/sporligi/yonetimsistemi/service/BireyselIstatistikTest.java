package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.FormOzeti;
import com.sporligi.yonetimsistemi.dto.KralSatiri;
import com.sporligi.yonetimsistemi.dto.Sparkline;
import com.sporligi.yonetimsistemi.repository.PlayerRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bireysel sıralamalar (17. adım) ve form özeti / sparkline verisi (19. adım).
 * Temel veri VeritabaniTestiTemel; oyuncu 3'ten itibaren testte eklenir (hepsi 01.12.2026'dan beri kadroda).
 */
class BireyselIstatistikTest extends VeritabaniTestiTemel {

    @Autowired
    private IstatistikService istatistikService;

    @Autowired
    private OyuncuService oyuncuService;

    @Autowired
    private PlayerRepository playerRepository;

    private static LocalDate ocak(int gun) {
        return LocalDate.of(2027, 1, gun);
    }

    /** Oyuncu ekler ve takımın kadrosuna 01.12.2026'dan itibaren yazar; id döner. */
    private long oyuncu(String ad, long takim) {
        long id = jdbc.queryForObject("INSERT INTO players (first_name, last_name) VALUES (?, 'Test') RETURNING id", Long.class, ad);
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (?, ?, ?, '2026-12-01')",
                takim, id, id + 20);   // forma id+20: temel verideki 7 ve 9 ile çakışmasın
        return id;
    }

    /** OYNANDI maç (sonuç satırı olmadan: krallar yalnızca istatistik satırlarına bakar). */
    private long mac(long turnuva, long ev, long dep, LocalDate tarih) {
        long id = planliMacEkleSql(turnuva, ev, dep, SAHA1, tarih, SAAT14);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", id);
        return id;
    }

    private void stat(long mac, long oyuncu, long takim, int gol, int asist, String puan) {
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals, assists, rating) VALUES (?, ?, ?, ?, ?, ?)",
                mac, oyuncu, takim, gol, asist, puan == null ? null : new BigDecimal(puan));
    }

    private static List<String> satirlar(List<KralSatiri> l) {
        return l.stream().map(k -> k.getSira() + ":" + k.getOyuncu() + ":" + k.getDeger().stripTrailingZeros().toPlainString()).toList();
    }

    // ------------------------------------------------------------------ krallar

    @Test
    @DisplayName("Gol kralı: RANK ile eşitler aynı sırayı alır, sonraki sıra atlanır (1, 2, 2, 4); golü olmayan listede yok")
    void golSiralamasi() {
        long ali = oyuncu("Ali", A), can = oyuncu("Can", B), cem = oyuncu("Cem", C), deniz = oyuncu("Deniz", D);
        long m1 = mac(LIG, A, B, ocak(2)), m2 = mac(LIG, C, D, ocak(3));
        stat(m1, ali, A, 3, 0, "8");
        stat(m1, can, B, 2, 1, "7");
        stat(m2, cem, C, 2, 0, "7");
        stat(m2, deniz, D, 1, 0, "6");
        stat(m1, OYUNCU_AKTIF, A, 0, 2, "6");

        IstatistikService.Krallar k = istatistikService.krallar(LIG);
        assertThat(satirlar(k.gol())).containsExactly("1:Ali Test:3", "2:Can Test:2", "2:Cem Test:2", "4:Deniz Test:1");
        assertThat(satirlar(k.asist())).containsExactly("1:Veli Aktif:2", "2:Can Test:1");
        assertThat(k.gol().get(0).getTakimlar()).isEqualTo("Takim A");
        assertThat(k.gol().get(0).getMac()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Transfer olan oyuncu tek satır: toplamlar iki takımı kapsar, takımlar ilk maç sırasıyla string_agg")
    void transferliOyuncu() {
        long ali = oyuncu("Ali", A);
        long m1 = mac(LIG, A, C, ocak(3));
        stat(m1, ali, A, 2, 1, "7");
        jdbc.update("UPDATE team_players SET left_at = '2027-01-05' WHERE player_id = ?", ali);
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (2, ?, 40, '2027-01-05')", ali);
        long m2 = mac(LIG, B, D, ocak(7));
        stat(m2, ali, B, 1, 0, "9");

        KralSatiri gol = istatistikService.krallar(LIG).gol().get(0);
        assertThat(gol.getOyuncu()).isEqualTo("Ali Test");
        assertThat(gol.getDeger()).isEqualByComparingTo("3");
        assertThat(gol.getMac()).isEqualTo(2L);
        assertThat(gol.getTakimSayisi()).isEqualTo(2L);
        assertThat(gol.getTakimlar()).isEqualTo("Takim A → Takim B");
        assertThat(istatistikService.krallar(LIG).gol()).hasSize(1);
    }

    @Test
    @DisplayName("Ortalama puan: en az 3 puanlı maç şartı; ortalama tüm puanlardan (SUM / COUNT), iki ondalık")
    void ortalamaPuan() {
        long ali = oyuncu("Ali", A), can = oyuncu("Can", B);
        long m1 = mac(LIG, A, B, ocak(2)), m2 = mac(LIG, A, B, ocak(4)), m3 = mac(LIG, A, B, ocak(6));
        stat(m1, ali, A, 0, 0, "7");
        stat(m2, ali, A, 0, 0, "7.5");
        stat(m3, ali, A, 0, 0, "8");
        stat(m1, can, B, 0, 0, "10");
        stat(m2, can, B, 0, 0, "10");   // 2 maç: şartı sağlamıyor
        stat(m3, OYUNCU_AKTIF, A, 0, 0, null);   // puansız satır sayılmaz

        assertThat(satirlar(istatistikService.krallar(LIG).puan())).containsExactly("1:Ali Test:7.5");
    }

    @Test
    @DisplayName("Yalnızca OYNANDI maçlar ve seçilen turnuva sayılır; 10. sıradaki eşitlikte liste 10'u aşar")
    void kapsamVeIlk10() {
        long m = mac(LIG, A, B, ocak(2));
        for (int i = 1; i <= 12; i++) {
            long o = oyuncu("O" + i, A);
            stat(m, o, A, i <= 9 ? 10 - i : 1, 0, "6");   // 9,8,…,1 ve üç tane daha 1 gol: 9. sıradan sonra dört kişi 9. sırada
        }
        long kupa = mac(KUPA, A, B, ocak(3));
        stat(kupa, OYUNCU_AKTIF, A, 50, 0, "6");          // başka turnuva
        long planli = planliMacEkleSql(LIG, A, C, SAHA1, ocak(4), SAAT14);
        stat(planli, OYUNCU_AKTIF, A, 40, 0, "6");        // oynanmamış maç

        List<KralSatiri> gol = istatistikService.krallar(LIG).gol();
        assertThat(gol).extracting(KralSatiri::getOyuncu).doesNotContain("Veli Aktif");
        assertThat(gol).hasSize(12);
        assertThat(gol).extracting(KralSatiri::getSira).endsWith(9L, 9L, 9L, 9L);
    }

    @Test
    @DisplayName("Mini sparkline: listelenen her oyuncu için turnuvadaki puanlar tarih sırasıyla")
    void miniSparkline() {
        long ali = oyuncu("Ali", A);
        long m2 = mac(LIG, A, B, ocak(6)), m1 = mac(LIG, C, A, ocak(2));
        stat(m2, ali, A, 1, 0, "9");
        stat(m1, ali, A, 1, 0, "5");

        Sparkline s = istatistikService.krallar(LIG).sparklinelar().get(ali);
        assertThat(s.noktalar()).extracting(Sparkline.Nokta::etiket)
                .containsExactly("02.01.2027 · Takim C · 5,0", "06.01.2027 · Takim B · 9,0");
        assertThat(s.genislik()).isEqualTo(90);
    }

    // ------------------------------------------------------------------ form özeti

    private long puanlar(String... puanlar) {
        long ali = oyuncu("Ali", A);
        for (int i = 0; i < puanlar.length; i++) {
            stat(mac(LIG, A, B, ocak((int) macSayisi() + 1)), ali, A, 0, 0, puanlar[i]);   // her maç ayrı gün (SL001)
        }
        return ali;
    }

    @Test
    @DisplayName("Form özeti: sezon ve son 3 maç ortalaması SQL'de; yükselen trend")
    void yukselen() {
        long ali = puanlar("5", "5", "6", "8", "8", "9");
        FormOzeti f = oyuncuService.formOzeti(ali);
        assertThat(f.getMac()).isEqualTo(6L);
        assertThat(f.getSezonOrtalamasi()).isEqualByComparingTo("6.83");   // 41 / 6
        assertThat(f.getSon3Ortalamasi()).isEqualByComparingTo("8.33");    // 25 / 3
        assertThat(f.getTrend()).isEqualTo("YUKSELIYOR");
    }

    @Test
    @DisplayName("Form özeti: düşen trend")
    void dusen() {
        assertThat(oyuncuService.formOzeti(puanlar("9", "8", "8", "6", "5", "5")).getTrend()).isEqualTo("DUSUYOR");
    }

    @Test
    @DisplayName("Trend eşiği ±0,5: tam 0,5 fark değişim sayılır, daha azı sabit")
    void esik() {
        // 6,6,6,7,7,7 → sezon 6,5, son 3 7,0: fark tam +0,5
        assertThat(oyuncuService.formOzeti(puanlar("6", "6", "6", "7", "7", "7")).getTrend()).isEqualTo("YUKSELIYOR");
    }

    @Test
    @DisplayName("Trend: fark 0,5'ten küçükse sabit; 4 maçtan az ise yetersiz")
    void sabitVeYetersiz() {
        assertThat(oyuncuService.formOzeti(puanlar("7", "7", "7", "7.5")).getTrend()).isEqualTo("SABIT");
        jdbc.update("DELETE FROM player_match_stats");
        assertThat(oyuncuService.formOzeti(puanlar("5", "9", "9")).getTrend()).isEqualTo("YETERSIZ");
    }

    @Test
    @DisplayName("Sparkline verisi: oyuncunun puanlı maçları tarih sırasıyla, rakip oyuncunun takımına göre; transfer çizgisi")
    void oyuncuSparkline() {
        long ali = oyuncu("Ali", A);
        stat(mac(LIG, A, B, ocak(2)), ali, A, 0, 0, "6");
        stat(mac(LIG, C, A, ocak(3)), ali, A, 0, 0, "7");
        jdbc.update("UPDATE team_players SET left_at = '2027-01-05' WHERE player_id = ?", ali);
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (4, ?, 40, '2027-01-05')", ali);
        stat(mac(LIG, D, B, ocak(6)), ali, D, 0, 0, "8");

        assertThat(playerRepository.formNoktalari(ali)).extracting(p -> p.getRakip())
                .containsExactly("Takim B", "Takim C", "Takim B");
        Sparkline s = oyuncuService.sparkline(ali, oyuncuService.formOzeti(ali));
        assertThat(s.transferler()).extracting(Sparkline.Dikey::etiket).containsExactly("Transfer: 05.01.2027 → Takim D");
        assertThat(s.ortalamaY()).isNotNull();
    }

    @Test
    @DisplayName("Puanlı maçı olmayan oyuncuda sparkline yok")
    void bosSparkline() {
        assertThat(oyuncuService.sparkline(OYUNCU_AKTIF, oyuncuService.formOzeti(OYUNCU_AKTIF))).isNull();
        assertThat(oyuncuService.formOzeti(OYUNCU_AKTIF).getTrend()).isEqualTo("YETERSIZ");
    }
}
