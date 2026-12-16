package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KadroKaydi;
import com.sporligi.yonetimsistemi.dto.TakimBagimliliklari;
import com.sporligi.yonetimsistemi.dto.TakimForm;
import com.sporligi.yonetimsistemi.dto.TakimListeSatiri;
import com.sporligi.yonetimsistemi.dto.TakimMaci;
import com.sporligi.yonetimsistemi.dto.TakimTurnuvasi;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.TeamPlayerRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Takım ekleme, düzenleme, silme ve takım ekranlarının okumaları (14. adım).
 *
 * Ad tekilliği serviste büyük-küçük harf farkı gözetmeden denetlenir (anlaşılır mesaj için);
 * uq_teams_name son savunmadır ve DbErrorTranslator ile aynı mesaja çevrilir.
 * Silme kuralı yalnızca serviste: team_players ve tournament_teams FK'leri ON DELETE CASCADE olduğu için
 * DB kadro geçmişini ve başvuruları sessizce silerdi (TournamentService.silmeEngeli ile aynı gerekçe).
 */
@Service
@Transactional
public class TakimService {

    private final TeamRepository teamRepository;
    private final TeamPlayerRepository teamPlayerRepository;
    private final DbErrorTranslator dbErrorTranslator;

    public TakimService(TeamRepository teamRepository, TeamPlayerRepository teamPlayerRepository,
                        DbErrorTranslator dbErrorTranslator) {
        this.teamRepository = teamRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    // ------------------------------------------------------------------ okuma

    @Transactional(readOnly = true)
    public List<TakimListeSatiri> liste() {
        return teamRepository.takimListesi();
    }

    @Transactional(readOnly = true)
    public Optional<Team> bul(Long id) {
        return teamRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<Team> hepsi() {
        return teamRepository.alfabetik();
    }

    @Transactional(readOnly = true)
    public List<KadroKaydi> aktifKadro(Long id) {
        return teamPlayerRepository.aktifKadro(id);
    }

    @Transactional(readOnly = true)
    public List<KadroKaydi> kadroGecmisi(Long id) {
        return teamPlayerRepository.kadroGecmisi(id);
    }

    @Transactional(readOnly = true)
    public List<TakimTurnuvasi> turnuvalari(Long id) {
        return teamRepository.turnuvalari(id);
    }

    @Transactional(readOnly = true)
    public List<TakimMaci> sonMaclar(Long id) {
        return teamRepository.sonMaclar(id);
    }

    /** Silinemiyorsa nedeni ("Takımın maçları ve başvuruları olduğu için silinemez." gibi), silinebiliyorsa boş. */
    @Transactional(readOnly = true)
    public Optional<String> silmeEngeli(Long id) {
        TakimBagimliliklari b = teamRepository.bagimliliklar(id);
        List<String> nedenler = new ArrayList<>();
        if (b.getMacSayisi() > 0) {
            nedenler.add("maçları");
        }
        if (b.getBasvuruSayisi() > 0) {
            nedenler.add("turnuva başvuruları");
        }
        if (b.getKadroKaydi() > 0) {
            nedenler.add("kadro kayıtları");
        }
        if (nedenler.isEmpty()) {
            return Optional.empty();
        }
        String liste = nedenler.size() == 1 ? nedenler.get(0)
                : String.join(", ", nedenler.subList(0, nedenler.size() - 1)) + " ve " + nedenler.get(nedenler.size() - 1);
        return Optional.of("Takımın " + liste + " olduğu için silinemez.");
    }

    // ------------------------------------------------------------------ yazma

    public Team olustur(TakimForm form) {
        String ad = temiz(form.getAd());
        adKontrol(ad, 0L);
        return kaydet(Team.builder().name(ad).facultyOrCity(bosIseNull(form.getFakulte())).build());
    }

    public Team guncelle(Long id, TakimForm form) {
        Team t = takim(id);
        String ad = temiz(form.getAd());
        adKontrol(ad, id);
        t.setName(ad);
        t.setFacultyOrCity(bosIseNull(form.getFakulte()));
        return kaydet(t);
    }

    public void sil(Long id) {
        Team t = takim(id);
        Optional<String> engel = silmeEngeli(id);
        if (engel.isPresent()) {
            throw new BusinessRuleException(engel.get());
        }
        try {
            teamRepository.delete(t);
            teamRepository.flush();
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    private Team takim(Long id) {
        return teamRepository.findById(id).orElseThrow(() -> new BusinessRuleException("Takım bulunamadı: " + id));
    }

    private void adKontrol(String ad, Long haric) {
        if (teamRepository.adKullaniliyor(ad, haric)) {
            throw new BusinessRuleException(DbErrorTranslator.TAKIM_ADI_MESAJ);
        }
    }

    private Team kaydet(Team t) {
        try {
            return teamRepository.saveAndFlush(t);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    private static String temiz(String s) {
        return s == null ? null : s.trim().replaceAll("\\s+", " ");
    }

    private static String bosIseNull(String s) {
        String t = temiz(s);
        return t == null || t.isEmpty() ? null : t;
    }
}
