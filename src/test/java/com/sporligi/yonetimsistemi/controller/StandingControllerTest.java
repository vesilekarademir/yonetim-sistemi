package com.sporligi.yonetimsistemi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Puan tablosu ekranı uçtan uca: controller + native sorgu + Thymeleaf, spor_ligi_test üzerinde. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StandingControllerTest {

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
        jdbc.update("INSERT INTO teams (name, faculty_or_city) VALUES ('Takim A', 'Fak A'), ('Takim B', 'Fak B')");
        // Bugünü kapsayan geniş bir aralık: ana sayfa bu turnuvayı varsayılan olarak seçmeli
        turnuvaId = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Test Ligi', 'FUTBOL', CURRENT_DATE - 30, CURRENT_DATE + 30) RETURNING id""", Long.class);
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI')",
                turnuvaId, turnuvaId);
    }

    @Test
    @DisplayName("Ana sayfa varsayılan turnuvanın puan tablosunu gösterir")
    void anaSayfa() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Test Ligi")))
                .andExpect(content().string(containsString("Takim A")))
                .andExpect(content().string(containsString("Galibiyet 3, beraberlik 1")));
    }

    @Test
    @DisplayName("/turnuva/{id}/puan-durumu seçilen turnuvayı gösterir")
    void seciliTurnuva() throws Exception {
        mvc.perform(get("/turnuva/{id}/puan-durumu", turnuvaId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Takim B")));
    }

    @Test
    @DisplayName("Olmayan turnuva 404 döner")
    void olmayanTurnuva() throws Exception {
        mvc.perform(get("/turnuva/{id}/puan-durumu", 999)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Hiç turnuva yoksa ana sayfa açılır ve bilgi mesajı gösterir")
    void turnuvaYok() throws Exception {
        jdbc.execute("TRUNCATE tournaments RESTART IDENTITY CASCADE");
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Gösterilecek turnuva yok.")));
    }
}
