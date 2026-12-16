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
 * Turnuva detayındaki başvuru bölümü (MockMvc, spor_ligi_test).
 * Takımlar A–D (id 1–4).
 *   "Acik Lig"   (maçsız, gelecekte): A ONAYLANDI (başvuru 1), B BEKLEMEDE (2), C REDDEDILDI + gerekçe (3).
 *   "Kapali Lig" (TASLAK maçı var):   A ONAYLANDI (4), D BEKLEMEDE (5).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class BasvuruSayfaTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long acik;
    private long kapali;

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
        jdbc.update("""
                INSERT INTO teams (name, faculty_or_city) VALUES
                    ('Takim A', 'Fak A'), ('Takim B', 'Fak B'), ('Takim C', 'Fak C'), ('Takim D', 'Fak D')""");
        acik = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Acik Lig', 'VOLEYBOL', CURRENT_DATE + 10, CURRENT_DATE + 40) RETURNING id""", Long.class);
        kapali = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Kapali Lig', 'FUTBOL', CURRENT_DATE - 10, CURRENT_DATE + 40) RETURNING id""", Long.class);
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status, applied_at, reviewed_at, review_note) VALUES
                    (?, 1, 'ONAYLANDI',  '2026-11-01 10:00', '2026-11-05 10:00', NULL),
                    (?, 2, 'BEKLEMEDE',  '2026-11-02 10:00', NULL, NULL),
                    (?, 3, 'REDDEDILDI', '2026-11-03 10:00', '2026-11-06 10:00', 'Kadro eksik'),
                    (?, 1, 'ONAYLANDI',  '2026-11-01 10:00', '2026-11-05 10:00', NULL),
                    (?, 4, 'BEKLEMEDE',  '2026-11-04 10:00', NULL, NULL)""",
                acik, acik, acik, kapali, kapali);
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, 1, 4, 'TASLAK')",
                kapali);
    }

    private String html(String url, Object... degiskenler) throws Exception {
        return mvc.perform(get(url, degiskenler)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String durum(long basvuruId) {
        return jdbc.queryForObject("SELECT status FROM tournament_teams WHERE id = ?", String.class, basvuruId);
    }

    @Test
    @DisplayName("Liste: takım, fakülte, tarih, durum rozeti, karar ve gerekçe; filtrede durum başına sayılar")
    void liste() throws Exception {
        String html = html("/turnuvalar/{id}", acik);
        assertThat(html).contains("Takim A", "Takim B", "Takim C", "Fak B", "02.11.2026",
                "sl-basvuru-onaylandi", "sl-basvuru-beklemede", "sl-basvuru-reddedildi",
                "Gerekçe: Kadro eksik", "Karar: 06.11.2026 10:00");
        assertThat(html).containsPattern("Tümü <span>3</span>")
                .containsPattern("Beklemede <span>1</span>")
                .containsPattern("Onaylandı <span>1</span>")
                .containsPattern("Reddedildi <span>1</span>");
        // İşlemler duruma göre: B için Onayla, C için Yeniden değerlendir, A ve B için Reddet
        assertThat(html).contains("/basvurular/2/onayla", "/basvurular/3/yeniden-degerlendir",
                "/basvurular/1/reddet", "/basvurular/2/reddet");
        assertThat(html).doesNotContain("/basvurular/1/onayla", "/basvurular/3/onayla", "/basvurular/3/reddet");
    }

    @Test
    @DisplayName("Filtre: yalnızca seçili durum listelenir; tanınmayan değer Tümü sayılır")
    void filtre() throws Exception {
        String bekleyen = html("/turnuvalar/{id}?durum=BEKLEMEDE", acik);
        assertThat(bekleyen).contains("Takim B").doesNotContain("Takim A", "Takim C");
        assertThat(bekleyen).containsPattern("<a[^>]*class=\"active\"[^>]*>Beklemede");

        assertThat(html("/turnuvalar/{id}?durum=REDDEDILDI", acik)).contains("Takim C").doesNotContain("Takim B");
        assertThat(html("/turnuvalar/{id}?durum=xyz", acik)).contains("Takim A", "Takim B", "Takim C");
    }

    @Test
    @DisplayName("Başvuru formu: açılır listede yalnızca başvurmamış takım (D) var")
    void basvuruFormu() throws Exception {
        String html = html("/turnuvalar/{id}", acik);
        assertThat(html).contains("Takım başvurusu ekle", "<option value=\"4\">Takim D (Fak D)</option>");
        assertThat(html).doesNotContain("<option value=\"1\">", "<option value=\"2\">", "<option value=\"3\">");
    }

    @Test
    @DisplayName("Başvuru ekleme: BEKLEMEDE kaydedilir, flash mesajı ve filtreyle geri dönüş")
    void basvuruEkle() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/basvurular", acik).with(csrf()).param("takimId", "4").param("durum", "BEKLEMEDE"))
                .andExpect(redirectedUrl("/turnuvalar/" + acik + "?durum=BEKLEMEDE#basvurular"))
                .andExpect(flash().attribute("basari", "Takim D başvurusu alındı (beklemede)."));
        assertThat(jdbc.queryForObject("SELECT status FROM tournament_teams WHERE tournament_id = ? AND team_id = 4",
                String.class, acik)).isEqualTo("BEKLEMEDE");
    }

    @Test
    @DisplayName("Aynı takımın ikinci başvurusu Türkçe hata mesajıyla geri döner; 500 açılmaz")
    void ikinciBasvuru() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/basvurular", acik).with(csrf()).param("takimId", "1"))
                .andExpect(redirectedUrl("/turnuvalar/" + acik + "#basvurular"))
                .andExpect(flash().attribute("hata", "Bu takım bu turnuvaya zaten başvurmuş."));
        mvc.perform(post("/turnuvalar/{id}/basvurular", acik).with(csrf()))
                .andExpect(flash().attribute("hata", "Başvuru için bir takım seçin."));
    }

    @Test
    @DisplayName("Onay, gerekçeli ret ve yeniden değerlendirme butonları durumu değiştirir")
    void kararlar() throws Exception {
        mvc.perform(post("/turnuvalar/{id}/basvurular/2/onayla", acik).with(csrf()))
                .andExpect(flash().attribute("basari", "Takim B başvurusu onaylandı."));
        assertThat(durum(2)).isEqualTo("ONAYLANDI");

        mvc.perform(post("/turnuvalar/{id}/basvurular/1/reddet", acik).with(csrf()).param("gerekce", "Forma uyumsuz"))
                .andExpect(flash().attribute("basari", "Takim A başvurusu reddedildi."));
        assertThat(durum(1)).isEqualTo("REDDEDILDI");
        assertThat(jdbc.queryForObject("SELECT review_note FROM tournament_teams WHERE id = 1", String.class))
                .isEqualTo("Forma uyumsuz");

        mvc.perform(post("/turnuvalar/{id}/basvurular/3/yeniden-degerlendir", acik).with(csrf()))
                .andExpect(flash().attribute("basari", "Takim C başvurusu yeniden değerlendirmeye alındı (beklemede)."));
        assertThat(durum(3)).isEqualTo("BEKLEMEDE");

        mvc.perform(post("/turnuvalar/{id}/basvurular/3/reddet", acik).with(csrf()).param("gerekce", "x".repeat(501)))
                .andExpect(flash().attribute("hata", "Gerekçe en fazla 500 karakter olabilir."));
    }

    @Test
    @DisplayName("Onaylanan takım puan tablosunda görünür")
    void onaySonrasiPuanTablosu() throws Exception {
        assertThat(html("/turnuva/{id}/puan-durumu", acik)).doesNotContain("Takim B");
        mvc.perform(post("/turnuvalar/{id}/basvurular/2/onayla", acik).with(csrf()));
        assertThat(html("/turnuva/{id}/puan-durumu", acik)).contains("Takim B");
        assertThat(html("/turnuvalar/{id}", acik)).containsPattern("Onaylandı <span>2</span>");
    }

    @Test
    @DisplayName("Fikstür oluşmuş turnuvada başvurular kapalı: mesaj gösterilir, form ve butonlar yok, POST reddedilir")
    void kapaliBasvurular() throws Exception {
        String html = html("/turnuvalar/{id}", kapali);
        assertThat(html).contains("Fikstür oluşturulduğu için başvurular kapandı.", "Takim D");
        assertThat(html).doesNotContain("name=\"takimId\"", "/onayla", "/reddet", "/yeniden-degerlendir");

        mvc.perform(post("/turnuvalar/{id}/basvurular/5/onayla", kapali).with(csrf()))
                .andExpect(flash().attribute("hata", "Fikstür oluşturulduğu için başvurular kapandı."));
        mvc.perform(post("/turnuvalar/{id}/basvurular", kapali).with(csrf()).param("takimId", "2"))
                .andExpect(flash().attribute("hata", "Fikstür oluşturulduğu için başvurular kapandı."));
        assertThat(durum(5)).isEqualTo("BEKLEMEDE");
    }

    @Test
    @DisplayName("Tamamlanmış turnuvada yeni başvuru formu yerine neden gösterilir")
    void tamamlanmisTurnuva() throws Exception {
        long eski = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES ('Eski Lig', 'FUTBOL', CURRENT_DATE - 60, CURRENT_DATE - 1) RETURNING id""", Long.class);
        String html = html("/turnuvalar/{id}", eski);
        assertThat(html).contains("Turnuva tamamlandığı için başvuru yapılamaz.").doesNotContain("name=\"takimId\"");
    }
}
