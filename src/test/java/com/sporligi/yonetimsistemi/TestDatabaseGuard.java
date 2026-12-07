package com.sporligi.yonetimsistemi;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Testlerin yanlışlıkla spor_ligi_db'ye bağlanmasını engeller.
 *
 * META-INF/spring.factories ile yalnızca test classpath'inde kaydedilir ve her test
 * context'i açılmadan, yani Flyway ve DataSource veritabanına bağlanmadan önce çalışır.
 * Veritabanı adı "_test" ile bitmiyorsa context açılmaz, hiçbir test veriye dokunamaz.
 * (Testlerdeki TRUNCATE yardımcısı ayrıca current_database() ile ikinci bir kontrol yapar.)
 */
public class TestDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String url = context.getEnvironment().getProperty("spring.datasource.url", "");
        String dbName = databaseName(url);
        if (!dbName.endsWith("_test")) {
            throw new IllegalStateException(
                    "Testler yalnızca adı '_test' ile biten veritabanında çalışabilir. Bulunan URL: " + url
                            + " (test sınıfına @ActiveProfiles(\"test\") eklendi mi?)");
        }
    }

    /** jdbc:postgresql://host:port/ad?param=... biçiminden veritabanı adını çıkarır. */
    static String databaseName(String url) {
        String withoutParams = url.split("\\?", 2)[0];
        return withoutParams.substring(withoutParams.lastIndexOf('/') + 1);
    }
}
