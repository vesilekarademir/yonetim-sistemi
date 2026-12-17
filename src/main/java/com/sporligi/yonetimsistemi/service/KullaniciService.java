package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Kullanıcı yönetimi (yalnızca ADMIN): hakem ekleme, şifre sıfırlama, pasif/aktif yapma.
 * Şifreler BCrypt ile özetlenir; düz şifre hiçbir yerde saklanmaz ve loglanmaz.
 */
@Service
@Transactional
public class KullaniciService {

    public static final int MIN_SIFRE = 8;
    static final Pattern AD = Pattern.compile("^[A-Za-z0-9._-]{3,50}$");
    public static final String AD_KURALI = "Kullanıcı adı 3–50 karakter olmalı; yalnızca harf (Türkçe karakter olmadan), rakam, nokta, alt çizgi ve tire içerebilir.";
    public static final String AD_KULLANILIYOR = "Bu kullanıcı adı zaten kullanılıyor.";
    public static final String SIFRE_KURALI = "Şifre en az " + MIN_SIFRE + " karakter olmalı.";
    public static final String KENDINI_PASIF = "Kendi hesabınızı pasif yapamazsınız.";

    private final UserRepository userRepository;
    private final PasswordEncoder sifreKodlayici;
    private final OyuncuBaglantiService baglantiService;

    public KullaniciService(UserRepository userRepository, PasswordEncoder sifreKodlayici,
                            OyuncuBaglantiService baglantiService) {
        this.userRepository = userRepository;
        this.sifreKodlayici = sifreKodlayici;
        this.baglantiService = baglantiService;
    }

    @Transactional(readOnly = true)
    public List<User> liste() {
        return userRepository.liste();
    }

    @Transactional(readOnly = true)
    public boolean bos() {
        return userRepository.count() == 0;
    }

    /** Yeni kullanıcı. Hakem ekleme ekranı REFEREE ile çağırır; ilk ADMIN de buradan oluşur. */
    public User olustur(String kullaniciAdi, String sifre, String rol) {
        String ad = kullaniciAdi == null ? "" : kullaniciAdi.trim();
        if (!AD.matcher(ad).matches()) {
            throw new BusinessRuleException(AD_KURALI);
        }
        if (userRepository.adKullaniliyor(ad)) {
            throw new BusinessRuleException(AD_KULLANILIYOR);
        }
        sifreDenetle(sifre);
        if (!User.ADMIN.equals(rol) && !User.REFEREE.equals(rol) && !User.STUDENT.equals(rol)) {
            throw new IllegalArgumentException("Geçersiz rol: " + rol);
        }
        return userRepository.saveAndFlush(User.builder()
                .username(ad).password(sifreKodlayici.encode(sifre)).role(rol).active(true).build());
    }

    public static final String SIFRE_ESLESMIYOR = "Şifreler aynı değil.";

    /** Öğrenci kendisi kaydolur (23. adım): rol her zaman STUDENT; yalnızca randevu isteği gönderebilir. */
    public User ogrenciKaydi(String kullaniciAdi, String sifre, String sifreTekrar) {
        return ogrenciKaydi(kullaniciAdi, sifre, sifreTekrar, null);
    }

    /**
     * 24. adım: öğrenci numarası yazıldıysa eşleşen oyuncuya bağlantı isteği de oluşur (yönetici onayı bekler).
     * Numara geçersizse hesap da açılmaz (tek transaction).
     */
    public User ogrenciKaydi(String kullaniciAdi, String sifre, String sifreTekrar, String ogrenciNo) {
        if (sifre != null && !sifre.equals(sifreTekrar)) {
            throw new BusinessRuleException(SIFRE_ESLESMIYOR);
        }
        User u = olustur(kullaniciAdi, sifre, User.STUDENT);
        if (ogrenciNo != null && !ogrenciNo.isBlank()) {
            baglantiService.iste(u, ogrenciNo);
        }
        return u;
    }

    public void sifreSifirla(long id, String yeniSifre) {
        sifreDenetle(yeniSifre);
        bul(id).setPassword(sifreKodlayici.encode(yeniSifre));
    }

    /** Pasif yapar ya da yeniden aktif eder. Kişi kendini pasif yapamaz; böylece en az bir aktif ADMIN kalır. */
    public User aktiflikDegistir(long id, boolean aktif, String yapanKullanici) {
        User u = bul(id);
        if (!aktif && u.getUsername().equalsIgnoreCase(yapanKullanici)) {
            throw new BusinessRuleException(KENDINI_PASIF);
        }
        u.setActive(aktif);
        return u;
    }

    private User bul(long id) {
        return userRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kullanıcı bulunamadı: " + id));
    }

    private static void sifreDenetle(String sifre) {
        if (sifre == null || sifre.length() < MIN_SIFRE) {
            throw new BusinessRuleException(SIFRE_KURALI);
        }
    }
}
