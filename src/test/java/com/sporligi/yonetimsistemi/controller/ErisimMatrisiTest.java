package com.sporligi.yonetimsistemi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.util.HtmlUtils;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Erişim matrisi (20. adım): girişsiz / REFEREE / ADMIN × her korumalı işlem.
 * Beklenen: girişsiz → giriş sayfasına yönlendirme; yetkisi yetmeyen → 403; yetkili → ne 403 ne giriş
 * (işlemin kendisi 200, 302 ya da olmayan kayıt için 404 dönebilir; burada yalnızca erişim denetlenir).
 * Kayıt id'leri bilerek olmayan değerlerdir (99): ADMIN istekleri veri değiştirmez.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ErisimMatrisiTest {

    private static final RequestPostProcessor ADMIN = user("yonetici").roles("ADMIN");
    private static final RequestPostProcessor HAKEM = user("hakem").roles("REFEREE");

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
    }

    /** Yalnızca ADMIN'in yapabildiği işlemler: docs/gelistirme-notlari.md 20. adım notlarındaki bütün yönetim ekranları. */
    static Stream<Arguments> yalnizcaAdmin() {
        return Stream.of(
                // turnuva (9. adım)
                Arguments.of("GET", "/turnuvalar/yeni"), Arguments.of("POST", "/turnuvalar/yeni"),
                Arguments.of("GET", "/turnuvalar/99/duzenle"), Arguments.of("POST", "/turnuvalar/99/duzenle"),
                Arguments.of("POST", "/turnuvalar/99/sil"),
                // başvuru (10. adım)
                Arguments.of("POST", "/turnuvalar/99/basvurular"),
                Arguments.of("POST", "/turnuvalar/99/basvurular/1/onayla"),
                Arguments.of("POST", "/turnuvalar/99/basvurular/1/reddet"),
                Arguments.of("POST", "/turnuvalar/99/basvurular/1/yeniden-degerlendir"),
                // fikstür (6. adım) ve planlama (11. adım)
                Arguments.of("POST", "/turnuvalar/99/fikstur"),
                Arguments.of("GET", "/turnuva/99/fikstur/mac/1/planla"), Arguments.of("POST", "/turnuva/99/fikstur/mac/1/planla"),
                Arguments.of("POST", "/turnuva/99/fikstur/mac/1/iptal"),
                Arguments.of("GET", "/turnuva/99/fikstur/otomatik"), Arguments.of("POST", "/turnuva/99/fikstur/otomatik"),
                Arguments.of("POST", "/turnuva/99/fikstur/otomatik/kaydet"),
                // takım, oyuncu, kadro ve transfer (14–15. adım)
                Arguments.of("GET", "/takim-ekle"),
                Arguments.of("GET", "/takimlar/yeni"), Arguments.of("POST", "/takimlar/yeni"),
                Arguments.of("GET", "/takimlar/99/duzenle"), Arguments.of("POST", "/takimlar/99/duzenle"),
                Arguments.of("POST", "/takimlar/99/sil"),
                Arguments.of("GET", "/oyuncular/yeni"), Arguments.of("POST", "/oyuncular/yeni"),
                Arguments.of("GET", "/oyuncular/99/duzenle"), Arguments.of("POST", "/oyuncular/99/duzenle"),
                Arguments.of("POST", "/oyuncular/99/kadroya-ekle"), Arguments.of("POST", "/oyuncular/99/kadrodan-cikar"),
                Arguments.of("POST", "/oyuncular/99/transfer"),
                // saha (18. adım)
                Arguments.of("GET", "/sahalar/yeni"), Arguments.of("POST", "/sahalar/yeni"),
                Arguments.of("GET", "/sahalar/99/duzenle"), Arguments.of("POST", "/sahalar/99/duzenle"),
                Arguments.of("POST", "/sahalar/99/sil"),
                // kullanıcı yönetimi (20. adım)
                Arguments.of("GET", "/kullanicilar"), Arguments.of("POST", "/kullanicilar/hakem"),
                Arguments.of("POST", "/kullanicilar/99/sifre"), Arguments.of("POST", "/kullanicilar/99/pasif"),
                Arguments.of("POST", "/kullanicilar/99/aktif"));
    }

    /** REFEREE ve ADMIN: maç sonucu ve oyuncu istatistiği girişi/düzeltmesi (12. adım), saha randevusu (22. adım). */
    static Stream<Arguments> hakemVeAdmin() {
        return Stream.of(Arguments.of("GET", "/mac/99/sonuc"), Arguments.of("POST", "/mac/99/sonuc"),
                Arguments.of("GET", "/sahalar/99/randevu"), Arguments.of("POST", "/sahalar/99/randevu"),
                Arguments.of("GET", "/randevular"), Arguments.of("POST", "/randevular/99/iptal"));
    }

    private MockHttpServletResponse istek(String yontem, String yol, RequestPostProcessor kim) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(yontem), yol).with(kim);
        if (yontem.equals("POST")) {
            b = b.with(csrf());
        }
        return mvc.perform(b).andReturn().getResponse();
    }

    private static void girisIstendi(MockHttpServletResponse r) {
        assertThat(r.getStatus()).isEqualTo(302);
        assertThat(r.getRedirectedUrl()).endsWith("/giris");
    }

    private static void erisildi(MockHttpServletResponse r) {
        assertThat(r.getStatus()).as("yetkili kullanıcı reddedilmemeli").isNotEqualTo(403);
        if (r.getRedirectedUrl() != null) {
            assertThat(r.getRedirectedUrl()).as("giriş istenmemeli").doesNotEndWith("/giris");
        }
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("yalnizcaAdmin")
    @DisplayName("Yönetim işlemi: girişsiz → giriş, REFEREE → 403, ADMIN → erişir")
    void yonetimIslemleri(String yontem, String yol) throws Exception {
        girisIstendi(istek(yontem, yol, anonymous()));
        assertThat(istek(yontem, yol, HAKEM).getStatus()).isEqualTo(403);
        erisildi(istek(yontem, yol, ADMIN));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("hakemVeAdmin")
    @DisplayName("Maç sonucu ve randevu: girişsiz → giriş, REFEREE ve ADMIN → erişir")
    void sonucGirisi(String yontem, String yol) throws Exception {
        girisIstendi(istek(yontem, yol, anonymous()));
        erisildi(istek(yontem, yol, HAKEM));
        erisildi(istek(yontem, yol, ADMIN));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/turnuvalar", "/turnuvalar/99", "/fikstur", "/turnuva/99/fikstur", "/turnuva/99/puan-durumu",
            "/mac/99", "/istatistikler", "/turnuva/99/istatistikler", "/takimlar", "/takimlar/99", "/oyuncular",
            "/oyuncular/99", "/sahalar", "/sahalar/99/takvim", "/sahalar/takvim", "/giris", "/css/app.css"})
    @DisplayName("Görüntüleme sayfaları girişsiz açılır")
    void herkeseAcik(String yol) throws Exception {
        erisildi(istek("GET", yol, anonymous()));
    }

    @Test
    @DisplayName("CSRF: token'sız POST, ADMIN için bile 403; token'lı aynı istek kabul edilir")
    void csrfKorumasi() throws Exception {
        assertThat(mvc.perform(post("/takimlar/yeni").param("ad", "X").with(ADMIN)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(post("/takimlar/yeni").param("ad", "X").with(ADMIN).with(csrf().useInvalidToken()))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/giris").param("kullaniciAdi", "a").param("sifre", "b"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Long.class)).isZero();
    }

    private String html(RequestPostProcessor kim, String yol) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(get(yol).with(kim)).andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("Düğmeler rolüne göre: girişsiz ve hakemde yönetim düğmesi yok; navbar'da ad, rol ve çıkış")
    void dugmelerVeNavbar() throws Exception {
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A'), ('Takim B')");
        jdbc.update("INSERT INTO venues (name) VALUES ('Saha 1')");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Lig', 'FUTBOL', '2026-01-01', '2026-12-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 1, 2, 1, '2026-01-05', '14:00', 'PLANLANDI')""");

        String anonim = html(anonymous(), "/turnuvalar") + html(anonymous(), "/takimlar") + html(anonymous(), "/mac/1")
                + html(anonymous(), "/turnuva/1/fikstur") + html(anonymous(), "/sahalar") + html(anonymous(), "/turnuvalar/1");
        assertThat(anonim).contains("href=\"/giris\"")
                .doesNotContain("/turnuvalar/yeni", "/takimlar/yeni", "/mac/1/sonuc", "/fikstur/mac/1/planla", "/fikstur/mac/1/iptal",
                        "/sahalar/yeni", "/sahalar/1/duzenle", "/turnuvalar/1/duzenle", "/turnuvalar/1/sil", "/turnuvalar/1/basvurular",
                        "/turnuvalar/1/fikstur\"", "/kullanicilar", "action=\"/cikis\"");

        String hakemMac = html(HAKEM, "/mac/1");
        assertThat(hakemMac).contains("href=\"/mac/1/sonuc\"", "Sonuç gir", "hakem", "Hakem", "action=\"/cikis\"", "name=\"_csrf\"")
                .doesNotContain("/kullanicilar", "href=\"/giris\"");
        assertThat(html(HAKEM, "/turnuva/1/fikstur")).doesNotContain("/fikstur/mac/1/planla");

        String admin = html(ADMIN, "/turnuvalar/1") + html(ADMIN, "/turnuva/1/fikstur") + html(ADMIN, "/mac/1");
        assertThat(admin).contains("/turnuvalar/1/duzenle", "/fikstur/mac/1/planla", "/mac/1/sonuc", "href=\"/kullanicilar\"",
                "yonetici", "Yönetici");
    }
}
