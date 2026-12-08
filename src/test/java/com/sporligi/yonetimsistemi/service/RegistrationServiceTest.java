package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.BasvuruOzeti;
import com.sporligi.yonetimsistemi.dto.BasvuruSatiri;
import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Başvuru ve değerlendirme kuralları (spor_ligi_test).
 * Temel veri: Lig'de A–D ONAYLANDI (başvuru id 1–4), E BEKLEMEDE (id 5); Kupa'da A, B ONAYLANDI (id 6, 7).
 * Turnuvalar 2027 Ocak'ta (henüz tamamlanmamış) ve maçsız.
 */
class RegistrationServiceTest extends VeritabaniTestiTemel {

    private static final long LIG_A = 1, LIG_E = 5;

    @Autowired
    private RegistrationService service;

    @Autowired
    private StandingService standingService;

    @Autowired
    private TournamentRepository tournamentRepository;

    @Autowired
    private DbErrorTranslator translator;

    private String basvuruDurumu(long id) {
        return jdbc.queryForObject("SELECT status FROM tournament_teams WHERE id = ?", String.class, id);
    }

    private String gerekce(long id) {
        return jdbc.queryForObject("SELECT review_note FROM tournament_teams WHERE id = ?", String.class, id);
    }

    private LocalDateTime kararZamani(long id) {
        return jdbc.queryForObject("SELECT reviewed_at FROM tournament_teams WHERE id = ?", LocalDateTime.class, id);
    }

    private long yeniTakim(String ad) {
        return jdbc.queryForObject("INSERT INTO teams (name) VALUES (?) RETURNING id", Long.class, ad);
    }

