package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.KadroSatiri;
import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchResult;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Player;
import com.sporligi.yonetimsistemi.entity.PlayerMatchStat;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.MatchResultRepository;
import com.sporligi.yonetimsistemi.repository.PlayerMatchStatRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Maç sonucu ve oyuncu istatistiklerinin girişi ve düzeltmesi. Skor ve istatistikler tek transaction'da yazılır.
 *
 * Kurallar ve yerleri:
 *  - Sonuç yalnızca PLANLANDI maça girilir; girilince maç OYNANDI olur. Düzeltme yalnızca OYNANDI maçta. Servis.
 *  - Tarihi gelmemiş (bugünden sonraki) maça sonuç girilmez. Bugüne bağlı olduğu için yalnızca serviste (Clock).
 *  - Basketbolda beraberlik yok (SL008), voleybolda yalnızca 3-0, 3-1, 3-2 ve tersleri (SL009): serviste ve V8'de.
 *  - Skor negatif olamaz: serviste ve ck_match_results_scores'ta.
 *  - İstatistik: oyuncu maç tarihinde takımın kadrosunda (serviste ve SL003), gol/asist negatif değil,
 *    "oynadı" işaretli oyuncuya puan zorunlu, puan 1–10 ve 0,5 adımlı (serviste ve CHECK'lerde).
 *  - Futbol ve basketbolda istatistik zorunlu (her iki takımdan en az bir oyuncu; serviste) ve oyuncu
 *    gol/sayı toplamı takım skoruna eşit (serviste ve V9'daki ertelenmiş trigger'da, SL010). Voleybol muaf.
 *
 * Aynı maça eşzamanlı iki giriş/düzeltme, maç satırı FOR UPDATE ile kilitlenerek sıraya sokulur.
 */
@Service
@Transactional
public class MatchResultService {

    static final String YALNIZCA_PLANLANMIS = "Sonuç yalnızca planlanmış maça girilebilir.";
    static final String YALNIZCA_OYNANMIS = "Yalnızca oynanmış maçın sonucu düzeltilebilir.";
    static final String NEGATIF_SKOR = "Skor negatif olamaz.";
    static final String ISTATISTIK_ZORUNLU =
            "Futbol ve basketbolda iki takım için de maça çıkan oyuncular işaretlenmeli.";
    static final String NEGATIF_ISTATISTIK = "Gol/sayı ve asist negatif olamaz.";
    static final BigDecimal PUAN_EN_AZ = BigDecimal.ONE;
    static final BigDecimal PUAN_EN_COK = BigDecimal.TEN;

    /** "Oynadı" işaretli bir oyuncunun girdisi. gol/asist boşsa 0 sayılır. */
    public record IstatistikGirdisi(Long oyuncuId, Integer gol, Integer asist, BigDecimal puan) {
    }

    private final MatchRepository matchRepository;
    private final MatchResultRepository matchResultRepository;
    private final PlayerMatchStatRepository playerMatchStatRepository;
    private final MatchService matchService;
    private final DbErrorTranslator dbErrorTranslator;
    private final Clock clock;

    @PersistenceContext
    private EntityManager em;

    public MatchResultService(MatchRepository matchRepository,
                              MatchResultRepository matchResultRepository,
                              PlayerMatchStatRepository playerMatchStatRepository,
                              MatchService matchService,
                              DbErrorTranslator dbErrorTranslator,
                              Clock clock) {
        this.matchRepository = matchRepository;
        this.matchResultRepository = matchResultRepository;
        this.playerMatchStatRepository = playerMatchStatRepository;
        this.matchService = matchService;
        this.dbErrorTranslator = dbErrorTranslator;
        this.clock = clock;
    }

    public LocalDate bugun() {
        return LocalDate.now(clock);
    }

    /** PLANLANDI maça sonuç ve istatistik girer, maçı OYNANDI yapar. */
    public MatchResult sonucGir(Long macId, Integer ev, Integer dep, List<IstatistikGirdisi> istatistikler) {
        Match mac = kilitliMac(macId);
        sonucGirisEngeli(mac.getStatus(), mac.getMatchDate(), bugun()).ifPresent(neden -> {
            throw new BusinessRuleException(neden);
        });
        skorKurali(mac.getTournament().getSportType(), ev, dep);
        Map<Long, Long> takimlar = istatistikKurallari(mac, ev, dep, istatistikler);

        try {
            matchService.durumDegistir(mac.getId(), MatchStatus.OYNANDI);
            MatchResult sonuc = matchResultRepository.saveAndFlush(
                    MatchResult.builder().match(mac).homeScore(ev).awayScore(dep).build());
            istatistikleriYaz(mac, istatistikler, takimlar);
            return sonuc;
        } catch (RuntimeException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    /** OYNANDI maçın skorunu ve istatistiklerini düzeltir (eski istatistik satırları yenileriyle değiştirilir). */
    public MatchResult sonucDuzelt(Long macId, Integer ev, Integer dep, List<IstatistikGirdisi> istatistikler) {
        Match mac = kilitliMac(macId);
        if (mac.getStatus() != MatchStatus.OYNANDI) {
            throw new BusinessRuleException(YALNIZCA_OYNANMIS);
        }
        skorKurali(mac.getTournament().getSportType(), ev, dep);
        Map<Long, Long> takimlar = istatistikKurallari(mac, ev, dep, istatistikler);

        try {
            MatchResult sonuc = matchResultRepository.findByMatchId(macId)
                    .orElseGet(() -> MatchResult.builder().match(mac).build());
            sonuc.setHomeScore(ev);
            sonuc.setAwayScore(dep);
            sonuc = matchResultRepository.saveAndFlush(sonuc);
            istatistikleriYaz(mac, istatistikler, takimlar);
            return sonuc;
        } catch (RuntimeException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    @Transactional(readOnly = true)
    public Optional<MatchResult> sonuc(Long macId) {
        return matchResultRepository.findByMatchId(macId);
    }

    /** Maç tarihindeki iki takımın kadrosu ve oyuncuların bu maçtaki (varsa) istatistiği. */
    @Transactional(readOnly = true)
    public List<KadroSatiri> kadro(Long macId) {
        return playerMatchStatRepository.macKadrosu(macId);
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

    /** Toplam kuralı uygulanan sporlar (SL010). Voleybolda skor set sayısıdır; oyuncu sayılarıyla karşılaştırılmaz. */
    public static boolean toplamKuraliVar(String spor) {
        return "FUTBOL".equals(spor) || "BASKETBOL".equals(spor);
    }

    // ------------------------------------------------------------------ istatistik kuralları

    /**
     * İstatistik girdilerini denetler; her oyuncunun maç günündeki takımını döner (oyuncuId → takımId).
     * Yazmadan önce çalışır: hata varsa DB'ye hiçbir şey gitmez.
     */
    private Map<Long, Long> istatistikKurallari(Match mac, int ev, int dep, List<IstatistikGirdisi> girdiler) {
        List<IstatistikGirdisi> liste = girdiler == null ? List.of() : girdiler;
        Map<Long, KadroSatiri> kadro = new HashMap<>();
        for (KadroSatiri k : playerMatchStatRepository.macKadrosu(mac.getId())) {
            kadro.put(k.getPlayerId(), k);
        }

        Map<Long, Long> takimlar = new HashMap<>();
        Set<Long> gorulen = new HashSet<>();
        long evToplam = 0, depToplam = 0;
        int evOyuncu = 0, depOyuncu = 0;
        Long evId = mac.getHomeTeam().getId();

        for (IstatistikGirdisi g : liste) {
            KadroSatiri k = g.oyuncuId() == null ? null : kadro.get(g.oyuncuId());
            if (k == null) {
                throw new BusinessRuleException(DbErrorTranslator.SL003_MESAJ);
            }
            if (!gorulen.add(g.oyuncuId())) {
                throw new BusinessRuleException(k.getAd() + " iki kez girilmiş.");
            }
            int gol = g.gol() == null ? 0 : g.gol();
            int asist = g.asist() == null ? 0 : g.asist();
            if (gol < 0 || asist < 0) {
                throw new BusinessRuleException(NEGATIF_ISTATISTIK + " (" + k.getAd() + ")");
            }
            puanKurali(k.getAd(), g.puan());

            takimlar.put(g.oyuncuId(), k.getTeamId());
            if (k.getTeamId().equals(evId)) {
                evToplam += gol;
                evOyuncu++;
            } else {
                depToplam += gol;
                depOyuncu++;
            }
        }

        if (toplamKuraliVar(mac.getTournament().getSportType())) {
            if (evOyuncu == 0 || depOyuncu == 0) {
                throw new BusinessRuleException(ISTATISTIK_ZORUNLU);
            }
            if (evToplam != ev || depToplam != dep) {
                String birim = "FUTBOL".equals(mac.getTournament().getSportType()) ? "gol" : "sayı";
                throw new BusinessRuleException(DbErrorTranslator.SL010_MESAJ + " "
                        + mac.getHomeTeam().getName() + ": skor " + ev + ", oyuncu " + birim + " toplamı " + evToplam + "; "
                        + mac.getAwayTeam().getName() + ": skor " + dep + ", oyuncu " + birim + " toplamı " + depToplam + ".");
            }
        }
        return takimlar;
    }

    /** Puan "oynadı" işaretli oyuncu için zorunlu, 1–10 arasında ve 0,5 adımlı. */
    static void puanKurali(String oyuncu, BigDecimal puan) {
        if (puan == null) {
            throw new BusinessRuleException("Maça çıkan her oyuncu için performans puanı girilmeli (" + oyuncu + ").");
        }
        if (puan.compareTo(PUAN_EN_AZ) < 0 || puan.compareTo(PUAN_EN_COK) > 0) {
            throw new BusinessRuleException("Performans puanı 1 ile 10 arasında olmalı (" + oyuncu + ").");
        }
        if (puan.multiply(BigDecimal.valueOf(2)).stripTrailingZeros().scale() > 0) {
            throw new BusinessRuleException(DbErrorTranslator.PUAN_ADIMI_MESAJ + " (" + oyuncu + ")");
        }
    }

    // ------------------------------------------------------------------ yazma

    /**
     * Maçın istatistik satırlarını girdilerle değiştirir: eskiler silinir, yeniler eklenir.
     * Ara adımlarda oyuncu toplamı skoru tutmayabilir; V9'daki trigger ertelenmiş (DEFERRABLE) olduğu için
     * bu sorun değildir. Son durum, SET CONSTRAINTS ... IMMEDIATE ile burada denetlenir; böylece SL010
     * COMMIT'te değil bu metotta fırlar ve Türkçe mesaja çevrilebilir.
     */
    private void istatistikleriYaz(Match mac, List<IstatistikGirdisi> girdiler, Map<Long, Long> takimlar) {
        playerMatchStatRepository.macIstatistikleriniSil(mac.getId());
        if (girdiler != null) {
            for (IstatistikGirdisi g : girdiler) {
                playerMatchStatRepository.save(PlayerMatchStat.builder()
                        .match(mac)
                        .player(em.getReference(Player.class, g.oyuncuId()))
                        .team(em.getReference(Team.class, takimlar.get(g.oyuncuId())))
                        .goals(g.gol() == null ? 0 : g.gol())
                        .assists(g.asist() == null ? 0 : g.asist())
                        .rating(g.puan())
                        .build());
            }
        }
        em.flush();
        em.createNativeQuery("SET CONSTRAINTS trg_player_match_stats_tutarlilik, trg_match_results_tutarlilik IMMEDIATE")
                .executeUpdate();
    }

    private Match kilitliMac(Long macId) {
        return matchRepository.kilitliBul(macId)
                .orElseThrow(() -> new BusinessRuleException("Maç bulunamadı: " + macId));
    }
}
