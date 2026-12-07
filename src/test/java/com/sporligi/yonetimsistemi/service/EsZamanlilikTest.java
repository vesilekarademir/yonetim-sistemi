package com.sporligi.yonetimsistemi.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Commit edilen eşzamanlı işlemler (READ COMMITTED).
 *
 * Senaryo: 1. işlem maçı yazar ama commit etmeden BEKLEME_MS kadar bekler. 2. işlem bu sırada
 * başlar; servis kontrolü commit edilmemiş satırı göremediği için geçer ve 2. işlem trigger'a
 * ulaşır. Trigger aynı takım için pg_advisory_xact_lock'ta 1. işlemin commit'ini bekler, ardından
 * yeni snapshot ile çakışmayı görür ve SL001 verir. Bekleme süresi ölçülerek kilidin gerçekten
 * beklendiği de doğrulanır.
 */
class EsZamanlilikTest extends VeritabaniTestiTemel {

    private static final long BEKLEME_MS = 1500;

    @Autowired
    private MatchService service;

    @Autowired
    private DbErrorTranslator translator;

    private ExecutorService havuz;

    @BeforeEach
    void havuzAc() {
        havuz = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void havuzKapat() {
        havuz.shutdownNow();
    }

    private record Sonuc(Throwable hata, long sureMs) {}

    /** 1. işlemi açık transaction'da yazdırıp bekletir; 2. işlemi o sırada çalıştırır ve sonucunu ölçer. */
    private Sonuc yaris(Runnable birinci, Runnable ikinci) throws Exception {
        CountDownLatch yazildi = new CountDownLatch(1);
        Future<?> f1 = havuz.submit(() -> tx().executeWithoutResult(s -> {
            birinci.run();
            yazildi.countDown();
            try {
                Thread.sleep(BEKLEME_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        Future<Sonuc> f2 = havuz.submit(() -> {
            assertThat(yazildi.await(10, TimeUnit.SECONDS)).isTrue();
            long t0 = System.nanoTime();
            Throwable hata = null;
            try {
                tx().executeWithoutResult(s -> ikinci.run());
            } catch (Throwable e) {
                hata = e;
            }
            return new Sonuc(hata, (System.nanoTime() - t0) / 1_000_000);
        });
        f1.get(20, TimeUnit.SECONDS);   // 1. işlem hatasız commit etmeli
        return f2.get(20, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("Eşzamanlı INSERT: aynı takım aynı gün → biri commit, diğeri kilitte bekler ve SL001 alır")
    void eszamanliInsert() throws Exception {
        Sonuc s = yaris(
                () -> planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14),
                () -> planliMacEkleSql(LIG, A, C, SAHA2, GUN, SAAT16));

        assertThat(s.hata()).isNotNull();
        assertThat(translator.translate(s.hata()))
                .hasValueSatisfying(e -> assertThat(e).hasMessage(DbErrorTranslator.SL001_MESAJ));
        assertThat(s.sureMs()).as("advisory lock beklenmeli").isGreaterThanOrEqualTo(BEKLEME_MS - 300);
        assertThat(macSayisi()).isEqualTo(1);
    }

    @Test
    @DisplayName("Eşzamanlı UPDATE (servis üzerinden planlama): biri PLANLANDI, diğeri SL001 ile TASLAK kalır")
    void eszamanliUpdateServis() throws Exception {
        long ab = service.fikstureEkle(LIG, A, B, 1).getId();
        long ac = service.fikstureEkle(LIG, A, C, 2).getId();

        Sonuc s = yaris(
                () -> service.planla(ab, SAHA1, GUN, SAAT14),
                () -> service.planla(ac, SAHA2, GUN, SAAT16));

        assertThat(s.hata()).as("servis kontrolü geçilip trigger'dan gelen hata çevrilmeli")
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.SL001_MESAJ);
        assertThat(s.sureMs()).as("advisory lock beklenmeli").isGreaterThanOrEqualTo(BEKLEME_MS - 300);
        assertThat(durum(ab)).isEqualTo("PLANLANDI");
        assertThat(durum(ac)).isEqualTo("TASLAK");
    }

    @Test
    @DisplayName("Eşzamanlı, farklı takımlar aynı gün: ikisi de commit eder, kilit beklenmez")
    void eszamanliFarkliTakimlar() throws Exception {
        long ab = service.fikstureEkle(LIG, A, B, 1).getId();
        long cd = service.fikstureEkle(LIG, C, D, 1).getId();

        Sonuc s = yaris(
                () -> service.planla(ab, SAHA1, GUN, SAAT14),
                () -> service.planla(cd, SAHA2, GUN, SAAT14));

        assertThat(s.hata()).isNull();
        assertThat(s.sureMs()).as("farklı takımlar birbirini beklememeli").isLessThan(BEKLEME_MS - 300);
        assertThat(durum(ab)).isEqualTo("PLANLANDI");
        assertThat(durum(cd)).isEqualTo("PLANLANDI");
    }
}
