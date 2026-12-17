package com.sporligi.yonetimsistemi.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

/**
 * Erişim kuralları (20. adım).
 * <ul>
 *   <li>Girişsiz kullanıcı tüm görüntüleme (GET) sayfalarını açar.</li>
 *   <li>REFEREE ek olarak maç sonucu ve oyuncu istatistiği girer/düzeltir ({@code /mac/{id}/sonuc}).</li>
 *   <li>ADMIN her şeyi yapar: yönetim formlarının GET adresleri ve <b>bütün</b> POST'lar yalnızca ADMIN içindir.</li>
 * </ul>
 * Varsayılan "kapalı": listede olmayan her POST ADMIN ister. Yeni bir yönetim formu (GET) eklenirse
 * {@link #YONETIM_FORMLARI} listesine yazılır. CSRF açıktır; Thymeleaf {@code th:action} olan her forma
 * gizli {@code _csrf} alanını kendisi ekler. Girişsiz kullanıcı korumalı adreste giriş sayfasına,
 * yetkisi yetmeyen kullanıcı Türkçe 403 sayfasına (templates/error/403.html) gider.
 */
@Configuration
@EnableWebSecurity
public class GuvenlikAyarlari {

    /** Saha randevusu adresleri (GET ve POST): giriş yapmış kullanıcı (22–23. adım; ADMIN, REFEREE, STUDENT). */
    static final String[] RANDEVU_ADRESLERI = {"/sahalar/*/randevu", "/randevular", "/randevular/**"};

    /** Yalnızca ADMIN'in açabileceği form sayfaları (GET). */
    static final String[] YONETIM_FORMLARI = {
            "/takim-ekle",
            "/turnuvalar/yeni", "/turnuvalar/*/duzenle",
            "/takimlar/yeni", "/takimlar/*/duzenle",
            "/oyuncular/yeni", "/oyuncular/*/duzenle",
            "/sahalar/yeni", "/sahalar/*/duzenle",
            "/turnuva/*/fikstur/mac/*/planla",
            "/turnuva/*/fikstur/otomatik",
            "/kullanicilar", "/kullanicilar/**",
    };

    @Bean
    SecurityFilterChain guvenlikZinciri(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/css/**", "/js/**", "/favicon.ico", "/error", "/giris", "/kayit").permitAll()
                        .requestMatchers("/mac/*/sonuc").hasAnyRole("ADMIN", "REFEREE")
                        // 23. adım: istek onayı/reddi yalnızca ADMIN; randevu/istek giriş yapmış herkese (ADMIN, REFEREE, STUDENT)
                        .requestMatchers("/randevular/*/onayla", "/randevular/*/reddet").hasRole("ADMIN")
                        .requestMatchers(RANDEVU_ADRESLERI).hasAnyRole("ADMIN", "REFEREE", "STUDENT")
                        // 24. adım: Profilim ve oyuncu bağlantı isteği yalnızca öğrenciye
                        .requestMatchers("/profilim", "/profilim/**").hasRole("STUDENT")
                        .requestMatchers(YONETIM_FORMLARI).hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/**").permitAll()
                        .anyRequest().hasRole("ADMIN"))
                .formLogin(f -> f
                        .loginPage("/giris")
                        .loginProcessingUrl("/giris")
                        .usernameParameter("kullaniciAdi")
                        .passwordParameter("sifre")
                        .successHandler(girisSonrasi())
                        .failureHandler((istek, yanit, hata) -> yanit.sendRedirect(istek.getContextPath()
                                + (hata instanceof DisabledException ? "/giris?pasif" : "/giris?hata")))
                        .permitAll())
                .logout(l -> l
                        .logoutUrl("/cikis")
                        .logoutSuccessUrl("/giris?cikis")
                        .permitAll());
        return http.build();
    }

    /**
     * Girişten sonra: korumalı bir adresten gelindiyse oraya döner; yoksa öğrenci doğrudan Profilim'e
     * (takımı, sıradaki maçları, istatistikleri), diğerleri ana sayfaya gider (24. adım).
     */
    private static AuthenticationSuccessHandler girisSonrasi() {
        SavedRequestAwareAuthenticationSuccessHandler varsayilan = new SavedRequestAwareAuthenticationSuccessHandler();
        HttpSessionRequestCache onbellek = new HttpSessionRequestCache();
        return (istek, yanit, kimlik) -> {
            boolean ogrenci = kimlik.getAuthorities().stream().anyMatch(a -> "ROLE_STUDENT".equals(a.getAuthority()));
            if (ogrenci && onbellek.getRequest(istek, yanit) == null) {
                yanit.sendRedirect(istek.getContextPath() + "/profilim");
                return;
            }
            varsayilan.onAuthenticationSuccess(istek, yanit, kimlik);
        };
    }

    @Bean
    PasswordEncoder sifreKodlayici() {
        return new BCryptPasswordEncoder();
    }
}
