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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Takım ekranları (MockMvc, spor_ligi_test).
 *   Takım 1 "Takim A" (Hukuk): oyuncu 1 aktif #10, oyuncu 2 ayrıldı; Lig'de ONAYLANDI; Lig'de B ile oynanmış maç 2-1.
 *   Takım 2 "Takim B": Lig'de ONAYLANDI.  Takım 3 "Takim C": hiçbir bağımlılığı yok.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class TakimSayfaTest {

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
        jdbc.update("INSERT INTO teams (name, faculty_or_city) VALUES ('Takim A', 'Hukuk'), ('Takim B', NULL), ('Takim C', NULL)");
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Ali', 'Yilmaz', 'S1'), ('Can', 'Demir', 'S2')");
        jdbc.update("""
                INSERT INTO team_players (team_id, player_id, jersey_number, joined_at, left_at) VALUES
                    (1, 1, 10, '2026-12-01', NULL), (1, 2, 7, '2026-12-01', '2026-12-20')""");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 1, 2, 1, '2027-01-05', '14:00', 'PLANLANDI')""");
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (1, 2, 1)");
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = 1");
    }

    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("Liste: takımlar, fakülte, aktif oyuncu ve turnuva sayısı; Takımlar menüsü aktif")
    void liste() throws Exception {
        String h = html(get("/takimlar"));
        assertThat(h).contains("3 takım", "Takim A", "Hukuk", "nav-link active", "href=\"/takimlar/yeni\"");
        assertThat(h.replaceAll("\\s+", " ")).contains("Takim A</a>").containsPattern("Hukuk</td> <td class=\"sl-sayi\">1</td> <td class=\"sl-sayi\">1</td>");
    }

    @Test
    @DisplayName("Detay: aktif kadro forma ile, kadro geçmişi, turnuva başvuru durumu, son maç; silme pasif ve nedeni yazıyor")
    void detay() throws Exception {
        String h = html(get("/takimlar/1"));
        assertThat(h).contains("Aktif kadro", "Ali Yilmaz", "Kadro geçmişi", "Can Demir", "20.12.2026",
                "Lig", "Onaylandı", "vs Takim B", "2 - 1", "sl-form-G",
                "Takımın maçları, turnuva başvuruları ve kadro kayıtları olduğu için silinemez.");
        assertThat(h).contains("disabled").doesNotContain("action=\"/takimlar/1/sil\"");
    }

    @Test
    @DisplayName("Detay: bağımlılığı olmayan takımda silme formu var; boş tablolar açıklama gösterir")
    void bosDetay() throws Exception {
        String h = html(get("/takimlar/3"));
        assertThat(h).contains("action=\"/takimlar/3/sil\"", "Aktif kadroda oyuncu yok.", "Oynanmış maç yok.", "Hiçbir turnuvaya başvurmadı.");
    }

    @Test
    @DisplayName("Ekleme: geçerli form kaydedilir ve detaya yönlenir; aynı ad formda Türkçe hatayla döner (500 değil)")
    void ekleme() throws Exception {
        mvc.perform(post("/takimlar/yeni").with(csrf()).param("ad", "Takim D").param("fakulte", "Tip"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/takimlar/4"))
                .andExpect(flash().attribute("basari", org.hamcrest.Matchers.containsString("Takım eklendi: Takim D")));

        String h = html(post("/takimlar/yeni").with(csrf()).param("ad", "takim a").param("fakulte", "X"));
        assertThat(h).contains("Bu adla bir takım zaten var.", "value=\"takim a\"", "value=\"X\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Long.class)).isEqualTo(4L);
    }

    @Test
    @DisplayName("Ekleme: boş ad Bean Validation hatası verir")
    void bosAd() throws Exception {
        String h = html(post("/takimlar/yeni").with(csrf()).param("ad", " "));
        assertThat(h).contains("Takım adı boş olamaz.", "is-invalid");
    }

    @Test
    @DisplayName("Düzenleme: form mevcut değerlerle açılır, kaydedilir; başka takımın adı reddedilir")
    void duzenleme() throws Exception {
        assertThat(html(get("/takimlar/1/duzenle"))).contains("Takımı Düzenle", "value=\"Takim A\"", "value=\"Hukuk\"");
        mvc.perform(post("/takimlar/1/duzenle").with(csrf()).param("ad", "Takim A2").param("fakulte", ""))
                .andExpect(redirectedUrl("/takimlar/1"));
        assertThat(jdbc.queryForObject("SELECT name FROM teams WHERE id = 1", String.class)).isEqualTo("Takim A2");
        assertThat(html(post("/takimlar/1/duzenle").with(csrf()).param("ad", "Takim B"))).contains("Bu adla bir takım zaten var.");
    }

    @Test
    @DisplayName("Silme: bağımlılığı olan takım silinmez (flash hata), olmayan silinir")
    void silme() throws Exception {
        mvc.perform(post("/takimlar/2/sil").with(csrf()))
                .andExpect(redirectedUrl("/takimlar/2"))
                .andExpect(flash().attribute("hata", "Takımın maçları ve turnuva başvuruları olduğu için silinemez."));
        mvc.perform(post("/takimlar/3/sil").with(csrf()))
                .andExpect(redirectedUrl("/takimlar"))
                .andExpect(flash().attribute("basari", "Takım silindi: Takim C"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Long.class)).isEqualTo(2L);
    }

    @Test
    @DisplayName("Olmayan takım 404")
    void bulunamadi() throws Exception {
        mvc.perform(get("/takimlar/99")).andExpect(status().isNotFound());
    }
    @Test
    @DisplayName("Takım sayfası (ADMIN): takımsız oyuncu kadroya eklenir, aktif oyuncu bugünün tarihiyle çıkarılır")
    void kadroIslemleri() throws Exception {
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Deniz', 'Ak', 'S3')");
        String h = html(get("/takimlar/2"));
        assertThat(h).contains("id=\"kadroyaOyuncuEkle\"", "Deniz Ak (S3)", "action=\"/takimlar/2/kadroya-ekle\"", "id=\"yeniOyuncuBaglantisi\"")
                .contains("Ali Yilmaz — Takim A", "Başka takımdakiler (transfer edilir)");

        mvc.perform(post("/takimlar/2/kadroya-ekle").with(csrf()).param("oyuncuId", "3").param("forma", "5"))
                .andExpect(redirectedUrl("/takimlar/2"))
                .andExpect(flash().attribute("basari", "Deniz Ak kadroya eklendi (forma 5)."));
        assertThat(jdbc.queryForObject("SELECT team_id FROM team_players WHERE player_id = 3 AND left_at IS NULL", Long.class)).isEqualTo(2L);

        mvc.perform(post("/takimlar/2/kadroya-ekle").with(csrf()))
                .andExpect(flash().attribute("hata", "Eklenecek oyuncuyu seçin."));
        mvc.perform(post("/takimlar/2/kadroya-ekle").with(csrf()).param("oyuncuId", "3"))
                .andExpect(redirectedUrl("/takimlar/2")).andExpect(flash().attributeExists("hata"));

        // Başka takımdaki oyuncu seçilirse transfer edilir: eski kaydı bugün kapanır.
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Efe', 'Tas', 'S5')");
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (3, 4, 4, '2026-11-01')");
        mvc.perform(post("/takimlar/2/kadroya-ekle").with(csrf()).param("oyuncuId", "4").param("forma", "8"))
                .andExpect(redirectedUrl("/takimlar/2"))
                .andExpect(flash().attribute("basari", "Efe Tas transfer edildi ve kadroya eklendi (forma 8)."));
        assertThat(jdbc.queryForObject("SELECT team_id FROM team_players WHERE player_id = 4 AND left_at IS NULL", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_players WHERE player_id = 4 AND team_id = 3 AND left_at IS NOT NULL", Long.class)).isEqualTo(1L);

        assertThat(html(get("/takimlar/1"))).contains("action=\"/takimlar/1/kadrodan-cikar/1\"");
        mvc.perform(post("/takimlar/1/kadrodan-cikar/1").with(csrf()))
                .andExpect(redirectedUrl("/takimlar/1"))
                .andExpect(flash().attribute("basari", "Oyuncu kadrodan çıkarıldı; takım geçmişinde görünmeye devam eder."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_players WHERE player_id = 1 AND left_at IS NULL", Long.class)).isZero();
    }

    @Test
    @DisplayName("Takım sayfası: kadro düzenleme yalnızca yöneticiye görünür ve izinli")
    @WithMockUser(username = "hakem", roles = "REFEREE")
    void kadroIslemleriYetki() throws Exception {
        assertThat(html(get("/takimlar/1"))).doesNotContain("kadroyaOyuncuEkle", "kadrodan-cikar");
        assertThat(mvc.perform(post("/takimlar/1/kadrodan-cikar/1").with(csrf())).andReturn().getResponse().getStatus()).isEqualTo(403);
    }
    @Test
    @DisplayName("Yeni oyuncu formu: takım seçilirse oyuncu bugünden kadroya eklenir; kadro hatasında oyuncu da oluşmaz")
    void yeniOyuncuTakimla() throws Exception {
        assertThat(html(get("/takimlar/2"))).contains("id=\"kadroEkleDugmesi\"", "href=\"/oyuncular/yeni?takim=2\"");
        String form = html(get("/oyuncular/yeni?takim=2"));
        assertThat(form).contains("id=\"yeniOyuncuTakim\"").containsPattern("<option value=\"2\" selected=\"selected\">Takim B</option>");

        mvc.perform(post("/oyuncular/yeni").with(csrf()).param("ad", "Ece").param("soyad", "Kar").param("takimId", "2").param("forma", "11"))
                .andExpect(redirectedUrl("/takimlar/2"))
                .andExpect(flash().attribute("basari", "Oyuncu eklendi ve kadroya alındı: Ece Kar."));
        assertThat(jdbc.queryForObject("""
                SELECT tp.jersey_number FROM team_players tp JOIN players p ON p.id = tp.player_id
                WHERE p.first_name = 'Ece' AND tp.team_id = 2 AND tp.left_at IS NULL""", Integer.class)).isEqualTo(11);

        // Takim A'da 10 numara Ali'de: kadro kuralı geçmez, oyuncu da kaydedilmez.
        String hata = HtmlUtils.htmlUnescape(mvc.perform(post("/oyuncular/yeni").with(csrf())
                .param("ad", "Mert").param("soyad", "Su").param("takimId", "1").param("forma", "10"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(hata).contains("10 numaralı forma Takim A takımında başka bir aktif oyuncuda.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM players WHERE first_name = 'Mert'", Long.class)).isZero();

        mvc.perform(post("/oyuncular/yeni").with(csrf()).param("ad", "Oya").param("soyad", "Gul"))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_players tp JOIN players p ON p.id = tp.player_id WHERE p.first_name = 'Oya'", Long.class)).isZero();
    }
}
