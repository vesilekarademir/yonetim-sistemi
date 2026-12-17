package com.sporligi.yonetimsistemi.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PlanlamaService (spor_ligi_test). LIG (01.01.2027 – 31.01.2027), A–D onaylı; tek devre fikstür:
 * 3 tur × 2 maç. 02.01.2027 Cumartesi.
 */
class PlanlamaServiceTest extends VeritabaniTestiTemel {

    private static final LocalDate CMT = LocalDate.of(2027, 1, 2);
    private static final Set<DayOfWeek> HAFTA_SONU = EnumSet.of(SATURDAY, SUNDAY);

    @Autowired
    private PlanlamaService service;

    @Autowired
    private FixtureService fixtureService;

    @Autowired
    private MatchService matchService;

    @BeforeEach
    void fikstur() {
        fixtureService.olustur(LIG, false, false, null);
    }

    private PlanlamaService.Istek istek(Set<DayOfWeek> gunler, String saatler, List<Long> sahalar) {
        return new PlanlamaService.Istek(LocalDate.of(2027, 1, 1), gunler, saatler, sahalar);
    }

    private List<String> kodlar(PlanlamaService.Onizleme o) {
        return o.atamalar().stream().map(PlanlamaService.AtamaSatiri::kod).toList();
    }

    private long sayi(String sql, Object... p) {
        return jdbc.queryForObject(sql, Long.class, p);
    }

    private long taslakSayisi() {
        return sayi("SELECT count(*) FROM matches WHERE tournament_id = ? AND status = 'TASLAK'", LIG);
    }

    /** Turun maç id'leri. */
    private List<Long> tur(int no) {
        return jdbc.queryForList("SELECT id FROM matches WHERE tournament_id = ? AND round_no = ? ORDER BY id",
                Long.class, LIG, no);
    }

    /** "macId|tarih|saat|saha" — DB'deki hâl. */
    private List<String> dbAtamalari() {
        return jdbc.queryForList("""
                SELECT id || '|' || match_date || '|' || to_char(match_time, 'HH24:MI') || '|' || venue_id
                  FROM matches WHERE tournament_id = ? AND status = 'PLANLANDI' ORDER BY id""", String.class, LIG);
    }

    @Nested
    @DisplayName("Önizleme ve kayıt")
    class OnizlemeVeKayit {

        @Test
        @DisplayName("Sığar: önizleme hiçbir şey kaydetmez; kayıt önizlemedeki atamaların aynısını yazar")
        void sigar() {
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            assertThat(o.atamalar()).hasSize(6);
            assertThat(o.turSayisi()).isEqualTo(3);
            assertThat(o.ilkTarih()).isEqualTo(CMT);
            assertThat(o.sonTarih()).isEqualTo(CMT.plusDays(7));
            Map<Integer, Set<LocalDate>> turGunleri = o.atamalar().stream().collect(Collectors.groupingBy(
                    PlanlamaService.AtamaSatiri::tur, Collectors.mapping(PlanlamaService.AtamaSatiri::tarih, Collectors.toSet())));
            assertThat(turGunleri).containsEntry(1, Set.of(CMT)).containsEntry(2, Set.of(CMT.plusDays(1)))
                    .containsEntry(3, Set.of(CMT.plusDays(7)));
            assertThat(taslakSayisi()).as("önizleme kaydetmez").isEqualTo(6);

            PlanlamaService.KayitSonucu s = service.kaydet(LIG, kodlar(o));
            assertThat(s.macSayisi()).isEqualTo(6);
            assertThat(s.ilkTarih()).isEqualTo(CMT);
            assertThat(s.sonTarih()).isEqualTo(CMT.plusDays(7));
            assertThat(taslakSayisi()).isZero();
            assertThat(dbAtamalari()).containsExactlyInAnyOrderElementsOf(kodlar(o));
        }

