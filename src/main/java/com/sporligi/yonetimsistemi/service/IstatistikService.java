package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KarsilasmaMaci;
import com.sporligi.yonetimsistemi.dto.KarsilasmaOzeti;
import com.sporligi.yonetimsistemi.dto.OneCikanMac;
import com.sporligi.yonetimsistemi.dto.TakimFormSatiri;
import com.sporligi.yonetimsistemi.dto.TakimIstatistikSatiri;
import com.sporligi.yonetimsistemi.dto.TakimSeriSatiri;
import com.sporligi.yonetimsistemi.dto.TurnuvaMacOzeti;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.repository.IstatistikRepository;
import com.sporligi.yonetimsistemi.repository.TournamentTeamRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * İstatistik sayfası (13. adım). Bütün hesaplar IstatistikRepository'deki native SQL'dedir;
 * servis yalnızca karşılaştırma seçimini doğrular.
 */
@Service
@Transactional(readOnly = true)
public class IstatistikService {

    static final String AYNI_TAKIM = "Karşılaştırma için iki farklı takım seçin.";
    static final String TAKIM_TURNUVADA_YOK = "Karşılaştırılacak takımlar bu turnuvada onaylı olmalı.";

    /** İki takım arasındaki maçlar ve 1. takımın gözünden özet. */
    public record Karsilasma(KarsilasmaOzeti ozet, List<KarsilasmaMaci> maclar) {
    }

    private final IstatistikRepository repository;
    private final TournamentTeamRepository tournamentTeamRepository;

    public IstatistikService(IstatistikRepository repository, TournamentTeamRepository tournamentTeamRepository) {
        this.repository = repository;
        this.tournamentTeamRepository = tournamentTeamRepository;
    }

    public List<TakimIstatistikSatiri> takimIstatistikleri(Long turnuvaId) {
        return repository.takimIstatistikleri(turnuvaId);
    }

    public List<TakimFormSatiri> formlar(Long turnuvaId) {
        return repository.formlar(turnuvaId);
    }

    public List<TakimSeriSatiri> seriler(Long turnuvaId) {
        return repository.seriler(turnuvaId);
    }

    public TurnuvaMacOzeti turnuvaOzeti(Long turnuvaId) {
        return repository.turnuvaOzeti(turnuvaId);
    }

    public List<OneCikanMac> oneCikanMaclar(Long turnuvaId) {
        return repository.oneCikanMaclar(turnuvaId);
    }

    /**
     * Head-to-head: iki takım seçili turnuvada onaylı ve farklı olmalı. Maçlar, seçili turnuvanın
     * spor türündeki tüm turnuvalardan gelir.
     */
    public Karsilasma karsilastir(Long turnuvaId, Long takim1, Long takim2) {
        if (takim1.equals(takim2)) {
            throw new BusinessRuleException(AYNI_TAKIM);
        }
        for (Long takim : List.of(takim1, takim2)) {
            if (!tournamentTeamRepository.existsByTournamentIdAndTeamIdAndStatus(turnuvaId, takim, RegistrationStatus.ONAYLANDI)) {
                throw new BusinessRuleException(TAKIM_TURNUVADA_YOK);
            }
        }
        return new Karsilasma(repository.karsilasmaOzeti(turnuvaId, takim1, takim2),
                repository.karsilasmaMaclari(turnuvaId, takim1, takim2));
    }
}
