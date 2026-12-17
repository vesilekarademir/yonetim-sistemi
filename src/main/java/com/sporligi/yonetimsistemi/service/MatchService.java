package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.TournamentTeamRepository;
import com.sporligi.yonetimsistemi.repository.VenueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Maç iş kuralları: fikstür (TASLAK), planlama, durum geçişleri.
 *
 * Serviste kontrol edilenler: takımların turnuvada ONAYLANDI olması, tarihin turnuva aralığında
 * olması, aynı turnuvada aynı gün ikinci maç, aynı turda ikinci maç (SL006), saha-spor uyumu (SL007),
 * saha slotu, durum geçişleri ve OYNANDI kilidi.
 * Aynı gün, aynı tur, saha-spor ve saha slotu kuralları DB'de de vardır (SL001, SL006, SL007, ux_matches_venue_slot);
 * eşzamanlı iki işlem servis kontrolünü birlikte geçerse DB hatası Türkçe mesaja çevrilir.
 */
@Service
@Transactional
public class MatchService {

    /** İzin verilen durum geçişleri. Burada olmayan her geçiş (aynı duruma geçiş dahil) reddedilir. */
    static final Map<MatchStatus, Set<MatchStatus>> GECISLER = new EnumMap<>(MatchStatus.class);
    static {
        GECISLER.put(MatchStatus.TASLAK, EnumSet.of(MatchStatus.PLANLANDI, MatchStatus.IPTAL));
        GECISLER.put(MatchStatus.PLANLANDI, EnumSet.of(MatchStatus.OYNANDI, MatchStatus.IPTAL));
        GECISLER.put(MatchStatus.IPTAL, EnumSet.of(MatchStatus.PLANLANDI));
        GECISLER.put(MatchStatus.OYNANDI, EnumSet.noneOf(MatchStatus.class));
    }

    static final String OYNANDI_KILIDI =
            "Oynanmış maçın tarihi, saati, sahası ve takımları değiştirilemez.";

    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final TeamRepository teamRepository;
    private final VenueRepository venueRepository;
    private final TournamentTeamRepository tournamentTeamRepository;
    private final DbErrorTranslator dbErrorTranslator;
    private final com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository;