        @Test
        @DisplayName("Sığmıyor: Türkçe hata, kaç maçın sığmadığı yazılır; hiçbir şey kaydedilmez")
        void sigmiyor() {
            // Ocak 2027'de 5 Cumartesi × tek saat × tek saha = 5 slot; 6 maç var
            assertThatThrownBy(() -> service.onizle(LIG, istek(EnumSet.of(SATURDAY), "14:00", List.of(SAHA1))))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage("Fikstür turnuva bitiş tarihine (31.01.2027) sığmıyor: 1 / 6 maç yerleştirilemedi."
                            + " Daha fazla maç günü, saat ya da saha seçin.");
            assertThat(taslakSayisi()).isEqualTo(6);
        }

        @Test
        @DisplayName("Mevcut dolu slotlar (başka turnuvanın maçı) atlanır")
        void doluSlotlarAtlanir() {
            planliMacEkleSql(KUPA, A, B, SAHA1, CMT, LocalTime.of(14, 0));
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            assertThat(o.atamalar()).noneMatch(a -> a.tarih().equals(CMT) && a.saat().equals(LocalTime.of(14, 0)));
            service.kaydet(LIG, kodlar(o));
            assertThat(taslakSayisi()).isZero();
        }

        @Test
        @DisplayName("Aktif saha randevusunun dilimi (22. adım) atlanır; iptal edilmiş randevu dilimi tutmaz")
        void randevuluSlotlarAtlanir() {
            jdbc.update("INSERT INTO users (username, password, role) VALUES ('hakem1', '-', 'REFEREE')");
            jdbc.update("""
                    INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status, cancelled_at) VALUES
                        (?, ?, '14:00', 'Antrenman', 1, 'AKTIF', NULL),
                        (?, ?, '16:00', 'Iptal', 1, 'IPTAL', now())""", SAHA1, CMT, SAHA1, CMT);
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            assertThat(o.atamalar()).noneMatch(a -> a.tarih().equals(CMT) && a.saat().equals(LocalTime.of(14, 0)));
            assertThat(o.atamalar()).anyMatch(a -> a.tarih().equals(CMT) && a.saat().equals(LocalTime.of(16, 0)));
            service.kaydet(LIG, kodlar(o));
            assertThat(taslakSayisi()).isZero();
        }

        @Test
        @DisplayName("Aynı gün kuralı (SL001): elle erken planlanmış 3. tur maçının takımları o gün tekrar oynatılmaz")
        void ayniGunKurali() {
            long tur3 = tur(3).get(0);
            matchService.planla(tur3, SAHA2, CMT, LocalTime.of(10, 0));      // 3. tur maçı 02.01'de
            Set<Long> takimlar = Set.copyOf(jdbc.queryForList(
                    "SELECT unnest(ARRAY[home_team_id, away_team_id]) FROM matches WHERE id = ?", Long.class, tur3));

            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            for (PlanlamaService.AtamaSatiri a : o.atamalar()) {
                if (a.tarih().equals(CMT)) {
                    long ev = sayi("SELECT home_team_id FROM matches WHERE id = ?", a.macId());
                    long dep = sayi("SELECT away_team_id FROM matches WHERE id = ?", a.macId());
                    assertThat(takimlar).doesNotContain(ev, dep);
                }
            }
            // 4 takımda 1. turun iki maçında da 3. tur maçının takımlarından biri var: ikisi de Pazar'a kayar
            assertThat(o.atamalar().stream().filter(a -> a.tur() == 1).map(PlanlamaService.AtamaSatiri::tarih))
                    .containsOnly(CMT.plusDays(1));
            service.kaydet(LIG, kodlar(o));                                  // DB trigger'ı da kabul eder
            assertThat(taslakSayisi()).isZero();
        }

        @Test
        @DisplayName("Kısmen planlanmış fikstürde yalnızca TASLAK maçlar planlanır; planlı tur sonraki turu iter")
        void kismenPlanli() {
            long tur2 = tur(2).get(0);
            matchService.planla(tur2, SAHA2, CMT.plusDays(8), LocalTime.of(10, 0));    // 2. tur 10.01'de
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            assertThat(o.atamalar()).hasSize(5).noneMatch(a -> a.macId() == tur2);
            // 3. tur, 2. turun son gününden (10.01) sonra
            assertThat(o.atamalar()).filteredOn(a -> a.tur() == 3)
                    .allMatch(a -> a.tarih().isAfter(CMT.plusDays(8)));
        }
    }

