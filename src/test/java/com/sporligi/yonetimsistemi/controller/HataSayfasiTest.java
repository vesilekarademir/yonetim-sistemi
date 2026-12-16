package com.sporligi.yonetimsistemi.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Controller;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Türkçe hata sayfaları. MockMvc hata sayfası (error dispatch) üretmediği için uygulama gerçek
 * bir portta açılır ve Java'nın HttpClient'ı ile istek atılır.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(HataSayfasiTest.HataUretenController.class)
class HataSayfasiTest {

    /** Yalnızca bu testte kayıtlı; bilerek beklenmeyen hata fırlatır. (İç sınıf olduğu için component scan bulmaz.) */
    @Controller
    static class HataUretenController {
        @GetMapping("/test-icin-hata")
        String patla() {
            throw new IllegalStateException("GIZLI-TEKNIK-AYRINTI");
        }
    }

    @Value("${local.server.port}")
    private int port;

    private HttpResponse<String> getir(String yol) throws Exception {
        HttpRequest istek = HttpRequest.newBuilder(URI.create("http://localhost:" + port + yol))
                .header("Accept", "text/html").GET().build();
        return HttpClient.newHttpClient().send(istek, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("Olmayan adres Türkçe 404 sayfasını ortak layout içinde gösterir")
    void olmayanAdres() throws Exception {
        HttpResponse<String> r = getir("/boyle-bir-sayfa-yok");
        assertThat(r.statusCode()).isEqualTo(404);
        assertThat(r.body()).contains("Sayfa bulunamadı", "sl-navbar", "/boyle-bir-sayfa-yok", "Puan Durumuna Dön", "sl-footer", "</html>");
    }

    @Test
    @DisplayName("Olmayan turnuva da Türkçe 404 sayfasına düşer")
    void olmayanTurnuva() throws Exception {
        HttpResponse<String> r = getir("/turnuva/999999/puan-durumu");
        assertThat(r.statusCode()).isEqualTo(404);
        assertThat(r.body()).contains("Sayfa bulunamadı", "sl-footer", "</html>");
    }

    @Test
    @DisplayName("Beklenmeyen hata Türkçe 500 sayfasını gösterir; teknik ayrıntı sızmaz")
    void beklenmeyenHata() throws Exception {
        HttpResponse<String> r = getir("/test-icin-hata");
        assertThat(r.statusCode()).isEqualTo(500);
        assertThat(r.body()).contains("Beklenmeyen bir hata oluştu", "sl-navbar", "sl-footer", "</html>")
                .doesNotContain("GIZLI-TEKNIK-AYRINTI", "IllegalStateException", "Whitelabel");
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private com.sporligi.yonetimsistemi.service.KullaniciService kullaniciService;

    /** Gerçek giriş: giriş sayfasından CSRF token'ı alınır, form gönderilir; oturum çerezi istemcide kalır. */
    private HttpClient girisYapmis(String ad, String sifre) throws Exception {
        HttpClient c = HttpClient.newBuilder().cookieHandler(new java.net.CookieManager()).build();
        String sayfa = c.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/giris")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(sayfa);
        assertThat(m.find()).isTrue();
        String govde = "kullaniciAdi=" + ad + "&sifre=" + sifre + "&_csrf=" + m.group(1);
        HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/giris"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(govde)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(302);
        assertThat(r.headers().firstValue("Location").orElse("")).doesNotContain("hata");
        return c;
    }

    @Test
    @DisplayName("Yetkisi yetmeyen kullanıcı (hakem) yönetim adresini elle yazarsa Türkçe 403 sayfası")
    void yetkisiz() throws Exception {
        String db = jdbc.queryForObject("SELECT current_database()", String.class);
        assertThat(db).endsWith("_test");
        jdbc.execute("TRUNCATE users RESTART IDENTITY CASCADE");
        kullaniciService.olustur("hakem1", "gizli-sifre-1", com.sporligi.yonetimsistemi.entity.User.REFEREE);

        HttpResponse<String> r = girisYapmis("hakem1", "gizli-sifre-1").send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/turnuvalar/yeni")).header("Accept", "text/html").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(403);
        assertThat(r.body()).contains("Bu işlem için yetkiniz yok", "hakem1", "sl-navbar", "sl-footer", "</html>")
                .doesNotContain("Whitelabel", "Forbidden");
    }

    @Test
    @DisplayName("Girişsiz kullanıcı yönetim adresinde giriş sayfasına yönlendirilir; CSRF'sız POST Türkçe 403")
    void girissiz() throws Exception {
        HttpResponse<String> r = getir("/turnuvalar/yeni");
        assertThat(r.statusCode()).isEqualTo(302);
        assertThat(r.headers().firstValue("Location").orElse("")).endsWith("/giris");
        HttpResponse<String> p = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/takimlar/yeni"))
                .header("Accept", "text/html").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("ad=X")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(p.statusCode()).isEqualTo(403);
        assertThat(p.body()).contains("Form süresi dolmuş olabilir");
    }
}
