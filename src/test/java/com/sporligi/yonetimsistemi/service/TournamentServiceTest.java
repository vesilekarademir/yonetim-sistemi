package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.TurnuvaForm;
import com.sporligi.yonetimsistemi.entity.Tournament;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * TournamentService kuralları (spor_ligi_test).
 * Temel veri: Lig (2027-01, 5 başvuru), Kupa (2027-01, 2 başvuru); ikisi de FUTBOL ve henüz maçsız.
 */
class TournamentServiceTest extends VeritabaniTestiTemel {

    @Autowired
    private TournamentService service;

    @Autowired
    private DbErrorTranslator translator;

    private static TurnuvaForm form(String ad, String spor, String bas, String bit) {
        TurnuvaForm f = new TurnuvaForm();
        f.setAd(ad);
        f.setSporTuru(spor);
        f.setBaslangic(bas == null ? null : LocalDate.parse(bas));
        f.setBitis(bit == null ? null : LocalDate.parse(bit));
        return f;
    }

    private long turnuvaSayisi() {
        return jdbc.queryForObject("SELECT count(*) FROM tournaments", Long.class);
    }

    private long bosTurnuva(String ad) {
        return jdbc.queryForObject("""
                INSERT INTO tournaments (name, sport_type, start_date, end_date)
                VALUES (?, 'FUTBOL', '2027-01-01', '2027-01-31') RETURNING id""", Long.class, ad);
    }

    // ------------------------------------------------------------------ oluşturma ve ad

