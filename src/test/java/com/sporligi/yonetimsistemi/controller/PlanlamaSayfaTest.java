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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Planlama ekranları (MockMvc, spor_ligi_test). Takımlar A–D (1–4).
 *   Saha 1: futbol; Saha 2: yalnızca basketbol (futbol turnuvasında listelenmez, SL007).
 *   LIG  "Lig"  FUTBOL 01.01.2027 – 31.01.2027, A–D onaylı; tek devre fikstür: maç 1–2 tur 1, 3–4 tur 2, 5–6 tur 3.
 *   KUPA "Kupa" FUTBOL, A–B onaylı, maçsız.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "test-admin", roles = "ADMIN")
class PlanlamaSayfaTest {

    private static final long LIG = 1, KUPA = 2;

    // DbErrorTranslator mesajları (paket dışından görünmez; ekranda aynen görünmeli)
    private static final String SAHA_DOLU = "Saha bu tarih ve saatte dolu.";
    private static final String SL001 = "Takımlardan biri bu turnuvada aynı gün başka bir maça çıkıyor.";
    private static final String SL006 = "Takımlardan biri bu turda zaten başka bir maça çıkıyor.";
    private static final String SL007 = "Seçilen saha bu turnuvanın spor türüne uygun değil.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void veri() throws Exception {
        String db = jdbc.queryForObject("SELECT current_database()", String.class);
        if (db == null || !db.endsWith("_test")) {
            throw new IllegalStateException("TRUNCATE yalnızca '_test' veritabanında yapılır; bağlı veritabanı: " + db);
        }
        jdbc.execute("""
                TRUNCATE player_match_stats, match_results, matches, tournament_teams, team_players,
                         tournaments, venues, players, teams, users
                    RESTART IDENTITY CASCADE""");
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B'), ('Takim C'), ('Takim D')");
        jdbc.update("INSERT INTO venues (name, capacity) VALUES ('Saha 1', 100), ('Saha 2', 100)");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL'), (2, 'BASKETBOL')");
        jdbc.update("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES
                    ('Lig',  'FUTBOL', '2027-01-01', '2027-01-31'),
                    ('Kupa', 'FUTBOL', '2027-01-01', '2027-01-31')""");
        jdbc.update("""
                INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES
                    (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI'), (1, 3, 'ONAYLANDI'), (1, 4, 'ONAYLANDI'),
                    (2, 1, 'ONAYLANDI'), (2, 2, 'ONAYLANDI')""");
        mvc.perform(post("/turnuvalar/{id}/fikstur", LIG).with(csrf()).param("devre", "TEK").param("onay", "true"))
                .andExpect(redirectedUrl("/turnuva/" + LIG + "/fikstur"));
    }

    /** Sayfa metni, HTML kaçışları çözülmüş (ör. &#39; → '). */
    private String html(MockHttpServletRequestBuilder istek) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(istek).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String durum(long mac) {
        return jdbc.queryForObject("SELECT status FROM matches WHERE id = ?", String.class, mac);
    }

    private long sayi(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private MockHttpServletRequestBuilder planla(long mac, String saha, String tarih, String saat) {
        MockHttpServletRequestBuilder b = post("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, mac).with(csrf());
        if (saha != null) b.param("sahaId", saha);
        if (tarih != null) b.param("tarih", tarih);
        if (saat != null) b.param("saat", saat);
        return b;
    }

    private void planlaBasarili(long mac, String tarih, String saat) throws Exception {
        int tur = jdbc.queryForObject("SELECT round_no FROM matches WHERE id = ?", Integer.class, mac);
        mvc.perform(planla(mac, "1", tarih, saat))
                .andExpect(redirectedUrl("/turnuva/" + LIG + "/fikstur?tur=" + tur + "#mac-" + mac));
    }

    // ------------------------------------------------------------------ fikstür sayfası

    @Test
    @DisplayName("Fikstür: ilerleme (native SQL), Otomatik planla, tur tarihleri ve maç işlemleri")
    void fiksturSayfasi() throws Exception {
        String s = html(get("/turnuva/{id}/fikstur", LIG));
        assertThat(s).contains("6 maçtan 0'ı planlandı", "Otomatik planla", "Tarih atanmadı",
                "/turnuva/1/fikstur/mac/1/planla", "/turnuva/1/fikstur/mac/1/iptal", "İptal et");

        planlaBasarili(1, "2027-01-09", "14:00");
        planlaBasarili(2, "2027-01-10", "16:00");
        s = html(get("/turnuva/{id}/fikstur", LIG));
        assertThat(s).contains("6 maçtan 2'si planlandı", "09.01.2027 – 10.01.2027", "Değiştir", "(%33)");
    }

    @Test
    @DisplayName("Filtreler: tur ve durum (sayılarla); geçersiz durum filtresiz sayılır; boş sonuç mesajı")
    void filtreler() throws Exception {
        planlaBasarili(3, "2027-01-09", "14:00");                           // tur 2
        String tur2 = html(get("/turnuva/{id}/fikstur", LIG).param("tur", "2"));
        assertThat(tur2).contains("id=\"tur-2\"").doesNotContain("id=\"tur-1\"", "id=\"tur-3\"");
        assertThat(tur2).containsPattern("Tümü\\s*<span>2</span>").containsPattern("Taslak\\s*<span>1</span>")
                .containsPattern("Planlandı\\s*<span>1</span>").containsPattern("İptal\\s*<span>0</span>");

        String planli = html(get("/turnuva/{id}/fikstur", LIG).param("durum", "PLANLANDI"));
        assertThat(planli).contains("id=\"mac-3\"").doesNotContain("id=\"mac-1\"");
        assertThat(planli).as("durum filtresinde bay satırı yok").doesNotContain("Bay:");

        String bos = html(get("/turnuva/{id}/fikstur", LIG).param("tur", "1").param("durum", "OYNANDI"));
        assertThat(bos).contains("Bu filtreye uyan maç yok.");

        String gecersiz = html(get("/turnuva/{id}/fikstur", LIG).param("durum", "XYZ"));
        assertThat(gecersiz).contains("id=\"tur-1\"", "id=\"tur-3\"");
    }

    // ------------------------------------------------------------------ tek maç planlama

    @Test
    @DisplayName("Planlama formu: yalnızca spora uygun sahalar; kayıt sonrası flash ve PLANLANDI")
    void planlaFormuVeKayit() throws Exception {
        String form = html(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 1));
        assertThat(form).contains("Maç Planla", "Saha 1", "Dolu saatleri göster").doesNotContain("Saha 2");

        mvc.perform(planla(1, "1", "2027-01-09", "14:00"))
                .andExpect(redirectedUrl("/turnuva/1/fikstur?tur=1#mac-1"))
                .andExpect(flash().attribute("basari", containsString("Maç planlandı:")))
                .andExpect(flash().attribute("basari", containsString("09.01.2027 14:00, Saha 1.")));
        assertThat(durum(1)).isEqualTo("PLANLANDI");
    }

    @Test
    @DisplayName("Kural ihlalleri formun üstünde Türkçe; girilen değerler korunur; 500 yok, maç TASLAK kalır")
    void hatalar() throws Exception {
        planlaBasarili(1, "2027-01-09", "14:00");                           // tur 1, Saha 1, 09.01 14:00

        // Saha slotu: maç 2 (tur 1, diğer iki takım) aynı slota
        String slot = html(planla(2, "1", "2027-01-09", "14:00"));
        assertThat(slot).contains(SAHA_DOLU, "value=\"2027-01-09\"", "value=\"14:00\"");
        assertThat(slot).containsPattern("<option value=\"1\"\\s+selected");
        // Hata sonrası seçilen günün dolu saatleri de görünür
        assertThat(slot).contains("Turnuvanın bu günkü maçları", "Takim");

        // SL001: tur 2'deki her maç maç 1'in takımlarından birini içerir
        assertThat(html(planla(3, "1", "2027-01-09", "16:00"))).contains(SL001);
        // Tarih aralığı
        assertThat(html(planla(2, "1", "2027-02-01", "14:00")))
                .contains("Maç tarihi (01.02.2027) turnuva tarihleri (01.01.2027 – 31.01.2027) dışında.");
        // Eksik bilgi
        assertThat(html(planla(2, "1", "2027-01-09", null))).contains("Planlamak için saha, tarih ve saat gerekli.");
        // SL007: basketbol sahası
        assertThat(html(planla(2, "2", "2027-01-09", "16:00"))).contains(SL007);

        assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'TASLAK'")).isEqualTo(5);
    }

    @Test
    @DisplayName("SL006 ekranda: tur değişmeden takım çakışması (SQL ile aynı tura eklenmiş maç) Türkçe mesajla")
    void ayniTur() throws Exception {
        // Maç 2'yi iptal edip aynı tura aynı takımlarla yeni maç eklenir; iptal maç geri planlanamaz
        mvc.perform(post("/turnuva/{t}/fikstur/mac/{m}/iptal", LIG, 2).with(csrf()));
        long id2 = jdbc.queryForObject("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status)
                SELECT tournament_id, round_no, home_team_id, away_team_id, 'TASLAK' FROM matches WHERE id = 2
                RETURNING id""", Long.class);
        assertThat(id2).isEqualTo(7);
        assertThat(html(planla(2, "1", "2027-01-09", "16:00"))).contains(SL006);
        assertThat(durum(2)).isEqualTo("IPTAL");
    }