    @Nested
    @DisplayName("Önizlemeden sonra değişiklik")
    class Eskime {

        @Test
        @DisplayName("Bir maç bu arada elle planlandı: kayıt reddedilir, hiçbir atama yazılmaz")
        void macElleplanlandi() {
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            long elle = tur(3).get(1);
            matchService.planla(elle, SAHA2, CMT.plusDays(14), LocalTime.of(10, 0));
            assertThatThrownBy(() -> service.kaydet(LIG, kodlar(o)))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(PlanlamaService.ONIZLEME_ESKI_MESAJ);
            assertThat(taslakSayisi()).isEqualTo(5);
        }

        @Test
        @DisplayName("Slot bu arada doldu: son atamada hata, önceki atamalar da geri alınır (tek transaction)")
        void slotDoldu() {
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            PlanlamaService.AtamaSatiri son = o.atamalar().get(o.atamalar().size() - 1);
            planliMacEkleSql(KUPA, A, B, SAHA1, son.tarih(), son.saat());
            assertThatThrownBy(() -> service.kaydet(LIG, kodlar(o)))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageStartingWith(PlanlamaService.ONIZLEME_ESKI_MESAJ)
                    .hasMessageContaining(DbErrorTranslator.SAHA_DOLU_MESAJ);
            assertThat(taslakSayisi()).as("hiçbiri kaydedilmedi").isEqualTo(6);
        }

