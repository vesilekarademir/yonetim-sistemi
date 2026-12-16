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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fikstür ekranları (MockMvc, spor_ligi_test). Takımlar A–D (id 1–4), saha 1.
 *   "Uclu Lig" (bugünü kapsar): A, B, C ONAYLANDI; D BEKLEMEDE.
 *   "Tek Lig"  (gelecekte):     yalnızca A ONAYLANDI.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class FiksturSayfaTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long uclu;
    private long tek;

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
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B'), ('Takim C'), ('Takim D')");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL'), (1, 'BASKETBOL'), (1, 'VOLEYBOL')");
        uclu = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Uclu Lig', 'VOLEYBOL', CURRENT_DATE - 5, CURRENT_DATE + 40) RETURNING id""", Long.class);
        tek = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Tek Lig', 'FUTBOL', CURRENT_DATE + 10, CURRENT_DATE + 40) RETURNING id""", Long.class);
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES
                    (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI'), (?, 3, 'ONAYLANDI'), (?, 4, 'BEKLEMEDE'),
                    (?, 1, 'ONAYLANDI')""", uclu, uclu, uclu, uclu, tek);
    }

    private String html(String url, Object... degiskenler) throws Exception {
        return mvc.perform(get(url, degiskenler)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private long macSayisi() {
        return jdbc.queryForObject("SELECT count(*) FROM matches", Long.class);
    }

    private void ciftDevreOlustur() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("devre", "CIFT").param("onay", "true"))
                .andExpect(redirectedUrl("/turnuva/" + uclu + "/fikstur"));
    }

    @Test
    @DisplayName("Detay: devre seçimi, önizleme sayıları, bay notu, başvuru uyarısı ve onay kutusu")
    void detayBolumu() throws Exception {
        String html = html("/turnuvalar/{id}", uclu);
        assertThat(html).contains("id=\"fikstur\"", "3 tur · 3 maç", "6 tur · 6 maç",
                "her turda bir takım bay geçer", "Fikstür oluşturulduğunda başvurular kapanır.",
                "1 bekleyen başvuru değerlendirilmeden kalacak.", "Başvuruların kapanacağını anladım",
                "Takım sırasını karıştır", "name=\"onay\"", "Fikstür oluştur",
                "action=\"/turnuvalar/" + uclu + "/fikstur\"");
        assertThat(html).doesNotContain("Fikstürü sil ve yeniden oluştur");
    }

    @Test
    @DisplayName("2'den az onaylı takım: neden gösterilir, form yok; POST Türkçe hatayla döner")
    void azTakim() throws Exception {
        String html = html("/turnuvalar/{id}", tek);
        assertThat(html).contains("Fikstür için en az 2 onaylı takım gerekir.").doesNotContain("name=\"onay\"");
        mvc.perform(post("/turnuvalar/{id}/fikstur", tek).with(csrf()).param("onay", "true"))
                .andExpect(redirectedUrl("/turnuvalar/" + tek + "#fikstur"))
                .andExpect(flash().attribute("hata", "Fikstür için en az 2 onaylı takım gerekir."));
    }

    @Test
    @DisplayName("Onay kutusu işaretlenmeden gönderim reddedilir; maç oluşmaz")
    void onaysiz() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("devre", "CIFT"))
                .andExpect(redirectedUrl("/turnuvalar/" + uclu + "#fikstur"))
                .andExpect(flash().attribute("hata", FiksturController.ONAY_MESAJ));
        assertThat(macSayisi()).isZero();
    }

    @Test
    @DisplayName("Oluşturma: flash mesajı, fikstür sayfasına yönlendirme; 6 TASLAK maç")
    void olustur() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("devre", "CIFT").param("onay", "true"))
                .andExpect(redirectedUrl("/turnuva/" + uclu + "/fikstur"))
                .andExpect(flash().attribute("basari",
                        "Fikstür oluşturuldu (çift devre): 6 tur, 6 maç. Her turda bir takım bay geçer."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM matches WHERE status = 'TASLAK'", Long.class)).isEqualTo(6);
    }

    @Test
    @DisplayName("Fikstür sayfası: tur kartları, bay satırı, taslak rozeti; navbar'da Fikstür aktif")
    void fiksturSayfasi() throws Exception {
        ciftDevreOlustur();
        String html = html("/turnuva/{id}/fikstur", uclu);
        assertThat(html).contains("Tur 1", "Tur 6", "6 tur · 6 maç", "Bay: ", "sl-mac-taslak", "Taslak",
                "Uclu Lig", "/turnuva/" + uclu + "/puan-durumu");
        assertThat(html.split("class=\"sl-bay\"", -1)).as("her turda bir bay satırı").hasSize(7);
        assertThat(html).containsPattern("href=\"/fikstur\"[^>]*class=\"nav-link active\"|class=\"nav-link active\"[^>]*href=\"/fikstur\"");
    }

    @Test
    @DisplayName("Durum rozetleri ve skor: planlandı, oynandı (skorlu), iptal")
    void durumRozetleri() throws Exception {
        ciftDevreOlustur();
        jdbc.update("""
                UPDATE matches SET status = 'OYNANDI', venue_id = 1, match_date = CURRENT_DATE - 1, match_time = '14:00'
                 WHERE round_no = 1""");
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) SELECT id, 3, 1 FROM matches WHERE round_no = 1");
        jdbc.update("""
                UPDATE matches SET status = 'PLANLANDI', venue_id = 1, match_date = CURRENT_DATE + 3, match_time = '16:30'
                 WHERE round_no = 2""");
        jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE round_no = 3");
        String html = html("/turnuva/{id}/fikstur", uclu);
        assertThat(html).contains("sl-mac-oynandi", "Oynandı", "3 - 1", "sl-mac-planlandi", "Planlandı",
                "16:30", "Saha 1", "sl-mac-iptal", "İptal", "sl-tur-mac-iptal");
    }

    @Test
    @DisplayName("Fikstür sonrası detay: başvurular kapandı, yeniden oluşturma seçeneği; yeniden oluşturma çalışır")
    void yenidenOlustur() throws Exception {
        ciftDevreOlustur();
        String html = html("/turnuvalar/{id}", uclu);
        assertThat(html).contains("Fikstür oluşturulduğu için başvurular kapandı.", "Fikstürü sil ve yeniden oluştur",
                "Mevcut maçların silineceğini anladım", "Fikstürü gör", "name=\"yeniden\" value=\"true\"");
        assertThat(html).doesNotContain("Fikstür oluşturulduğunda başvurular kapanır.");

        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("devre", "TEK").param("karistir", "true")
                        .param("yeniden", "true").param("onay", "true"))
                .andExpect(redirectedUrl("/turnuva/" + uclu + "/fikstur"))
                .andExpect(flash().attribute("basari",
                        "Fikstür oluşturuldu (tek devre): 3 tur, 3 maç. Her turda bir takım bay geçer. Önceki 6 maç silindi."));
        assertThat(macSayisi()).isEqualTo(3);

        // yeniden=false iken ikinci üretim reddedilir
        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("onay", "true"))
                .andExpect(flash().attribute("hata", "Bu turnuvanın fikstürü zaten var."));
    }

    @Test
    @DisplayName("Planlanmış maç varsa yeniden oluşturma kapalı: form yok, POST reddedilir")
    void kilitli() throws Exception {
        ciftDevreOlustur();
        jdbc.update("""
                UPDATE matches SET status = 'PLANLANDI', venue_id = 1, match_date = CURRENT_DATE + 3, match_time = '16:30'
                 WHERE id = (SELECT min(id) FROM matches)""");
        String html = html("/turnuvalar/{id}", uclu);
        assertThat(html).contains("Planlanmış veya oynanmış maç olduğu için fikstür yeniden oluşturulamaz.")
                .doesNotContain("name=\"onay\"");
        mvc.perform(post("/turnuvalar/{id}/fikstur", uclu).with(csrf()).param("yeniden", "true").param("onay", "true"))
                .andExpect(flash().attribute("hata", "Planlanmış veya oynanmış maç olduğu için fikstür yeniden oluşturulamaz."));
        assertThat(macSayisi()).isEqualTo(6);
    }

    @Test
    @DisplayName("/fikstur varsayılan turnuvaya yönlendirir; fikstürsüz turnuvada boş durum; olmayan turnuva 404")
    void yonlendirmeVeBosDurum() throws Exception {
        mvc.perform(get("/fikstur")).andExpect(redirectedUrl("/turnuva/" + uclu + "/fikstur"));
        assertThat(html("/turnuva/{id}/fikstur", tek)).contains("Bu turnuvanın fikstürü henüz oluşturulmadı.",
                "/turnuvalar/" + tek + "#fikstur");
        mvc.perform(get("/turnuva/{id}/fikstur", 9999)).andExpect(status().isNotFound());
        mvc.perform(post("/turnuvalar/{id}/fikstur", 9999).with(csrf()).param("onay", "true")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Hiç turnuva yoksa /fikstur boş durum gösterir")
    void turnuvaYok() throws Exception {
        jdbc.update("DELETE FROM tournament_teams");
        jdbc.update("DELETE FROM tournaments");
        assertThat(html("/fikstur")).contains("Gösterilecek turnuva yok.");
    }
}
