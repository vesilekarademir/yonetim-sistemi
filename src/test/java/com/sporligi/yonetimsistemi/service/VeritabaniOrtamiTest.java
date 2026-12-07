package com.sporligi.yonetimsistemi.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Uygulamanın dayandığı PostgreSQL özellikleri bu kurulumda var mı? */
class VeritabaniOrtamiTest extends VeritabaniTestiTemel {

    @Test
    @DisplayName("Türkçe ICU collation (tr-TR-x-icu) mevcut")
    void turkceIcuCollationVar() {
        Integer adet = jdbc.queryForObject(
                "SELECT count(*) FROM pg_collation WHERE collname = 'tr-TR-x-icu'", Integer.class);
        assertThat(adet)
                .withFailMessage("""
                        PostgreSQL'de 'tr-TR-x-icu' collation'ı yok. Puan tablosu sorgusu takım adlarını \
                        bu collation ile sıraladığı için çalışmaz. PostgreSQL ICU desteğiyle kurulmalıdır \
                        (README.md, Kurulum). Kontrol: SELECT collname FROM pg_collation WHERE collname LIKE 'tr%icu';""")
                .isEqualTo(1);
    }
}
