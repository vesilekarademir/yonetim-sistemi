package com.sporligi.yonetimsistemi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ortak layout, navbar, puan tablosu vurguları ve flash mesajları (spor_ligi_test). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class TasarimTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long turnuvaId;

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
        turnuvaId = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Tasarim Ligi', 'FUTBOL', CURRENT_DATE - 30, CURRENT_DATE + 30) RETURNING id""", Long.class);
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI'), (?, 3, 'ONAYLANDI')",
                turnuvaId, turnuvaId, turnuvaId);
    }

    private void oynanmisMac(long ev, long dep, int evSkor, int depSkor, int gunOnce) {
        long id = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                SELECT ?, COALESCE(MAX(round_no), 0) + 1, ?, ?, 1, CURRENT_DATE - ?, '14:00', 'OYNANDI'
                  FROM matches WHERE tournament_id = ? RETURNING id""",
                Long.class, turnuvaId, ev, dep, gunOnce, turnuvaId);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, ?, ?)", id, evSkor, depSkor);
    }

    /** Verilen sınıfı taşıyan bir tablo satırının içinde takım adı geçiyor mu? */
    private static boolean satirSinifiVeTakim(String html, String sinif, String takim) {
        return Pattern.compile("<tr[^>]*\\b" + sinif + "\\b[^>]*>(?:(?!</tr>).)*" + Pattern.quote(takim), Pattern.DOTALL)
                .matcher(html).find();
    }

    @Test
    @DisplayName("Sayfalar ortak layout'u kullanır: app.css, navbar, aktif menü, 'yakında' rozetleri, footer")
    void ortakLayout() throws Exception {
        String html = mvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("/css/app.css", "sl-navbar", "sl-footer", "Puan Durumu", "</html>");
        assertThat(html).containsPattern("class=\"nav-link active\"[^>]*aria-current=\"page\"");
        assertThat(html.split("sl-rozet-yakinda", -1)).as("pasif menü kalmadı (Sahalar 18. adımda açıldı)").hasSize(1);
        for (String menu : new String[]{"Turnuvalar", "Fikstür", "Takımlar", "Oyuncular", "Sahalar", "İstatistikler"}) {
            assertThat(html).contains(menu);
        }
    }

    @Test
    @DisplayName("Eski /takim-ekle adresi yeni forma yönlenir; form layout içinde Takımlar menüsü aktif açılır")
    void takimEklemeSayfasi() throws Exception {
        mvc.perform(get("/takim-ekle"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/takimlar/yeni"));
        mvc.perform(get("/takimlar/yeni"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("sl-navbar")))
                .andExpect(content().string(containsString("Yeni Takım Ekle")))
                .andExpect(content().string(containsString("class=\"sl-form\"")))
                .andExpect(content().string(containsString("href=\"/takimlar\"")));
    }

    @Test
    @DisplayName("Maç oynanmışsa lider ve son sıra (küme düşme) satırları vurgulanır")
    void liderVeDusmeVurgusu() throws Exception {
        oynanmisMac(1, 2, 2, 0, 3);   // A: 3 puan, +2
        oynanmisMac(2, 3, 1, 1, 2);   // B: 1 puan, −2; C: 1 puan, 0 → B averajla son
        String html = mvc.perform(get("/turnuva/{id}/puan-durumu", turnuvaId))
                .andReturn().getResponse().getContentAsString();

        assertThat(satirSinifiVeTakim(html, "sl-lider", "Takim A")).isTrue();
        assertThat(satirSinifiVeTakim(html, "sl-dusme", "Takim B")).isTrue();
        assertThat(satirSinifiVeTakim(html, "sl-dusme", "Takim C")).isFalse();
        assertThat(html).contains("Küme düşme bölgesi", "sl-av-arti", "sl-av-eksi", ">+2<");
    }

    @Test
    @DisplayName("Hiç maç oynanmamışsa lider ve düşme vurgusu yapılmaz")
    void macYoksaVurguYok() throws Exception {
        String html = mvc.perform(get("/turnuva/{id}/puan-durumu", turnuvaId))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).doesNotContain("sl-lider", "sl-dusme", "Küme düşme bölgesi");
    }

    @Test
    @DisplayName("Takım kaydedilince başarı mesajı flash olarak taşınır ve kutuda gösterilir")
    void flashMesaji() throws Exception {
        mvc.perform(post("/takimlar/yeni").with(csrf()).param("ad", "Yeni Takim").param("fakulte", "Test Fak"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/takimlar/*"))
                .andExpect(flash().attribute("basari", containsString("Takım eklendi: Yeni Takim")));

        mvc.perform(get("/").flashAttr("basari", "Takım eklendi: Yeni Takim."))
                .andExpect(content().string(containsString("sl-flash-basari")))
                .andExpect(content().string(containsString("Takım eklendi: Yeni Takim.")));
        mvc.perform(get("/").flashAttr("hata", "Saha bu tarih ve saatte dolu."))
                .andExpect(content().string(containsString("sl-flash-hata")))
                .andExpect(content().string(containsString("Saha bu tarih ve saatte dolu.")));
    }

    @Test
    @DisplayName("Flash mesajı yoksa mesaj kutusu çıkmaz")
    void flashYoksaKutuYok() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(not(containsString("sl-flash-"))));
    }
}
