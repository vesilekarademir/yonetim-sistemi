package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.config.IlkYoneticiOlusturucu;
import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kullanıcı yönetimi ve ilk yönetici (20. adım). Temel veri users tablosunu boşaltır. */
class KullaniciServiceTest extends VeritabaniTestiTemel {

    private static final String SIFRE = "gizli-sifre-1";

    @Autowired
    private KullaniciService kullaniciService;

    @Autowired
    private KullaniciDetayServisi detayServisi;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder sifreKodlayici;

    @Test
    @DisplayName("Hakem ekleme: şifre BCrypt özeti olarak saklanır, rol REFEREE, aktif")
    void hakemEkle() {
        User u = kullaniciService.olustur("  hakem.1 ", SIFRE, User.REFEREE);
        String saklanan = jdbc.queryForObject("SELECT password FROM users WHERE id = ?", String.class, u.getId());
        assertThat(u.getUsername()).isEqualTo("hakem.1");
        assertThat(saklanan).startsWith("$2").doesNotContain(SIFRE);
        assertThat(sifreKodlayici.matches(SIFRE, saklanan)).isTrue();
        assertThat(jdbc.queryForObject("SELECT role || active FROM users WHERE id = ?", String.class, u.getId())).isEqualTo("REFEREEtrue");
    }

    @Test
    @DisplayName("Kurallar: kullanıcı adı biçimi, büyük-küçük harf gözetmeyen tekillik (servis ve DB), en az 8 karakter şifre")
    void kurallar() {
        kullaniciService.olustur("Hakem1", SIFRE, User.REFEREE);
        assertThatThrownBy(() -> kullaniciService.olustur("hakem1", SIFRE, User.REFEREE)).hasMessage(KullaniciService.AD_KULLANILIYOR);
        assertThatThrownBy(() -> kullaniciService.olustur("ab", SIFRE, User.REFEREE)).hasMessage(KullaniciService.AD_KURALI);
        assertThatThrownBy(() -> kullaniciService.olustur("hakem şahin", SIFRE, User.REFEREE)).hasMessage(KullaniciService.AD_KURALI);
        assertThatThrownBy(() -> kullaniciService.olustur("hakem2", "1234567", User.REFEREE)).hasMessage(KullaniciService.SIFRE_KURALI);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users (username, password, role) VALUES ('HAKEM1', 'x', 'REFEREE')"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ux_users_username_lower");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users (username, password, role) VALUES ('a b c', 'x', 'REFEREE')"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_username");
    }

    @Test
    @DisplayName("Şifre sıfırlama: yeni şifre geçerli, eskisi geçersiz; kısa şifre reddedilir")
    void sifreSifirla() {
        User u = kullaniciService.olustur("hakem1", SIFRE, User.REFEREE);
        assertThatThrownBy(() -> kullaniciService.sifreSifirla(u.getId(), "kisa")).hasMessage(KullaniciService.SIFRE_KURALI);
        kullaniciService.sifreSifirla(u.getId(), "yeni-sifre-2");
        String saklanan = userRepository.findById(u.getId()).orElseThrow().getPassword();
        assertThat(sifreKodlayici.matches("yeni-sifre-2", saklanan)).isTrue();
        assertThat(sifreKodlayici.matches(SIFRE, saklanan)).isFalse();
    }

    @Test
    @DisplayName("Pasif yapma: kullanıcı disabled olur (giriş yapamaz), yeniden aktif edilebilir; kişi kendini pasif yapamaz")
    void pasifYap() {
        User admin = kullaniciService.olustur("yonetici", SIFRE, User.ADMIN);
        User hakem = kullaniciService.olustur("hakem1", SIFRE, User.REFEREE);
        assertThatThrownBy(() -> kullaniciService.aktiflikDegistir(admin.getId(), false, "YONETICI"))
                .hasMessage(KullaniciService.KENDINI_PASIF);

        kullaniciService.aktiflikDegistir(hakem.getId(), false, "yonetici");
        UserDetails d = detayServisi.loadUserByUsername("HAKEM1");
        assertThat(d.isEnabled()).isFalse();
        assertThat(d.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_REFEREE");

        kullaniciService.aktiflikDegistir(hakem.getId(), true, "yonetici");
        assertThat(detayServisi.loadUserByUsername("hakem1").isEnabled()).isTrue();
    }

    @Test
    @DisplayName("İlk yönetici: tablo boşsa ortam değişkenlerinden ADMIN; doluysa, değişken yoksa ya da şifre kısaysa oluşturulmaz")
    void ilkYonetici() {
        assertThat(new IlkYoneticiOlusturucu(kullaniciService, "", "").calistir()).isFalse();
        assertThat(new IlkYoneticiOlusturucu(kullaniciService, "admin", "kisa").calistir()).isFalse();
        assertThat(userRepository.count()).isZero();

        assertThat(new IlkYoneticiOlusturucu(kullaniciService, "admin", SIFRE).calistir()).isTrue();
        User u = userRepository.adIleBul("admin").orElseThrow();
        assertThat(u.getRole()).isEqualTo(User.ADMIN);
        assertThat(sifreKodlayici.matches(SIFRE, u.getPassword())).isTrue();

        assertThat(new IlkYoneticiOlusturucu(kullaniciService, "ikinci", SIFRE).calistir()).isFalse();
        assertThat(userRepository.count()).isEqualTo(1);
    }
}
