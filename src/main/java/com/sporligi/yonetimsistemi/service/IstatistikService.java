package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.FormNoktasi;
import com.sporligi.yonetimsistemi.dto.KarsilasmaMaci;
import com.sporligi.yonetimsistemi.dto.KralSatiri;
import com.sporligi.yonetimsistemi.dto.Sparkline;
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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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

    /** En az bu kadar puanlı maçı olan oyuncu ortalama puan sıralamasına girer. */
    public static final int KRAL_MIN_MAC = 3;

    /** Mini sparkline boyutları (krallar tablosu). */
    static final int MINI_G = 90, MINI_Y = 24, MINI_BOSLUK = 3;

    /**
     * Bireysel sıralamalar ve listelenen oyuncuların turnuvadaki mini sparkline'ları (oyuncu id → çizim).
     * Sıralamalar ve sıra numaraları SQL'de (RANK); burada yalnızca türe göre ayrılır.
     */
    public record Krallar(List<KralSatiri> gol, List<KralSatiri> asist, List<KralSatiri> puan,
                          Map<Long, Sparkline> sparklinelar) {
    }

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
    public Krallar krallar(Long turnuvaId) {
        List<KralSatiri> hepsi = repository.krallar(turnuvaId, KRAL_MIN_MAC);
        Map<Long, List<FormNoktasi>> noktalar = repository.turnuvaFormNoktalari(turnuvaId).stream()
                .collect(Collectors.groupingBy(FormNoktasi::getPlayerId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, Sparkline> cizimler = new HashMap<>();
        for (KralSatiri k : hepsi) {
            cizimler.computeIfAbsent(k.getPlayerId(), id -> Sparkline.olustur(
                    noktalar.getOrDefault(id, List.of()), List.of(), null, MINI_G, MINI_Y, MINI_BOSLUK));
        }
        return new Krallar(tur(hepsi, "GOL"), tur(hepsi, "ASIST"), tur(hepsi, "PUAN"), cizimler);
    }

    private static List<KralSatiri> tur(List<KralSatiri> hepsi, String tur) {
        return hepsi.stream().filter(k -> tur.equals(k.getTur())).toList();
    }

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