    @Test
    @DisplayName("Geçerli form turnuva oluşturur; ad baştaki/sondaki boşluklardan arındırılır")
    void olustur() {
        Tournament t = service.olustur(form("  Bahar Kupasi  ", "BASKETBOL", "2027-03-01", "2027-04-30"));
        assertThat(t.getId()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT name FROM tournaments WHERE id = ?", String.class, t.getId()))
                .isEqualTo("Bahar Kupasi");
    }

    @Test
    @DisplayName("Aynı ad, büyük-küçük harf farkıyla da reddedilir")
    void ayniAd() {
        long once = turnuvaSayisi();
        assertThatThrownBy(() -> service.olustur(form("lig", "FUTBOL", "2027-03-01", "2027-03-31")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.TURNUVA_ADI_MESAJ);
        assertThatThrownBy(() -> service.guncelle(KUPA, form("LIG", "FUTBOL", "2027-01-01", "2027-01-31")))
                .hasMessage(DbErrorTranslator.TURNUVA_ADI_MESAJ);
        assertThat(turnuvaSayisi()).isEqualTo(once);
    }

    @Test
    @DisplayName("Servis atlanırsa da ux_tournaments_name aynı adı engeller ve hata Türkçe mesaja çevrilir")
    void ayniAdVeritabaniKisiti() {
        Throwable hata = catchThrowable(() -> jdbc.update(
                "INSERT INTO tournaments (name, sport_type) VALUES ('LIG', 'FUTBOL')"));
        assertThat(hata).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(translator.translate(hata)).get()
                .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.TURNUVA_ADI_MESAJ);
    }

    @Test
    @DisplayName("Kendi adıyla güncelleme kendisiyle çakışmaz")
    void kendiAdiylaGuncelleme() {
        service.guncelle(LIG, form("Lig", "FUTBOL", "2026-12-01", "2027-02-28"));
        assertThat(jdbc.queryForObject("SELECT end_date FROM tournaments WHERE id = ?", LocalDate.class, LIG))
                .isEqualTo(LocalDate.of(2027, 2, 28));
    }

    // ------------------------------------------------------------------ veritabanı CHECK kısıtları

    @Test
    @DisplayName("Ters tarih aralığı formu atlasa da ck_tournaments_dates ile reddedilir (Türkçe mesaj)")
    void tarihKisiti() {
        long once = turnuvaSayisi();
        assertThatThrownBy(() -> service.olustur(form("Ters", "FUTBOL", "2027-05-01", "2027-04-01")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.TURNUVA_TARIH_MESAJ);
        assertThatThrownBy(() -> service.guncelle(KUPA, form("Kupa", "FUTBOL", "2027-01-31", "2027-01-01")))
                .hasMessage(DbErrorTranslator.TURNUVA_TARIH_MESAJ);
        assertThat(turnuvaSayisi()).isEqualTo(once);
    }

    @Test
    @DisplayName("Geçersiz spor türü formu atlasa da ck_tournaments_sport_type ile reddedilir")
    void sporTuruKisiti() {
        assertThatThrownBy(() -> service.olustur(form("Tenis", "TENIS", "2027-05-01", "2027-05-31")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(DbErrorTranslator.TURNUVA_SPOR_MESAJ);
    }

    // ------------------------------------------------------------------ spor türü kilidi

    @Test
    @DisplayName("Maçı olan turnuvanın spor türü değiştirilemez; maçsız turnuvanınki değiştirilebilir")
    void sporTuruKilidi() {
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, ?, ?, 'TASLAK')",
                LIG, A, B);

        assertThat(service.sporTuruKilitli(LIG)).isTrue();
        assertThatThrownBy(() -> service.guncelle(LIG, form("Lig", "BASKETBOL", "2027-01-01", "2027-01-31")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage(TournamentService.SPOR_KILITLI_MESAJ);
        assertThat(jdbc.queryForObject("SELECT sport_type FROM tournaments WHERE id = ?", String.class, LIG)).isEqualTo("FUTBOL");

        // Kilitli turnuvada spor türü aynı kaldıkça ad değişebilir
        service.guncelle(LIG, form("Lig 2027", "FUTBOL", "2027-01-01", "2027-01-31"));

        assertThat(service.sporTuruKilitli(KUPA)).isFalse();
        service.guncelle(KUPA, form("Kupa", "VOLEYBOL", "2027-01-01", "2027-01-31"));
        assertThat(jdbc.queryForObject("SELECT sport_type FROM tournaments WHERE id = ?", String.class, KUPA)).isEqualTo("VOLEYBOL");
    }

    @Test
    @DisplayName("Tarih aralığı, iptal edilmemiş bir maçı dışarıda bırakacak şekilde daraltılamaz")
    void tarihAraligiMaciKapsamali() {
        planliMacEkleSql(LIG, A, B, SAHA1, LocalDate.of(2027, 1, 20), SAAT14);
        assertThatThrownBy(() -> service.guncelle(LIG, form("Lig", "FUTBOL", "2027-01-01", "2027-01-15")))
                .hasMessage(TournamentService.MAC_ARALIK_DISI_MESAJ);
        service.guncelle(LIG, form("Lig", "FUTBOL", "2027-01-01", "2027-01-20"));   // sınır günü kapsar
    }

    // ------------------------------------------------------------------ silme

    @Test
    @DisplayName("Maçı ve başvurusu olmayan turnuva silinir")
    void bosTurnuvaSilinir() {
        long id = bosTurnuva("Silinecek");
        assertThat(service.silmeEngeli(id)).isEmpty();
        service.sil(id);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournaments WHERE id = ?", Long.class, id)).isZero();
    }

    @Test
    @DisplayName("Başvurusu olan turnuva silinemez (başvurular CASCADE ile sessizce silinmez)")
    void basvurusuOlanSilinemez() {
        assertThat(service.silmeEngeli(KUPA)).contains("Turnuvanın başvuruları olduğu için silinemez.");
        assertThatThrownBy(() -> service.sil(KUPA)).isInstanceOf(BusinessRuleException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournament_teams WHERE tournament_id = ?", Long.class, KUPA))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("Maçı olan turnuva silinemez; maçı ve başvurusu olan için birleşik mesaj")
    void maciOlanSilinemez() {
        long id = bosTurnuva("Macli");
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, ?, ?, 'IPTAL')",
                id, A, B);
        assertThat(service.silmeEngeli(id)).contains(DbErrorTranslator.TURNUVA_MACI_VAR_MESAJ);
        assertThatThrownBy(() -> service.sil(id)).hasMessage(DbErrorTranslator.TURNUVA_MACI_VAR_MESAJ);

        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, ?, ?, 'TASLAK')",
                LIG, A, B);
        assertThat(service.silmeEngeli(LIG)).contains("Turnuvanın maçları ve başvuruları olduğu için silinemez.");
    }

    @Test
    @DisplayName("Servis atlanırsa fk_matches_tournament silmeyi engeller ve hata Türkçe mesaja çevrilir")
    void maciOlanSilmeVeritabaniKisiti() {
        long id = bosTurnuva("Macli");
        jdbc.update("INSERT INTO matches (tournament_id, round_no, home_team_id, away_team_id, status) VALUES (?, 1, ?, ?, 'TASLAK')",
                id, A, B);
        Throwable hata = catchThrowable(() -> jdbc.update("DELETE FROM tournaments WHERE id = ?", id));
        assertThat(translator.translate(hata)).get()
                .extracting(Throwable::getMessage).isEqualTo(DbErrorTranslator.TURNUVA_MACI_VAR_MESAJ);
    }
}
