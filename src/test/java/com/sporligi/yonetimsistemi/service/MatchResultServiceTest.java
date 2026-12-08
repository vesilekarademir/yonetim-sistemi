package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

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
 * MatchResultService: sonuç girişi ve düzeltmesi. "Bugün" sabit saatle GUN (10.01.2027) yapılır.
 */
class MatchResultServiceTest extends VeritabaniTestiTemel {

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

    /** Takım adı → puan, oynanan maç. */
    private String puan(String takim) {
        PuanSatiri s = standingService.puanDurumu(LIG).stream()
                .filter(x -> x.getTeamName().equals(takim)).findFirst().orElseThrow();
        return s.getPlayed() + " maç " + s.getPoints() + " puan";
    }

    // ------------------------------------------------------------------ giriş

    @Test
    @DisplayName("PLANLANDI ve tarihi bugün olan maça sonuç girilir; maç OYNANDI olur, puan tablosu değişir")
    void sonucGir() {
        long mac = bugunkuMac();
        assertThat(puan("Takim A")).isEqualTo("0 maç 0 puan");

        service.sonucGir(mac, 2, 1);

        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThat(jdbc.queryForObject("SELECT home_score || '-' || away_score FROM match_results WHERE match_id = ?",
                String.class, mac)).isEqualTo("2-1");
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");
        assertThat(puan("Takim B")).isEqualTo("1 maç 0 puan");
    }

    @Test
    @DisplayName("Geçmiş tarihli PLANLANDI maça sonuç girilir")
    void gecmisTarih() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN.minusDays(3), SAAT14);
        service.sonucGir(mac, 0, 0);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThat(puan("Takim A")).isEqualTo("1 maç 1 puan");
    }

    @Test
    @DisplayName("Tarihi gelmemiş maça sonuç girilmez; hiçbir şey değişmez")
    void gelecekTarih() {
        long mac = planliMacEkleSql(LIG, A, B, SAHA1, GUN.plusDays(1), SAAT14);
        assertThatThrownBy(() -> service.sonucGir(mac, 1, 0))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Maçın tarihi (11.01.2027) henüz gelmedi; sonuç maç günü veya sonrasında girilebilir.");
        assertThat(durum(mac)).isEqualTo("PLANLANDI");
        assertThat(sonucSayisi()).isZero();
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
        service.sonucGir(oynanmis, 1, 0);

        for (long mac : new long[]{taslak, iptal, oynanmis}) {
            assertThatThrownBy(() -> service.sonucGir(mac, 3, 0))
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
        assertThatThrownBy(() -> service.sonucGir(mac, -1, 0)).hasMessage(MatchResultService.NEGATIF_SKOR);
        assertThatThrownBy(() -> service.sonucGir(mac, null, 0)).hasMessage("İki takımın skoru da girilmeli.");
        assertThat(durum(mac)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Basketbolda beraberlik reddedilir (servis), galibiyet kabul edilir")
    void basketbolBeraberlik() {
        long basket = turnuvaEkle("Basket", "BASKETBOL");
        long mac = planliMacEkleSql(basket, A, B, SAHA1, GUN, SAAT14);
        assertThatThrownBy(() -> service.sonucGir(mac, 80, 80))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.SL008_MESAJ);
        assertThat(durum(mac)).isEqualTo("PLANLANDI");

        service.sonucGir(mac, 81, 80);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 75, 75)).hasMessage(DbErrorTranslator.SL008_MESAJ);
    }

    @ParameterizedTest(name = "Voleybol {0}-{1} → geçerli: {2}")
    @CsvSource({"3,0,true", "3,1,true", "3,2,true", "0,3,true", "1,3,true", "2,3,true",
                "3,3,false", "2,1,false", "4,0,false", "0,0,false", "2,2,false", "4,3,false"})
    void voleybol(int ev, int dep, boolean gecerli) {
        long voley = turnuvaEkle("Voley", "VOLEYBOL");
        long mac = planliMacEkleSql(voley, A, B, SAHA1, GUN, SAAT14);
        if (gecerli) {
            service.sonucGir(mac, ev, dep);
            assertThat(durum(mac)).isEqualTo("OYNANDI");
        } else {
            assertThatThrownBy(() -> service.sonucGir(mac, ev, dep))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage(DbErrorTranslator.SL009_MESAJ);
            assertThat(durum(mac)).isEqualTo("PLANLANDI");
        }
    }

    // ------------------------------------------------------------------ düzeltme

    @Test
    @DisplayName("OYNANDI maçın sonucu düzeltilir; puan tablosu her düzeltmede değişir")
    void sonucDuzelt() {
        long mac = bugunkuMac();
        service.sonucGir(mac, 2, 1);
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");

        service.sonucDuzelt(mac, 1, 1);
        assertThat(puan("Takim A")).isEqualTo("1 maç 1 puan");
        assertThat(puan("Takim B")).isEqualTo("1 maç 1 puan");

        service.sonucDuzelt(mac, 0, 2);
        assertThat(puan("Takim A")).isEqualTo("1 maç 0 puan");
        assertThat(puan("Takim B")).isEqualTo("1 maç 3 puan");
        assertThat(sonucSayisi()).isEqualTo(1);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
    }

    @Test
    @DisplayName("Yalnızca OYNANDI maçın sonucu düzeltilir")
    void duzeltmeYalnizcaOynanmis() {
        long mac = bugunkuMac();
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 1, 0))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(MatchResultService.YALNIZCA_OYNANMIS);
        assertThat(sonucSayisi()).isZero();
    }

    @Test
    @DisplayName("Düzeltmede de skor kuralları geçerli; hatalı düzeltme eski sonucu bozmaz")
    void duzeltmeKurallari() {
        long mac = bugunkuMac();
        service.sonucGir(mac, 2, 1);
        assertThatThrownBy(() -> service.sonucDuzelt(mac, 2, -1)).hasMessage(MatchResultService.NEGATIF_SKOR);
        assertThat(puan("Takim A")).isEqualTo("1 maç 3 puan");
    }

    // ------------------------------------------------------------------ eşzamanlılık

    @Test
    @DisplayName("Aynı maça eşzamanlı iki sonuç girişi: maç kilidiyle biri kaydedilir, diğeri Türkçe hata alır")
    void eszamanliGiris() throws Exception {
        long mac = bugunkuMac();
        CountDownLatch basla = new CountDownLatch(1);
        ExecutorService havuz = Executors.newFixedThreadPool(2);
        List<String> hatalar = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> isler = new ArrayList<>();
        for (int[] skor : new int[][]{{1, 0}, {0, 1}}) {
            isler.add(havuz.submit(() -> {
                basla.await();
                try {
                    service.sonucGir(mac, skor[0], skor[1]);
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

        assertThat(hatalar).containsExactly(MatchResultService.YALNIZCA_PLANLANMIS);
        assertThat(sonucSayisi()).isEqualTo(1);
        assertThat(durum(mac)).isEqualTo("OYNANDI");
    }
}
