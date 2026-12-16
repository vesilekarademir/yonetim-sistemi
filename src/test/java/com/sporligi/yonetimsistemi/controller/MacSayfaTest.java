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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Maç detayı ve sonuç ekranları (MockMvc, spor_ligi_test). "Bugün" 10.01.2027.
 *   Turnuva 1 "Lig" FUTBOL, turnuva 2 "Basket" BASKETBOL, turnuva 3 "Voley" VOLEYBOL; hepsinde A ve B onaylı.
 *   Maç 1: Lig, A–B, 10.01.2027 (bugün), PLANLANDI.   Maç 2: Lig, A–B, 12.01.2027 (gelecek), PLANLANDI.
 *   Maç 3: Basket, A–B, bugün, PLANLANDI.             Maç 4: Voley, A–B, bugün, PLANLANDI.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-referee", roles = "REFEREE")
class MacSayfaTest {

    private static final LocalDate BUGUN = LocalDate.of(2027, 1, 10);
    private static final long BUGUNKU = 1, GELECEK = 2, BASKET = 3, VOLEY = 4;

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
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B')");
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Ali', 'Yilmaz', 'S1'), ('Can', 'Demir', 'S2'), ('Bora', 'Kaya', 'S3'), ('Cem', 'Oz', 'S4')");
        // Cem 11.01.2027'de katılıyor: 10.01 maçının kadrosunda yok
        jdbc.update("""
                INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES
                    (1, 1, 10, '2026-12-01'), (1, 2, 7, '2026-12-01'), (2, 3, 9, '2026-12-01'), (2, 4, 5, '2027-01-11')""");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL'), (1, 'BASKETBOL'), (1, 'VOLEYBOL')");
        jdbc.update("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES
                    ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31'),
                    ('Basket', 'BASKETBOL', '2027-01-01', '2027-01-31'),
                    ('Voley', 'VOLEYBOL', '2027-01-01', '2027-01-31')""");
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status)
                SELECT t, k, 'ONAYLANDI' FROM generate_series(1, 3) t CROSS JOIN generate_series(1, 2) k""");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status) VALUES
                    (1, 1, 1, 2, 1, '2027-01-10', '14:00', 'PLANLANDI'),
                    (1, 2, 1, 2, 1, '2027-01-12', '14:00', 'PLANLANDI'),
                    (2, 1, 1, 2, 1, '2027-01-10', '16:00', 'PLANLANDI'),
                    (3, 1, 1, 2, 1, '2027-01-10', '18:00', 'PLANLANDI')""");
    }

    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String durum(long mac) {
        return jdbc.queryForObject("SELECT status FROM matches WHERE id = ?", String.class, mac);
    }

    @Test
    @DisplayName("Detay: takımlar, turnuva, tur, saha, tarih/saat, durum; bugünkü maçta 'Sonuç gir' bağlantısı")
    void detayBugunku() throws Exception {
        String sayfa = html(get("/mac/{id}", BUGUNKU));
        assertThat(sayfa).contains("Takim A", "Takim B", "Lig", "Saha 1", "10.01.2027", "14:00", "Planlandı",
                "Fikstür · Tur 1", "href=\"/mac/1/sonuc\"");
    }

    @Test
    @DisplayName("Detay: tarihi gelmemiş maçta 'Sonuç gir' pasif ve nedeni yazıyor")
    void detayGelecek() throws Exception {
        String sayfa = html(get("/mac/{id}", GELECEK));
        assertThat(sayfa).doesNotContain("href=\"/mac/2/sonuc\"")
                .contains("disabled", "Maçın tarihi (12.01.2027) henüz gelmedi");
    }

    @Test
    @DisplayName("Tarihi gelmemiş maçın sonuç formu açılmaz; POST da reddedilir")
    void gelecekMacFormu() throws Exception {
        mvc.perform(get("/mac/{id}/sonuc", GELECEK))
                .andExpect(redirectedUrl("/mac/" + GELECEK))
                .andExpect(flash().attribute("hata",
                        "Maçın tarihi (12.01.2027) henüz gelmedi; sonuç maç günü veya sonrasında girilebilir."));
        String sayfa = html(post("/mac/{id}/sonuc", GELECEK).with(csrf()).param("ev", "1").param("dep", "0"));
        assertThat(sayfa).contains("henüz gelmedi");
        assertThat(durum(GELECEK)).isEqualTo("PLANLANDI");
    }

    /** Sonuç POST'u. oyuncular: "id:gol:puan" (oynadı işaretli). */
    private MockHttpServletRequestBuilder sonuc(long mac, String ev, String dep, String... oyuncular) {
        MockHttpServletRequestBuilder istek = post("/mac/{id}/sonuc", mac).with(csrf()).param("ev", ev).param("dep", dep);
        for (String o : oyuncular) {
            String[] p = o.split(":", -1);
            istek.param("oynadi", p[0]).param("gol_" + p[0], p[1]).param("asist_" + p[0], "0").param("puan_" + p[0], p[2]);
        }
        return istek;
    }

    /** Sonuç POST'u, asistle. oyuncular: "id:gol:asist:puan". */
    private MockHttpServletRequestBuilder sonucAsistli(long mac, String ev, String dep, String... oyuncular) {
        MockHttpServletRequestBuilder istek = post("/mac/{id}/sonuc", mac).with(csrf()).param("ev", ev).param("dep", dep);
        for (String o : oyuncular) {
            String[] p = o.split(":", -1);
            istek.param("oynadi", p[0]).param("gol_" + p[0], p[1]).param("asist_" + p[0], p[2]).param("puan_" + p[0], p[3]);
        }
        return istek;
    }

    private String macinOyuncusu(long mac) throws Exception {
        String detay = html(get("/mac/{id}", mac));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Maçın oyuncusu:</strong>\\s*<span>([^<]*)</span>").matcher(detay);
        assertThat(m.find()).as("detayda maçın oyuncusu").isTrue();
        return m.group(1);
    }

    @Test
    @DisplayName("Maçın oyuncusu: puan eşitliğini daha çok gol bozar")
    void macinOyuncusuGol() throws Exception {
        mvc.perform(sonucAsistli(BUGUNKU, "2", "1", "1:2:0:7.5", "2:0:0:7.5", "3:1:0:7"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU));
        assertThat(macinOyuncusu(BUGUNKU)).isEqualTo("Ali Yilmaz (Takim A)");
    }

    @Test
    @DisplayName("Maçın oyuncusu: puan ve gol eşitse daha çok asist bozar")
    void macinOyuncusuAsist() throws Exception {
        mvc.perform(sonucAsistli(BUGUNKU, "2", "1", "1:1:0:7.5", "2:1:1:7.5", "3:1:0:6"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU));
        assertThat(macinOyuncusu(BUGUNKU)).isEqualTo("Can Demir (Takim A)");
    }

    @Test
    @DisplayName("Maçın oyuncusu: puan, gol ve asistte tam eşitlikte hepsi listelenir")
    void macinOyuncusuTamEsitlik() throws Exception {
        mvc.perform(sonucAsistli(BUGUNKU, "2", "1", "1:1:1:7.5", "2:1:1:7.5", "3:1:1:7.5"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU));
        assertThat(macinOyuncusu(BUGUNKU)).isEqualTo("Can Demir (Takim A), Bora Kaya (Takim B), Ali Yilmaz (Takim A)");
    }

    @Test
    @DisplayName("Form iki takımın maç günündeki kadrosunu listeler (sonradan katılan oyuncu yok); birim 'Gol'")
    void formKadro() throws Exception {
        String form = html(get("/mac/{id}/sonuc", BUGUNKU));
        assertThat(form).contains("Ali Yilmaz", "Can Demir", "Bora Kaya", "name=\"puan_1\"", "step=\"0.5\"",
                "Oyuncu toplamı").doesNotContain("Cem Oz");
        assertThat(form).containsPattern("<th scope=\"col\">Gol</th>");
        assertThat(html(get("/mac/{id}/sonuc", BASKET))).containsPattern("<th scope=\"col\">Sayı</th>");
    }

    @Test
    @DisplayName("Sonuç ve istatistik girilir: maç OYNANDI; detayda goller, asist yok işareti ve maçın oyuncusu")
    void sonucGir() throws Exception {
        mvc.perform(sonuc(BUGUNKU, "2", "1", "1:2:8.5", "2:0:6", "3:1:7"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU))
                .andExpect(flash().attribute("basari", "Sonuç kaydedildi: Takim A 2 – 1 Takim B (3 oyuncu istatistiği)."));
        assertThat(durum(BUGUNKU)).isEqualTo("OYNANDI");

        String detay = html(get("/mac/{id}", BUGUNKU));
        assertThat(detay).contains("2 - 1", "Sonucu düzelt", "Oynandı", "Ali Yilmaz 2", "Bora Kaya 1",
                "Maçın oyuncusu:", "Ali Yilmaz (Takim A)", "puan 8,5");
        assertThat(detay).containsPattern("<strong>Gol:</strong>\\s*<span>Ali Yilmaz 2</span>");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_match_stats WHERE match_id = ?", Long.class, BUGUNKU))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("Toplam tutmazsa hata formda; skor, işaretler ve oyuncu değerleri korunur")
    void toplamHatasi() throws Exception {
        String sayfa = html(sonuc(BUGUNKU, "2", "1", "1:1:8.5", "3:1:7"));
        assertThat(sayfa).contains("Oyuncuların gol/sayı toplamı takım skoruna eşit olmalı.",
                "Takim A: skor 2, oyuncu gol toplamı 1", "value=\"8.5\"");
        assertThat(sayfa).containsPattern("id=\"oynadi_1\" value=\"1\" checked");
        assertThat(sayfa).doesNotContainPattern("id=\"oynadi_2\" value=\"2\" checked");
        assertThat(durum(BUGUNKU)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Puan hataları ve sayı olmayan değer Türkçe mesajla gösterilir")
    void puanHatalari() throws Exception {
        assertThat(html(sonuc(BUGUNKU, "1", "0", "1:1:7.3", "3:0:7")))
                .contains("Performans puanı 0,5 adımlarla girilmeli (ör. 6, 6,5, 7). (Ali Yilmaz)", "value=\"7.3\"");
        assertThat(html(sonuc(BUGUNKU, "1", "0", "1:1:", "3:0:7")))
                .contains("Maça çıkan her oyuncu için performans puanı girilmeli (Ali Yilmaz).");
        assertThat(html(sonuc(BUGUNKU, "1", "0", "1:bir:7", "3:0:7")))
                .contains("Ali Yilmaz gol/sayı: \"bir\" geçerli bir tam sayı değil.", "value=\"bir\"");
        // Virgüllü puan da kabul edilir
        mvc.perform(sonuc(BUGUNKU, "1", "0", "1:1:6,5", "3:0:7")).andExpect(redirectedUrl("/mac/" + BUGUNKU));
        assertThat(jdbc.queryForObject("SELECT rating::text FROM player_match_stats WHERE player_id = 1", String.class))
                .isEqualTo("6.5");
    }

    @Test
    @DisplayName("Kural hatası formun üstünde gösterilir, girilen değerler korunur (basketbol beraberlik)")
    void hataFormda() throws Exception {
        String sayfa = html(sonuc(BASKET, "77", "77", "1:77:7", "3:77:7"));
        assertThat(sayfa).contains("Basketbol maçı berabere bitemez.", "value=\"77\"", "Basketbolda beraberlik yoktur.");
        assertThat(durum(BASKET)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Voleybol: etiket 'Set', geçersiz set skoru reddedilir, istatistik isteğe bağlı")
    void voleybol() throws Exception {
        assertThat(html(get("/mac/{id}/sonuc", VOLEY))).contains("Takim A · Set", "3-0, 3-1, 3-2", "isteğe bağlıdır")
                .doesNotContain("Oyuncu toplamı: <strong");
        String sayfa = html(sonuc(VOLEY, "2", "1"));
        assertThat(sayfa).contains("Voleybolda skor set sayısıdır");
        mvc.perform(sonuc(VOLEY, "1", "3")).andExpect(redirectedUrl("/mac/" + VOLEY));
        assertThat(html(get("/mac/{id}", VOLEY))).contains("Oyuncu istatistiği girilmemiş.");
    }

    @Test
    @DisplayName("Düzeltme: form mevcut skor ve istatistiklerle açılır; değiştirmeden kaydetmek çalışır; değişiklik yazılır")
    void duzeltme() throws Exception {
        mvc.perform(sonuc(BUGUNKU, "2", "1", "1:2:8.5", "3:1:7"));
        String form = html(get("/mac/{id}/sonuc", BUGUNKU));
        assertThat(form).contains("Sonucu Düzelt", "value=\"8.5\"")
                .containsPattern("id=\"oynadi_1\" value=\"1\" checked")
                .doesNotContainPattern("id=\"oynadi_2\" value=\"2\" checked");

        // Değişiklik yapmadan kaydet: formdaki değerlerle aynı istek
        mvc.perform(sonuc(BUGUNKU, "2", "1", "1:2:8.5", "3:1:7"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU))
                .andExpect(flash().attribute("basari", "Sonuç düzeltildi: Takim A 2 – 1 Takim B (2 oyuncu istatistiği)."));

        mvc.perform(sonuc(BUGUNKU, "0", "0", "2:0:6", "3:0:5"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU));
        assertThat(jdbc.queryForObject("SELECT home_score || '-' || away_score FROM match_results WHERE match_id = ?",
                String.class, BUGUNKU)).isEqualTo("0-0");
        assertThat(jdbc.queryForList("SELECT player_id FROM player_match_stats WHERE match_id = ? ORDER BY player_id",
                Long.class, BUGUNKU)).containsExactly(2L, 3L);
    }

    @Test
    @DisplayName("Fikstür sayfasında her maç detaya bağlanır")
    void fiksturBaglantisi() throws Exception {
        String sayfa = html(get("/turnuva/1/fikstur"));
        assertThat(sayfa).contains("href=\"/mac/1\"", "href=\"/mac/2\"");
    }

    @Test
    @DisplayName("Olmayan maç 404")
    void olmayanMac() throws Exception {
        mvc.perform(get("/mac/{id}", 999)).andExpect(status().isNotFound());
        mvc.perform(get("/mac/{id}/sonuc", 999)).andExpect(status().isNotFound());
    }
}
