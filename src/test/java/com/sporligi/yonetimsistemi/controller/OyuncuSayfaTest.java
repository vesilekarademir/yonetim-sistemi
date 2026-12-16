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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Oyuncu ekranları ve kadro işlemleri (MockMvc, spor_ligi_test). "Bugün" 10.01.2027.
 *   Takımlar: 1 "Takim A", 2 "Takim B". Oyuncu 1 "Ali Yilmaz" A #10 (01.12.2026'dan beri),
 *   oyuncu 2 "Can Demir" takımsız, oyuncu 3 "İsmail Işık" B #10.
 *   Maç 1: Lig, A–B, 05.01.2027, OYNANDI 1-0; Ali'nin istatistiği 1 gol, 7,5 puan.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class OyuncuSayfaTest {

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
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Ali', 'Yilmaz', 'S1'), ('Can', 'Demir', 'S2'), ('İsmail', 'Işık', 'S3')");
        jdbc.update("""
                INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES
                    (1, 1, 10, '2026-12-01'), (2, 3, 10, '2026-12-01')""");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 1, 2, 1, '2027-01-05', '14:00', 'PLANLANDI')""");
        jdbc.update("INSERT INTO player_match_stats (match_id, player_id, team_id, goals, assists, rating) VALUES (1, 1, 1, 1, 0, 7.5)");
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (1, 1, 0)");
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = 1");
    }

    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String aktifKayit(long oyuncu) {
        return jdbc.queryForList("SELECT team_id || '#' || jersey_number || '@' || joined_at FROM team_players WHERE player_id = ? AND left_at IS NULL",
                String.class, oyuncu).stream().findFirst().orElse("yok");
    }

    @Test
    @DisplayName("Liste: tüm oyuncular, takım ve forma; Oyuncular menüsü aktif")
    void liste() throws Exception {
        String h = html(get("/oyuncular"));
        assertThat(h).contains("3 oyuncu", "Ali Yilmaz", "Can Demir", "Takımı yok", "nav-link active");
    }

    @Test
    @DisplayName("Liste: Türkçe arama ve takım filtresi; seçimler formda korunur")
    void aramaVeFiltre() throws Exception {
        String h = html(get("/oyuncular").param("arama", "ışık"));
        assertThat(h).contains("1 oyuncu", "İsmail Işık", "value=\"ışık\"").doesNotContain("Ali Yilmaz");
        String f = html(get("/oyuncular").param("takim", "1"));
        assertThat(f).contains("1 oyuncu", "Ali Yilmaz").doesNotContain("Can Demir");
        assertThat(f.replaceAll("\\s+", " ")).containsPattern("value=\"1\" selected");
    }

    @Test
    @DisplayName("Detay: aktif takım, takım geçmişi, maç maç istatistik, sezon toplamı, sparkline yeri; transfer formu")
    void detay() throws Exception {
        String h = html(get("/oyuncular/1"));
        assertThat(h).contains("Ali Yilmaz", "Takım geçmişi", "aktif", "Takim A 1 - 0 Takim B", "7,5",
                "Futbol toplamı", "id=\"sparkline\"", "Transfer et", "Kadrodan çıkar")
                .doesNotContain("Kadroya ekle</h2>");
    }

    @Test
    @DisplayName("Detay: takımsız oyuncuda kadroya ekleme formu var, transfer yok; istatistiği yoksa açıklama")
    void takimsizDetay() throws Exception {
        String h = html(get("/oyuncular/2"));
        assertThat(h).contains("Şu an bir takımın kadrosunda değil.", "Kadroya ekle", "Henüz maç istatistiği yok.")
                .doesNotContain("id=\"transfer\"");
    }

    @Test
    @DisplayName("Ekleme ve düzenleme: aynı öğrenci no formda Türkçe hatayla döner, değerler korunur")
    void eklemeDuzenleme() throws Exception {
        mvc.perform(post("/oyuncular/yeni").with(csrf()).param("ad", "Ece").param("soyad", "Er").param("ogrenciNo", "S9"))
                .andExpect(redirectedUrl("/oyuncular/4"));
        String h = html(post("/oyuncular/yeni").with(csrf()).param("ad", "Ece").param("soyad", "Er").param("ogrenciNo", "S1"));
        assertThat(h).contains("Bu öğrenci numarasıyla kayıtlı bir oyuncu zaten var.", "value=\"Ece\"", "value=\"S1\"");
        assertThat(html(post("/oyuncular/2/duzenle").with(csrf()).param("ad", "Can").param("soyad", "Demir").param("ogrenciNo", "S1")))
                .contains("Bu öğrenci numarasıyla kayıtlı bir oyuncu zaten var.");
        assertThat(html(post("/oyuncular/yeni").with(csrf()).param("ad", "").param("soyad", "X"))).contains("Ad boş olamaz.");
    }

    @Test
    @DisplayName("Transfer: başarılı transfer detaya yönlenir; eski kayıt kapanır, yeni kayıt aynı gün başlar")
    void transfer() throws Exception {
        mvc.perform(post("/oyuncular/1/transfer").with(csrf()).param("takimId", "2").param("tarih", "2027-01-08").param("forma", "11"))
                .andExpect(redirectedUrl("/oyuncular/1"))
                .andExpect(flash().attribute("basari", containsString("Takim B kadrosunda (forma 11)")));
        assertThat(aktifKayit(1)).isEqualTo("2#11@2027-01-08");
        assertThat(jdbc.queryForObject("SELECT left_at::text FROM team_players WHERE player_id = 1 AND team_id = 1", String.class))
                .isEqualTo("2027-01-08");

        String takim = html(get("/takimlar/2"));
        assertThat(takim).contains("Ali Yilmaz", "İsmail Işık");
        assertThat(html(get("/takimlar/1"))).contains("Aktif kadroda oyuncu yok.", "08.01.2027");
    }

    @Test
    @DisplayName("Transfer hatası formda gösterilir ve girilen değerler korunur (dolu forma)")
    void transferHatasi() throws Exception {
        String h = html(post("/oyuncular/1/transfer").with(csrf()).param("takimId", "2").param("tarih", "2027-01-08").param("forma", "10"));
        assertThat(h).contains("10 numaralı forma Takim B takımında başka bir aktif oyuncuda.",
                "value=\"2027-01-08\"", "value=\"10\"");
        assertThat(h.replaceAll("\\s+", " ")).containsPattern("value=\"2\" selected");
        assertThat(aktifKayit(1)).isEqualTo("1#10@2026-12-01");
    }

    @Test
    @DisplayName("Transfer: sonraki istatistikle çelişen tarih maçı adıyla reddedilir; geçersiz tarih Türkçe hata")
    void transferIstatistikVeBicim() throws Exception {
        assertThat(html(post("/oyuncular/1/transfer").with(csrf()).param("takimId", "2").param("tarih", "2027-01-05").param("forma", "11")))
                .contains("05.01.2027 Takim A – Takim B");
        assertThat(html(post("/oyuncular/1/transfer").with(csrf()).param("takimId", "2").param("tarih", "abc").param("forma", "11")))
                .contains("Tarih geçersiz.");
        assertThat(html(post("/oyuncular/1/transfer").with(csrf()).param("takimId", "2").param("tarih", "2027-01-08").param("forma", "120")))
                .contains("Forma numarası 0 ile 99 arasında olmalı.");
    }

    @Test
    @DisplayName("Kadroya ekleme ve kadrodan çıkarma")
    void kadroIslemleri() throws Exception {
        mvc.perform(post("/oyuncular/2/kadroya-ekle").with(csrf()).param("takimId", "1").param("tarih", "2027-01-09").param("forma", "5"))
                .andExpect(redirectedUrl("/oyuncular/2"))
                .andExpect(flash().attribute("basari", "Oyuncu Takim A kadrosuna eklendi (forma 5)."));
        assertThat(aktifKayit(2)).isEqualTo("1#5@2027-01-09");

        assertThat(html(post("/oyuncular/2/kadrodan-cikar").with(csrf()).param("tarih", "2027-01-09")))
                .contains("katılış tarihinden (09.01.2027) sonra olmalı");
        mvc.perform(post("/oyuncular/2/kadrodan-cikar").with(csrf()).param("tarih", "2027-01-10"))
                .andExpect(redirectedUrl("/oyuncular/2"));
        assertThat(aktifKayit(2)).isEqualTo("yok");
    }

    @Test
    @DisplayName("Form grafiği: inline SVG sparkline, nokta ipucu (tarih · rakip · puan), ortalamalar; puansız oyuncuda açıklama")
    void sparkline() throws Exception {
        String h = html(get("/oyuncular/1"));
        assertThat(h).contains("<svg", "sl-sparkline-buyuk", "<title>05.01.2027 · Takim B · 7,5</title>", "<polyline",
                "7,50", "sezon ortalaması", "son 3 maç", "Trend için en az 4 puanlı maç gerekir");
        assertThat(html(get("/oyuncular/2"))).contains("Henüz puanı girilmiş maç yok.").doesNotContain("sl-sparkline-buyuk\" viewBox");
    }

    @Test
    @DisplayName("Olmayan oyuncu 404")
    void bulunamadi() throws Exception {
        mvc.perform(get("/oyuncular/99")).andExpect(status().isNotFound());
    }
}
