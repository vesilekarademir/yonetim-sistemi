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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.util.HtmlUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Saha randevusu ekranları (22. adım). "Şimdi" 10.01.2027 (pazar) 00:00; hafta 04.01–10.01.
 *   Saha 1 "Stad". Maç: 10.01.2027 14:00 Stad, A–B PLANLANDI. Kullanıcılar: hakem1, hakem2 (REFEREE), yonetici (ADMIN).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RandevuSayfaTest {

    private static final LocalDate BUGUN = LocalDate.of(2027, 1, 10);
    private static final RequestPostProcessor HAKEM1 = user("hakem1").roles("REFEREE");
    private static final RequestPostProcessor HAKEM2 = user("hakem2").roles("REFEREE");
    private static final RequestPostProcessor ADMIN = user("yonetici").roles("ADMIN");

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
                TRUNCATE venue_reservations, player_match_stats, match_results, matches, tournament_teams, team_players,
                         tournaments, venues, players, teams, users
                    RESTART IDENTITY CASCADE""");
        jdbc.update("INSERT INTO users (username, password, role) VALUES ('hakem1', '-', 'REFEREE'), ('hakem2', '-', 'REFEREE'), ('yonetici', '-', 'ADMIN'), ('ogrenci1', '-', 'STUDENT')");
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B')");
        jdbc.update("INSERT INTO venues (name) VALUES ('Stad')");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Lig', 'FUTBOL', '2027-01-01', '2027-01-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 1, 2, 1, '2027-01-10', '14:00', 'PLANLANDI')""");
    }

    private String html(RequestPostProcessor kim, String yol) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(get(yol).with(kim)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private long aktifRandevu() {
        return jdbc.queryForObject("SELECT count(*) FROM venue_reservations WHERE status = 'AKTIF'", Long.class);
    }

    @Test
    @DisplayName("Form: seçilen saha, tarih ve saat dolu gelir; CSRF token'ı var")
    void form() throws Exception {
        String s = html(HAKEM1, "/sahalar/1/randevu?tarih=2027-01-10&saat=16:00");
        assertThat(s).contains("Saha Randevusu", "id=\"randevuFormu\"", "action=\"/sahalar/1/randevu\"",
                "value=\"2027-01-10\"", "value=\"16:00\" selected=\"selected\"", "name=\"_csrf\"");
    }

    @Test
    @DisplayName("Kayıt (yönetici): randevu hemen alınır, haftalık takvime yönlenir; takvimde 'Randevulu' ve sahibi görünür")
    void kayit() throws Exception {
        mvc.perform(post("/sahalar/1/randevu").with(ADMIN).with(csrf())
                        .param("tarih", "2027-01-10").param("saat", "16:00").param("amac", "Antrenman"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/sahalar/1/takvim?hafta=2027-01-10"))
                .andExpect(flash().attribute("basari", "Randevu alındı: Stad, 10.01.2027 16:00."));
        assertThat(aktifRandevu()).isEqualTo(1);

        String hakem = html(HAKEM2, "/sahalar/1/takvim?hafta=2027-01-10");
        assertThat(hakem).contains("Randevulu", "Antrenman", "(yonetici)");
        String anonim = html(anonymous(), "/sahalar/1/takvim?hafta=2027-01-10");
        assertThat(anonim).contains("Randevulu", "Antrenman", "randevuGirisUyarisi")
                .doesNotContain("(yonetici)", "sl-takvim-randevu-al", "randevuAlDugmesi");
        assertThat(hakem).contains("randevuAlDugmesi").doesNotContain("randevuGirisUyarisi");
        assertThat(html(anonymous(), "/sahalar/takvim?tarih=2027-01-10")).contains("Randevulu");
    }

    @Test
    @DisplayName("Dolu saat: maçlı ve randevulu saat formda Türkçe hatayla geri döner, kayıt yok")
    void doluSaat() throws Exception {
        String s = HtmlUtils.htmlUnescape(mvc.perform(post("/sahalar/1/randevu").with(HAKEM1).with(csrf())
                        .param("tarih", "2027-01-10").param("saat", "14:00").param("amac", "Antrenman"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(s).contains("id=\"randevuHatasi\"", "Saha bu saatte dolu: Takim A – Takim B maçı var.", "value=\"Antrenman\"");
        assertThat(aktifRandevu()).isZero();
    }

    @Test
    @DisplayName("Takvim: 'Randevu al' yalnızca giriş yapmış kullanıcıya, boş ve ileride olan slotta")
    void randevuAlBaglantisi() throws Exception {
        String hafta = html(HAKEM1, "/sahalar/1/takvim?hafta=2027-01-10");
        assertThat(hafta).contains("/sahalar/1/randevu?tarih=2027-01-10&saat=16:00")
                .doesNotContain("/sahalar/1/randevu?tarih=2027-01-10&saat=14:00")   // maçlı
                .doesNotContain("/sahalar/1/randevu?tarih=2027-01-09");             // geçmiş
        assertThat(html(HAKEM1, "/sahalar/takvim?tarih=2027-01-11")).contains("/sahalar/1/randevu?tarih=2027-01-11&saat=09:00");
        assertThat(html(anonymous(), "/sahalar/takvim?tarih=2027-01-11")).doesNotContain("sl-takvim-randevu-al");
        assertThat(html(HAKEM1, "/")).contains("href=\"/randevular\"", "Randevularım");
        assertThat(html(anonymous(), "/")).doesNotContain("Randevularım");
    }

    @Test
    @DisplayName("Randevularım: kullanıcı kendi randevularını görür, ADMIN hepsini; iptal sahibine ve ADMIN'e açık")
    void listeVeIptal() throws Exception {
        jdbc.update("""
                INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id) VALUES
                    (1, '2027-01-11', '10:00', 'Birinin', 1), (1, '2027-01-11', '11:00', 'Digerinin', 2)""");
        assertThat(html(HAKEM1, "/randevular")).contains("Randevularım", "Birinin", "/randevular/1/iptal").doesNotContain("Digerinin");
        assertThat(html(ADMIN, "/randevular")).contains("Birinin", "Digerinin", "hakem2", "/randevular/2/iptal");

        mvc.perform(post("/randevular/1/iptal").with(HAKEM2).with(csrf()))
                .andExpect(redirectedUrl("/randevular"))
                .andExpect(flash().attribute("hata", "Bu randevuyu yalnızca alan kişi ya da yönetici iptal edebilir."));
        mvc.perform(post("/randevular/1/iptal").with(HAKEM1).with(csrf()))
                .andExpect(flash().attribute("basari", "Randevu iptal edildi; saat yeniden boş."));
        mvc.perform(post("/randevular/2/iptal").with(ADMIN).with(csrf()))
                .andExpect(flash().attribute("basari", "Randevu iptal edildi; saat yeniden boş."));
        assertThat(aktifRandevu()).isZero();
        assertThat(html(HAKEM1, "/randevular")).contains("İptal").doesNotContain("/randevular/1/iptal");
    }
    private static final RequestPostProcessor OGRENCI = user("ogrenci1").roles("STUDENT");

    @Test
    @DisplayName("Öğrenci: istek gönderir (onay bekler), yönetici bekleyenler bölümünden onaylar; navbar'da sayı rozeti")
    void ogrenciIstegiVeOnay() throws Exception {
        assertThat(html(OGRENCI, "/sahalar/1/randevu?tarih=2027-01-11&saat=10:00")).contains("id=\"onayNotu\"", "İstek gönder");
        mvc.perform(post("/sahalar/1/randevu").with(OGRENCI).with(csrf())
                        .param("tarih", "2027-01-11").param("saat", "10:00").param("amac", "Futbol antrenmanı"))
                .andExpect(redirectedUrl("/sahalar/1/takvim?hafta=2027-01-11"))
                .andExpect(flash().attribute("basari", "İsteğiniz gönderildi: Stad, 11.01.2027 10:00. Yönetici onaylayınca kesinleşir; durumunu Randevularım sayfasında görebilirsiniz."));
        assertThat(aktifRandevu()).isZero();
        assertThat(html(OGRENCI, "/randevular")).contains("Onay bekliyor", "Futbol antrenmanı").doesNotContain("bekleyenIstekler");
        assertThat(html(anonymous(), "/sahalar/1/takvim?hafta=2027-01-11")).doesNotContain("Futbol antrenmanı");

        String admin = html(ADMIN, "/randevular");
        assertThat(admin).contains("id=\"bekleyenIstekler\"", "Onay bekleyen istekler (1)", "ogrenci1", "Öğrenci",
                "action=\"/randevular/1/onayla\"", "action=\"/randevular/1/reddet\"", "id=\"bekleyenIstekRozeti\"");
        mvc.perform(post("/randevular/1/onayla").with(ADMIN).with(csrf()))
                .andExpect(redirectedUrl("/randevular"))
                .andExpect(flash().attribute("basari", "İstek onaylandı; randevu kesinleşti. Aynı saatteki diğer istekler reddedildi."));
        assertThat(aktifRandevu()).isEqualTo(1);
        assertThat(html(OGRENCI, "/randevular")).contains("Onaylandı");
        assertThat(html(anonymous(), "/sahalar/1/takvim?hafta=2027-01-11")).contains("Futbol antrenmanı");
        assertThat(html(ADMIN, "/")).doesNotContain("bekleyenIstekRozeti");
    }

    @Test
    @DisplayName("Öğrenci kaydı sayfası: kayıt olur, girişe yönlenir; öğrenci yönetim ekranlarına giremez, onaylayamaz")
    void ogrenciKaydiVeYetki() throws Exception {
        assertThat(html(anonymous(), "/giris")).contains("href=\"/kayit\"");
        assertThat(html(anonymous(), "/kayit")).contains("id=\"kayitFormu\"", "name=\"_csrf\"");
        mvc.perform(post("/kayit").with(anonymous()).with(csrf())
                        .param("kullaniciAdi", "yeni.ogr").param("sifre", "gizli-sifre-1").param("sifreTekrar", "gizli-sifre-1"))
                .andExpect(redirectedUrl("/giris"));
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE username = 'yeni.ogr'", String.class)).isEqualTo("STUDENT");
        String hata = HtmlUtils.htmlUnescape(mvc.perform(post("/kayit").with(anonymous()).with(csrf())
                        .param("kullaniciAdi", "yeni.ogr").param("sifre", "gizli-sifre-1").param("sifreTekrar", "gizli-sifre-1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(hata).contains("Bu kullanıcı adı zaten kullanılıyor.");

        for (String yol : new String[]{"/turnuvalar/yeni", "/kullanicilar", "/mac/1/sonuc"}) {
            assertThat(mvc.perform(get(yol).with(OGRENCI)).andReturn().getResponse().getStatus()).as(yol).isEqualTo(403);
        }
        assertThat(mvc.perform(post("/randevular/1/onayla").with(OGRENCI).with(csrf())).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(post("/randevular/1/onayla").with(HAKEM1).with(csrf())).andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }
}
