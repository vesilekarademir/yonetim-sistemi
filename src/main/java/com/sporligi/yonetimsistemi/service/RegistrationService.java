package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.BasvuruOzeti;
import com.sporligi.yonetimsistemi.dto.BasvuruSatiri;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.entity.TournamentTeam;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.TournamentTeamRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.sporligi.yonetimsistemi.entity.RegistrationStatus.BEKLEMEDE;
import static com.sporligi.yonetimsistemi.entity.RegistrationStatus.ONAYLANDI;
import static com.sporligi.yonetimsistemi.entity.RegistrationStatus.REDDEDILDI;

/**
 * Turnuva başvurusu ve değerlendirmesi (onay, ret, yeniden değerlendirme).
 *
 * Kurallar önce burada kontrol edilir; DB tarafında aynı kuralların karşılığı vardır
 * (uq_tournament_teams, ck_tournament_teams_review, trg_tournament_teams_rules: SL004/SL005)
 * ve ihlalleri DbErrorTranslator ile aynı Türkçe mesajlara çevrilir.
 *
 * "Onaylı takımın maçı varsa reddedilemez" kuralı ayrıca kodlanmadı: takımın iptal edilmemiş bir maçı
 * varsa turnuvada fikstür oluşmuş demektir ve bu durumda hiçbir başvurunun durumu değiştirilemez.
 */
@Service
@Transactional
public class RegistrationService {

    /** Başvuru durum geçişleri (DB'deki karşılığı: fn_tournament_teams_rules, SL005). */
    static final Map<RegistrationStatus, Set<RegistrationStatus>> GECISLER = new EnumMap<>(Map.of(
            BEKLEMEDE, Set.of(ONAYLANDI, REDDEDILDI),
            ONAYLANDI, Set.of(REDDEDILDI),
            REDDEDILDI, Set.of(BEKLEMEDE)));

    static final String KAPALI_TAMAMLANDI_MESAJ = "Turnuva tamamlandığı için başvuru yapılamaz.";
    static final int GEREKCE_UZUNLUK = 500;

    private final TournamentTeamRepository basvuruRepository;
    private final TournamentRepository tournamentRepository;
    private final TeamRepository teamRepository;
    private final MatchRepository matchRepository;
    private final DbErrorTranslator dbErrorTranslator;

