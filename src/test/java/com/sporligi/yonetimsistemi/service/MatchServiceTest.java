package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchServiceTest extends VeritabaniTestiTemel {

    @Autowired
    private MatchService service;

    /** Maçı (A–B, Lig) servis üzerinden istenen duruma getirir. */
    private long maciDurumaGetir(MatchStatus hedef) {
        long id = service.fikstureEkle(LIG, A, B, 1).getId();
        if (hedef == MatchStatus.TASLAK) return id;
        service.planla(id, SAHA1, GUN, SAAT14);
        if (hedef == MatchStatus.PLANLANDI) return id;
        service.durumDegistir(id, hedef);   // OYNANDI veya IPTAL
        return id;
    }

    // ------------------------------------------------------------------ fikstür ve plan kuralları

    @Nested
    @DisplayName("Fikstür ve planlama kuralları")
    class Kurallar {

        @Test
        @DisplayName("Fikstüre eklenen maç TASLAK olur, saha/tarih/saat boştur")
        void fikstureEklenenMacTaslak() {
            Match m = service.fikstureEkle(LIG, A, B, 1);
            assertThat(durum(m.getId())).isEqualTo("TASLAK");
            assertThat(m.getMatchDate()).isNull();
            assertThat(m.getVenue()).isNull();
        }

        @Test
        @DisplayName("Takım kendisiyle maç yapamaz")
        void takimKendisiyleOynayamaz() {
            assertThatThrownBy(() -> service.fikstureEkle(LIG, A, A, 1))
                    .isInstanceOf(BusinessRuleException.class).hasMessageContaining("kendisiyle");
        }

        @Test
        @DisplayName("Başvurusu ONAYLANDI olmayan takım fikstüre eklenemez")
        void onaylanmamisTakimEklenemez() {
            assertThatThrownBy(() -> service.fikstureEkle(LIG, A, E, 1))
                    .isInstanceOf(BusinessRuleException.class).hasMessageContaining("Takim E bu turnuvaya kayıtlı değil");
            assertThat(macSayisi()).isZero();
        }

        @Test
        @DisplayName("Tarih turnuva aralığı dışındaysa planlanamaz")
        void turnuvaAraligiDisi() {
            long id = service.fikstureEkle(LIG, A, B, 1).getId();
            assertThatThrownBy(() -> service.planla(id, SAHA1, LocalDate.of(2027, 2, 1), SAAT14))
                    .isInstanceOf(BusinessRuleException.class).hasMessageContaining("turnuva tarihleri");
            assertThatThrownBy(() -> service.planla(id, SAHA1, LocalDate.of(2026, 12, 31), SAAT14))
                    .isInstanceOf(BusinessRuleException.class).hasMessageContaining("turnuva tarihleri");
            assertThat(durum(id)).isEqualTo("TASLAK");
        }

        @Test
        @DisplayName("Saha, tarih veya saat eksikse planlanamaz")
        void eksikPlanBilgisi() {
            long id = service.fikstureEkle(LIG, A, B, 1).getId();
            assertThatThrownBy(() -> service.planla(id, SAHA1, GUN, null))
                    .isInstanceOf(BusinessRuleException.class).hasMessage("Planlamak için saha, tarih ve saat gerekli.");
        }

        @Test
        @DisplayName("Aynı turnuvada aynı gün ikinci maç (ev veya deplasman) servis tarafından engellenir")
        void ayniGunIkinciMac() {
            maciDurumaGetir(MatchStatus.PLANLANDI);                       // A–B, GUN
            long ikinci = service.fikstureEkle(LIG, C, A, 2).getId();      // A deplasmanda
            assertThatThrownBy(() -> service.planla(ikinci, SAHA2, GUN, SAAT16))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL001_MESAJ);
            assertThat(durum(ikinci)).isEqualTo("TASLAK");
        }

        @Test
        @DisplayName("Farklı turnuvada aynı gün maç serbesttir")
        void farkliTurnuvadaAyniGunSerbest() {
            maciDurumaGetir(MatchStatus.PLANLANDI);                       // Lig: A–B, GUN
            long kupa = service.fikstureEkle(KUPA, A, B, 1).getId();
            service.planla(kupa, SAHA2, GUN, SAAT16);
            assertThat(durum(kupa)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("İptal edilmiş maç aynı gün kuralında sayılmaz")
        void iptalMacAyniGundeSayilmaz() {
            maciDurumaGetir(MatchStatus.IPTAL);                           // A–B, GUN, IPTAL
            long yeni = service.fikstureEkle(LIG, A, C, 2).getId();
            service.planla(yeni, SAHA1, GUN, SAAT14);                     // aynı slot da serbest
            assertThat(durum(yeni)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("Dolu saha slotu (başka turnuvada bile) engellenir; aynı saha farklı saatte serbesttir")
        void sahaSlotu() {
            long lig = service.fikstureEkle(LIG, C, D, 1).getId();
            service.planla(lig, SAHA1, GUN, SAAT14);
            long kupa = service.fikstureEkle(KUPA, A, B, 1).getId();
            assertThatThrownBy(() -> service.planla(kupa, SAHA1, GUN, SAAT14))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SAHA_DOLU_MESAJ);
            service.planla(kupa, SAHA1, GUN, SAAT16);
            assertThat(durum(kupa)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("PLANLANDI maç yeni bir slota ertelenebilir (kendisiyle çakışmaz)")
        void planliMacErtelenebilir() {
            long id = maciDurumaGetir(MatchStatus.PLANLANDI);
            service.planla(id, SAHA1, GUN, SAAT16);                       // aynı gün, kendisi hariç tutulur
            service.planla(id, SAHA2, GUN.plusDays(1), SAAT14);
            assertThat(jdbc.queryForObject("SELECT match_date FROM matches WHERE id = ?", LocalDate.class, id))
                    .isEqualTo(GUN.plusDays(1));
        }

        @Test
        @DisplayName("PLANLANDI maçın takımları değişirken aynı gün kuralı yeniden denetlenir")
        void takimDegisimindeAyniGunKontrolu() {
            long ab = maciDurumaGetir(MatchStatus.PLANLANDI);             // A–B, GUN
            long cd = service.fikstureEkle(LIG, C, D, 1).getId();
            service.planla(cd, SAHA2, GUN, SAAT16);
            assertThatThrownBy(() -> service.takimlariDegistir(cd, C, A))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL001_MESAJ);
            assertThat(jdbc.queryForObject("SELECT away_team_id FROM matches WHERE id = ?", Long.class, cd)).isEqualTo(D);
            assertThat(durum(ab)).isEqualTo("PLANLANDI");
        }
    }

    // ------------------------------------------------------------------ durum geçişleri

    @Nested
    @DisplayName("Durum geçişleri")
    class Gecisler {

        @Test
        @DisplayName("TASLAK → PLANLANDI")
        void taslaktanPlanlandiya() {
            long id = maciDurumaGetir(MatchStatus.TASLAK);
            service.planla(id, SAHA1, GUN, SAAT14);
            assertThat(durum(id)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("PLANLANDI → OYNANDI")
        void planlandidanOynandiya() {
            long id = maciDurumaGetir(MatchStatus.PLANLANDI);
            service.durumDegistir(id, MatchStatus.OYNANDI);
            assertThat(durum(id)).isEqualTo("OYNANDI");
        }

        @Test
        @DisplayName("TASLAK → IPTAL")
        void taslaktanIptale() {
            long id = maciDurumaGetir(MatchStatus.TASLAK);
            service.durumDegistir(id, MatchStatus.IPTAL);
            assertThat(durum(id)).isEqualTo("IPTAL");
        }

        @Test
        @DisplayName("PLANLANDI → IPTAL")
        void planlandidanIptale() {
            long id = maciDurumaGetir(MatchStatus.PLANLANDI);
            service.durumDegistir(id, MatchStatus.IPTAL);
            assertThat(durum(id)).isEqualTo("IPTAL");
        }

        @Test
        @DisplayName("IPTAL → PLANLANDI (eski slotla, kontrollerden geçerek)")
        void iptaldenPlanlandiyaEskiSlot() {
            long id = maciDurumaGetir(MatchStatus.IPTAL);
            service.durumDegistir(id, MatchStatus.PLANLANDI);
            assertThat(durum(id)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("IPTAL → PLANLANDI (yeni slotla)")
        void iptaldenPlanlandiyaYeniSlot() {
            long id = maciDurumaGetir(MatchStatus.IPTAL);
            service.planla(id, SAHA2, GUN.plusDays(3), SAAT16);
            assertThat(durum(id)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("IPTAL → PLANLANDI reddedilir: eski slot bu arada doldu")
        void iptaldenPlanlandiyaSlotDolu() {
            long id = maciDurumaGetir(MatchStatus.IPTAL);                 // SAHA1, GUN, 14:00
            long cd = service.fikstureEkle(LIG, C, D, 1).getId();
            service.planla(cd, SAHA1, GUN, SAAT14);
            assertThatThrownBy(() -> service.durumDegistir(id, MatchStatus.PLANLANDI))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SAHA_DOLU_MESAJ);
            assertThat(durum(id)).isEqualTo("IPTAL");
        }

        @Test
        @DisplayName("IPTAL → PLANLANDI reddedilir: takımın o gün başka maçı var")
        void iptaldenPlanlandiyaAyniGun() {
            long id = maciDurumaGetir(MatchStatus.IPTAL);                 // A–B, GUN
            long ac = service.fikstureEkle(LIG, A, C, 2).getId();
            service.planla(ac, SAHA2, GUN, SAAT16);
            assertThatThrownBy(() -> service.durumDegistir(id, MatchStatus.PLANLANDI))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL001_MESAJ);
            assertThat(durum(id)).isEqualTo("IPTAL");
        }

        @Test
        @DisplayName("IPTAL → PLANLANDI reddedilir: takımın başvurusu artık onaylı değil")
        void iptaldenPlanlandiyaOnayKalkti() {
            long id = maciDurumaGetir(MatchStatus.IPTAL);
            jdbc.update("UPDATE tournament_teams SET status = 'REDDEDILDI' WHERE tournament_id = 1 AND team_id = 2");
            assertThatThrownBy(() -> service.durumDegistir(id, MatchStatus.PLANLANDI))
                    .isInstanceOf(BusinessRuleException.class).hasMessageContaining("Takim B bu turnuvaya kayıtlı değil");
            assertThat(durum(id)).isEqualTo("IPTAL");
        }

        @ParameterizedTest(name = "{0} → {1} reddedilir")
        @DisplayName("İzin verilmeyen geçişler Türkçe hata verir ve durum değişmez")
        @CsvSource({
                "TASLAK,    TASLAK",
                "TASLAK,    OYNANDI",
                "PLANLANDI, TASLAK",
                "PLANLANDI, PLANLANDI",
                "OYNANDI,   TASLAK",
                "OYNANDI,   PLANLANDI",
                "OYNANDI,   OYNANDI",
                "OYNANDI,   IPTAL",
                "IPTAL,     TASLAK",
                "IPTAL,     OYNANDI",
                "IPTAL,     IPTAL",
        })
        void izinVerilmeyenGecis(MatchStatus mevcut, MatchStatus hedef) {
            long id = maciDurumaGetir(mevcut);
            assertThatThrownBy(() -> service.durumDegistir(id, hedef))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage("Maç durumu " + mevcut + " iken " + hedef + " yapılamaz.");
            assertThat(durum(id)).isEqualTo(mevcut.name());
        }
    }

    // ------------------------------------------------------------------ aynı tur (SL006) ve saha-spor (SL007)

    @Nested
    @DisplayName("Aynı tur ve saha-spor uyumu")
    class TurVeSaha {

        @Test
        @DisplayName("Fikstüre aynı turda ikinci maç eklenemez (servis, SL006 mesajı)")
        void ayniTurFiksture() {
            service.fikstureEkle(LIG, A, B, 1);
            assertThatThrownBy(() -> service.fikstureEkle(LIG, C, A, 1))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL006_MESAJ);
            service.fikstureEkle(LIG, C, D, 1);                           // farklı takımlar serbest
            service.fikstureEkle(LIG, C, A, 2);                           // farklı tur serbest
            assertThat(macSayisi()).isEqualTo(3);
        }

        @Test
        @DisplayName("TASLAK maçın takımları değişirken aynı tur kuralı denetlenir")
        void takimDegisimindeAyniTur() {
            service.fikstureEkle(LIG, A, B, 1);
            long cd = service.fikstureEkle(LIG, C, D, 1).getId();
            assertThatThrownBy(() -> service.takimlariDegistir(cd, C, A))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL006_MESAJ);
            assertThat(jdbc.queryForObject("SELECT away_team_id FROM matches WHERE id = ?", Long.class, cd)).isEqualTo(D);
        }

        @Test
        @DisplayName("İptal maç geri planlanırken aynı turdaki yeni maç engeller")
        void iptalGeriPlanlamaAyniTur() {
            long ab = maciDurumaGetir(MatchStatus.IPTAL);                 // tur 1, A–B iptal
            long ac = service.fikstureEkle(LIG, A, C, 1).getId();         // iptal maç sayılmaz: serbest
            service.planla(ac, SAHA2, GUN.plusDays(1), SAAT14);
            assertThatThrownBy(() -> service.planla(ab, SAHA1, GUN.plusDays(2), SAAT14))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL006_MESAJ);
            assertThat(durum(ab)).isEqualTo("IPTAL");
        }

        @Test
        @DisplayName("Spor türüne uygun olmayan saha seçilemez (servis, SL007 mesajı)")
        void sahaSporUyumu() {
            jdbc.update("DELETE FROM venue_sports WHERE venue_id = 2 AND sport_type = 'FUTBOL'");
            long id = service.fikstureEkle(LIG, A, B, 1).getId();
            assertThatThrownBy(() -> service.planla(id, SAHA2, GUN, SAAT14))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.SL007_MESAJ);
            service.planla(id, SAHA1, GUN, SAAT14);
            assertThat(durum(id)).isEqualTo("PLANLANDI");
        }

        @Test
        @DisplayName("Tarih aralığı mesajı gg.aa.yyyy biçimindedir")
        void tarihMesajiBicimi() {
            long id = service.fikstureEkle(LIG, A, B, 1).getId();
            assertThatThrownBy(() -> service.planla(id, SAHA1, LocalDate.of(2027, 2, 1), SAAT14))
                    .hasMessage("Maç tarihi (01.02.2027) turnuva tarihleri (01.01.2027 – 31.01.2027) dışında.");
        }
    }

    // ------------------------------------------------------------------ OYNANDI kilidi

    @Nested
    @DisplayName("OYNANDI kilidi")
    class OynandiKilidi {

        @Test
        @DisplayName("Oynanmış maçın tarihi, saati ve sahası değiştirilemez")
        void oynanmisMacPlanlanamaz() {
            long id = maciDurumaGetir(MatchStatus.OYNANDI);
            assertThatThrownBy(() -> service.planla(id, SAHA2, GUN.plusDays(1), SAAT16))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(MatchService.OYNANDI_KILIDI);
            assertThat(jdbc.queryForMap("SELECT venue_id, match_date, match_time, status FROM matches WHERE id = ?", id))
                    .containsEntry("venue_id", SAHA1)
                    .containsEntry("match_date", java.sql.Date.valueOf(GUN))
                    .containsEntry("match_time", java.sql.Time.valueOf(SAAT14))
                    .containsEntry("status", "OYNANDI");
        }

        @Test
        @DisplayName("Oynanmış maçın takımları değiştirilemez")
        void oynanmisMacinTakimlariDegismez() {
            long id = maciDurumaGetir(MatchStatus.OYNANDI);
            assertThatThrownBy(() -> service.takimlariDegistir(id, C, D))
                    .isInstanceOf(BusinessRuleException.class).hasMessage(MatchService.OYNANDI_KILIDI);
            assertThat(jdbc.queryForMap("SELECT home_team_id, away_team_id FROM matches WHERE id = ?", id))
                    .containsEntry("home_team_id", A).containsEntry("away_team_id", B);
        }
    }
}
