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
 * Saha ekranları ve takvimler (MockMvc, spor_ligi_test). "Bugün" 10.01.2027 (pazar).
 *   Saha 1 "Stad" (FUTBOL), Saha 2 "Salon" (BASKETBOL, VOLEYBOL), Saha 3 "Bos" (FUTBOL, maçsız).
 *   Maç 1: Lig (FUTBOL), A–B, Stad, 08.01.2027 14:00, OYNANDI 2-1.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class SahaSayfaTest {

    private static final LocalDate BUGUN = LocalDate.of(2027, 1, 10);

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
        jdbc.update("INSERT INTO venues (name, campus_location, capacity) VALUES ('Stad', 'Merkez', 1500), ('Salon', NULL, 800), ('Bos', NULL, NULL)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL'), (2, 'BASKETBOL'), (2, 'VOLEYBOL'), (3, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 1, 2, 1, '2027-01-08', '14:00', 'PLANLANDI')""");
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (1, 2, 1)");
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = 1");
    }

    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String sporlar(long saha) {
        return String.join(",", jdbc.queryForList("SELECT sport_type FROM venue_sports WHERE venue_id = ? ORDER BY sport_type", String.class, saha));
    }

    @Test
    @DisplayName("Liste: sahalar, spor rozetleri, kapasite, maç sayısı; maçlı sahada silme pasif; Sahalar menüsü aktif")
    void liste() throws Exception {
        String h = html(get("/sahalar"));
        assertThat(h).contains("3 saha", "Stad", "Salon", "⚽ Futbol", "🏀 Basketbol", "1.500", "nav-link active",
                "action=\"/sahalar/3/sil\"", "Sahaya atanmış 1 maç (iptal edilenler dahil) olduğu için silinemez.")
                .doesNotContain("action=\"/sahalar/1/sil\"", "sl-rozet-yakinda");
    }

    @Test
    @DisplayName("Ekleme: kutucuklardan sporlar kaydedilir; aynı ad ve spor seçilmemesi formda Türkçe hata (değerler korunur)")
    void ekleme() throws Exception {
        mvc.perform(post("/sahalar/yeni").with(csrf()).param("ad", "Yeni").param("kapasite", "50").param("sporlar", "VOLEYBOL", "BASKETBOL"))
                .andExpect(redirectedUrl("/sahalar"))
                .andExpect(flash().attribute("basari", "Saha eklendi: Yeni"));
        assertThat(sporlar(4)).isEqualTo("BASKETBOL,VOLEYBOL");

        String h = html(post("/sahalar/yeni").with(csrf()).param("ad", "STAD").param("konum", "Kuzey").param("sporlar", "FUTBOL"));
        assertThat(h).contains("Bu adla bir saha zaten var.", "value=\"STAD\"", "value=\"Kuzey\"");
        assertThat(h.replaceAll("\\s+", " ")).containsPattern("value=\"FUTBOL\"[^>]*checked");
        assertThat(html(post("/sahalar/yeni").with(csrf()).param("ad", "X"))).contains("En az bir spor türü seçin.");
        assertThat(html(post("/sahalar/yeni").with(csrf()).param("ad", "X").param("kapasite", "0").param("sporlar", "FUTBOL")))
                .contains("Kapasite sıfırdan büyük olmalı.");
    }

    @Test
    @DisplayName("Düzenleme: form mevcut sporlarla açılır; maçlı sporun kaldırılması reddedilir")
    void duzenleme() throws Exception {
        String f = html(get("/sahalar/2/duzenle")).replaceAll("\\s+", " ");
        assertThat(f).contains("Sahayı Düzenle").containsPattern("value=\"BASKETBOL\"[^>]*checked").doesNotContainPattern("value=\"FUTBOL\"[^>]*checked");
        assertThat(html(post("/sahalar/1/duzenle").with(csrf()).param("ad", "Stad").param("sporlar", "BASKETBOL")))
                .contains("Sahada Futbol turnuvalarına ait 1 iptal edilmemiş maç var; bu spor türü kaldırılamaz.");
        assertThat(sporlar(1)).isEqualTo("FUTBOL");
        mvc.perform(post("/sahalar/1/duzenle").with(csrf()).param("ad", "Stad 2").param("sporlar", "FUTBOL", "VOLEYBOL"))
                .andExpect(redirectedUrl("/sahalar"));
        assertThat(sporlar(1)).isEqualTo("FUTBOL,VOLEYBOL");
    }

    @Test
    @DisplayName("Silme: maçsız saha silinir, maçlı saha flash hatasıyla kalır")
    void silme() throws Exception {
        mvc.perform(post("/sahalar/1/sil").with(csrf())).andExpect(flash().attribute("hata",
                "Sahaya atanmış 1 maç (iptal edilenler dahil) olduğu için silinemez."));
        mvc.perform(post("/sahalar/3/sil").with(csrf())).andExpect(flash().attribute("basari", "Saha silindi: Bos"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM venues", Long.class)).isEqualTo(2L);
    }

    @Test
    @DisplayName("Haftalık takvim: bu hafta varsayılan, hafta ileri/geri bağlantıları, dolu slot maça bağlı ve turnuva renkli")
    void haftalik() throws Exception {
        String h = html(get("/sahalar/1/takvim"));
        assertThat(h).contains("04.01.2027 – 10.01.2027", "hafta=2026-12-28", "hafta=2027-01-11",
                "href=\"/mac/1\"", "sl-turnuva-renk-1", "Takim A 2-1 Takim B", "1 dolu / 91 slot", "sl-takvim-bugun");
        String sonraki = html(get("/sahalar/1/takvim").param("hafta", "2027-01-13"));
        assertThat(sonraki).contains("11.01.2027 – 17.01.2027", "0 dolu / 91 slot").doesNotContain("href=\"/mac/1\"");
        mvc.perform(get("/sahalar/99/takvim")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Günlük doluluk: bütün sahalar sütun, seçilen günün maçı kendi sahasında; tarih seçimi")
    void gunluk() throws Exception {
        String h = html(get("/sahalar/takvim").param("tarih", "2027-01-08"));
        assertThat(h).contains("08.01.2027 Cuma", "Bos", "Salon", "Stad", "href=\"/mac/1\"", "1 dolu / 39 slot",
                "tarih=2027-01-07", "tarih=2027-01-09");
        assertThat(html(get("/sahalar/takvim"))).contains("10.01.2027 Pazar", "0 dolu / 39 slot");
    }
}
