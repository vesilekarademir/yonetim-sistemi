package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.BaySatiri;
import com.sporligi.yonetimsistemi.dto.FiksturDurumu;
import com.sporligi.yonetimsistemi.dto.FiksturSatiri;
import com.sporligi.yonetimsistemi.dto.FiksturTuru;
import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.TournamentTeamRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Otomatik round-robin fikstür üretimi (algoritma: RoundRobin).
 *
 * Üretim tek transaction'dır: ya bütün TASLAK maçlar kaydedilir ya hiçbiri. İlk iş turnuva kilidi
 * (pg_advisory_xact_lock(4243, turnuvaId)) alınır; maç sayısı ve onaylı takımlar bu kilitten sonra
 * okunur. Böylece eşzamanlı bir başvuru onayı/reddi (aynı kilidi trigger'da alır) fikstüre yarım
 * yansımaz ve aynı anda başlatılan ikinci üretim, birincinin kaydettiği maçları görüp reddedilir.
 *
 * Saha, tarih ve saat atanmaz (11. adım). TASLAK maçlar tarihsiz olduğu için SL001 trigger'ı devreye girmez.
 */
@Service
@Transactional
public class FixtureService {

    static final String EN_AZ_IKI_MESAJ = "Fikstür için en az 2 onaylı takım gerekir.";
    static final String FIKSTUR_VAR_MESAJ = "Bu turnuvanın fikstürü zaten var.";
    static final String YENIDEN_KILITLI_MESAJ =
            "Planlanmış veya oynanmış maç olduğu için fikstür yeniden oluşturulamaz.";

    /** Bu durumlardan bir maç varsa fikstür yeniden oluşturulamaz; TASLAK ve IPTAL maçlar silinebilir. */
    static final Set<MatchStatus> KILITLEYEN = EnumSet.of(MatchStatus.PLANLANDI, MatchStatus.OYNANDI);

    /** Üretim sonucu (flash mesajı için). */
    public record Sonuc(int turSayisi, int macSayisi, int silinenMac, boolean bayVar) {}

    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final TeamRepository teamRepository;
    private final TournamentTeamRepository basvuruRepository;
    private final DbErrorTranslator dbErrorTranslator;

    public FixtureService(MatchRepository matchRepository, TournamentRepository tournamentRepository,
                          TeamRepository teamRepository, TournamentTeamRepository basvuruRepository,
                          DbErrorTranslator dbErrorTranslator) {
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.teamRepository = teamRepository;
        this.basvuruRepository = basvuruRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    // ------------------------------------------------------------------ okuma

    /** Turnuva detayındaki fikstür bölümü: durum, önizleme sayıları ve varsa engel. */
    @Transactional(readOnly = true)
    public FiksturDurumu durum(Long turnuvaId) {
        long onayli = basvuruRepository.countByTournamentIdAndStatus(turnuvaId, RegistrationStatus.ONAYLANDI);
        long bekleyen = basvuruRepository.countByTournamentIdAndStatus(turnuvaId, RegistrationStatus.BEKLEMEDE);
        long mac = matchRepository.countByTournamentId(turnuvaId);
        boolean basvuruAcik = !matchRepository.existsByTournamentIdAndStatusNot(turnuvaId, MatchStatus.IPTAL);

        String durum;
        String engel = null;
        if (mac == 0) {
            durum = "YOK";
        } else if (matchRepository.existsByTournamentIdAndStatusIn(turnuvaId, KILITLEYEN)) {
            durum = "KILITLI";
            engel = YENIDEN_KILITLI_MESAJ;
        } else {
            durum = "TASLAK";
        }
        if (engel == null && onayli < 2) {
            engel = EN_AZ_IKI_MESAJ;
        }
        int n = (int) onayli;
        return new FiksturDurumu(durum, onayli, bekleyen, mac, basvuruAcik, engel,
                RoundRobin.turSayisi(n, false), RoundRobin.macSayisi(n, false),
                RoundRobin.turSayisi(n, true), RoundRobin.macSayisi(n, true));
    }

    /** Fikstür ekranı: maçlar tur kartlarında, her turun bay geçen takımlarıyla. */
    @Transactional(readOnly = true)
    public List<FiksturTuru> turlar(Long turnuvaId) {
        return turlar(turnuvaId, null, null);
    }

    /** Filtreli tur kartları: tur ve durum NULL ise uygulanmaz (filtre SQL'de, fiksturListesi). */
    @Transactional(readOnly = true)
    public List<FiksturTuru> turlar(Long turnuvaId, Integer tur, String durum) {
        Map<Integer, List<FiksturSatiri>> maclar = matchRepository.fiksturListesi(turnuvaId, tur, durum, null).stream()
                .collect(Collectors.groupingBy(FiksturSatiri::getRoundNo, LinkedHashMap::new, Collectors.toList()));
        // Durum filtresinde turun bir kısmı görünür; bay satırı yalnızca filtresiz turda anlamlı
        Map<Integer, List<String>> baylar = durum != null ? Map.of() : matchRepository.bayGecenler(turnuvaId).stream()
                .collect(Collectors.groupingBy(BaySatiri::getRoundNo,
                        Collectors.mapping(BaySatiri::getTeamName, Collectors.toList())));
        List<FiksturTuru> sonuc = new ArrayList<>();
        maclar.forEach((no, liste) -> sonuc.add(new FiksturTuru(no, liste, baylar.getOrDefault(no, List.of()))));
        return sonuc;
    }

    // ------------------------------------------------------------------ üretim

    /**
     * @param ciftDevre      true: ikinci yarı ev/deplasman ters çevrilmiş tekrar
     * @param yenidenOlustur true: mevcut TASLAK/IPTAL maçlar silinip baştan üretilir
     * @param seed           null: Türkçe alfabe sırası; değilse takım sırası bu seed ile karıştırılır
     */
    public Sonuc olustur(Long turnuvaId, boolean ciftDevre, boolean yenidenOlustur, Long seed) {
        // 1) Kilit: bundan önce hiçbir şey okunmaz
        tournamentRepository.turnuvaKilidiAl(turnuvaId);
        Tournament turnuva = tournamentRepository.findById(turnuvaId)
                .orElseThrow(() -> new BusinessRuleException("Turnuva bulunamadı: " + turnuvaId));

        // 2) Ön koşullar (kilitten sonra okunan veriyle)
        long mevcut = matchRepository.countByTournamentId(turnuvaId);
        if (mevcut > 0) {
            if (!yenidenOlustur) {
                throw new BusinessRuleException(FIKSTUR_VAR_MESAJ);
            }
            if (matchRepository.existsByTournamentIdAndStatusIn(turnuvaId, KILITLEYEN)) {
                throw new BusinessRuleException(YENIDEN_KILITLI_MESAJ);
            }
        }
        List<Team> takimlar = teamRepository.onayliTakimlar(turnuvaId);
        if (takimlar.size() < 2) {
            throw new BusinessRuleException(EN_AZ_IKI_MESAJ);
        }

        // 3) Yeniden oluşturma: TASLAK ve IPTAL maçların hepsi silinir
        int silinen = mevcut > 0 ? matchRepository.turnuvaMaclariniSil(turnuvaId) : 0;

        // 4) Eşleştirme ve toplu kayıt
        Map<Long, Team> takimMap = takimlar.stream().collect(Collectors.toMap(Team::getId, Function.identity()));
        List<Long> sira = takimlar.stream().map(Team::getId).toList();
        if (seed != null) {
            sira = RoundRobin.karistir(sira, seed);
        }
        List<RoundRobin.Tur> turlar = RoundRobin.uret(sira, ciftDevre);

        List<Match> yeni = new ArrayList<>();
        for (RoundRobin.Tur tur : turlar) {
            for (RoundRobin.Eslesme e : tur.maclar()) {
                yeni.add(Match.builder()
                        .tournament(turnuva)
                        .homeTeam(takimMap.get(e.ev()))
                        .awayTeam(takimMap.get(e.deplasman()))
                        .roundNo(e.tur())
                        .status(MatchStatus.TASLAK)
                        .build());
            }
        }
        try {
            matchRepository.saveAllAndFlush(yeni);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
        return new Sonuc(turlar.size(), yeni.size(), silinen, takimlar.size() % 2 == 1);
    }
}