    private void taslakMac(long turnuva, long ev, long dep, String durum) {
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, ?, ?, ?)",
                turnuva, ev, dep, durum);
    }

    // ================================================================== geçişler

    @Nested
    @DisplayName("Durum geçişleri")
    class Gecisler {

        @Test
        @DisplayName("Yeni başvuru BEKLEMEDE olarak kaydedilir; karar bilgisi boştur")
        void basvuru() {
            long id = service.basvur(KUPA, C).getId();
            assertThat(basvuruDurumu(id)).isEqualTo("BEKLEMEDE");
            assertThat(kararZamani(id)).isNull();
        }

        @Test
        @DisplayName("BEKLEMEDE → ONAYLANDI: karar zamanı yazılır")
        void onay() {
            service.onayla(LIG, LIG_E);
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("ONAYLANDI");
            assertThat(kararZamani(LIG_E)).isNotNull();
            assertThat(gerekce(LIG_E)).isNull();
        }

        @Test
        @DisplayName("BEKLEMEDE → REDDEDILDI: gerekçe (boşluklardan arındırılmış) ve karar zamanı yazılır")
        void retGerekceli() {
            service.reddet(LIG, LIG_E, "  Kadro listesi eksik  ");
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("REDDEDILDI");
            assertThat(gerekce(LIG_E)).isEqualTo("Kadro listesi eksik");
            assertThat(kararZamani(LIG_E)).isNotNull();
        }

        @Test
        @DisplayName("Gerekçe isteğe bağlıdır: boş gerekçe NULL kaydedilir")
        void retGerekcesiz() {
            service.reddet(LIG, LIG_E, "   ");
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("REDDEDILDI");
            assertThat(gerekce(LIG_E)).isNull();
        }

        @Test
        @DisplayName("ONAYLANDI → REDDEDILDI: maçı olmayan onaylı takım reddedilebilir")
        void onayliReddedilir() {
            service.reddet(LIG, LIG_A, null);
            assertThat(basvuruDurumu(LIG_A)).isEqualTo("REDDEDILDI");
        }

        @Test
        @DisplayName("REDDEDILDI → BEKLEMEDE (yeniden değerlendir): gerekçe ve karar zamanı temizlenir")
        void yenidenDegerlendir() {
            service.reddet(LIG, LIG_E, "Eksik belge");
            service.yenidenDegerlendir(LIG, LIG_E);
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("BEKLEMEDE");
            assertThat(gerekce(LIG_E)).isNull();
            assertThat(kararZamani(LIG_E)).isNull();
        }

        @Test
        @DisplayName("İzin verilmeyen geçişler Türkçe hata verir ve durum değişmez")
        void gecersizGecisler() {
            assertThatThrownBy(() -> service.onayla(LIG, LIG_A))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage("Başvuru durumu Onaylandı iken Onaylandı yapılamaz.");
            assertThatThrownBy(() -> service.yenidenDegerlendir(LIG, LIG_A))
                    .hasMessage("Başvuru durumu Onaylandı iken Beklemede yapılamaz.");
            assertThatThrownBy(() -> service.yenidenDegerlendir(LIG, LIG_E))
                    .hasMessage("Başvuru durumu Beklemede iken Beklemede yapılamaz.");

            service.reddet(LIG, LIG_E, null);
            assertThatThrownBy(() -> service.onayla(LIG, LIG_E))
                    .hasMessage("Başvuru durumu Reddedildi iken Onaylandı yapılamaz.");
            assertThatThrownBy(() -> service.reddet(LIG, LIG_E, null))
                    .hasMessage("Başvuru durumu Reddedildi iken Reddedildi yapılamaz.");
            assertThat(basvuruDurumu(LIG_A)).isEqualTo("ONAYLANDI");
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("REDDEDILDI");
        }

        @Test
        @DisplayName("Gerekçe 500 karakteri aşamaz")
        void uzunGerekce() {
            assertThatThrownBy(() -> service.reddet(LIG, LIG_E, "x".repeat(501)))
                    .hasMessage("Gerekçe en fazla 500 karakter olabilir.");
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("BEKLEMEDE");
        }

        @Test
        @DisplayName("Başka turnuvanın başvurusu bu turnuva adresinden değiştirilemez")
        void yanlisTurnuva() {
            assertThatThrownBy(() -> service.onayla(KUPA, LIG_E)).hasMessage("Başvuru bulunamadı: " + LIG_E);
        }
    }

    // ================================================================== kapalı başvurular

    @Nested
    @DisplayName("Başvuruların kapalı olduğu durumlar")
    class Kapali {

        @Test
        @DisplayName("Aynı takım aynı turnuvaya ikinci kez başvuramaz (serviste)")
        void ayniTakimIkinciKez() {
            assertThatThrownBy(() -> service.basvur(LIG, E))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage(DbErrorTranslator.ZATEN_BASVURMUS_MESAJ);
        }

        @Test
        @DisplayName("Servis atlanırsa uq_tournament_teams engeller; hata Türkçe mesaja çevrilir")
        void ayniTakimVeritabani() {
            Throwable hata = catchThrowable(() -> jdbc.update(
                    "INSERT INTO tournament_teams (tournament_id, team_id) VALUES (?, ?)", LIG, A));
            assertThat(translator.translate(hata)).get()
                    .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.ZATEN_BASVURMUS_MESAJ);
        }

        @Test
        @DisplayName("Tamamlanmış turnuvaya başvuru yapılamaz (yalnızca serviste: kural bugünün tarihine bağlı)")
        void tamamlanmisTurnuva() {
            long eski = jdbc.queryForObject("""
                    INSERT INTO tournaments (name, sport_type, start_date, end_date)
                    VALUES ('Eski', 'FUTBOL', CURRENT_DATE - 60, CURRENT_DATE - 1) RETURNING id""", Long.class);
            assertThat(service.basvuruKapaliNedeni(eski, LocalDate.now())).contains(RegistrationService.KAPALI_TAMAMLANDI_MESAJ);
            assertThatThrownBy(() -> service.basvur(eski, A)).hasMessage(RegistrationService.KAPALI_TAMAMLANDI_MESAJ);

            // Bitiş günü dahil açıktır
            long bugunBiten = jdbc.queryForObject("""
                    INSERT INTO tournaments (name, sport_type, start_date, end_date)
                    VALUES ('Bugun Biten', 'FUTBOL', CURRENT_DATE - 10, CURRENT_DATE) RETURNING id""", Long.class);
            service.basvur(bugunBiten, A);
        }

        @Test
        @DisplayName("Fikstür oluşmuşsa (iptal edilmemiş maç) yeni başvuru alınmaz ve hiçbir durum değişmez")
        void fiksturOlusmus() {
            long f = yeniTakim("Takim F");
            taslakMac(LIG, A, B, "TASLAK");

            assertThat(service.kararKapaliNedeni(LIG)).contains(DbErrorTranslator.SL004_MESAJ);
            assertThat(service.basvuruKapaliNedeni(LIG, LocalDate.now())).contains(DbErrorTranslator.SL004_MESAJ);
            assertThatThrownBy(() -> service.basvur(LIG, f)).hasMessage(DbErrorTranslator.SL004_MESAJ);
            assertThatThrownBy(() -> service.onayla(LIG, LIG_E)).hasMessage(DbErrorTranslator.SL004_MESAJ);
            assertThatThrownBy(() -> service.reddet(LIG, LIG_E, null)).hasMessage(DbErrorTranslator.SL004_MESAJ);
            // "Maçı olan onaylı takım reddedilemez" kuralı bu kuralın içinde kalır: A'nın maçı var, fikstür de oluşmuş.
            assertThatThrownBy(() -> service.reddet(LIG, LIG_A, null)).hasMessage(DbErrorTranslator.SL004_MESAJ);
            assertThat(basvuruDurumu(LIG_A)).isEqualTo("ONAYLANDI");
            assertThat(basvuruDurumu(LIG_E)).isEqualTo("BEKLEMEDE");

            // Başka turnuva etkilenmez
            assertThat(service.kararKapaliNedeni(KUPA)).isEmpty();
        }

        @Test
        @DisplayName("Servis atlanırsa trigger SL004 ile engeller (INSERT ve UPDATE); hata Türkçe mesaja çevrilir")
        void fiksturVeritabani() {
            long f = yeniTakim("Takim F");
            taslakMac(LIG, A, B, "TASLAK");
            Throwable ekleme = catchThrowable(() -> jdbc.update(
                    "INSERT INTO tournament_teams (tournament_id, team_id) VALUES (?, ?)", LIG, f));
            Throwable guncelleme = catchThrowable(() -> jdbc.update(
                    "UPDATE tournament_teams SET status = 'ONAYLANDI', reviewed_at = now() WHERE id = ?", LIG_E));
            for (Throwable hata : new Throwable[]{ekleme, guncelleme}) {
                assertThat(translator.translate(hata)).get()
                        .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.SL004_MESAJ);
            }
        }

        @Test
        @DisplayName("Yalnızca iptal edilmiş maç varsa başvurular açıktır; o maçın takımı da reddedilebilir")
        void yalnizcaIptalMac() {
            long f = yeniTakim("Takim F");
            taslakMac(LIG, A, B, "IPTAL");
            assertThat(service.kararKapaliNedeni(LIG)).isEmpty();
            service.basvur(LIG, f);
            service.reddet(LIG, LIG_A, "Kural ihlali");
            assertThat(basvuruDurumu(LIG_A)).isEqualTo("REDDEDILDI");
        }
    }

    // ================================================================== DB kısıtları

    @Test
    @DisplayName("Servis atlanırsa geçiş tablosu trigger'da da uygulanır (SL005)")
    void gecisVeritabani() {
        Throwable hata = catchThrowable(() -> jdbc.update(
                "UPDATE tournament_teams SET status = 'BEKLEMEDE', reviewed_at = NULL WHERE id = ?", LIG_A));
        assertThat(translator.translate(hata)).get()
                .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.SL005_MESAJ);
    }

    @Test
    @DisplayName("ck_tournament_teams_review: bekleyen başvuruda karar bilgisi, onaylıda gerekçe olamaz")
    void kararKisiti() {
        for (String sql : new String[]{
                "UPDATE tournament_teams SET reviewed_at = now() WHERE id = " + LIG_E,
                "UPDATE tournament_teams SET review_note = 'x' WHERE id = " + LIG_A}) {
            Throwable hata = catchThrowable(() -> jdbc.update(sql));
            assertThat(translator.translate(hata)).as(sql).get()
                    .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.BASVURU_KARAR_MESAJ);
        }
    }

    // ================================================================== sorgular

    @Test
    @DisplayName("Liste: önce bekleyenler; durum filtresi yalnızca o durumu getirir")
    void listeVeFiltre() {
        assertThat(service.liste(LIG, null)).extracting(BasvuruSatiri::getTeamName)
                .containsExactly("Takim E", "Takim A", "Takim B", "Takim C", "Takim D");
        assertThat(service.liste(LIG, RegistrationStatus.BEKLEMEDE)).extracting(BasvuruSatiri::getTeamName)
                .containsExactly("Takim E");
        assertThat(service.liste(LIG, RegistrationStatus.ONAYLANDI)).hasSize(4);
        assertThat(service.liste(LIG, RegistrationStatus.REDDEDILDI)).isEmpty();

        service.reddet(LIG, LIG_E, "Eksik belge");
        BasvuruSatiri red = service.liste(LIG, RegistrationStatus.REDDEDILDI).get(0);
        assertThat(red.getReviewNote()).isEqualTo("Eksik belge");
        assertThat(red.getReviewedAt()).isNotNull();
        assertThat(red.getAppliedAt()).isNotNull();
    }

    @Test
    @DisplayName("Özet (GROUP BY + GROUPING SETS): durum başına sayılar, başvurusu olmayan durum 0, toplam SQL'de")
    void ozet() {
        assertThat(service.ozet(LIG)).isEqualTo(new BasvuruOzeti(5, 1, 4, 0));
        service.reddet(LIG, LIG_E, null);
        assertThat(service.ozet(LIG)).isEqualTo(new BasvuruOzeti(5, 0, 4, 1));

        long bos = jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type) VALUES ('Bos', 'FUTBOL') RETURNING id""", Long.class);
        assertThat(service.ozet(bos)).isEqualTo(new BasvuruOzeti(0, 0, 0, 0));
    }

    @Test
    @DisplayName("Başvuru formundaki liste yalnızca bu turnuvaya başvurmamış takımları içerir")
    void basvurabilecekTakimlar() {
        assertThat(service.basvurabilecekTakimlar(KUPA)).extracting(Team::getName)
                .containsExactly("Takim C", "Takim D", "Takim E");
        assertThat(service.basvurabilecekTakimlar(LIG)).isEmpty();
    }

    @Test
    @DisplayName("Onaydan sonra takım puan tablosunda 0'larla görünür ve onaylı takım sayısı artar")
    void onaySonrasiPuanTablosu() {
        long id = service.basvur(KUPA, C).getId();
        assertThat(standingService.puanDurumu(KUPA)).extracting(PuanSatiri::getTeamName).doesNotContain("Takim C");

        service.onayla(KUPA, id);
        PuanSatiri c = standingService.puanDurumu(KUPA).stream()
                .filter(s -> s.getTeamName().equals("Takim C")).findFirst().orElseThrow();
        assertThat(java.util.List.of(c.getPlayed(), c.getWon(), c.getDrawn(), c.getLost(),
                c.getGoalsFor(), c.getGoalsAgainst(), c.getPoints())).containsOnly(0L);
        assertThat(tournamentRepository.turnuvaOzeti(KUPA, GUN).orElseThrow().getOnayliTakim()).isEqualTo(3);
    }
}