        @Test
        @DisplayName("Eksik ya da bozuk atama listesi reddedilir")
        void bozukListe() {
            PlanlamaService.Onizleme o = service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)));
            List<String> eksik = new ArrayList<>(kodlar(o));
            eksik.remove(0);
            assertThatThrownBy(() -> service.kaydet(LIG, eksik)).hasMessage(PlanlamaService.ONIZLEME_ESKI_MESAJ);
            List<String> tekrar = new ArrayList<>(kodlar(o));
            tekrar.set(0, tekrar.get(1));
            assertThatThrownBy(() -> service.kaydet(LIG, tekrar)).hasMessage(PlanlamaService.ONIZLEME_ESKI_MESAJ);
            assertThatThrownBy(() -> service.kaydet(LIG, List.of("x|y"))).hasMessage(PlanlamaService.ONIZLEME_ESKI_MESAJ);
            assertThatThrownBy(() -> service.kaydet(LIG, List.of())).hasMessage("Kaydedilecek atama yok.");
            assertThat(taslakSayisi()).isEqualTo(6);
        }
    }

    @Nested
    @DisplayName("Girdi doğrulama")
    class Dogrulama {

        @Test
        @DisplayName("Gün, saat, saha ve başlangıç kontrolleri Türkçe hata verir")
        void girdiler() {
            assertThatThrownBy(() -> service.onizle(LIG, istek(Set.of(), "14:00", List.of(SAHA1))))
                    .hasMessage("En az bir maç günü seçin.");
            assertThatThrownBy(() -> service.onizle(LIG, istek(HAFTA_SONU, " ", List.of(SAHA1))))
                    .hasMessage("En az bir saat girin (ör. 14:00, 16:00).");
            assertThatThrownBy(() -> service.onizle(LIG, istek(HAFTA_SONU, "14:00, 25:00", List.of(SAHA1))))
                    .hasMessage("Saat biçimi geçersiz: \"25:00\" (ör. 14:00).");
            assertThatThrownBy(() -> service.onizle(LIG, istek(HAFTA_SONU, "14:00", List.of())))
                    .hasMessage("En az bir saha seçin.");
            assertThatThrownBy(() -> service.onizle(LIG, new PlanlamaService.Istek(null, HAFTA_SONU, "14:00", List.of(SAHA1))))
                    .hasMessage("Başlangıç tarihi gerekli.");
            assertThatThrownBy(() -> service.onizle(LIG, new PlanlamaService.Istek(LocalDate.of(2026, 12, 31), HAFTA_SONU, "14:00", List.of(SAHA1))))
                    .hasMessage("Başlangıç tarihi turnuva başlangıcından (01.01.2027) önce olamaz.");
            assertThatThrownBy(() -> service.onizle(LIG, new PlanlamaService.Istek(LocalDate.of(2027, 2, 1), HAFTA_SONU, "14:00", List.of(SAHA1))))
                    .hasMessage("Başlangıç tarihi turnuva bitişinden (31.01.2027) sonra olamaz.");
        }

        @Test
        @DisplayName("Saat listesi: 9:30 kabul edilir, sıralanır, tekrarlar atılır")
        void saatAyristirma() {
            assertThat(PlanlamaService.saatleriAyristir("16:00, 9:30;14:00 16:00"))
                    .containsExactly(LocalTime.of(9, 30), LocalTime.of(14, 0), LocalTime.of(16, 0));
        }

        @Test
        @DisplayName("Spor türüne uygun olmayan saha seçilemez (SL007)")
        void uygunsuzSaha() {
            jdbc.update("DELETE FROM venue_sports WHERE venue_id = 2 AND sport_type = 'FUTBOL'");
            assertThatThrownBy(() -> service.onizle(LIG, istek(HAFTA_SONU, "14:00", List.of(SAHA1, SAHA2))))
                    .hasMessage("Saha 2: " + DbErrorTranslator.SL007_MESAJ);
        }

        @Test
        @DisplayName("Taslak maç yoksa Türkçe hata")
        void taslakYok() {
            service.kaydet(LIG, kodlar(service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1)))));
            assertThatThrownBy(() -> service.onizle(LIG, istek(HAFTA_SONU, "14:00", List.of(SAHA1))))
                    .hasMessage(PlanlamaService.TASLAK_YOK_MESAJ);
        }
    }

    @Nested
    @DisplayName("Turnuva kilidi (4243)")
    class Kilit {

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

        @Test
        @DisplayName("Aynı önizleme iki kez kaydedilirse ikincisi kilitte bekler, sonra reddedilir; maçlar bir kez planlanır")
        void ikiKayit() throws Exception {
            List<String> kodlar = kodlar(service.onizle(LIG, istek(HAFTA_SONU, "14:00, 16:00", List.of(SAHA1))));
            CountDownLatch kaydedildi = new CountDownLatch(1);
            Future<?> f1 = havuz.submit(() -> tx().executeWithoutResult(s -> {
                service.kaydet(LIG, kodlar);
                kaydedildi.countDown();
                try {
                    Thread.sleep(BEKLEME_MS);                    // commit etmeden kilidi tut
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            Future<Object[]> f2 = havuz.submit(() -> {
                assertThat(kaydedildi.await(10, TimeUnit.SECONDS)).isTrue();
                long t0 = System.nanoTime();
                Throwable hata = null;
                try {
                    service.kaydet(LIG, kodlar);
                } catch (Throwable e) {
                    hata = e;
                }
                return new Object[]{hata, (System.nanoTime() - t0) / 1_000_000};
            });
            f1.get(20, TimeUnit.SECONDS);
            Object[] sonuc = f2.get(20, TimeUnit.SECONDS);

            assertThat((Throwable) sonuc[0]).isInstanceOf(BusinessRuleException.class)
                    .hasMessage(PlanlamaService.ONIZLEME_ESKI_MESAJ);
            assertThat((long) sonuc[1]).as("kilit beklendi").isGreaterThanOrEqualTo(BEKLEME_MS - 300);
            assertThat(taslakSayisi()).isZero();
            assertThat(dbAtamalari()).containsExactlyInAnyOrderElementsOf(kodlar);
        }
    }
}
