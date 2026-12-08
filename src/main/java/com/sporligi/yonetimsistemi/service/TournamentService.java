package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.TurnuvaForm;
import com.sporligi.yonetimsistemi.dto.TurnuvaOzeti;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.TournamentTeamRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Turnuva oluşturma, düzenleme ve silme kuralları.
 *
 * Kurallar önce serviste kontrol edilir (anlaşılır mesaj için); veritabanı kısıtları
 * (ux_tournaments_name, ck_tournaments_*, fk_matches_tournament) son savunmadır ve
 * ihlalleri DbErrorTranslator ile aynı Türkçe mesajlara çevrilir.
 * Kontroller entity değiştirilmeden önce yapılır: aksi halde Hibernate'in otomatik flush'ı
 * kısıt hatasını try/catch dışında tetikleyebilir.
 */
@Service
@Transactional
public class TournamentService {

    static final String SPOR_KILITLI_MESAJ = "Turnuvanın maçı olduğu için spor türü değiştirilemez.";
    static final String MAC_ARALIK_DISI_MESAJ =
            "Turnuvanın yeni tarih aralığının dışında kalan maçı var; önce maçın tarihini değiştirin.";

    private final TournamentRepository tournamentRepository;
    private final MatchRepository matchRepository;
    private final TournamentTeamRepository tournamentTeamRepository;
    private final DbErrorTranslator dbErrorTranslator;

    public TournamentService(TournamentRepository tournamentRepository,
                             MatchRepository matchRepository,
                             TournamentTeamRepository tournamentTeamRepository,
                             DbErrorTranslator dbErrorTranslator) {
        this.tournamentRepository = tournamentRepository;
        this.matchRepository = matchRepository;
        this.tournamentTeamRepository = tournamentTeamRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    // ------------------------------------------------------------------ okuma

    @Transactional(readOnly = true)
    public List<TurnuvaOzeti> liste(LocalDate bugun) {
        return tournamentRepository.turnuvaListesi(bugun);
    }

    @Transactional(readOnly = true)
    public Optional<TurnuvaOzeti> ozet(Long id, LocalDate bugun) {
        return tournamentRepository.turnuvaOzeti(id, bugun);
    }

    @Transactional(readOnly = true)
    public Optional<Tournament> bul(Long id) {
        return tournamentRepository.findById(id);
    }

    /** Maçı olan turnuvada spor türü değiştirilemez (puan kuralı spor türüne bağlı). */
    @Transactional(readOnly = true)
    public boolean sporTuruKilitli(Long id) {
        return matchRepository.countByTournamentId(id) > 0;
    }

    /** Silinemiyorsa nedeni, silinebiliyorsa boş döner. Maçı veya (herhangi bir durumda) başvurusu olan turnuva silinemez. */
    @Transactional(readOnly = true)
    public Optional<String> silmeEngeli(Long id) {
        boolean maci = matchRepository.countByTournamentId(id) > 0;
        boolean basvurusu = tournamentTeamRepository.countByTournamentId(id) > 0;
        if (maci && basvurusu) {
            return Optional.of("Turnuvanın maçları ve başvuruları olduğu için silinemez.");
        }
        if (maci) {
            return Optional.of(DbErrorTranslator.TURNUVA_MACI_VAR_MESAJ);
        }
        if (basvurusu) {
            return Optional.of("Turnuvanın başvuruları olduğu için silinemez.");
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ yazma

    public Tournament olustur(TurnuvaForm form) {
        String ad = temizAd(form.getAd());
        adKontrol(ad, 0L);
        Tournament t = Tournament.builder()
                .name(ad)
                .sportType(form.getSporTuru())
                .startDate(form.getBaslangic())
                .endDate(form.getBitis())
                .build();
        return kaydet(t);
    }

    public Tournament guncelle(Long id, TurnuvaForm form) {
        Tournament t = turnuva(id);
        String ad = temizAd(form.getAd());
        adKontrol(ad, id);
        if (!t.getSportType().equals(form.getSporTuru()) && sporTuruKilitli(id)) {
            throw new BusinessRuleException(SPOR_KILITLI_MESAJ);
        }
        if (form.getBaslangic() != null && form.getBitis() != null
                && matchRepository.existsMatchOutsideRange(id, form.getBaslangic(), form.getBitis())) {
            throw new BusinessRuleException(MAC_ARALIK_DISI_MESAJ);
        }
        t.setName(ad);
        t.setSportType(form.getSporTuru());
        t.setStartDate(form.getBaslangic());
        t.setEndDate(form.getBitis());
        return kaydet(t);
    }

    public void sil(Long id) {
        Tournament t = turnuva(id);
        Optional<String> engel = silmeEngeli(id);
        if (engel.isPresent()) {
            throw new BusinessRuleException(engel.get());
        }
        try {
            tournamentRepository.delete(t);
            tournamentRepository.flush();
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    private Tournament turnuva(Long id) {
        return tournamentRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Turnuva bulunamadı: " + id));
    }

    private void adKontrol(String ad, long haricId) {
        if (ad != null && tournamentRepository.adKullaniliyor(ad, haricId)) {
            throw new BusinessRuleException(DbErrorTranslator.TURNUVA_ADI_MESAJ);
        }
    }

    private Tournament kaydet(Tournament t) {
        try {
            return tournamentRepository.saveAndFlush(t);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    private static String temizAd(String ad) {
        return ad == null ? null : ad.strip();
    }
}
