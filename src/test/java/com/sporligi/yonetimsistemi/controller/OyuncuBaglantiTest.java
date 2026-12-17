package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.service.KullaniciService;
import com.sporligi.yonetimsistemi.service.OyuncuBaglantiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders;
import org.springframework.web.util.HtmlUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 24. adım: öğrenci hesabını oyuncuya bağlama (öğrenci no + yönetici onayı) ve Profilim.
 *   Takım 1 "Takim A". Oyuncular: 1 Ali Kaya (no 1001, Takim A #9), 2 Veli Can (no 1002, takımsız).
 *   Kullanıcılar: 1 yonetici (ADMIN), 2 ogrenci1, 3 ogrenci2 (STUDENT), 4 hakem1 (REFEREE).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OyuncuBaglantiTest {

    private static final RequestPostProcessor ADMIN = user("yonetici").roles("ADMIN");
    private static final RequestPostProcessor OGRENCI1 = user("ogrenci1").roles("STUDENT");
    private static final RequestPostProcessor OGRENCI2 = user("ogrenci2").roles("STUDENT");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private OyuncuBaglantiService service;

    @Autowired
    private KullaniciService kullaniciService;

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
        jdbc.update("""
                INSERT INTO users (username, password, role) VALUES
                    ('yonetici', '-', 'ADMIN'), ('ogrenci1', '-', 'STUDENT'), ('ogrenci2', '-', 'STUDENT'), ('hakem1', '-', 'REFEREE')""");
        jdbc.update("INSERT INTO teams (name) VALUES ('Takim A')");
        jdbc.update("INSERT INTO players (first_name, last_name, student_number) VALUES ('Ali', 'Kaya', '1001'), ('Veli', 'Can', '1002')");
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (1, 1, 9, '2026-09-01')");
    }

    private String html(RequestPostProcessor kim, String yol) throws Exception {
        return HtmlUtils.htmlUnescape(mvc.perform(get(yol).with(kim)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String durum(String ad) {
        return jdbc.queryForObject("SELECT player_link_status FROM users WHERE username = ?", String.class, ad);
    }

    @Test
    @DisplayName("Servis: numara eşleşirse BEKLEMEDE; onayda aynı oyuncunun diğer istekleri reddedilir; ikinci hesap bağlanamaz")
    void servis() {
        assertThatThrownBy(() -> service.iste("ogrenci1", " ")).hasMessage(OyuncuBaglantiService.NO_GEREKLI);
        assertThatThrownBy(() -> service.iste("ogrenci1", "9999")).hasMessage(OyuncuBaglantiService.NO_YOK);
        assertThatThrownBy(() -> service.iste("hakem1", "1001")).hasMessage(OyuncuBaglantiService.YALNIZ_OGRENCI);

        service.iste("ogrenci1", " 1001 ");
        service.iste("ogrenci2", "1001");
        assertThat(service.bekleyenSayisi()).isEqualTo(2);
        assertThat(service.bekleyenler()).first().satisfies(b -> {
            assertThat(b.getOyuncu()).isEqualTo("Ali Kaya");
            assertThat(b.getTakim()).isEqualTo("Takim A");
            assertThat(b.getBaskaHesapta()).isFalse();
        });

        service.onayla(2L);
        assertThat(durum("ogrenci1")).isEqualTo("ONAYLANDI");
        assertThat(durum("ogrenci2")).isEqualTo("REDDEDILDI");
        assertThat(service.hesapliOyuncular()).containsExactly(1L);
        assertThat(service.onayliOyuncu("ogrenci1")).contains(1L);
        assertThatThrownBy(() -> service.onayla(3L)).hasMessage(OyuncuBaglantiService.BEKLEMIYOR);
        assertThatThrownBy(() -> service.iste("ogrenci2", "1001")).hasMessage(OyuncuBaglantiService.BASKA_HESAPTA);
        assertThatThrownBy(() -> service.iste("ogrenci1", "1002")).hasMessage(OyuncuBaglantiService.ZATEN_BAGLI);

        // Ret sonrası başka numarayla yeniden istek
        service.iste("ogrenci2", "1002");
        service.reddet(3L);
        assertThat(durum("ogrenci2")).isEqualTo("REDDEDILDI");
        assertThat(service.bekleyenSayisi()).isZero();
    }

    @Test
    @DisplayName("DB: oyuncunun ikinci onaylı hesabı ve öğrenci olmayan hesaba bağlantı kısıtla engellenir")
    void dbKisitlari() {
        jdbc.update("UPDATE users SET player_id = 1, player_link_status = 'ONAYLANDI' WHERE username = 'ogrenci1'");
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET player_id = 1, player_link_status = 'ONAYLANDI' WHERE username = 'ogrenci2'"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ux_users_player_approved");
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET player_id = 2, player_link_status = 'BEKLEMEDE' WHERE username = 'hakem1'"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_player_student");
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET player_id = 2 WHERE username = 'ogrenci2'"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_player_link");
    }

    @Test
    @DisplayName("Kayıt: öğrenci numarasıyla hesap açılır ve bağlantı bekler; geçersiz numarada hesap da açılmaz")
    void kayit() throws Exception {
        mvc.perform(post("/kayit").with(anonymous()).with(csrf()).param("kullaniciAdi", "yeni.ogr")
                        .param("sifre", "gizli-sifre-1").param("sifreTekrar", "gizli-sifre-1").param("ogrenciNo", "1002"))
                .andExpect(redirectedUrl("/giris"))
                .andExpect(flash().attribute("basari", "Öğrenci hesabınız oluşturuldu; oyuncu bağlantınız yönetici onayı bekliyor. Giriş yapıp Profilim sayfasından durumu görebilirsiniz."));
        assertThat(durum("yeni.ogr")).isEqualTo("BEKLEMEDE");

        String hata = HtmlUtils.htmlUnescape(mvc.perform(post("/kayit").with(anonymous()).with(csrf()).param("kullaniciAdi", "baska.ogr")
                        .param("sifre", "gizli-sifre-1").param("sifreTekrar", "gizli-sifre-1").param("ogrenciNo", "9999"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(hata).contains(OyuncuBaglantiService.NO_YOK, "value=\"9999\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE username = 'baska.ogr'", Long.class)).isZero();
        assertThat(kullaniciService.ogrenciKaydi("ucuncu", "gizli-sifre-1", "gizli-sifre-1").getPlayer()).isNull();
    }

    @Test
    @DisplayName("Ekranlar: Profilim isteği → yönetici Kullanıcılar'da onaylar → öğrenci takımını, kadroyu ve istatistiklerini görür")
    void akis() throws Exception {
        assertThat(html(OGRENCI1, "/profilim")).contains("id=\"baglantiFormu\"", "Bağlantı iste")
                .doesNotContain("id=\"oyuncuKarti\"");
        assertThat(html(OGRENCI1, "/")).contains("id=\"profilimBaglantisi\"");

        mvc.perform(post("/profilim/baglanti").with(OGRENCI1).with(csrf()).param("ogrenciNo", "1001"))
                .andExpect(redirectedUrl("/profilim"))
                .andExpect(flash().attribute("basari", "Bağlantı isteğiniz gönderildi (Ali Kaya). Yönetici onaylayınca takımınızı ve istatistiklerinizi burada görürsünüz."));
        assertThat(html(OGRENCI1, "/profilim")).contains("id=\"baglantiBekliyor\"", "Ali Kaya (no 1001)", "İsteği değiştir");

        String admin = html(ADMIN, "/kullanicilar");
        assertThat(admin).contains("id=\"baglantiIstekleri\"", "Oyuncu bağlantı istekleri (1)", "Takim A",
                "action=\"/kullanicilar/2/baglanti-onayla\"", "id=\"bekleyenIstekRozeti\"", "1 bağlantı");
        mvc.perform(post("/kullanicilar/2/baglanti-onayla").with(ADMIN).with(csrf()))
                .andExpect(redirectedUrl("/kullanicilar"))
                .andExpect(flash().attribute("basari", "ogrenci1 hesabı Ali Kaya oyuncusuna bağlandı."));

        String profil = html(OGRENCI1, "/profilim");
        assertThat(profil).contains("id=\"oyuncuKarti\"", "id=\"profilTakim\"", "Takim A", "· #9", "Aktif kadro",
                "id=\"aktifKadro\"", "Öğrenci hesabı", "id=\"sparkline\"", "Oyuncu sayfam")
                .doesNotContain("id=\"baglantiFormu\"");
        assertThat(html(anonymous(), "/takimlar/1")).contains("sl-hesap-rozeti");
        assertThat(html(OGRENCI1, "/oyuncular/1")).contains("id=\"buSizsiniz\"");
        assertThat(html(OGRENCI2, "/oyuncular/1")).contains("sl-hesap-rozeti").doesNotContain("id=\"buSizsiniz\"");
        assertThat(html(ADMIN, "/kullanicilar")).doesNotContain("id=\"baglantiIstekleri\"");
    }

    @Test
    @DisplayName("Yetki: Profilim yalnızca öğrenciye; bağlantı onayı yalnızca yöneticiye")
    void yetki() throws Exception {
        assertThat(mvc.perform(get("/profilim").with(anonymous())).andReturn().getResponse().getStatus()).isEqualTo(302);
        assertThat(mvc.perform(get("/profilim").with(ADMIN)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/profilim/baglanti").with(user("hakem1").roles("REFEREE")).with(csrf())
                .param("ogrenciNo", "1001")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/kullanicilar/2/baglanti-onayla").with(OGRENCI1).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }
    @Test
    @DisplayName("Giriş: öğrenci doğrudan Profilim'e gider, diğerleri ana sayfaya; Profilim'de takımın sıradaki maçı ve 'Takımım' menüsü")
    void girisVeSiradakiMac() throws Exception {
        kullaniciService.ogrenciKaydi("ogr.giris", "gizli-sifre-1", "gizli-sifre-1", "1001");
        service.onayla(jdbc.queryForObject("SELECT id FROM users WHERE username = 'ogr.giris'", Long.class));
        mvc.perform(SecurityMockMvcRequestBuilders.formLogin("/giris").userParameter("kullaniciAdi").passwordParam("sifre")
                        .user("ogr.giris").password("gizli-sifre-1"))
                .andExpect(redirectedUrl("/profilim"));

        jdbc.update("INSERT INTO teams (name) VALUES ('Takim B')");
        jdbc.update("INSERT INTO venues (name) VALUES ('Stad')");
        jdbc.update("INSERT INTO venue_sports (venue_id, sport_type) VALUES (1, 'FUTBOL')");
        jdbc.update("INSERT INTO tournaments (name, sport_type, start_date, end_date) VALUES ('Bahar Ligi', 'FUTBOL', '2030-01-01', '2030-12-31')");
        jdbc.update("INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (1, 1, 'ONAYLANDI'), (1, 2, 'ONAYLANDI')");
        jdbc.update("""
                INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, venue_id, match_date, match_time, status)
                VALUES (1, 1, 2, 1, 1, '2030-03-05', '15:30', 'PLANLANDI')""");
        String profil = html(user("ogr.giris").roles("STUDENT"), "/profilim");
        assertThat(profil).contains("id=\"siradakiMaclarim\"", "Takim B", "05.03.2030", "15:30", "Stad", "Bahar Ligi · Tur 1",
                "id=\"navProfilim\"", "Takımım");
        assertThat(html(ADMIN, "/")).doesNotContain("id=\"navProfilim\"");
    }
}
