package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.TurBilgisi;
import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.VenueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Toplu otomatik planlama: önizleme (yalnızca okur) ve kayıt (tek transaction, turnuva kilidi 4243).
 *
 * Önizleme, OtomatikPlanlayici'ya DB'den okunan dolu slotları ve takım günlerini verir; sonuç kullanıcıya
 * gösterilir ve atamalar formda gizli alanlarla geri gelir. Kayıt bu atamaları kilit altında yeniden
 * doğrular (her biri MatchService.planla'dan geçer); biri bile geçmezse hiçbir şey kaydedilmez.
 */
@Service
@Transactional
public class PlanlamaService {

    static final String TASLAK_YOK_MESAJ = "Planlanacak taslak maç yok.";
    static final String ONIZLEME_ESKI_MESAJ = "Önizlemeden sonra fikstür değişti; önizlemeyi yenileyin.";
    /** Bitiş tarihi olmayan turnuvada arama sınırı. */
    static final int BITISSIZ_GUN = 365;

    /** Formdan gelen planlama isteği. saatler "14:00, 16:00" biçiminde metindir. */
    public record Istek(LocalDate baslangic, Set<DayOfWeek> gunler, String saatler, List<Long> sahalar) {}

    /** Önizleme satırı; kod gizli alanda taşınır: macId|tarih|saat|sahaId. */
    public record AtamaSatiri(long macId, int tur, String ev, String deplasman,
                              LocalDate tarih, LocalTime saat, long sahaId, String sahaAdi) {
        public String kod() {
            return macId + "|" + tarih + "|" + saat + "|" + sahaId;
        }

        /** Kısa Türkçe gün adı (Cmt, Paz ...). */
        public String gunAdi() {
            return tarih.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.forLanguageTag("tr"));
        }
    }

    public record Onizleme(List<AtamaSatiri> atamalar, LocalDate ilkTarih, LocalDate sonTarih, int turSayisi) {}

    public record KayitSonucu(int macSayisi, LocalDate ilkTarih, LocalDate sonTarih) {}

    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final VenueRepository venueRepository;
    private final MatchService matchService;
    private final com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository;

    public PlanlamaService(MatchRepository matchRepository, TournamentRepository tournamentRepository,
                           VenueRepository venueRepository, MatchService matchService,
                           com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository) {
        this.randevuRepository = randevuRepository;
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.venueRepository = venueRepository;
        this.matchService = matchService;
    }

    // ------------------------------------------------------------------ önizleme

    @Transactional(readOnly = true)
    public Onizleme onizle(Long turnuvaId, Istek istek) {
        Tournament turnuva = turnuva(turnuvaId);
        List<LocalTime> saatler = saatleriAyristir(istek.saatler());
        if (istek.baslangic() == null) {
            throw new BusinessRuleException("Başlangıç tarihi gerekli.");
        }
        if (istek.gunler() == null || istek.gunler().isEmpty()) {
            throw new BusinessRuleException("En az bir maç günü seçin.");
        }
        if (istek.sahalar() == null || istek.sahalar().isEmpty()) {
            throw new BusinessRuleException("En az bir saha seçin.");
        }
        if (turnuva.getStartDate() != null && istek.baslangic().isBefore(turnuva.getStartDate())) {
            throw new BusinessRuleException("Başlangıç tarihi turnuva başlangıcından ("
                    + MatchService.tarihYaz(turnuva.getStartDate()) + ") önce olamaz.");
        }
        LocalDate bitis = turnuva.getEndDate() != null ? turnuva.getEndDate() : istek.baslangic().plusDays(BITISSIZ_GUN);
        if (istek.baslangic().isAfter(bitis)) {
            throw new BusinessRuleException("Başlangıç tarihi turnuva bitişinden ("
                    + MatchService.tarihYaz(bitis) + ") sonra olamaz.");
        }
        List<Long> sahalar = istek.sahalar().stream().distinct().toList();
        Map<Long, Venue> sahaMap = new HashMap<>();
        for (Long id : sahalar) {
            Venue v = venueRepository.findById(id)
                    .orElseThrow(() -> new BusinessRuleException("Saha bulunamadı: " + id));
            if (!venueRepository.sporaUygun(id, turnuva.getSportType())) {
                throw new BusinessRuleException(v.getName() + ": " + DbErrorTranslator.SL007_MESAJ);
            }
            sahaMap.put(id, v);
        }

        List<Match> taslaklar = matchRepository.findByTournamentIdAndStatusOrderByRoundNoAscIdAsc(turnuvaId, MatchStatus.TASLAK);
        if (taslaklar.isEmpty()) {
            throw new BusinessRuleException(TASLAK_YOK_MESAJ);
        }
        List<OtomatikPlanlayici.Mac> maclar = taslaklar.stream()
                .map(m -> new OtomatikPlanlayici.Mac(m.getId(), m.getRoundNo(),
                        m.getHomeTeam().getId(), m.getAwayTeam().getId()))
                .toList();
        Set<OtomatikPlanlayici.Slot> dolu = matchRepository.doluSlotlar(istek.baslangic(), bitis).stream()
                .map(s -> new OtomatikPlanlayici.Slot(s.getVenueId(), s.getMatchDate(), s.getMatchTime()))
                .collect(Collectors.toCollection(java.util.HashSet::new));
        // 22. adım: aktif randevular dilimlerini (tam saat) doldurur; o dilime düşen her aday saat dolu sayılır
        for (com.sporligi.yonetimsistemi.dto.DoluSlot r : randevuRepository.aktifDilimler(istek.baslangic(), bitis)) {
            for (LocalTime saat : saatler) {
                if (saat.getHour() == r.getMatchTime().getHour()) {
                    dolu.add(new OtomatikPlanlayici.Slot(r.getVenueId(), r.getMatchDate(), saat));
                }
            }
        }
        Set<OtomatikPlanlayici.TakimGunu> takimGunleri = matchRepository.takimGunleri(turnuvaId, istek.baslangic(), bitis).stream()
                .map(t -> new OtomatikPlanlayici.TakimGunu(t.getTeamId(), t.getMatchDate()))
                .collect(Collectors.toSet());
        Map<Integer, LocalDate> turSon = new HashMap<>();
        for (TurBilgisi t : matchRepository.turBilgileri(turnuvaId)) {
            if (t.getSonTarih() != null) {
                turSon.put(t.getRoundNo(), t.getSonTarih());
            }
        }

        OtomatikPlanlayici.Sonuc sonuc = OtomatikPlanlayici.planla(maclar,
                new OtomatikPlanlayici.Ayarlar(istek.baslangic(), bitis, istek.gunler(), saatler, sahalar),
                dolu, takimGunleri, turSon);
        if (!sonuc.tamam()) {
            String sinir = turnuva.getEndDate() != null
                    ? "turnuva bitiş tarihine (" + MatchService.tarihYaz(bitis) + ")"
                    : BITISSIZ_GUN + " gün içine";
            throw new BusinessRuleException("Fikstür " + sinir + " sığmıyor: " + sonuc.yerlesmeyen().size() + " / "
                    + maclar.size() + " maç yerleştirilemedi. Daha fazla maç günü, saat ya da saha seçin.");
        }

        Map<Long, Match> macMap = taslaklar.stream().collect(Collectors.toMap(Match::getId, Function.identity()));
        List<AtamaSatiri> satirlar = sonuc.atamalar().stream()
                .map(a -> {
                    Match m = macMap.get(a.macId());
                    return new AtamaSatiri(a.macId(), a.tur(), m.getHomeTeam().getName(), m.getAwayTeam().getName(),
                            a.tarih(), a.saat(), a.sahaId(), sahaMap.get(a.sahaId()).getName());
                })
                .toList();
        return ozetle(satirlar);
    }

    // ------------------------------------------------------------------ kayıt

    /**
     * Önizlemedeki atamaları kaydeder. Turnuva kilidi (4243) alınır; bundan sonra okunan veriye göre:
     * atamalar turnuvanın şu anki TASLAK maçlarının tamamını kapsamalı ve her biri MatchService.planla'nın
     * tüm kurallarından geçmeli. Aksi halde istisna fırlar ve transaction geri alınır.
     */
    public KayitSonucu kaydet(Long turnuvaId, List<String> kodlar) {
        tournamentRepository.turnuvaKilidiAl(turnuvaId);
        turnuva(turnuvaId);
        if (kodlar == null || kodlar.isEmpty()) {
            throw new BusinessRuleException("Kaydedilecek atama yok.");
        }
        List<OtomatikPlanlayici.Atama> atamalar = new ArrayList<>();
        for (String kod : kodlar) {
            atamalar.add(kodCoz(kod));
        }
        Set<Long> taslakIdleri = matchRepository
                .findByTournamentIdAndStatusOrderByRoundNoAscIdAsc(turnuvaId, MatchStatus.TASLAK).stream()
                .map(Match::getId).collect(Collectors.toSet());
        Set<Long> atananIdler = atamalar.stream().map(OtomatikPlanlayici.Atama::macId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (atananIdler.size() != atamalar.size() || !atananIdler.equals(taslakIdleri)) {
            throw new BusinessRuleException(ONIZLEME_ESKI_MESAJ);
        }
        for (OtomatikPlanlayici.Atama a : atamalar) {
            try {
                matchService.planla(a.macId(), a.sahaId(), a.tarih(), a.saat());
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(ONIZLEME_ESKI_MESAJ + " (Maç " + a.macId() + ": " + e.getMessage() + ")");
            }
        }
        LocalDate ilk = atamalar.stream().map(OtomatikPlanlayici.Atama::tarih).min(LocalDate::compareTo).orElseThrow();
        LocalDate son = atamalar.stream().map(OtomatikPlanlayici.Atama::tarih).max(LocalDate::compareTo).orElseThrow();
        return new KayitSonucu(atamalar.size(), ilk, son);
    }

    // ------------------------------------------------------------------ yardımcılar

    /** "14:00, 16:00" → [14:00, 16:00] (tekrarsız, sıralı). Boş ya da hatalı biçimde Türkçe hata. */
    static List<LocalTime> saatleriAyristir(String metin) {
        if (metin == null || metin.isBlank()) {
            throw new BusinessRuleException("En az bir saat girin (ör. 14:00, 16:00).");
        }
        Set<LocalTime> saatler = new HashSet<>();
        for (String parca : metin.split("[,;\\s]+")) {
            if (parca.isBlank()) {
                continue;
            }
            try {
                saatler.add(LocalTime.parse(parca.length() == 4 ? "0" + parca : parca));
            } catch (DateTimeParseException e) {
                throw new BusinessRuleException("Saat biçimi geçersiz: \"" + parca + "\" (ör. 14:00).");
            }
        }
        if (saatler.isEmpty()) {
            throw new BusinessRuleException("En az bir saat girin (ör. 14:00, 16:00).");
        }
        return saatler.stream().sorted().toList();
    }

    static OtomatikPlanlayici.Atama kodCoz(String kod) {
        try {
            String[] p = kod.split("\\|");
            if (p.length != 4) {
                throw new IllegalArgumentException();
            }
            return new OtomatikPlanlayici.Atama(Long.parseLong(p[0]), 0, LocalDate.parse(p[1]),
                    LocalTime.parse(p[2]), Long.parseLong(p[3]));
        } catch (RuntimeException e) {
            throw new BusinessRuleException(ONIZLEME_ESKI_MESAJ);
        }
    }

    private static Onizleme ozetle(List<AtamaSatiri> satirlar) {
        LocalDate ilk = satirlar.stream().map(AtamaSatiri::tarih).min(LocalDate::compareTo).orElse(null);
        LocalDate son = satirlar.stream().map(AtamaSatiri::tarih).max(LocalDate::compareTo).orElse(null);
        int turSayisi = (int) satirlar.stream().map(AtamaSatiri::tur).distinct().count();
        return new Onizleme(satirlar, ilk, son, turSayisi);
    }

    private Tournament turnuva(Long id) {
        return tournamentRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleException("Turnuva bulunamadı: " + id));
    }
}
