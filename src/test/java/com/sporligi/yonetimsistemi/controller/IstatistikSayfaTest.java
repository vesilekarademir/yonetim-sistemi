package com.sporligi.yonetimsistemi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * İstatistik sayfası (MockMvc, spor_ligi_test). "Bugün" 10.01.2027.
 *   Turnuva 1 "Lig" FUTBOL (A, B, C):  A 2-0 B,  C 1-1 A,  B 0-3 C
 *   Turnuva 2 "Basket" BASKETBOL (A, B): A 80-75 B
 *   Turnuva 3 "Bos" FUTBOL 2026 (A, B): maç yok
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IstatistikSayfaTest {

    private static final LocalDate BUGUN = LocalDate.of(2027, 1, 10);
    private static final long LIG = 1, BASKET = 2, BOS = 3;

    @TestConfiguration
    static class SabitSaat {
        @Bean
        @Primary
        Clock sabitSaat() {
            return Clock.fixed(BUGUN.atStartOfDay(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void veri() {
        String db = jdbc.queryForObject("SELECT current_database()", String.class);
        if (db == null || !db.endsWith("_test")) {
            throw new IllegalStateException("TRUNCATE yalnızca '_test' veritabanında yapılır; bağlı veritabanı: " + db);
        }
        jdbc.execute("""
                TRUNCATE player_match_stats, match_results, matches, tournament_teams, team_players,
                         tournaments, venues, players, teams, users
                    RESTART IDENTITY CASCADE""");
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B'), ('Takim C')");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL'), (1, 'BASKETBOL'), (1, 'VOLEYBOL')");
        jdbc.update("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES
                    ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31'),
                    ('Basket', 'BASKETBOL', '2027-01-01', '2027-01-31'),
                    ('Bos', 'FUTBOL', '2026-01-01', '2026-01-31')""");
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES
                    (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI'), (1, 3, 'ONAYLANDI'),
                    (2, 1, 'ONAYLANDI'), (2, 2, 'ONAYLANDI'), (3, 1, 'ONAYLANDI'), (3, 2, 'ONAYLANDI')""");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status) VALUES
                    (1, 1, 1, 2, 1, '2027-01-05', '14:00', 'OYNANDI'),
                    (1, 2, 3, 1, 1, '2027-01-06', '14:00', 'OYNANDI'),
                    (1, 3, 2, 3, 1, '2027-01-07', '14:00', 'OYNANDI'),
                    (2, 1, 1, 2, 1, '2027-01-05', '16:00', 'OYNANDI')""");
        jdbc.update("""
                INSERT INTO match_results (match_id, home_score, away_score) VALUES
                    (1, 2, 0), (2, 1, 1), (3, 0, 3), (4, 80, 75)""");
    }

    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    /** id'si verilen tablonun metni: etiketler atılır, boşluklar teke indirilir. */
    private static String tabloMetni(String html, String id) {
        Matcher m = Pattern.compile("<table[^>]*id=\"" + id + "\".*?</table>", Pattern.DOTALL).matcher(html);
        assertThat(m.find()).as("tablo " + id).isTrue();
        return m.group().replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
    }

    @Test
    @DisplayName("/istatistikler varsayılan turnuvaya yönlendirir; navbar'da İstatistikler aktif")
    void varsayilanVeNavbar() throws Exception {
        mvc.perform(get("/istatistikler")).andExpect(redirectedUrl("/turnuva/1/istatistikler"));
        String sayfa = html(get("/turnuva/{id}/istatistikler", LIG));
        assertThat(sayfa).containsPattern("class=\"nav-link active\"[^>]*aria-current=\"page\"[^>]*>\\s*<i class=\"bi bi-bar-chart\"></i> İstatistikler");
        assertThat(sayfa).contains("<title>İstatistikler · Lig · Amatör Spor Ligi</title>");
    }

    @Test
    @DisplayName("Takım tablosu: iç saha / deplasman O G B M AG YG, G%, ortalamalar; sıra % → O → ad")
    void takimTablosu() throws Exception {
        String tablo = tabloMetni(html(get("/turnuva/{id}/istatistikler", LIG)), "takimTablosu");
        assertThat(tablo)
                .contains("İç saha", "Deplasman", "Genel", "AG", "YG", "G%")
                .contains("Takim A 1 1 0 0 2 0 1 0 1 0 1 1 %50,0 1,50 0,50")
                .contains("Takim C 1 0 1 0 1 1 1 1 0 0 3 0 %50,0 2,00 0,50")
                .contains("Takim B 1 0 0 1 0 3 1 0 0 1 0 2 %0,0 0,00 2,50");
        assertThat(tablo.indexOf("Takim A")).isLessThan(tablo.indexOf("Takim C"));
        assertThat(tablo.indexOf("Takim C")).isLessThan(tablo.indexOf("Takim B"));
    }

    @Test
    @DisplayName("Form rozetleri (en yeni sağda) ve seriler")
    void formVeSeriler() throws Exception {
        String sayfa = html(get("/turnuva/{id}/istatistikler", LIG));
        assertThat(sayfa).contains("data-form=\"GB\"", "data-form=\"MM\"", "data-form=\"BG\"");
        assertThat(sayfa).containsPattern("data-form=\"GB\">\\s*<span class=\"sl-form-rozet sl-form-G\"");
        String tablo = tabloMetni(sayfa, "formTablosu");
        assertThat(tablo).contains("Takim A G B 1 Son maç berabere · 2 maçtır yenilmiyor",
                "Takim B M M 0 2 maçtır kaybediyor",
                "Takim C B G 1 Son maçı kazandı · 2 maçtır yenilmiyor");
    }

    @Test
    @DisplayName("Turnuva özeti: maç, gol, maç başına gol, beraberlik oranı, en farklı ve en gollü maç")
    void ozet() throws Exception {
        String sayfa = html(get("/turnuva/{id}/istatistikler", LIG)).replaceAll("\\s+", " ");
        assertThat(sayfa).contains("oynanan maç", "toplam gol", "maç başına gol", "beraberlik oranı (1 maç)", "%33,3",
                "En farklı galibiyet:", "Takim B 0 - 3 Takim C", "En gollü maç:");
        assertThat(sayfa).containsPattern("<span class=\"sl-mini-deger\">7</span> <span class=\"sl-mini-etiket\">toplam gol");
        assertThat(sayfa).containsPattern("<span class=\"sl-mini-deger\">2,33</span>");
    }

    @Test
    @DisplayName("Basketbol: beraberlik sütunu ve oranı yok; birim 'Sayı'")
    void basketbol() throws Exception {
        String sayfa = html(get("/turnuva/{id}/istatistikler", BASKET));
        String tablo = tabloMetni(sayfa, "takimTablosu");
        assertThat(tablo).contains("AS", "YS", "Takim A 1 1 0 80 75 0 0 0 0 0 %100,0 80,00 75,00");
        assertThat(sayfa).doesNotContain("title=\"Beraberlik\"", "beraberlik oranı").contains("toplam sayı", "En sayılı maç:");
    }

    @Test
    @DisplayName("Maçsız turnuva: sıfırlar, boş oranlar ve açıklama")
    void macsizTurnuva() throws Exception {
        String sayfa = html(get("/turnuva/{id}/istatistikler", BOS));
        assertThat(sayfa).contains("Bu turnuvada henüz oynanmış maç yok.");
        assertThat(tabloMetni(sayfa, "takimTablosu")).contains("Takim A 0 0 0 0 0 0 0 0 0 0 0 0 — — —");
        assertThat(tabloMetni(sayfa, "formTablosu")).contains("Takim A — 0 —");
    }

    @Test
    @DisplayName("Karşılaştırma: iki takım seçilince özet ve maç listesi (maç detayına bağlantılı)")
    void karsilastirma() throws Exception {
        String sayfa = html(get("/turnuva/{id}/istatistikler", LIG).param("takim1", "3").param("takim2", "1"));
        assertThat(sayfa).contains("id=\"karsilasmaOzeti\"", "Takim C kazandı", "Takim A kazandı", "berabere",
                "href=\"/mac/2\"");
        assertThat(sayfa).containsPattern("<option value=\"3\" selected=\"selected\">Takim C</option>");
        assertThat(tabloMetni(sayfa, "karsilasmaTablosu")).contains("06.01.2027 Lig 2 Takim C 1 - 1 Takim A B");
    }

    @Test
    @DisplayName("Karşılaştırma: aynı takım ve turnuvada olmayan takım için Türkçe hata; tek seçimde karşılaştırma yok")
    void karsilastirmaHatalari() throws Exception {
        assertThat(html(get("/turnuva/{id}/istatistikler", LIG).param("takim1", "1").param("takim2", "1")))
                .contains("Karşılaştırma için iki farklı takım seçin.").doesNotContain("id=\"karsilasmaOzeti\"");
        assertThat(html(get("/turnuva/{id}/istatistikler", BASKET).param("takim1", "1").param("takim2", "3")))
                .contains("Karşılaştırılacak takımlar bu turnuvada onaylı olmalı.");
        assertThat(html(get("/turnuva/{id}/istatistikler", LIG).param("takim1", "1")))
                .doesNotContain("id=\"karsilasmaOzeti\"", "sl-flash-hata");
    }

    @Test
    @DisplayName("Bireysel: futbolda 'Gol kralı', basketbolda 'Sayı kralı'; sıra, takım, maç, toplam ve mini sparkline")
    void bireysel() throws Exception {
        jdbc.update("INSERT INTO players (first_name, last_name) VALUES ('Ali', 'Uzun'), ('Can', 'Kisa')");
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (1, 1, 5, '2026-12-01'), (2, 2, 6, '2026-12-01')");
        // Basket maçı 80-75: iki satır tek komutta (SL010 ertelenmiş kontrolü toplamları birlikte görür)
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals, assists, rating) VALUES (4, 1, 1, 80, 2, 9), (4, 2, 2, 75, 0, 6)");

        String basket = html(get("/turnuva/{id}/istatistikler", BASKET));
        assertThat(basket).contains("id=\"bireysel\"", "Sayı kralı", "Asist kralı", "En yüksek ortalama puan")
                .doesNotContain("Gol kralı");
        String gol = basket.substring(basket.indexOf("id=\"golKrali\""));
        gol = gol.substring(0, gol.indexOf("</table>")).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
        assertThat(gol).contains("1 Ali Uzun Takim A 1 80", "2 Can Kisa Takim B 1 75");
        assertThat(basket).contains("sl-sparkline-mini", "05.01.2027 · Takim B · 9,0");
        // 3 maç şartı: 1 maçlık oyuncular ortalama puan listesine girmez
        assertThat(basket).contains("en az 3 puanlı maç");

        assertThat(html(get("/turnuva/{id}/istatistikler", LIG))).contains("Gol kralı", "Henüz veri yok.");
    }

    @Test
    @DisplayName("Olmayan turnuva 404")
    void olmayanTurnuva() throws Exception {
        mvc.perform(get("/turnuva/{id}/istatistikler", 99)).andExpect(status().isNotFound());
    }
}
