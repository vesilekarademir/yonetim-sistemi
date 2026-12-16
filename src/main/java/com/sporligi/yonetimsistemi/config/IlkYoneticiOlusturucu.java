package com.sporligi.yonetimsistemi.config;

import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.KullaniciService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Uygulama açılırken users tablosu boşsa ilk ADMIN'i ADMIN_USERNAME / ADMIN_PASSWORD ortam
 * değişkenlerinden oluşturur. Şifre hiçbir dosyaya yazılmaz ve loglanmaz. Değişkenler yoksa
 * ya da geçersizse yalnızca uyarı loglanır; uygulama yine açılır (giriş yapılamaz, sayfalar okunur).
 * Testlerde kapalıdır (sporligi.ilk-yonetici.etkin=false).
 */
@Component
@ConditionalOnProperty(name = "sporligi.ilk-yonetici.etkin", havingValue = "true", matchIfMissing = true)
public class IlkYoneticiOlusturucu implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IlkYoneticiOlusturucu.class);

    private final KullaniciService kullaniciService;
    private final String kullaniciAdi;
    private final String sifre;

    public IlkYoneticiOlusturucu(KullaniciService kullaniciService,
                                 @Value("${ADMIN_USERNAME:}") String kullaniciAdi,
                                 @Value("${ADMIN_PASSWORD:}") String sifre) {
        this.kullaniciService = kullaniciService;
        this.kullaniciAdi = kullaniciAdi;
        this.sifre = sifre;
    }

    @Override
    public void run(ApplicationArguments args) {
        calistir();
    }

    /** true: yeni ADMIN oluşturuldu. */
    public boolean calistir() {
        if (!kullaniciService.bos()) {
            return false;
        }
        if (kullaniciAdi.isBlank() || sifre.isBlank()) {
            log.warn("users tablosu boş ve ADMIN_USERNAME / ADMIN_PASSWORD ortam değişkenleri tanımlı değil: "
                    + "ilk yönetici oluşturulmadı. Sayfalar yalnızca okunabilir; değişkenleri tanımlayıp uygulamayı yeniden başlatın.");
            return false;
        }
        try {
            kullaniciService.olustur(kullaniciAdi, sifre, User.ADMIN);
            log.info("İlk yönetici oluşturuldu: {}", kullaniciAdi.trim());
            return true;
        } catch (BusinessRuleException e) {
            log.warn("İlk yönetici oluşturulamadı (ADMIN_USERNAME / ADMIN_PASSWORD): {}", e.getMessage());
            return false;
        }
    }
}
