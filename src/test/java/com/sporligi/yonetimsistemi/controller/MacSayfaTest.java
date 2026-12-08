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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
        String sayfa = html(post("/mac/{id}/sonuc", GELECEK).param("ev", "1").param("dep", "0"));
        assertThat(sayfa).contains("henüz gelmedi");
        assertThat(durum(GELECEK)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Sonuç girilir: yönlendirme + başarı mesajı, maç OYNANDI, puan tablosu ve detay güncellenir")
    void sonucGir() throws Exception {
        mvc.perform(post("/mac/{id}/sonuc", BUGUNKU).param("ev", "2").param("dep", "1"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU))
                .andExpect(flash().attribute("basari", "Sonuç kaydedildi: Takim A 2 – 1 Takim B."));
        assertThat(durum(BUGUNKU)).isEqualTo("OYNANDI");

        String detay = html(get("/mac/{id}", BUGUNKU));
        assertThat(detay).contains("2 - 1", "Sonucu düzelt", "Oynandı");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM match_results r JOIN matches m ON m.id = r.match_id
                 WHERE m.tournament_id = 1 AND m.status = 'OYNANDI'""", Long.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Kural hatası formun üstünde gösterilir, girilen değerler korunur (basketbol beraberlik)")
    void hataFormda() throws Exception {
        String sayfa = html(post("/mac/{id}/sonuc", BASKET).param("ev", "77").param("dep", "77"));
        assertThat(sayfa).contains("Basketbol maçı berabere bitemez.", "value=\"77\"", "Basketbolda beraberlik yoktur.");
        assertThat(durum(BASKET)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Voleybol formunda etiket 'Set'; geçersiz set skoru reddedilir")
    void voleybol() throws Exception {
        assertThat(html(get("/mac/{id}/sonuc", VOLEY))).contains("Takim A · Set", "3-0, 3-1, 3-2");
        String sayfa = html(post("/mac/{id}/sonuc", VOLEY).param("ev", "2").param("dep", "1"));
        assertThat(sayfa).contains("Voleybolda skor set sayısıdır");
        mvc.perform(post("/mac/{id}/sonuc", VOLEY).param("ev", "1").param("dep", "3"))
                .andExpect(redirectedUrl("/mac/" + VOLEY));
    }

    @Test
    @DisplayName("Düzeltme: form mevcut skorla açılır, kayıt skoru değiştirir")
    void duzeltme() throws Exception {
        mvc.perform(post("/mac/{id}/sonuc", BUGUNKU).param("ev", "2").param("dep", "1"));
        String form = html(get("/mac/{id}/sonuc", BUGUNKU));
        assertThat(form).contains("Sonucu Düzelt", "value=\"2\"", "value=\"1\"");

        mvc.perform(post("/mac/{id}/sonuc", BUGUNKU).param("ev", "0").param("dep", "0"))
                .andExpect(redirectedUrl("/mac/" + BUGUNKU))
                .andExpect(flash().attribute("basari", "Sonuç düzeltildi: Takim A 0 – 0 Takim B."));
        assertThat(jdbc.queryForObject("SELECT home_score || '-' || away_score FROM match_results WHERE match_id = ?",
                String.class, BUGUNKU)).isEqualTo("0-0");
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
