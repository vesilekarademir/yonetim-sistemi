package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.SahaForm;
import com.sporligi.yonetimsistemi.dto.SahaListeSatiri;
import com.sporligi.yonetimsistemi.dto.Takvim;
import com.sporligi.yonetimsistemi.dto.TakvimSatiri;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.repository.VenueRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Saha yönetimi ve müsaitlik takvimleri (18. adım).
 *
 * Kurallar (serviste; DB'de karşılıkları uq_venues_name, ck_venues_capacity, fk_matches_venue):
 *   - Ad tekil (Türkçe büyük-küçük harf farkı gözetmeden), en az bir spor türü seçilir.
 *   - Sahada iptal edilmemiş maçı olan bir spor türü kaldırılamaz: trg_matches_venue_sport (SL007) yalnızca
 *     maç yazılırken çalışır; venue_sports'tan satır silmek mevcut maçları sessizce kurala aykırı bırakırdı.
 *   - Yalnızca hiç maçı olmayan saha silinir (IPTAL maç da FK ile sahaya bağlıdır).
 */
@Service
@Transactional
public class SahaService {

    public static final List<String> SPORLAR = List.of("FUTBOL", "BASKETBOL", "VOLEYBOL");
    /** Takvimde her zaman gösterilen saat dilimleri (bu aralığın dışındaki maçların saatleri de eklenir). */
    public static final int ILK_SAAT = 9, SON_SAAT = 21;

    static final String SPOR_SECIN = "En az bir spor türü seçin.";
    static final Locale TR = new Locale("tr", "TR");

    private final VenueRepository venueRepository;
    private final com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository;
    private final DbErrorTranslator dbErrorTranslator;
    private final Clock clock;

    public SahaService(VenueRepository venueRepository, DbErrorTranslator dbErrorTranslator, Clock clock,
                       com.sporligi.yonetimsistemi.repository.VenueReservationRepository randevuRepository) {
        this.randevuRepository = randevuRepository;
        this.venueRepository = venueRepository;
        this.dbErrorTranslator = dbErrorTranslator;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ okuma

    @Transactional(readOnly = true)
    public List<SahaListeSatiri> liste() {
        return venueRepository.sahaListesi(LocalDate.now(clock));
    }

    @Transactional(readOnly = true)
    public Optional<Venue> bul(Long id) {
        return venueRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<Venue> hepsi() {
        return venueRepository.alfabetik();
    }

    @Transactional(readOnly = true)
    public Optional<String> silmeEngeli(Long id) {
        long n = venueRepository.macSayisi(id);
        if (n > 0) {
            return Optional.of("Sahaya atanmış " + n + " maç (iptal edilenler dahil) olduğu için silinemez.");
        }
        long r = randevuRepository.sahaRandevuSayisi(id);
        return r == 0 ? Optional.empty()
                : Optional.of("Sahanın " + r + " randevusu (iptal edilenler dahil) olduğu için silinemez.");
    }

    /** Verilen günü içeren haftanın pazartesisi. */
    public static LocalDate haftaBasi(LocalDate gun) {
        return gun.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Sahanın haftalık takvimi: sütunlar pazartesi–pazar, satırlar saat dilimleri. */
    @Transactional(readOnly = true)
    public Takvim haftalik(Long sahaId, LocalDate gun) {
        LocalDate pazartesi = haftaBasi(gun);
        LocalDate bugun = LocalDate.now(clock);
        return diz(venueRepository.haftalikTakvim(sahaId, pazartesi, ILK_SAAT, SON_SAAT),
                TakvimSatiri::getGun,
                s -> new Takvim.Sutun(s.getGun(), null,
                        s.getGun().getDayOfWeek().getDisplayName(TextStyle.SHORT, TR), s.getGun().equals(bugun)));
    }

    /** Bir gündeki bütün sahaların doluluğu: sütunlar sahalar, satırlar saat dilimleri. */
    @Transactional(readOnly = true)
    public Takvim gunluk(LocalDate tarih) {
        return diz(venueRepository.gunlukTakvim(tarih, ILK_SAAT, SON_SAAT),
                TakvimSatiri::getSahaId,
                s -> new Takvim.Sutun(null, s.getSahaId(), s.getSaha(), false));
    }

    /**
     * Düz satırları ızgaraya dizer. SQL her (sütun × saat) için en az bir satır döndürdüğü için ızgara
     * eksiksizdir; matchId null olan satır boş slottur. Sütun sırası SQL'deki sıradır.
     */
    private static Takvim diz(List<TakvimSatiri> satirlar, Function<TakvimSatiri, Object> sutunAnahtari,
                              Function<TakvimSatiri, Takvim.Sutun> sutunYap) {
        Map<Object, Takvim.Sutun> sutunlar = new LinkedHashMap<>();
        Set<LocalTime> saatler = new TreeSet<>();
        Map<LocalTime, Map<Object, List<TakvimSatiri>>> hucreler = new LinkedHashMap<>();
        Map<LocalTime, Map<Object, TakvimSatiri>> randevular = new LinkedHashMap<>();
        for (TakvimSatiri s : satirlar) {
            Object anahtar = sutunAnahtari.apply(s);
            sutunlar.computeIfAbsent(anahtar, k -> sutunYap.apply(s));
            saatler.add(s.getSaat());
            List<TakvimSatiri> hucre = hucreler.computeIfAbsent(s.getSaat(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(anahtar, k -> new ArrayList<>());
            if (s.getMatchId() != null) {
                hucre.add(s);
            }
            if (s.getRandevuId() != null) {
                randevular.computeIfAbsent(s.getSaat(), k -> new LinkedHashMap<>()).putIfAbsent(anahtar, s);
            }
        }
        List<Takvim.Satir> sonuc = new ArrayList<>();
        for (LocalTime saat : saatler) {
            List<Takvim.Hucre> satir = new ArrayList<>();
            for (Map.Entry<Object, Takvim.Sutun> e : sutunlar.entrySet()) {
                satir.add(new Takvim.Hucre(e.getValue(),
                        hucreler.getOrDefault(saat, Map.of()).getOrDefault(e.getKey(), List.of()),
                        randevular.getOrDefault(saat, Map.of()).get(e.getKey())));
            }
            sonuc.add(new Takvim.Satir(saat, satir));
        }
        return new Takvim(new ArrayList<>(sutunlar.values()), sonuc);
    }

    // ------------------------------------------------------------------ yazma

    public Venue olustur(SahaForm form) {
        String ad = temiz(form.getAd());
        Set<String> sporlar = sporlar(form);
        adKontrol(ad, 0L);
        Venue v = Venue.builder().name(ad).campusLocation(bosIseNull(form.getKonum()))
                .capacity(form.getKapasite()).sporlar(sporlar).build();
        return kaydet(v);
    }

    public Venue guncelle(Long id, SahaForm form) {
        Venue v = saha(id);
        String ad = temiz(form.getAd());
        Set<String> sporlar = sporlar(form);
        adKontrol(ad, id);
        for (String eski : v.getSporlar()) {
            if (!sporlar.contains(eski)) {
                long n = venueRepository.sporMacSayisi(id, eski);
                if (n > 0) {
                    throw new BusinessRuleException("Sahada " + sporAdi(eski) + " turnuvalarına ait " + n
                            + " iptal edilmemiş maç var; bu spor türü kaldırılamaz.");
                }
            }
        }
        v.setName(ad);
        v.setCampusLocation(bosIseNull(form.getKonum()));
        v.setCapacity(form.getKapasite());
        v.getSporlar().clear();
        v.getSporlar().addAll(sporlar);
        return kaydet(v);
    }

    public void sil(Long id) {
        Venue v = saha(id);
        Optional<String> engel = silmeEngeli(id);
        if (engel.isPresent()) {
            throw new BusinessRuleException(engel.get());
        }
        try {
            venueRepository.delete(v);
            venueRepository.flush();
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    public static String sporAdi(String spor) {
        return switch (spor) {
            case "FUTBOL" -> "Futbol";
            case "BASKETBOL" -> "Basketbol";
            case "VOLEYBOL" -> "Voleybol";
            default -> spor;
        };
    }

    private static Set<String> sporlar(SahaForm form) {
        Set<String> s = new LinkedHashSet<>();
        if (form.getSporlar() != null) {
            form.getSporlar().stream().filter(Objects::nonNull).filter(SPORLAR::contains).forEach(s::add);
        }
        if (s.isEmpty()) {
            throw new BusinessRuleException(SPOR_SECIN);
        }
        return s;
    }

    private Venue saha(Long id) {
        return venueRepository.findById(id).orElseThrow(() -> new BusinessRuleException("Saha bulunamadı: " + id));
    }

    private void adKontrol(String ad, Long haric) {
        if (venueRepository.adKullaniliyor(ad, haric)) {
            throw new BusinessRuleException(DbErrorTranslator.SAHA_ADI_MESAJ);
        }
    }

    private Venue kaydet(Venue v) {
        try {
            return venueRepository.saveAndFlush(v);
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
