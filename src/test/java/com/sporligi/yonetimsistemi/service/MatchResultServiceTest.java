package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KadroSatiri;
import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import com.sporligi.yonetimsistemi.service.MatchResultService.IstatistikGirdisi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MatchResultService: sonuç ve oyuncu istatistiği girişi/düzeltmesi. "Bugün" sabit saatle GUN (10.01.2027).
 *
 * Temel veriye ek kadro (GUN itibarıyla):
 *   A: oyuncu 2 (Veli), 5 (Deniz), 6 (Ege; 08.01.2027'de B'den A'ya transfer). Oyuncu 1 05.01'de ayrıldı.
 *   B: oyuncu 3 (Bora), 4 (Cem).
 */
class MatchResultServiceTest extends VeritabaniTestiTemel {

    private static final long BORA = 3, CEM = 4, DENIZ = 5, EGE = 6;

    @TestConfiguration
    static class SabitSaat {
        @Bean
        @Primary
        Clock sabitSaat() {
            return Clock.fixed(GUN.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    @Autowired
    private MatchResultService service;

    @Autowired
    private StandingService standingService;

    @BeforeEach
    void kadro() {
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Bora', 'B', 'T3'), ('Cem', 'B', 'T4'), ('Deniz', 'A', 'T5'), ('Ege', 'Transfer', 'T6')");
        jdbc.update("""
                INSERT INTO team_players (team_id, player_id, jersey_number, joined_at, left_at) VALUES
                    (2, 3, 1, '2026-12-01', NULL),
                    (2, 4, 2, '2026-12-01', NULL),
                    (1, 5, 3, '2026-12-01', NULL),
                    (2, 6, 4, '2026-12-01', '2027-01-08'),
                    (1, 6, 4, '2027-01-08', NULL)""");
    }

    private static IstatistikGirdisi g(long oyuncu, int gol, String puan) {
        return new IstatistikGirdisi(oyuncu, gol, 0, puan == null ? null : new BigDecimal(puan));
    }

    /** A: Veli ev golü kadar, B: Bora deplasman golü kadar; puanlar 7. */
    private static List<IstatistikGirdisi> basit(int ev, int dep) {
        return List.of(g(OYUNCU_AKTIF, ev, "7"), g(BORA, dep, "7"));
    }

    private long turnuvaEkle(String ad, String spor) {
        long id = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, ?, '2027-01-01', '2027-01-31') RETURNING id""", Long.class, ad, spor);
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI')", id, id);
        return id;
    }

    private long bugunkuMac() {
        return planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
    }

    private long sonucSayisi() {
        return jdbc.queryForObject("SELECT count(*) FROM match_results", Long.class);
    }

    private long istatistikSayisi(long mac) {
        return jdbc.queryForObject("SELECT count(*) FROM player_match_stats WHERE match_id = ?", Long.class, mac);
    }

    /** "takımId:toplam" listesi, takıma göre sıralı. */
    private List<String> toplamlar(long mac) {
        return jdbc.queryForList("""
                SELECT team_id || ':' || sum(goals) FROM player_match_stats WHERE match_id = ?
                 GROUP BY team_id ORDER BY team_id""", String.class, mac);
    }

    private String puan(String takim) {
        PuanSatiri s = standingService.puanDurumu(LIG).stream()
                .filter(x -> x.getTeamName().equals(takim)).findFirst().orElseThrow();
        return s.getPlayed() + " maç " + s.getPoints() + " puan";
    }

    private void hicbirSeyYazilmadi(long mac) {
        assertThat(durum(mac)).isEqualTo("PLANLANDI");
        assertThat(sonucSayisi()).isZero();
        assertThat(istatistikSayisi(mac)).isZero();
    }

    // ------------------------------------------------------------------ giriş

    @Test
    @DisplayName("Sonuç ve istatistik tek seferde girilir; maç OYNANDI olur, puan tablosu değişir")
    void sonucGir() {
        long mac = bugunkuMac();
        assertThat(puan("Takim A")).isEqualTo("0 maç 0 puan");

        service.sonucGir(mac, 2, 1, List.of(g(OYUNCU_AKTIF, 1, "8"), g(DENIZ, 1, "7.5"), g(BORA, 1, "6.5")));

        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThat(jdbc.queryForObject("SELECT home_score || '-' || away_score FROM match_results WHERE match_id = ?",
                String.class, mac)).isEqualTo("2-1");
        assertThat(toplamlar(mac)).containsExactly("1:2", "2:1");
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");
        assertThat(puan("Takim B")).isEqualTo("1 maç 0 puan");
    }

    @Test
    @DisplayName("Geçmiş tarihli maça 0-0 girilir; 0 gollü oyuncular yine işaretlenir")
    void gecmisTarihGolsuz() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN.minusDays(3), SAAT14);
        service.sonucGir(mac, 0, 0, basit(0, 0));
        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThat(istatistikSayisi(mac)).isEqualTo(2);
        assertThat(puan("Takim A")).isEqualTo("1 maç 1 puan");
    }

    @Test
    @DisplayName("Tarihi gelmemiş maça sonuç girilmez; hiçbir şey değişmez")
    void gelecekTarih() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN.plusDays(1), SAAT14);
        assertThatThrownBy(() -> service.sonucGir(mac, 1, 0, basit(1, 0)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Maçın tarihi (11.01.2027) henüz gelmedi; sonuç maç günü veya sonrasında girilebilir.");
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("TASLAK, IPTAL ve OYNANDI maça sonuç girilmez")
    void yalnizcaPlanlanmis() {
        long taslak = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                VALUES (1, 50, 3, 4, 'TASLAK') RETURNING id""", Long.class);
        long iptal = planliMacEkleSql(LIG, C, D, SAHA1, GUN, SAAT16);
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id = ?", iptal);
        long oynanmis = bugunkuMac();
        service.sonucGir(oynanmis, 1, 0, basit(1, 0));

        for (long mac : new long[]{taslak, iptal, oynanmis}) {
            assertThatThrownBy(() -> service.sonucGir(mac, 3, 0, List.of()))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage(MatchResultService.YALNIZCA_PLANLANMIS);
        }
        assertThat(durum(taslak)).isEqualTo("TASLAK");
        assertThat(durum(iptal)).isEqualTo("IPTAL");
        assertThat(sonucSayisi()).isEqualTo(1);
    }

    @Test
    @DisplayName("Negatif veya eksik skor reddedilir")
    void gecersizSkor() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, -1, 0, basit(0, 0))).hasMessage(MatchResultService.NEGATIF_SKOR);
        assertThatThrownBy(() -> service.sonucGir(mac, null, 0, basit(0, 0))).hasMessage("İki takımın skoru da girilmeli.");
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Basketbolda beraberlik reddedilir; galibiyet sayı toplamlarıyla kabul edilir")
    void basketbolBeraberlik() {
        long basket = turnuvaEkle("Basket", "BASKETBOL");
        long mac = planliMacEkleSql(basket, A, B, SAHA1, GUN, SAAT14);
        assertThatThrownBy(() -> service.sonucGir(mac, 80, 80, basit(80, 80)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.SL008_MESAJ);
        hicbirSeyYazilmadi(mac);

        service.sonucGir(mac, 81, 80, List.of(g(OYUNCU_AKTIF, 50, "8"), g(DENIZ, 31, "7"), g(BORA, 80, "9")));
        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThat(toplamlar(mac)).containsExactly("1:81", "2:80");
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 75, 75, basit(75, 75))).hasMessage(DbErrorTranslator.SL008_MESAJ);
    }

    @ParameterizedTest(name = "Voleybol {0}-{1} → geçerli: {2}")
    @CsvSource({"3,0,true", "3,1,true", "3,2,true", "0,3,true", "1,3,true", "2,3,true",
                "3,3,false", "2,1,false", "4,0,false", "0,0,false", "2,2,false", "4,3,false"})
    void voleybol(int ev, int dep, boolean gecerli) {
        long voley = turnuvaEkle("Voley", "VOLEYBOL");
        long mac = planliMacEkleSql(voley, A, B, SAHA1, GUN, SAAT14);
        if (gecerli) {
            service.sonucGir(mac, ev, dep, List.of());   // voleybolda istatistik isteğe bağlı
            assertThat(durum(mac)).isEqualTo("OYNANDI");
        } else {
            assertThatThrownBy(() -> service.sonucGir(mac, ev, dep, List.of()))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage(DbErrorTranslator.SL009_MESAJ);
            assertThat(durum(mac)).isEqualTo("PLANLANDI");
        }
    }

    // ------------------------------------------------------------------ istatistik kuralları

    @Test
    @DisplayName("Futbolda oyuncu gol toplamı skoru tutmazsa reddedilir; hiçbir şey yazılmaz")
    void toplamTutmuyor() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, 2, 1, List.of(g(OYUNCU_AKTIF, 1, "7"), g(BORA, 1, "7"))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.SL010_MESAJ
                        + " Takim A: skor 2, oyuncu gol toplamı 1; Takim B: skor 1, oyuncu gol toplamı 1.");
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Futbol ve basketbolda istatistik zorunlu: iki takımdan da en az bir oyuncu")
    void istatistikZorunlu() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, 0, 0, List.of()))
                .hasMessage(MatchResultService.ISTATISTIK_ZORUNLU);
        assertThatThrownBy(() -> service.sonucGir(mac, 1, 0, List.of(g(OYUNCU_AKTIF, 1, "7"))))
                .hasMessage(MatchResultService.ISTATISTIK_ZORUNLU);
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Puan: oynayan oyuncuya zorunlu, 1–10 arası, 0,5 adımlı")
    void puanKurallari() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, 0, 0, List.of(g(OYUNCU_AKTIF, 0, null), g(BORA, 0, "7"))))
                .hasMessage("Maça çıkan her oyuncu için performans puanı girilmeli (Veli Aktif).");
        assertThatThrownBy(() -> service.sonucGir(mac, 0, 0, List.of(g(OYUNCU_AKTIF, 0, "7.3"), g(BORA, 0, "7"))))
                .hasMessage(DbErrorTranslator.PUAN_ADIMI_MESAJ + " (Veli Aktif)");
        for (String gecersiz : new String[]{"0.5", "10.5"}) {
            assertThatThrownBy(() -> service.sonucGir(mac, 0, 0, List.of(g(OYUNCU_AKTIF, 0, gecersiz), g(BORA, 0, "7"))))
                    .hasMessage("Performans puanı 1 ile 10 arasında olmalı (Veli Aktif).");
        }
        hicbirSeyYazilmadi(mac);

        service.sonucGir(mac, 0, 0, List.of(g(OYUNCU_AKTIF, 0, "1"), g(BORA, 0, "10.0")));
        assertThat(jdbc.queryForList("SELECT rating::text FROM player_match_stats ORDER BY rating", String.class))
                .containsExactly("1.0", "10.0");
    }

    @Test
    @DisplayName("Negatif gol/asist reddedilir")
    void negatifIstatistik() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, 0, 0,
                List.of(new IstatistikGirdisi(OYUNCU_AKTIF, 0, -1, BigDecimal.TEN), g(BORA, 0, "7"))))
                .hasMessage(MatchResultService.NEGATIF_ISTATISTIK + " (Veli Aktif)");
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Maç tarihinde kadroda olmayan oyuncu reddedilir (05.01'de ayrılan oyuncu)")
    void kadrodaDegil() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucGir(mac, 1, 0, List.of(g(OYUNCU_AYRILMIS, 1, "7"), g(BORA, 0, "7"))))
                .hasMessage(DbErrorTranslator.SL003_MESAJ);
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Kadro maç tarihine göre: transfer olan oyuncu maç gününde hangi takımdaysa orada")
    void transferKadro() {
        long once = planliMacEkleSql(LIG, A, B, SAHA1, GUN.minusDays(3), SAAT14);   // 07.01: Ege B'de
        long sonra = bugunkuMac();                                                   // 10.01: Ege A'da
        assertThat(service.kadro(once)).filteredOn(k -> k.getPlayerId() == EGE)
                .extracting(KadroSatiri::getTeamId).containsExactly(B);
        assertThat(service.kadro(sonra)).filteredOn(k -> k.getPlayerId() == EGE)
                .extracting(KadroSatiri::getTeamId).containsExactly(A);
        assertThat(service.kadro(sonra)).extracting(KadroSatiri::getPlayerId)
                .containsExactly(DENIZ, EGE, OYUNCU_AKTIF, BORA, CEM);   // önce ev sahibi, forma sırası (3, 4, 9; 1, 2)

        // Ege A adına gol atar; toplam A'ya yazılır
        service.sonucGir(sonra, 1, 0, List.of(g(EGE, 1, "8"), g(CEM, 0, "6")));
        assertThat(toplamlar(sonra)).containsExactly("1:1", "2:0");
        assertThat(service.kadro(sonra)).filteredOn(KadroSatiri::getOynadi)
                .extracting(KadroSatiri::getPlayerId).containsExactlyInAnyOrder(EGE, CEM);
    }

    @Test
    @DisplayName("Voleybolda istatistik isteğe bağlı ve sayı toplamı set skoruyla karşılaştırılmaz")
    void voleybolIstatistik() {
        long voley = turnuvaEkle("Voley", "VOLEYBOL");
        long mac = planliMacEkleSql(voley, A, B, SAHA1, GUN, SAAT14);
        service.sonucGir(mac, 3, 1, List.of(g(OYUNCU_AKTIF, 25, "8.5"), g(BORA, 18, "6")));
        assertThat(toplamlar(mac)).containsExactly("1:25", "2:18");
    }

    // ------------------------------------------------------------------ düzeltme

    @Test
    @DisplayName("Düzeltme: skor ve istatistikler değişir, eski satırlar yenileriyle değiştirilir; puan tablosu değişir")
    void sonucDuzelt() {
        long mac = bugunkuMac();
        service.sonucGir(mac, 2, 1, List.of(g(OYUNCU_AKTIF, 1, "8"), g(DENIZ, 1, "7.5"), g(BORA, 1, "6.5")));
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");

        service.sonucDuzelt(mac, 1, 1, List.of(g(DENIZ, 1, "7"), g(BORA, 0, "6"), g(CEM, 1, "8")));
        assertThat(puan("Takim A")).isEqualTo("1 maç 1 puan");
        assertThat(puan("Takim B")).isEqualTo("1 maç 1 puan");
        assertThat(toplamlar(mac)).containsExactly("1:1", "2:1");
        assertThat(jdbc.queryForList("SELECT player_id FROM player_match_stats WHERE match_id = ? ORDER BY player_id",
                Long.class, mac)).containsExactly(BORA, CEM, DENIZ);

        service.sonucDuzelt(mac, 0, 2, List.of(g(DENIZ, 0, "5"), g(CEM, 2, "9")));
        assertThat(puan("Takim B")).isEqualTo("1 maç 3 puan");
        assertThat(sonucSayisi()).isEqualTo(1);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
    }

    @Test
    @DisplayName("Değişiklik yapılmadan kaydedilen düzeltme aynı veriyi bırakır")
    void degisikliksizDuzeltme() {
        long mac = bugunkuMac();
        List<IstatistikGirdisi> girdiler = List.of(g(OYUNCU_AKTIF, 2, "8.5"), g(BORA, 1, "6"));
        service.sonucGir(mac, 2, 1, girdiler);
        service.sonucDuzelt(mac, 2, 1, girdiler);
        assertThat(toplamlar(mac)).containsExactly("1:2", "2:1");
        assertThat(istatistikSayisi(mac)).isEqualTo(2);
    }

    @Test
    @DisplayName("Yalnızca OYNANDI maçın sonucu düzeltilir")
    void duzeltmeYalnizcaOynanmis() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 1, 0, basit(1, 0)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(MatchResultService.YALNIZCA_OYNANMIS);
        hicbirSeyYazilmadi(mac);
    }

    @Test
    @DisplayName("Hatalı düzeltme (skor veya toplam) eski sonucu ve istatistikleri bozmaz")
    void duzeltmeKurallari() {
        long mac = bugunkuMac();
        service.sonucGir(mac, 2, 1, basit(2, 1));
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 2, -1, basit(2, 0))).hasMessage(MatchResultService.NEGATIF_SKOR);
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 3, 1, basit(2, 1)))
                .hasMessageStartingWith(DbErrorTranslator.SL010_MESAJ);
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");
        assertThat(toplamlar(mac)).containsExactly("1:2", "2:1");
    }

    // ------------------------------------------------------------------ eşzamanlılık

    private List<String> esZamanli(Runnable birinci, Runnable ikinci) throws Exception {
        CountDownLatch basla = new CountDownLatch(1);
        ExecutorService havuz = Executors.newFixedThreadPool(2);
        List<String> hatalar = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> isler = new ArrayList<>();
        for (Runnable is : new Runnable[]{birinci, ikinci}) {
            isler.add(havuz.submit(() -> {
                basla.await();
                try {
                    is.run();
                } catch (BusinessRuleException e) {
                    hatalar.add(e.getMessage());
                }
                return null;
            }));
        }
        basla.countDown();
        for (Future<?> f : isler) {
            f.get(30, TimeUnit.SECONDS);
        }
        havuz.shutdown();
        return hatalar;
    }

    @Test
    @DisplayName("Aynı maça eşzamanlı iki sonuç girişi: maç kilidiyle biri kaydedilir, diğeri Türkçe hata alır")
    void eszamanliGiris() throws Exception {
        long mac = bugunkuMac();
        List<String> hatalar = esZamanli(() -> service.sonucGir(mac, 1, 0, basit(1, 0)),
                () -> service.sonucGir(mac, 0, 1, basit(0, 1)));

        assertThat(hatalar).containsExactly(MatchResultService.YALNIZCA_PLANLANMIS);
        assertThat(sonucSayisi()).isEqualTo(1);
        assertThat(istatistikSayisi(mac)).isEqualTo(2);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
    }

    @Test
    @DisplayName("Aynı maça eşzamanlı iki düzeltme: sırayla uygulanır, son durumda istatistik skoru tutar")
    void eszamanliDuzeltme() throws Exception {
        long mac = bugunkuMac();
        service.sonucGir(mac, 1, 1, basit(1, 1));
        List<String> hatalar = esZamanli(
                () -> service.sonucDuzelt(mac, 3, 0, List.of(g(OYUNCU_AKTIF, 2, "8"), g(DENIZ, 1, "7"), g(BORA, 0, "5"))),
                () -> service.sonucDuzelt(mac, 0, 2, List.of(g(EGE, 0, "5"), g(BORA, 1, "8"), g(CEM, 1, "8"))));

        assertThat(hatalar).isEmpty();
        String skor = jdbc.queryForObject("SELECT home_score || '-' || away_score FROM match_results WHERE match_id = ?",
                String.class, mac);
        assertThat(skor).isIn("3-0", "0-2");
        assertThat(toplamlar(mac)).containsExactlyElementsOf(
                skor.equals("3-0") ? List.of("1:3", "2:0") : List.of("1:0", "2:2"));
        assertThat(istatistikSayisi(mac)).isEqualTo(3);
    }
}
