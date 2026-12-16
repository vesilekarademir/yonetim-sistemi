package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.TakimForm;
import com.sporligi.yonetimsistemi.dto.TakimListeSatiri;
import com.sporligi.yonetimsistemi.dto.TakimMaci;
import com.sporligi.yonetimsistemi.entity.Team;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** TakimService ve takım sorguları (14. adım). Temel veri: VeritabaniTestiTemel. */
class TakimServiceTest extends VeritabaniTestiTemel {

    @Autowired
    private TakimService takimService;

    @Autowired
    private DbErrorTranslator dbErrorTranslator;

    private static TakimForm form(String ad, String fakulte) {
        TakimForm f = new TakimForm();
        f.setAd(ad);
        f.setFakulte(fakulte);
        return f;
    }

    /** OYNANDI maç ekler (planla + sonuç + durum), maç id döner. */
    private long oynanmisMac(long ev, long dep, LocalDate tarih, int evSkor, int depSkor) {
        long id = planliMacEkleSql(LIG, ev, dep, SAHA1, tarih, SAAT14);
        jdbc.update("INSERT INTO match_results (match_id, home_score, away_score) VALUES (?, ?, ?)", id, evSkor, depSkor);
        jdbc.update("UPDATE matches SET status = 'OYNANDI' WHERE id = ?", id);
        return id;
    }

    @Test
    @DisplayName("Liste: aktif oyuncu (ayrılan sayılmaz) ve onaylı turnuva sayısı (BEKLEMEDE sayılmaz) tek sorguda")
    void liste() {
        List<TakimListeSatiri> l = takimService.liste();
        assertThat(l).extracting(TakimListeSatiri::getAd).containsExactly("Takim A", "Takim B", "Takim C", "Takim D", "Takim E");
        TakimListeSatiri a = l.get(0);
        assertThat(a.getAktifOyuncu()).isEqualTo(1L);      // oyuncu 1 ayrıldı, oyuncu 2 aktif
        assertThat(a.getTurnuvaSayisi()).isEqualTo(2L);    // Lig + Kupa; iki JOIN satırları çoğaltmıyor
        assertThat(l.get(4).getTurnuvaSayisi()).isZero();  // E yalnızca BEKLEMEDE
        assertThat(l.get(4).getAktifOyuncu()).isZero();
    }

    @Test
    @DisplayName("Ekleme: ad ve fakülte kırpılır, boş fakülte NULL saklanır")
    void ekleme() {
        Team t = takimService.olustur(form("  Yeni   Takim ", "  "));
        assertThat(t.getName()).isEqualTo("Yeni Takim");
        assertThat(jdbc.queryForObject("SELECT faculty_or_city FROM teams WHERE id = ?", String.class, t.getId())).isNull();
    }