    public RegistrationService(TournamentTeamRepository basvuruRepository,
                               TournamentRepository tournamentRepository,
                               TeamRepository teamRepository,
                               MatchRepository matchRepository,
                               DbErrorTranslator dbErrorTranslator) {
        this.basvuruRepository = basvuruRepository;
        this.tournamentRepository = tournamentRepository;
        this.teamRepository = teamRepository;
        this.matchRepository = matchRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    // ------------------------------------------------------------------ okuma

    /** durum null ise tüm başvurular. */
    @Transactional(readOnly = true)
    public List<BasvuruSatiri> liste(Long turnuvaId, RegistrationStatus durum) {
        return basvuruRepository.basvuruListesi(turnuvaId, durum == null ? null : durum.name());
    }

    @Transactional(readOnly = true)
    public BasvuruOzeti ozet(Long turnuvaId) {
        return BasvuruOzeti.from(basvuruRepository.basvuruOzeti(turnuvaId));
    }

    @Transactional(readOnly = true)
    public List<Team> basvurabilecekTakimlar(Long turnuvaId) {
        return teamRepository.basvurmamisTakimlar(turnuvaId);
    }

    /** Fikstür oluştuysa başvuru durumları değiştirilemez. */
    @Transactional(readOnly = true)
    public Optional<String> kararKapaliNedeni(Long turnuvaId) {
        return fiksturVar(turnuvaId) ? Optional.of(DbErrorTranslator.SL004_MESAJ) : Optional.empty();
    }

    /** Yeni başvuru alınmıyorsa nedeni: fikstür oluşmuş ya da turnuva (bugüne göre) tamamlanmış. */
    @Transactional(readOnly = true)
    public Optional<String> basvuruKapaliNedeni(Long turnuvaId, LocalDate bugun) {
        Optional<String> karar = kararKapaliNedeni(turnuvaId);
        if (karar.isPresent()) {
            return karar;
        }
        Tournament t = turnuva(turnuvaId);
        if (t.getEndDate() != null && t.getEndDate().isBefore(bugun)) {
            return Optional.of(KAPALI_TAMAMLANDI_MESAJ);
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ yazma

    /** Yeni başvuru BEKLEMEDE olarak kaydedilir. */
    public TournamentTeam basvur(Long turnuvaId, Long takimId) {
        Tournament t = turnuva(turnuvaId);
        Team takim = teamRepository.findById(takimId)
                .orElseThrow(() -> new BusinessRuleException("Takım bulunamadı: " + takimId));
        basvuruKapaliNedeni(turnuvaId, LocalDate.now()).ifPresent(neden -> {
            throw new BusinessRuleException(neden);
        });
        if (basvuruRepository.existsByTournamentIdAndTeamId(turnuvaId, takimId)) {
            throw new BusinessRuleException(DbErrorTranslator.ZATEN_BASVURMUS_MESAJ);
        }
        TournamentTeam b = TournamentTeam.builder().tournament(t).team(takim).status(BEKLEMEDE).build();
        return kaydet(b);
    }

    public TournamentTeam onayla(Long turnuvaId, Long basvuruId) {
        return gecis(turnuvaId, basvuruId, ONAYLANDI, null);
    }

    /** Gerekçe isteğe bağlıdır; boşsa kaydedilmez. */
    public TournamentTeam reddet(Long turnuvaId, Long basvuruId, String gerekce) {
        String temiz = gerekce == null || gerekce.isBlank() ? null : gerekce.strip();
        if (temiz != null && temiz.length() > GEREKCE_UZUNLUK) {
            throw new BusinessRuleException("Gerekçe en fazla " + GEREKCE_UZUNLUK + " karakter olabilir.");
        }
        return gecis(turnuvaId, basvuruId, REDDEDILDI, temiz);
    }

    /** Reddedilmiş başvuru yeniden BEKLEMEDE'ye alınır; önceki karar bilgisi (gerekçe, tarih) temizlenir. */
    public TournamentTeam yenidenDegerlendir(Long turnuvaId, Long basvuruId) {
        return gecis(turnuvaId, basvuruId, BEKLEMEDE, null);
    }

    // ------------------------------------------------------------------ yardımcılar

    private TournamentTeam gecis(Long turnuvaId, Long basvuruId, RegistrationStatus hedef, String gerekce) {
        TournamentTeam b = basvuruRepository.findByIdAndTournamentId(basvuruId, turnuvaId)
                .orElseThrow(() -> new BusinessRuleException("Başvuru bulunamadı: " + basvuruId));
        // Kontroller entity değişmeden önce (otomatik flush trigger'ı try dışında tetiklemesin)
        kararKapaliNedeni(turnuvaId).ifPresent(neden -> {
            throw new BusinessRuleException(neden);
        });
        RegistrationStatus mevcut = b.getStatus();
        if (!GECISLER.get(mevcut).contains(hedef)) {
            throw new BusinessRuleException("Başvuru durumu " + etiket(mevcut) + " iken " + etiket(hedef) + " yapılamaz.");
        }
        b.setStatus(hedef);
        b.setReviewedAt(hedef == BEKLEMEDE ? null : LocalDateTime.now());
        b.setReviewNote(hedef == REDDEDILDI ? gerekce : null);
        return kaydet(b);
    }

    private boolean fiksturVar(Long turnuvaId) {
        return matchRepository.existsByTournamentIdAndStatusNot(turnuvaId, MatchStatus.IPTAL);
    }

    private Tournament turnuva(Long id) {
        return tournamentRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Turnuva bulunamadı: " + id));
    }

    private TournamentTeam kaydet(TournamentTeam b) {
        try {
            return basvuruRepository.saveAndFlush(b);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    static String etiket(RegistrationStatus s) {
        return switch (s) {
            case BEKLEMEDE -> "Beklemede";
            case ONAYLANDI -> "Onaylandı";
            case REDDEDILDI -> "Reddedildi";
        };
    }
}
