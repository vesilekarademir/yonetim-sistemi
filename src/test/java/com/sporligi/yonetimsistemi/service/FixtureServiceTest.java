package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.FiksturDurumu;
import com.sporligi.yonetimsistemi.dto.FiksturTuru;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FixtureService (spor_ligi_test). Temel veri: VeritabaniTestiTemel.
 *   LIG: A, B, C, D ONAYLANDI; E BEKLEMEDE (başvuru 5).  KUPA: A, B ONAYLANDI.
 */
class FixtureServiceTest extends VeritabaniTestiTemel {

    private static final long BASVURU_E = 5;

    @Autowired
    private FixtureService service;

    @Autowired
    private RegistrationService registrationService;

    /** Maçsız yeni turnuva; verilen takımlar verilen durumda başvurmuş olur. */
    private long turnuva(String ad, Map<Long, String> basvurular) {
        long id = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, 'VOLEYBOL', '2027-02-01', '2027-03-31') RETURNING id""", Long.class, ad);
        basvurular.forEach((takim, durum) -> jdbc.update(
                "INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (?, ?, ?)", id, takim, durum));
        return id;
    }

    private long sayi(String sql, Object... p) {
        return jdbc.queryForObject(sql, Long.class, p);
    }

    /** "tur:ev>dep" listesi, tur ve id sırasıyla. */
    private List<String> eslesmeler(long turnuvaId) {
        return jdbc.queryForList("""
                SELECT round_no || ':' || home_team_id || '>' || away_team_id
                  FROM matches WHERE tournament_id = ? ORDER BY round_no, id""", String.class, turnuvaId);
    }

    /** SQL ile (GROUP BY + HAVING) fikstür özelliklerinin ihlal sayısı: turda iki maç ve tekrarlanan ikili. */
    private void sqlOzellikleri(long turnuvaId, int ikiliBasinaMac) {
        assertThat(sayi("""
                SELECT count(*) FROM (
                    SELECT round_no, takim FROM (
                        SELECT round_no, home_team_id AS takim FROM matches WHERE tournament_id = ?
                        UNION ALL
                        SELECT round_no, away_team_id FROM matches WHERE tournament_id = ?) x
                     GROUP BY round_no, takim HAVING count(*) > 1) y""", turnuvaId, turnuvaId))
                .as("turda ikinci maça çıkan takım").isZero();
        assertThat(sayi("""
                SELECT count(*) FROM (
                    SELECT LEAST(home_team_id, away_team_id), GREATEST(home_team_id, away_team_id)
                      FROM matches WHERE tournament_id = ?
                     GROUP BY 1, 2 HAVING count(*) <> ?) y""", turnuvaId, ikiliBasinaMac))
                .as("ikili başına maç sayısı").isZero();
    }

    @Nested
    @DisplayName("Üretim")
    class Uretim {

        @Test
        @DisplayName("Tek devre, 4 onaylı takım: 3 tur / 6 TASLAK maç; bekleyen takım (E) fikstürde yok")
        void tekDevre() {
            FixtureService.Sonuc s = service.olustur(LIG, false, false, null);
            assertThat(s.turSayisi()).isEqualTo(3);
            assertThat(s.macSayisi()).isEqualTo(6);
            assertThat(s.bayVar()).isFalse();
            assertThat(sayi("SELECT count(*) FROM matches WHERE tournament_id = ? AND status = 'TASLAK'"
                    + " AND venue_id IS NULL AND match_date IS NULL AND match_time IS NULL", LIG)).isEqualTo(6);
            assertThat(sayi("SELECT count(DISTINCT round_no) FROM matches WHERE tournament_id = ?", LIG)).isEqualTo(3);
            assertThat(sayi("SELECT count(*) FROM matches WHERE ? IN (home_team_id, away_team_id)", E)).isZero();
            sqlOzellikleri(LIG, 1);
            assertThat(service.turlar(LIG)).allMatch(t -> t.baylar().isEmpty() && t.maclar().size() == 2);
        }

        @Test
        @DisplayName("Çift devre, 3 takım: 6 tur / 6 maç, her turda 1 bay, her takım 2 kez bay; ikililer 2 kez")
        void ciftDevreUcTakim() {
            long t = turnuva("Uclu", Map.of(A, "ONAYLANDI", B, "ONAYLANDI", C, "ONAYLANDI"));
            FixtureService.Sonuc s = service.olustur(t, true, false, null);
            assertThat(s.turSayisi()).isEqualTo(6);
            assertThat(s.macSayisi()).isEqualTo(6);
            assertThat(s.bayVar()).isTrue();
            sqlOzellikleri(t, 2);

            List<FiksturTuru> turlar = service.turlar(t);
            assertThat(turlar).extracting(FiksturTuru::no).containsExactly(1, 2, 3, 4, 5, 6);
            assertThat(turlar).allMatch(tur -> tur.maclar().size() == 1 && tur.baylar().size() == 1);
            assertThat(turlar.stream().flatMap(tur -> tur.baylar().stream()).toList())
                    .containsExactlyInAnyOrder("Takim A", "Takim A", "Takim B", "Takim B", "Takim C", "Takim C");
            // Bay geçen takım o turdaki maçta yok
            assertThat(turlar).allMatch(tur -> !tur.maclar().get(0).getHomeTeam().equals(tur.baylar().get(0))
                    && !tur.maclar().get(0).getAwayTeam().equals(tur.baylar().get(0)));
        }

        @Test
        @DisplayName("Yalnızca ONAYLANDI takımlar: bekleyen ve reddedilen fikstüre girmez")
        void yalnizcaOnaylilar() {
            long t = turnuva("Karisik", Map.of(A, "ONAYLANDI", B, "ONAYLANDI", C, "REDDEDILDI", D, "BEKLEMEDE"));
            assertThat(service.olustur(t, false, false, null).macSayisi()).isEqualTo(1);
            assertThat(eslesmeler(t)).hasSize(1);
            assertThat(sayi("SELECT count(*) FROM matches WHERE tournament_id = ? AND (home_team_id IN (3, 4) OR away_team_id IN (3, 4))", t))
                    .isZero();
        }

        @Test
        @DisplayName("Varsayılan sıra alfabetiktir: aynı girdi aynı fikstürü verir")
        void deterministik() {
            service.olustur(LIG, true, false, null);
            List<String> ilk = eslesmeler(LIG);
            service.olustur(LIG, true, true, null);
            assertThat(eslesmeler(LIG)).isEqualTo(ilk);
        }

        @Test
        @DisplayName("Karıştırma: sabit seed tekrarlanabilir, sıra alfabetikten farklı, özellikler korunur")
        void karistirma() {
            service.olustur(LIG, false, false, null);
            List<String> alfabetik = eslesmeler(LIG);

            service.olustur(LIG, false, true, 2026L);
            List<String> karisik = eslesmeler(LIG);
            sqlOzellikleri(LIG, 1);
            assertThat(karisik).hasSize(6).isNotEqualTo(alfabetik);

            service.olustur(LIG, false, true, 2026L);
            assertThat(eslesmeler(LIG)).isEqualTo(karisik);

            service.olustur(LIG, true, true, 7L);
            sqlOzellikleri(LIG, 2);
        }
    }

    @Nested
    @DisplayName("Ön koşullar")
    class OnKosullar {

        @Test
        @DisplayName("0 ve 1 onaylı takımda reddedilir; maç oluşmaz")
        void azTakim() {
            long bos = turnuva("Bos", Map.of());
            long tek = turnuva("Tek", Map.of(A, "ONAYLANDI", B, "BEKLEMEDE"));
            assertThatThrownBy(() -> service.olustur(bos, false, false, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.EN_AZ_IKI_MESAJ);
            assertThatThrownBy(() -> service.olustur(tek, true, false, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.EN_AZ_IKI_MESAJ);
            assertThat(macSayisi()).isZero();
            assertThat(service.durum(tek).engel()).isEqualTo(FixtureService.EN_AZ_IKI_MESAJ);
        }

        @Test
        @DisplayName("Fikstür varken yeniden oluşturma istenmezse reddedilir")
        void fiksturVar() {
            service.olustur(LIG, false, false, null);
            assertThatThrownBy(() -> service.olustur(LIG, true, false, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.FIKSTUR_VAR_MESAJ);
            assertThat(macSayisi()).isEqualTo(6);
        }

        @Test
        @DisplayName("Yalnızca TASLAK maç varken yeniden oluşturulur: eski maçlar silinir, yenileri yazılır")
        void yenidenTaslak() {
            service.olustur(LIG, false, false, null);
            List<Long> eskiIdler = jdbc.queryForList("SELECT id FROM matches", Long.class);
            FixtureService.Sonuc s = service.olustur(LIG, true, true, null);
            assertThat(s.silinenMac()).isEqualTo(6);
            assertThat(macSayisi()).isEqualTo(12);
            assertThat(jdbc.queryForList("SELECT id FROM matches", Long.class)).doesNotContainAnyElementsOf(eskiIdler);
            assertThat(service.durum(LIG).durum()).isEqualTo("TASLAK");
        }

        @Test
        @DisplayName("TASLAK + İPTAL karışıkken yeniden oluşturma başarılı: İPTAL maçlar da silinir")
        void yenidenTaslakVeIptal() {
            service.olustur(LIG, false, false, null);
            jdbc.update("UPDATE matches SET status = 'IPTAL' WHERE id IN (SELECT id FROM matches ORDER BY id LIMIT 2)");
            assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'IPTAL'")).isEqualTo(2);
            assertThat(service.durum(LIG).durum()).isEqualTo("TASLAK");

            FixtureService.Sonuc s = service.olustur(LIG, false, true, null);
            assertThat(s.silinenMac()).isEqualTo(6);
            assertThat(sayi("SELECT count(*) FROM matches WHERE tournament_id = ? AND status = 'TASLAK'", LIG)).isEqualTo(6);
            assertThat(sayi("SELECT count(*) FROM matches WHERE status = 'IPTAL'")).isZero();
        }

        @Test
        @DisplayName("PLANLANDI ya da OYNANDI maç varken yeniden oluşturma reddedilir; maçlar değişmez")
        void yenidenKilitli() {
            service.olustur(LIG, false, false, null);
            jdbc.update("""
                    UPDATE matches SET status = 'PLANLANDI', venue_id = 1, match_date = '2027-01-10', match_time = '14:00'
                     WHERE id = (SELECT min(id) FROM matches)""");
            List<String> once = eslesmeler(LIG);
            assertThatThrownBy(() -> service.olustur(LIG, false, true, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.YENIDEN_KILITLI_MESAJ);
            assertThat(eslesmeler(LIG)).isEqualTo(once);
            FiksturDurumu d = service.durum(LIG);
            assertThat(d.durum()).isEqualTo("KILITLI");
            assertThat(d.olusturulabilir()).isFalse();

            jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE status = 'PLANLANDI'");
            assertThatThrownBy(() -> service.olustur(LIG, true, true, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.YENIDEN_KILITLI_MESAJ);
            assertThat(macSayisi()).isEqualTo(6);
        }

        @Test
        @DisplayName("Fikstürden sonra yeni başvuru ve onay SL004 kuralıyla engellenir")
        void basvurularKapanir() {
            FiksturDurumu once = service.durum(LIG);
            assertThat(once.basvuruAcik()).isTrue();
            assertThat(once.bekleyenBasvuru()).isEqualTo(1);
            assertThat(once.tekMac()).isEqualTo(6);
            assertThat(once.ciftTur()).isEqualTo(6);

            service.olustur(LIG, false, false, null);
            assertThat(service.durum(LIG).basvuruAcik()).isFalse();
            assertThatThrownBy(() -> registrationService.onayla(LIG, BASVURU_E))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL004_MESAJ);
            long yeniTakim = sayi("INSERT INTO teams (name) VALUES ('Takim F') RETURNING id");
            assertThatThrownBy(() -> registrationService.basvur(LIG, yeniTakim))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL004_MESAJ);
            // DB tarafı da aynı kuralı uygular
            assertThatThrownBy(() -> jdbc.update("UPDATE tournament_teams SET status = 'ONAYLANDI' WHERE id = ?", BASVURU_E))
                    .hasMessageContaining("SL004");
        }
    }

    @Nested
    @DisplayName("Eşzamanlılık")
    class EsZamanlilik {

        private static final long BEKLEME_MS = 1500;
        private ExecutorService havuz;

        @BeforeEach
        void ac() {
            havuz = Executors.newFixedThreadPool(2);
        }

        @AfterEach
        void kapat() {
            havuz.shutdownNow();
        }

        private Throwable calistir(Callable<?> is) {
            try {
                is.call();
                return null;
            } catch (Throwable e) {
                return e;
            }
        }

        @Test
        @DisplayName("Aynı anda iki üretim: yalnızca biri başarılı, diğeri Türkçe hata alır; tek fikstür kadar maç")
        void ikiUretim() throws Exception {
            CountDownLatch basla = new CountDownLatch(1);
            Callable<Throwable> is = () -> {
                assertThat(basla.await(10, TimeUnit.SECONDS)).isTrue();
                return calistir(() -> service.olustur(LIG, true, false, null));
            };
            Future<Throwable> f1 = havuz.submit(is);
            Future<Throwable> f2 = havuz.submit(is);
            basla.countDown();
            List<Throwable> sonuclar = java.util.Arrays.asList(f1.get(20, TimeUnit.SECONDS), f2.get(20, TimeUnit.SECONDS));

            assertThat(sonuclar).filteredOn(java.util.Objects::isNull).hasSize(1);
            assertThat(sonuclar).filteredOn(java.util.Objects::nonNull).singleElement()
                    .isInstanceOf(BusinessRuleException.class)
                    .extracting(Throwable::getMessage).isEqualTo(FixtureService.FIKSTUR_VAR_MESAJ);
            assertThat(macSayisi()).isEqualTo(12);
        }

        /** 1. işlem üretimi yapar ve commit etmeden bekler; 2. işlem o sırada başlar. */
        private Throwable kilitliyken(Runnable ikinci, long[] sureMs) throws Exception {
            CountDownLatch uretildi = new CountDownLatch(1);
            Future<?> f1 = havuz.submit(() -> tx().executeWithoutResult(s -> {
                service.olustur(LIG, false, false, null);
                uretildi.countDown();
                try {
                    Thread.sleep(BEKLEME_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            Future<Throwable> f2 = havuz.submit(() -> {
                assertThat(uretildi.await(10, TimeUnit.SECONDS)).isTrue();
                long t0 = System.nanoTime();
                Throwable hata = calistir(() -> {
                    ikinci.run();
                    return null;
                });
                sureMs[0] = (System.nanoTime() - t0) / 1_000_000;
                return hata;
            });
            f1.get(20, TimeUnit.SECONDS);
            return f2.get(20, TimeUnit.SECONDS);
        }

        @Test
        @DisplayName("İkinci üretim 4243 kilidinde bekler, sonra ilk fikstürü görüp reddedilir")
        void kilitteBekler() throws Exception {
            long[] sure = new long[1];
            Throwable hata = kilitliyken(() -> service.olustur(LIG, true, false, null), sure);
            assertThat(hata).isInstanceOf(BusinessRuleException.class).hasMessage(FixtureService.FIKSTUR_VAR_MESAJ);
            assertThat(sure[0]).as("kilit beklendi").isGreaterThanOrEqualTo(BEKLEME_MS - 300);
            assertThat(macSayisi()).isEqualTo(6);
        }

        @Test
        @DisplayName("Üretim sürerken gelen onay trigger'da bekler ve SL004 ile reddedilir (fikstüre yarım yansımaz)")
        void uretimSirasindaOnay() throws Exception {
            long[] sure = new long[1];
            Throwable hata = kilitliyken(() -> registrationService.onayla(LIG, BASVURU_E), sure);
            assertThat(hata).isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL004_MESAJ);
            assertThat(sure[0]).as("kilit beklendi").isGreaterThanOrEqualTo(BEKLEME_MS - 300);
            assertThat(sayi("SELECT count(*) FROM tournament_teams WHERE id = ? AND status = 'BEKLEMEDE'", BASVURU_E))
                    .isEqualTo(1);
            assertThat(sayi("SELECT count(*) FROM matches WHERE ? IN (home_team_id, away_team_id)", E)).isZero();
        }
    }
}