    @Test
    @DisplayName("Aynı ad (Türkçe büyük-küçük harf farkı gözetmeden: I/ı, İ/i) ikinci takıma verilemez")
    void ayniAd() {
        takimService.olustur(form("Hukuk Kartalları", null));
        assertThatThrownBy(() -> takimService.olustur(form("HUKUK KARTALLARI", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.TAKIM_ADI_MESAJ);
        assertThatThrownBy(() -> takimService.olustur(form("tAKiM a", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.TAKIM_ADI_MESAJ);
        assertThatThrownBy(() -> takimService.guncelle(B, form("  takim   a ", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessage(DbErrorTranslator.TAKIM_ADI_MESAJ);
    }

    @Test
    @DisplayName("Düzenleme: takım kendi adını (harf büyüklüğü değişse de) koruyabilir")
    void kendiAdi() {
        takimService.guncelle(A, form("TAKIM A", "Hukuk"));
        assertThat(jdbc.queryForObject("SELECT name || '/' || faculty_or_city FROM teams WHERE id = 1", String.class))
                .isEqualTo("TAKIM A/Hukuk");
    }

    @Test
    @DisplayName("uq_teams_name ihlali (servisi atlayan kayıt) Türkçe mesaja çevrilir")
    void dbKisitiCevrilir() {
        DataAccessException e = catchThrowableOfType(DataAccessException.class,
                () -> jdbc.update("INSERT INTO teams (name) VALUES ('Takim A')"));
        assertThat(dbErrorTranslator.translate(e)).get().extracting(Throwable::getMessage)
                .isEqualTo(DbErrorTranslator.TAKIM_ADI_MESAJ);
    }

    @Test
    @DisplayName("Silme: bağımlılığı olmayan takım silinir")
    void silinebilir() {
        Team t = takimService.olustur(form("Bos Takim", null));
        assertThat(takimService.silmeEngeli(t.getId())).isEmpty();
        takimService.sil(t.getId());
        assertThat(takimService.bul(t.getId())).isEmpty();
    }

    @Test
    @DisplayName("Silme: yalnızca başvurusu olan takım silinemez (CASCADE başvuruyu sessizce silerdi)")
    void basvuruEngeli() {
        assertThat(takimService.silmeEngeli(E)).contains("Takımın turnuva başvuruları olduğu için silinemez.");
        assertThatThrownBy(() -> takimService.sil(E)).isInstanceOf(BusinessRuleException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournament_teams WHERE team_id = 5", Long.class)).isEqualTo(1L);
    }

    @Test
    @DisplayName("Silme: yalnızca kadro geçmişi olan takım silinemez")
    void kadroEngeli() {
        Team t = takimService.olustur(form("Gecmisli", null));
        jdbc.update("INSERT INTO team_players (team_id, player_id, jersey_number, joined_at, left_at) VALUES (?, 1, 3, '2026-11-01', '2026-11-30')", t.getId());
        assertThat(takimService.silmeEngeli(t.getId())).contains("Takımın kadro kayıtları olduğu için silinemez.");
    }

    @Test
    @DisplayName("Silme: maçı olan takımın engeli tüm nedenleri sayar")
    void macEngeli() {
        planliMacEkleSql(LIG, A, B, SAHA1, GUN, SAAT14);
        assertThat(takimService.silmeEngeli(A))
                .contains("Takımın maçları, turnuva başvuruları ve kadro kayıtları olduğu için silinemez.");
        assertThat(takimService.silmeEngeli(B)).contains("Takımın maçları ve turnuva başvuruları olduğu için silinemez.");
    }

    @Test
    @DisplayName("Detay: aktif kadro ve kadro geçmişi ayrı, turnuvalar başvuru durumuyla")
    void detaySorgulari() {
        assertThat(takimService.aktifKadro(A)).extracting(k -> k.getOyuncu() + "#" + k.getForma()).containsExactly("Veli Aktif#9");
        assertThat(takimService.kadroGecmisi(A)).extracting(k -> k.getOyuncu() + "@" + k.getLeftAt())
                .containsExactly("Ali Ayrilmis@2027-01-05");
        assertThat(takimService.turnuvalari(E)).extracting(t -> t.getTurnuva() + ":" + t.getDurum()).containsExactly("Lig:BEKLEMEDE");
        assertThat(takimService.turnuvalari(A)).hasSize(2);
    }

    @Test
    @DisplayName("Son 5 maç: yalnızca oynanmış maçlar, en yeni üstte, skor takımın gözünden")
    void sonMaclar() {
        for (int i = 1; i <= 6; i++) {
            oynanmisMac(A, B, LocalDate.of(2027, 1, i), i, 0);
        }
        oynanmisMac(C, A, LocalDate.of(2027, 1, 8), 2, 1);
        planliMacEkleSql(LIG, A, D, SAHA1, LocalDate.of(2027, 1, 9), SAAT14);   // oynanmadı: listede yok

        List<TakimMaci> m = takimService.sonMaclar(A);
        assertThat(m).hasSize(5);
        assertThat(m.get(0)).satisfies(x -> {
            assertThat(x.getRakip()).isEqualTo("Takim C");
            assertThat(x.getEvSahibi()).isFalse();
            assertThat(x.getAtilan() + "-" + x.getYenilen() + x.getSonuc()).isEqualTo("1-2M");
        });
        assertThat(m).extracting(TakimMaci::getMatchDate).last().isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(takimService.sonMaclar(B).get(0).getSonuc()).isEqualTo("M");
    }
}
