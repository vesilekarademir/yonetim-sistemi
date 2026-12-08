package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchResult;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.MatchResultRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Maç sonucu girişi ve düzeltmesi.
 *
 * Kurallar ve yerleri:
 *  - Sonuç yalnızca PLANLANDI maça girilir; girilince maç OYNANDI olur (tek transaction). Servis.
 *  - Düzeltme yalnızca OYNANDI maçta yapılır. Servis.
 *  - Tarihi gelmemiş (bugünden sonraki) maça sonuç girilmez. Bugüne bağlı olduğu için yalnızca serviste (Clock).
 *  - Basketbolda beraberlik yok (SL008), voleybolda yalnızca 3-0, 3-1, 3-2 ve tersleri (SL009): serviste ve V8 trigger'ında.
 *  - Skor negatif olamaz: serviste ve ck_match_results_scores'ta.
 *
 * Aynı maça eşzamanlı iki giriş/düzeltme, maç satırı FOR UPDATE ile kilitlenerek sıraya sokulur;
 * ikinci işlem kilidi aldığında maçı OYNANDI görür ve "yalnızca planlanmış maça" hatası alır.
 */
@Service
@Transactional
public class MatchResultService {

    static final String YALNIZCA_PLANLANMIS = "Sonuç yalnızca planlanmış maça girilebilir.";
    static final String YALNIZCA_OYNANMIS = "Yalnızca oynanmış maçın sonucu düzeltilebilir.";
    static final String NEGATIF_SKOR = "Skor negatif olamaz.";

    private final MatchRepository matchRepository;
    private final MatchResultRepository matchResultRepository;
    private final MatchService matchService;
    private final DbErrorTranslator dbErrorTranslator;
    private final Clock clock;

    public MatchResultService(MatchRepository matchRepository,
                              MatchResultRepository matchResultRepository,
                              MatchService matchService,
                              DbErrorTranslator dbErrorTranslator,
                              Clock clock) {
        this.matchRepository = matchRepository;
        this.matchResultRepository = matchResultRepository;
        this.matchService = matchService;
        this.dbErrorTranslator = dbErrorTranslator;
        this.clock = clock;
    }

    public LocalDate bugun() {
        return LocalDate.now(clock);
    }

    /** PLANLANDI maça sonuç girer ve maçı OYNANDI yapar. */
    public MatchResult sonucGir(Long macId, Integer ev, Integer dep) {
        Match mac = kilitliMac(macId);
        sonucGirisEngeli(mac.getStatus(), mac.getMatchDate(), bugun()).ifPresent(neden -> {
            throw new BusinessRuleException(neden);
        });
        skorKurali(mac.getTournament().getSportType(), ev, dep);

        matchService.durumDegistir(mac.getId(), MatchStatus.OYNANDI);
        return kaydet(MatchResult.builder().match(mac).homeScore(ev).awayScore(dep).build());
    }

    /** OYNANDI maçın skorunu düzeltir. */
    public MatchResult sonucDuzelt(Long macId, Integer ev, Integer dep) {
        Match mac = kilitliMac(macId);
        if (mac.getStatus() != MatchStatus.OYNANDI) {
            throw new BusinessRuleException(YALNIZCA_OYNANMIS);
        }
        skorKurali(mac.getTournament().getSportType(), ev, dep);

        MatchResult sonuc = matchResultRepository.findByMatchId(macId)
                .orElseGet(() -> MatchResult.builder().match(mac).build());
        sonuc.setHomeScore(ev);
        sonuc.setAwayScore(dep);
        return kaydet(sonuc);
    }

    @Transactional(readOnly = true)
    public Optional<MatchResult> sonuc(Long macId) {
        return matchResultRepository.findByMatchId(macId);
    }

    /**
     * Maça neden sonuç girilemeyeceği (girilebiliyorsa boş). Ekranda düğmeyi pasifleştirmek için de kullanılır.
     */
    public static Optional<String> sonucGirisEngeli(MatchStatus durum, LocalDate tarih, LocalDate bugun) {
        if (durum != MatchStatus.PLANLANDI) {
            return Optional.of(YALNIZCA_PLANLANMIS);
        }
        if (tarih == null || tarih.isAfter(bugun)) {
            return Optional.of("Maçın tarihi (" + MatchService.tarihYaz(tarih)
                    + ") henüz gelmedi; sonuç maç günü veya sonrasında girilebilir.");
        }
        return Optional.empty();
    }

    /** Spor türüne göre skor kuralları. DB tarafı: ck_match_results_scores, SL008, SL009 (V8). */
    public static void skorKurali(String spor, Integer ev, Integer dep) {
        if (ev == null || dep == null) {
            throw new BusinessRuleException("İki takımın skoru da girilmeli.");
        }
        if (ev < 0 || dep < 0) {
            throw new BusinessRuleException(NEGATIF_SKOR);
        }
        if ("BASKETBOL".equals(spor) && ev.equals(dep)) {
            throw new BusinessRuleException(DbErrorTranslator.SL008_MESAJ);
        }
        if ("VOLEYBOL".equals(spor) && !(Math.max(ev, dep) == 3 && Math.min(ev, dep) <= 2)) {
            throw new BusinessRuleException(DbErrorTranslator.SL009_MESAJ);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    private Match kilitliMac(Long macId) {
        return matchRepository.kilitliBul(macId)
                .orElseThrow(() -> new BusinessRuleException("Maç bulunamadı: " + macId));
    }

    private MatchResult kaydet(MatchResult sonuc) {
        try {
            return matchResultRepository.saveAndFlush(sonuc);
        } catch (RuntimeException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }
}
