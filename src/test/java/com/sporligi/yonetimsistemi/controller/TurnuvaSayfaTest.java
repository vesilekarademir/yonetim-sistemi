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
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Turnuva ekranları (MockMvc, spor_ligi_test).
 * Veri: "Dolu Lig" (2 ONAYLANDI takım, 1 OYNANDI maç) ve "Bos Kupa" (takımsız, maçsız).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class TurnuvaSayfaTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long dolu;
    private long bos;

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
        dolu = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Dolu Lig', 'FUTBOL', CURRENT_DATE - 30, CURRENT_DATE + 30) RETURNING id""", Long.class);
        bos = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Bos Kupa', 'BASKETBOL', CURRENT_DATE + 60, CURRENT_DATE + 90) RETURNING id""", Long.class);
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, 1, 'ONAYLANDI'), (?, 2, 'ONAYLANDI')",
                dolu, dolu);
        long mac = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (?, 1, 1, 2, 1, CURRENT_DATE - 1, '14:00', 'OYNANDI') RETURNING id""", Long.class, dolu);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, 1, 0)", mac);
    }

    private long turnuvaSayisi() {
        return jdbc.queryForObject("SELECT count(*) FROM tournaments", Long.class);
    }

    private String html(String url, Object... degiskenler) throws Exception {
        return mvc.perform(get(url, degiskenler)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    // ------------------------------------------------------------------ liste

    @Test
    @DisplayName("Liste: kartlarda ad, spor, durum ve sayılar; takımsız turnuva da görünür; navbar'da Turnuvalar aktif")
    void liste() throws Exception {
        String html = html("/turnuvalar");
        assertThat(html).contains("Dolu Lig", "Bos Kupa", "⚽ Futbol", "🏀 Basketbol",
                "Devam ediyor", "Yaklaşan", "1 / 1", "0 / 0", "sl-turnuva-kart", "/turnuvalar/yeni");
        assertThat(html).containsPattern("<a[^>]*class=\"nav-link active\"[^>]*href=\"/turnuvalar\"");
        assertThat(html.indexOf("Dolu Lig")).as("devam eden, yaklaşandan önce").isLessThan(html.indexOf("Bos Kupa"));
    }

    // ------------------------------------------------------------------ oluşturma

    @Test
    @DisplayName("Geçerli form kaydedilir, detay sayfasına yönlenir ve flash mesajı taşır")
    void olustur() throws Exception {
        mvc.perform(post("/turnuvalar/yeni").with(csrf()).param("ad", "Yeni Lig").param("sporTuru", "VOLEYBOL")
                        .param("baslangic", "2027-03-01").param("bitis", "2027-03-31"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/turnuvalar/*"))
                .andExpect(flash().attribute("basari", "Turnuva oluşturuldu: Yeni Lig"));
        assertThat(jdbc.queryForObject("SELECT sport_type FROM tournaments WHERE name = 'Yeni Lig'", String.class))
                .isEqualTo("VOLEYBOL");
    }

    @Test
    @DisplayName("Form doğrulaması: boş ad, seçilmemiş spor, eksik tarihler Türkçe hata verir ve kayıt oluşmaz")
    void bosAlanlar() throws Exception {
        long once = turnuvaSayisi();
        mvc.perform(post("/turnuvalar/yeni").with(csrf()).param("ad", "  ").param("sporTuru", "")
                        .param("baslangic", "").param("bitis", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Turnuva adı boş olamaz."),
                        containsString("Spor türü seçilmelidir."),
                        containsString("Başlangıç tarihi gerekli."),
                        containsString("Bitiş tarihi gerekli."),
                        containsString("is-invalid"))));
        assertThat(turnuvaSayisi()).isEqualTo(once);
    }

    @Test
    @DisplayName("Form doğrulaması: bitiş başlangıçtan önceyse Türkçe hata ve kayıt yok")
    void tersTarih() throws Exception {
        long once = turnuvaSayisi();
        mvc.perform(post("/turnuvalar/yeni").with(csrf()).param("ad", "Ters").param("sporTuru", "FUTBOL")
                        .param("baslangic", "2027-05-01").param("bitis", "2027-04-01"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitiş tarihi başlangıç tarihinden önce olamaz.")));
        assertThat(turnuvaSayisi()).isEqualTo(once);
    }

    @Test
    @DisplayName("Form doğrulaması: listede olmayan spor türü reddedilir")
    void gecersizSpor() throws Exception {
        mvc.perform(post("/turnuvalar/yeni").with(csrf()).param("ad", "Tenis").param("sporTuru", "TENIS")
                        .param("baslangic", "2027-05-01").param("bitis", "2027-05-31"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spor türü seçilmelidir.")));
    }

    @Test
    @DisplayName("Aynı adlı turnuva formun üstünde Türkçe mesajla gösterilir; 500 açılmaz")
    void ayniAd() throws Exception {
        long once = turnuvaSayisi();
        mvc.perform(post("/turnuvalar/yeni").with(csrf()).param("ad", "dolu lig").param("sporTuru", "FUTBOL")
                        .param("baslangic", "2027-05-01").param("bitis", "2027-05-31"))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("sl-flash-hata"),
                        containsString("Bu adla bir turnuva zaten var."),
                        containsString("value=\"dolu lig\""))));
        assertThat(turnuvaSayisi()).isEqualTo(once);
    }

    // ------------------------------------------------------------------ detay

    @Test
    @DisplayName("Detay: bilgiler, puan tablosu bağlantısı, kapalı başvurular, maç özeti; silme pasif ve nedeni yazılı")
    void detayDolu() throws Exception {
        String html = html("/turnuvalar/{id}", dolu);
        assertThat(html).contains("Dolu Lig", "/turnuva/" + dolu + "/puan-durumu", "Fikstür oluşturulduğu için başvurular kapandı.",
                "Maç Özeti", "1 / 1", "Turnuvanın maçları ve başvuruları olduğu için silinemez.");
        assertThat(html).containsPattern("<button[^>]*disabled[^>]*>\\s*<i class=\"bi bi-trash\"></i> Sil");
        assertThat(html).doesNotContain("/turnuvalar/" + dolu + "/sil");
    }

    @Test
    @DisplayName("Detay: maçsız ve başvurusuz turnuvada silme butonu etkin")
    void detayBos() throws Exception {
        String html = html("/turnuvalar/{id}", bos);
        assertThat(html).contains("Bos Kupa", "action=\"/turnuvalar/" + bos + "/sil\"", "Bu turnuvada henüz maç yok.",
                "Bu turnuvaya henüz başvuru yok.", "Başvuru ekle");
        assertThat(html).doesNotContain("silinemez");
    }

    @Test
    @DisplayName("Olmayan turnuvanın detayı ve düzenleme sayfası 404 döner")
    void olmayanTurnuva() throws Exception {
        mvc.perform(get("/turnuvalar/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/turnuvalar/999999/duzenle")).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ düzenleme

    @Test
    @DisplayName("Düzenleme: maçı olan turnuvada spor türü alanı kilitli; ad ve tarih güncellenir")
    void duzenle() throws Exception {
        String html = html("/turnuvalar/{id}/duzenle", dolu);
        assertThat(html).contains("Turnuvayı Düzenle", "value=\"Dolu Lig\"", "sporTuruKilitli",
                "spor türü değiştirilemez");
        assertThat(html).containsPattern("<select id=\"sporTuruKilitli\"[^>]*disabled");

        mvc.perform(post("/turnuvalar/{id}/duzenle", dolu).with(csrf()).param("ad", "Dolu Lig 2").param("sporTuru", "FUTBOL")
                        .param("baslangic", "2026-01-01").param("bitis", "2030-12-31"))
                .andExpect(redirectedUrl("/turnuvalar/" + dolu))
                .andExpect(flash().attribute("basari", "Turnuva güncellendi: Dolu Lig 2"));
        assertThat(jdbc.queryForObject("SELECT name FROM tournaments WHERE id = ?", String.class, dolu)).isEqualTo("Dolu Lig 2");
    }

    @Test
    @DisplayName("Kilitli spor türü istek elle değiştirilerek gönderilse de servis reddeder")
    void kilitliSporDegistirilemez() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/duzenle", dolu).with(csrf()).param("ad", "Dolu Lig").param("sporTuru", "VOLEYBOL")
                        .param("baslangic", "2026-01-01").param("bitis", "2030-12-31"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Turnuvanın maçı olduğu için spor türü değiştirilemez.")));
        assertThat(jdbc.queryForObject("SELECT sport_type FROM tournaments WHERE id = ?", String.class, dolu)).isEqualTo("FUTBOL");
    }

    @Test
    @DisplayName("Maçsız turnuvanın düzenleme formunda spor türü seçilebilir")
    void maciYoksaSporSecilebilir() throws Exception {
        mvc.perform(get("/turnuvalar/{id}/duzenle", bos))
                .andExpect(content().string(allOf(
                        not(containsString("sporTuruKilitli")),
                        matchesPattern("(?s).*<select[^>]*name=\"sporTuru\".*"))));
    }

    // ------------------------------------------------------------------ silme

    @Test
    @DisplayName("Silme: boş turnuva silinir ve listeye dönülür; dolu turnuva silinmez ve detayda hata gösterilir")
    void silme() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/sil", bos).with(csrf()))
                .andExpect(redirectedUrl("/turnuvalar"))
                .andExpect(flash().attribute("basari", "Turnuva silindi: Bos Kupa"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournaments WHERE id = ?", Long.class, bos)).isZero();

        mvc.perform(post("/turnuvalar/{id}/sil", dolu).with(csrf()))
                .andExpect(redirectedUrl("/turnuvalar/" + dolu))
                .andExpect(flash().attribute("hata", "Turnuvanın maçları ve başvuruları olduğu için silinemez."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournaments WHERE id = ?", Long.class, dolu)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ puan durumu bağlantısı

    @Test
    @DisplayName("Puan durumu sayfasındaki turnuva başlığı detay sayfasına bağlanır")
    void puanDurumuBasligiDetayaBaglanir() throws Exception {
        assertThat(html("/turnuva/{id}/puan-durumu", dolu))
                .containsPattern("<a class=\"sl-baslik-link\" href=\"/turnuvalar/" + dolu + "\"");
    }
}