    @Test
    @DisplayName("Dolu saatleri göster: sahanın o günkü dolu saatleri ve turnuvanın o günkü maçları")
    void doluSaatler() throws Exception {
        planlaBasarili(1, "2027-01-09", "14:00");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (2, 1, 1, 2, 1, '2027-01-09', '18:00', 'PLANLANDI')""");                 // Kupa, aynı saha
        String s = html(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 2)
                .param("sahaId", "1").param("tarih", "2027-01-09"));
        assertThat(s).contains("Saha 1", "09.01.2027", "14:00", "18:00", "Kupa", "Turnuvanın bu günkü maçları");
        assertThat(s).as("girilen tarih korunur").contains("value=\"2027-01-09\"");
    }

    @Test
    @DisplayName("Değiştir, iptal et, yeniden planla (5. adımın geçişleri)")
    void degistirIptalYenidenPlanla() throws Exception {
        planlaBasarili(1, "2027-01-09", "14:00");
        String form = html(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 1));
        assertThat(form).contains("Maç Planını Değiştir", "value=\"2027-01-09\"", "value=\"14:00\"", "Mevcut: 09.01.2027 14:00, Saha 1");

        planlaBasarili(1, "2027-01-10", "16:00");
        assertThat(jdbc.queryForObject("SELECT match_date::text FROM matches WHERE id = 1", String.class)).isEqualTo("2027-01-10");

        mvc.perform(post("/turnuva/{t}/fikstur/mac/{m}/iptal", LIG, 1).with(csrf()))
                .andExpect(redirectedUrl("/turnuva/1/fikstur?tur=1#mac-1"))
                .andExpect(flash().attribute("basari", containsString("Maç iptal edildi")));
        assertThat(durum(1)).isEqualTo("IPTAL");
        assertThat(html(get("/turnuva/{id}/fikstur", LIG))).contains("Yeniden planla", "5 maçtan 0'ı planlandı");
        assertThat(html(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 1))).contains("Maçı Yeniden Planla");

        planlaBasarili(1, "2027-01-16", "14:00");
        assertThat(durum(1)).isEqualTo("PLANLANDI");

        // TASLAK maç da iptal edilebilir
        mvc.perform(post("/turnuva/{t}/fikstur/mac/{m}/iptal", LIG, 2).with(csrf())).andExpect(flash().attributeExists("basari"));
        assertThat(durum(2)).isEqualTo("IPTAL");
    }

    @Test
    @DisplayName("OYNANDI maç: form açılmaz, iptal reddedilir (Türkçe flash)")
    void oynanmisMac() throws Exception {
        planlaBasarili(1, "2027-01-09", "14:00");
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = 1");
        mvc.perform(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 1))
                .andExpect(redirectedUrl("/turnuva/1/fikstur?tur=1#mac-1"))
                .andExpect(flash().attribute("hata", "Oynanmış maçın tarihi, saati, sahası ve takımları değiştirilemez."));
        mvc.perform(post("/turnuva/{t}/fikstur/mac/{m}/iptal", LIG, 1).with(csrf()))
                .andExpect(flash().attribute("hata", "Maç durumu OYNANDI iken IPTAL yapılamaz."));
        assertThat(html(planla(1, "1", "2027-01-10", "14:00"))).contains("Oynanmış maçın tarihi");
        assertThat(durum(1)).isEqualTo("OYNANDI");
    }

    @Test
    @DisplayName("Başka turnuvanın maçı ya da olmayan maç: 404")
    void baskaTurnuva() throws Exception {
        mvc.perform(get("/turnuva/{t}/fikstur/mac/{m}/planla", KUPA, 1)).andExpect(status().isNotFound());
        mvc.perform(post("/turnuva/{t}/fikstur/mac/{m}/iptal", KUPA, 1).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/turnuva/{t}/fikstur/mac/{m}/planla", LIG, 99)).andExpect(status().isNotFound());
        assertThat(durum(1)).isEqualTo("TASLAK");
    }

    // ------------------------------------------------------------------ otomatik planlama

    private MockHttpServletRequestBuilder onizle(String gunler, String saatler) {
        MockHttpServletRequestBuilder b = post("/turnuva/{id}/fikstur/otomatik", LIG).with(csrf())
                .param("baslangic", "2027-01-01").param("saatler", saatler).param("saha", "1");
        for (String g : gunler.split(",")) {
            b.param("gun", g);
        }
        return b;
    }

    private static List<String> atamalar(String html) {
        List<String> liste = new ArrayList<>();
        Matcher m = Pattern.compile("name=\"atama\" value=\"([^\"]+)\"").matcher(html);
        while (m.find()) {
            liste.add(m.group(1));
        }
        return liste;
    }

    @Test
    @DisplayName("Otomatik: form, önizleme (kayıt yok), kaydet → 6 maç PLANLANDI ve flash")
    void otomatik() throws Exception {
        String form = html(get("/turnuva/{id}/fikstur/otomatik", LIG));
        assertThat(form).contains("Otomatik Planla", "Cumartesi", "Pazar", "14:00, 16:00", "Saha 1").doesNotContain("Saha 2");

        String o = html(onizle("SATURDAY,SUNDAY", "14:00, 16:00"));
        assertThat(o).contains("Önizleme", "6 maç · 3 tur · 02.01.2027 – 09.01.2027", "Planı kaydet", "Cmt");
        List<String> kodlar = atamalar(o);
        assertThat(kodlar).hasSize(6);
        assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'TASLAK'")).as("önizleme kaydetmez").isEqualTo(6);

        MockHttpServletRequestBuilder kaydet = post("/turnuva/{id}/fikstur/otomatik/kaydet", LIG).with(csrf());
        kodlar.forEach(k -> kaydet.param("atama", k));
        mvc.perform(kaydet)
                .andExpect(redirectedUrl("/turnuva/1/fikstur"))
                .andExpect(flash().attribute("basari", "6 maç planlandı (02.01.2027 – 09.01.2027)."));
        assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'PLANLANDI'")).isEqualTo(6);
        assertThat(html(get("/turnuva/{id}/fikstur", LIG))).contains("6 maçtan 6'sı planlandı").doesNotContain("Otomatik planla");
    }

    @Test
    @DisplayName("Otomatik: sığmıyor hatası ve değerler korunur; geçersiz saat; boş gün")
    void otomatikHatalar() throws Exception {
        String s = html(onizle("SATURDAY", "14:00"));
        assertThat(s).contains("Fikstür turnuva bitiş tarihine (31.01.2027) sığmıyor: 1 / 6 maç yerleştirilemedi.");
        assertThat(s).containsPattern("value=\"SATURDAY\"\\s+checked").doesNotContainPattern("value=\"SUNDAY\"\\s+checked");
        assertThat(s).doesNotContain("Planı kaydet");

        assertThat(html(onizle("SATURDAY", "14.00x"))).contains("Saat biçimi geçersiz: \"14.00x\"");
        assertThat(html(post("/turnuva/{id}/fikstur/otomatik", LIG).with(csrf()).param("baslangic", "2027-01-01")
                .param("saatler", "14:00").param("saha", "1"))).contains("En az bir maç günü seçin.");
        assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'TASLAK'")).isEqualTo(6);
    }

    @Test
    @DisplayName("Otomatik: önizlemeden sonra maç elle planlanırsa kayıt reddedilir, hiçbir şey yazılmaz")
    void otomatikEskiOnizleme() throws Exception {
        List<String> kodlar = atamalar(html(onizle("SATURDAY,SUNDAY", "14:00, 16:00")));
        planlaBasarili(6, "2027-01-23", "14:00");
        MockHttpServletRequestBuilder kaydet = post("/turnuva/{id}/fikstur/otomatik/kaydet", LIG).with(csrf());
        kodlar.forEach(k -> kaydet.param("atama", k));
        mvc.perform(kaydet)
                .andExpect(redirectedUrl("/turnuva/1/fikstur/otomatik"))
                .andExpect(flash().attribute("hata", "Önizlemeden sonra fikstür değişti; önizlemeyi yenileyin."));
        assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'TASLAK'")).isEqualTo(5);
    }
}
