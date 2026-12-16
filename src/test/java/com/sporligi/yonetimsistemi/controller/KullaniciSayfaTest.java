package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.service.KullaniciService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.HtmlUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Giriş/çıkış (users tablosundaki gerçek BCrypt kullanıcılarıyla) ve kullanıcı yönetimi ekranı. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KullaniciSayfaTest {

    private static final String SIFRE = "gizli-sifre-1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private KullaniciService kullaniciService;

    private long hakemId;

    @BeforeEach
    void veri() {
        String db = jdbc.queryForObject("SELECT current_database()", String.class);
        if (db == null || !db.endsWith("_test")) {
            throw new IllegalStateException("TRUNCATE yalnızca '_test' veritabanında yapılır; bağlı veritabanı: " + db);
        }
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        kullaniciService.olustur("yonetici", SIFRE, User.ADMIN);
        hakemId = kullaniciService.olustur("hakem1", SIFRE, User.REFEREE).getId();
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.FormLoginRequestBuilder giris(String ad, String sifre) {
        return formLogin("/giris").userParameter("kullaniciAdi").passwordParam("sifre").user(ad).password(sifre);
    }

    @Test
    @DisplayName("Giriş: doğru şifreyle rolüyle giriş (ad büyük-küçük harf duyarsız); yanlış şifre ve pasif hesap ayrı mesajla geri döner")
    void giris() throws Exception {
        mvc.perform(giris("hakem1", SIFRE)).andExpect(authenticated().withUsername("hakem1").withRoles("REFEREE"))
                .andExpect(redirectedUrl("/"));
        mvc.perform(giris("YONETICI", SIFRE)).andExpect(authenticated().withRoles("ADMIN"));
        mvc.perform(giris("hakem1", "yanlis-sifre")).andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));
        mvc.perform(giris("olmayan", SIFRE)).andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));

        jdbc.update("UPDATE users SET active = false WHERE id = ?", hakemId);
        mvc.perform(giris("hakem1", SIFRE)).andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?pasif"));
    }

    @Test
    @DisplayName("Giriş sayfası Türkçe mesajlar gösterir; çıkış POST /cikis ile oturumu kapatır")
    void girisSayfasiVeCikis() throws Exception {
        String h = HtmlUtils.htmlUnescape(mvc.perform(get("/giris").param("hata", "")).andReturn().getResponse().getContentAsString());
        assertThat(h).contains("Kullanıcı adı veya şifre hatalı.", "name=\"kullaniciAdi\"", "name=\"_csrf\"");
        assertThat(HtmlUtils.htmlUnescape(mvc.perform(get("/giris").param("pasif", "")).andReturn().getResponse().getContentAsString()))
                .contains("Hesabınız pasif.");

        MockHttpSession oturum = (MockHttpSession) mvc.perform(giris("hakem1", SIFRE)).andReturn().getRequest().getSession(false);
        mvc.perform(get("/mac/99/sonuc").session(oturum)).andExpect(status().isNotFound());
        mvc.perform(post("/cikis").with(csrf()).session(oturum)).andExpect(redirectedUrl("/giris?cikis")).andExpect(unauthenticated());
        mvc.perform(get("/giris").with(user("yonetici").roles("ADMIN"))).andExpect(redirectedUrl("/"));
    }

    @Test
    @DisplayName("Kullanıcılar ekranı: liste, hakem ekleme, hata mesajı, şifre sıfırlama, pasif/aktif; kendini pasif yapamaz")
    void yonetimEkrani() throws Exception {
        var admin = user("yonetici").roles("ADMIN");
        String liste = HtmlUtils.htmlUnescape(mvc.perform(get("/kullanicilar").with(admin)).andReturn().getResponse().getContentAsString());
        assertThat(liste).contains("2 kullanıcı", "yonetici", "hakem1", "Yönetici", "Hakem", "Kendi hesabınızı pasif yapamazsınız.",
                "action=\"/kullanicilar/" + hakemId + "/pasif\"").doesNotContain(SIFRE, "$2a$");

        mvc.perform(post("/kullanicilar/hakem").with(admin).with(csrf()).param("kullaniciAdi", "hakem2").param("sifre", SIFRE))
                .andExpect(redirectedUrl("/kullanicilar")).andExpect(flash().attribute("basari", "Hakem eklendi: hakem2"));
        mvc.perform(giris("hakem2", SIFRE)).andExpect(authenticated().withRoles("REFEREE"));

        String hata = HtmlUtils.htmlUnescape(mvc.perform(post("/kullanicilar/hakem").with(admin).with(csrf())
                .param("kullaniciAdi", "HAKEM2").param("sifre", SIFRE)).andReturn().getResponse().getContentAsString());
        assertThat(hata).contains(KullaniciService.AD_KULLANILIYOR, "value=\"HAKEM2\"");

        mvc.perform(post("/kullanicilar/{id}/sifre", hakemId).with(admin).with(csrf()).param("sifre", "yeni-sifre-2"))
                .andExpect(flash().attribute("basari", "Şifre sıfırlandı."));
        mvc.perform(giris("hakem1", "yeni-sifre-2")).andExpect(authenticated());

        mvc.perform(post("/kullanicilar/{id}/pasif", hakemId).with(admin).with(csrf()))
                .andExpect(flash().attribute("basari", "hakem1 pasif yapıldı; artık giriş yapamaz."));
        mvc.perform(giris("hakem1", "yeni-sifre-2")).andExpect(redirectedUrl("/giris?pasif"));
        mvc.perform(post("/kullanicilar/{id}/aktif", hakemId).with(admin).with(csrf()));
        mvc.perform(giris("hakem1", "yeni-sifre-2")).andExpect(authenticated());

        mvc.perform(post("/kullanicilar/1/pasif").with(admin).with(csrf()))
                .andExpect(flash().attribute("hata", KullaniciService.KENDINI_PASIF));
    }
}