    public MatchService(MatchRepository matchRepository,
                        TournamentRepository tournamentRepository,
                        TeamRepository teamRepository,
                        VenueRepository venueRepository,
                        TournamentTeamRepository tournamentTeamRepository,
                        DbErrorTranslator dbErrorTranslator,
                        com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository) {
        this.randevuRepository = randevuRepository;
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.teamRepository = teamRepository;
        this.venueRepository = venueRepository;
        this.tournamentTeamRepository = tournamentTeamRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    /** Fikstüre saha/tarih/saat olmadan TASLAK bir maç ekler. */
    public Match fikstureEkle(Long turnuvaId, Long evId, Long depId, int turNo) {
        if (turNo <= 0) {
            throw new BusinessRuleException("Tur numarası 1 veya daha büyük olmalı.");
        }
        Tournament turnuva = tournamentRepository.findById(turnuvaId)
                .orElseThrow(() -> new BusinessRuleException("Turnuva bulunamadı: " + turnuvaId));
        Team ev = takim(evId);
        Team dep = takim(depId);
        takimKurallariniDenetle(turnuva, ev, dep);
        turKuraliniDenetle(turnuva, ev, dep, turNo, 0L);
        Match mac = Match.builder()
                .tournament(turnuva)
                .homeTeam(ev)
                .awayTeam(dep)
                .roundNo(turNo)
                .status(MatchStatus.TASLAK)
                .build();
        return kaydet(mac);
    }

    /** Saha, tarih ve saat atar; maç PLANLANDI olur. TASLAK, PLANLANDI (değişiklik) ve IPTAL maçta çağrılabilir. */
    public Match planla(Long macId, Long sahaId, LocalDate tarih, LocalTime saat) {
        Match mac = mac(macId);
        if (mac.getStatus() == MatchStatus.OYNANDI) {
            throw new BusinessRuleException(OYNANDI_KILIDI);
        }
        if (mac.getStatus() != MatchStatus.PLANLANDI) {
            gecisiDenetle(mac.getStatus(), MatchStatus.PLANLANDI);
        }
        Venue saha = sahaId == null ? null : saha(sahaId);
        planKurallariniDenetle(mac, mac.getHomeTeam(), mac.getAwayTeam(), saha, tarih, saat);
        mac.setVenue(saha);
        mac.setMatchDate(tarih);
        mac.setMatchTime(saat);
        mac.setStatus(MatchStatus.PLANLANDI);
        return kaydet(mac);
    }

    /** Durum geçişi. PLANLANDI hedefinde maçın kayıtlı saha/tarih/saatiyle tüm kontroller yeniden yapılır. */
    public Match durumDegistir(Long macId, MatchStatus hedef) {
        Match mac = mac(macId);
        gecisiDenetle(mac.getStatus(), hedef);
        if (hedef == MatchStatus.PLANLANDI) {
            planKurallariniDenetle(mac, mac.getHomeTeam(), mac.getAwayTeam(),
                    mac.getVenue(), mac.getMatchDate(), mac.getMatchTime());
        }
        mac.setStatus(hedef);
        return kaydet(mac);
    }

    /** Takımları değiştirir. Yalnızca TASLAK ve PLANLANDI maçta; tüm kontroller yeniden yapılır. */
    public Match takimlariDegistir(Long macId, Long evId, Long depId) {
        Match mac = mac(macId);
        if (mac.getStatus() == MatchStatus.OYNANDI) {
            throw new BusinessRuleException(OYNANDI_KILIDI);
        }
        if (mac.getStatus() == MatchStatus.IPTAL) {
            throw new BusinessRuleException("İptal edilmiş maçın takımları değiştirilemez; önce yeniden planlayın.");
        }
        Team ev = takim(evId);
        Team dep = takim(depId);
        if (mac.getStatus() == MatchStatus.PLANLANDI) {
            planKurallariniDenetle(mac, ev, dep, mac.getVenue(), mac.getMatchDate(), mac.getMatchTime());
        } else {
            takimKurallariniDenetle(mac.getTournament(), ev, dep);
            turKuraliniDenetle(mac.getTournament(), ev, dep, mac.getRoundNo(), mac.getId());
        }
        mac.setHomeTeam(ev);
        mac.setAwayTeam(dep);
        return kaydet(mac);
    }

    // ------------------------------------------------------------------ kurallar

    static void gecisiDenetle(MatchStatus mevcut, MatchStatus hedef) {
        if (hedef == null || !GECISLER.get(mevcut).contains(hedef)) {
            throw new BusinessRuleException("Maç durumu " + mevcut + " iken " + hedef + " yapılamaz.");
        }
    }

    /*
     * Kontroller yeni değerleri parametre olarak alır ve entity'yi DEĞİŞTİRMEDEN önce çalışır.
     * Aksi halde Hibernate, Match üzerindeki sorgulardan önce kirli entity'yi otomatik flush
     * eder; trigger hatası kaydet() dışında, çevrilmeden fırlar.
     */

    /** Takımlar farklı olmalı ve ikisi de turnuvada ONAYLANDI olmalı. */
    private void takimKurallariniDenetle(Tournament turnuva, Team ev, Team dep) {
        if (ev.getId().equals(dep.getId())) {
            throw new BusinessRuleException("Bir takım kendisiyle maç yapamaz.");
        }
        for (Team takim : new Team[]{ev, dep}) {
            if (!tournamentTeamRepository.existsByTournamentIdAndTeamIdAndStatus(
                    turnuva.getId(), takim.getId(), RegistrationStatus.ONAYLANDI)) {
                throw new BusinessRuleException(
                        takim.getName() + " bu turnuvaya kayıtlı değil (başvurusu onaylanmamış).");
            }
        }
    }

    /** Bir takım aynı turnuvada aynı turda iptal edilmemiş ikinci maça çıkamaz (DB: SL006). */
    private void turKuraliniDenetle(Tournament turnuva, Team ev, Team dep, Integer turNo, Long haricId) {
        if (matchRepository.existsByTeamInRound(turnuva.getId(), ev.getId(), dep.getId(), turNo,
                haricId == null ? 0L : haricId)) {
            throw new BusinessRuleException(DbErrorTranslator.SL006_MESAJ);
        }
    }

    /**
     * PLANLANDI olacak maç için: saha/tarih/saat dolu, takım kuralları, aynı tur, saha-spor uyumu,
     * tarih aralığı, aynı gün ve saha slotu.
     */
    private void planKurallariniDenetle(Match mac, Team ev, Team dep, Venue saha, LocalDate tarih, LocalTime saat) {
        if (saha == null || tarih == null || saat == null) {
            throw new BusinessRuleException("Planlamak için saha, tarih ve saat gerekli.");
        }
        Tournament turnuva = mac.getTournament();
        takimKurallariniDenetle(turnuva, ev, dep);

        if (!venueRepository.sporaUygun(saha.getId(), turnuva.getSportType())) {
            throw new BusinessRuleException(DbErrorTranslator.SL007_MESAJ);
        }

        if ((turnuva.getStartDate() != null && tarih.isBefore(turnuva.getStartDate()))
                || (turnuva.getEndDate() != null && tarih.isAfter(turnuva.getEndDate()))) {
            throw new BusinessRuleException("Maç tarihi (" + tarihYaz(tarih) + ") turnuva tarihleri ("
                    + tarihYaz(turnuva.getStartDate()) + " – " + tarihYaz(turnuva.getEndDate()) + ") dışında.");
        }

        long haric = mac.getId() == null ? 0L : mac.getId();
        if (matchRepository.existsByTeamAndMatchDate(turnuva.getId(), ev.getId(), dep.getId(), tarih, haric)) {
            throw new BusinessRuleException(DbErrorTranslator.SL001_MESAJ);
        }
        // DB'deki trigger sırasıyla aynı: önce aynı gün (SL001), sonra aynı tur (SL006)
        turKuraliniDenetle(turnuva, ev, dep, mac.getRoundNo(), mac.getId());
        if (matchRepository.existsVenueSlotTaken(saha.getId(), tarih, saat, haric)) {
            throw new BusinessRuleException(DbErrorTranslator.SAHA_DOLU_MESAJ);
        }
        // 22. adım: saat diliminde aktif randevu varsa maç planlanamaz (DB: SL012)
        if (randevuRepository.aktifRandevuVar(saha.getId(), tarih, saat)) {
            throw new BusinessRuleException(DbErrorTranslator.SL012_MESAJ);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    /** saveAndFlush ile yazar ki trigger/kısıt hatası burada yakalanıp Türkçe mesaja çevrilebilsin. */
    private Match kaydet(Match mac) {
        try {
            return matchRepository.saveAndFlush(mac);
        } catch (RuntimeException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    static String tarihYaz(LocalDate tarih) {
        return tarih == null ? "belirsiz" : tarih.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }

    private Match mac(Long id) {
        return matchRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Maç bulunamadı: " + id));
    }

    private Team takim(Long id) {
        return teamRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Takım bulunamadı: " + id));
    }

    private Venue saha(Long id) {
        return venueRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Saha bulunamadı: " + id));
    }
}
