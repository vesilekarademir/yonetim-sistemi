package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.RandevuSatiri;
import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.entity.VenueReservation;
import com.sporligi.yonetimsistemi.repository.UserRepository;
import com.sporligi.yonetimsistemi.repository.VenueRepository;
import com.sporligi.yonetimsistemi.repository.VenueReservationRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

/**
 * Saha randevuları (22. adım). Giriş yapmış kullanıcı (ADMIN/REFEREE) bir sahanın boş bir saatini ayırır;
 * randevu hemen kesinleşir.
 *
 * Kurallar (serviste; DB karşılıkları V12'de):
 *   - Saat 09:00–21:00 arası tam saattir (ck_venue_reservations_hour); geçmiş bir saate randevu verilmez (yalnızca
 *     serviste: kural şimdiki zamana bağlıdır).
 *   - Saha o dilimde doluysa randevu verilmez: iptal edilmemiş maç (SL011) ya da aktif randevu
 *     (ux_venue_reservations_slot). Servis önce kendisi bakar, mesajda dolduran maçı adıyla söyler; eşzamanlı
 *     yazımda DB kuralı son sözü söyler.
 *   - Randevuyu alan kişi ya da ADMIN iptal eder; başlamış/geçmiş randevu iptal edilemez.
 */
@Service
@Transactional
public class RandevuService {

    static final String GECMIS_MESAJ = "Geçmiş bir saate randevu verilemez.";
    static final String YETKI_MESAJ = "Bu randevuyu yalnızca alan kişi ya da yönetici iptal edebilir.";
    static final String IPTAL_EDILMIS_MESAJ = "Randevu zaten iptal edilmiş.";
    static final String BASLAMIS_MESAJ = "Başlamış ya da geçmiş bir randevu iptal edilemez.";
    static final String REDDEDILMIS_MESAJ = "Reddedilen istek iptal edilemez.";
    static final String BEKLEMIYOR_MESAJ = "Yalnızca onay bekleyen bir istek onaylanır ya da reddedilir.";
    static final String GECMIS_ISTEK_MESAJ = "Saati geçmiş bir istek onaylanamaz.";
    static final String GEREKCE_MESAJ = "Gerekçe en fazla 200 karakter olabilir.";
    public static final String BASKA_ISTEGE_VERILDI = "Saat başka bir isteğe verildi.";

    private final VenueReservationRepository randevuRepository;
    private final VenueRepository venueRepository;
    private final UserRepository userRepository;
    private final DbErrorTranslator dbErrorTranslator;
    private final Clock clock;

    public RandevuService(VenueReservationRepository randevuRepository, VenueRepository venueRepository,
                          UserRepository userRepository, DbErrorTranslator dbErrorTranslator, Clock clock) {
        this.randevuRepository = randevuRepository;
        this.venueRepository = venueRepository;
        this.userRepository = userRepository;
        this.dbErrorTranslator = dbErrorTranslator;
        this.clock = clock;
    }

    /** Randevu formunda seçilebilen saatler (takvimin saat dilimleriyle aynı). */
    public static List<LocalTime> saatler() {
        return java.util.stream.IntStream.rangeClosed(SahaService.ILK_SAAT, SahaService.SON_SAAT)
                .mapToObj(h -> LocalTime.of(h, 0)).toList();
    }

    /** Slot boş ve ileride mi? Takvimde "Randevu al" bağlantısını göstermek için (kesin denetim randevuAl'da). */
    public boolean ileride(LocalDate tarih, LocalTime saat) {
        return LocalDateTime.of(tarih, saat).isAfter(LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public List<RandevuSatiri> liste(String kullaniciAdi, boolean hepsi) {
        return randevuRepository.liste(hepsi ? null : kullaniciAdi, LocalDateTime.now(clock));
    }

    /**
     * Randevu ya da istek: yöneticinin randevusu hemen AKTIF; hakem ve öğrencinin isteği BEKLEMEDE (23. adım).
     * Bekleyen istek slotu doldurmaz; ama dolu bir saate istek de gönderilemez.
     */
    public VenueReservation randevuAl(Long sahaId, LocalDate tarih, LocalTime saat, String amac, String kullaniciAdi) {
        Venue saha = venueRepository.findById(sahaId)
                .orElseThrow(() -> new BusinessRuleException("Saha bulunamadı: " + sahaId));
        if (tarih == null || saat == null) {
            throw new BusinessRuleException("Tarih ve saat seçin.");
        }
        if (saat.getMinute() != 0 || saat.getSecond() != 0 || saat.getNano() != 0
                || saat.getHour() < SahaService.ILK_SAAT || saat.getHour() > SahaService.SON_SAAT) {
            throw new BusinessRuleException(DbErrorTranslator.RANDEVU_SAAT_MESAJ);
        }
        if (!ileride(tarih, saat)) {
            throw new BusinessRuleException(GECMIS_MESAJ);
        }
        String temizAmac = amac == null ? "" : amac.trim().replaceAll("\\s+", " ");
        if (temizAmac.length() < 3 || temizAmac.length() > 100) {
            throw new BusinessRuleException(DbErrorTranslator.RANDEVU_AMAC_MESAJ);
        }
        Optional<String> mac = randevuRepository.dilimdekiMac(sahaId, tarih, saat);
        if (mac.isPresent()) {
            throw new BusinessRuleException("Saha bu saatte dolu: " + mac.get() + " maçı var.");
        }
        if (randevuRepository.aktifRandevuVar(sahaId, tarih, saat)) {
            throw new BusinessRuleException(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        }
        User sahip = kullanici(kullaniciAdi);
        String durum = User.ADMIN.equals(sahip.getRole()) ? VenueReservation.AKTIF : VenueReservation.BEKLEMEDE;
        VenueReservation r = VenueReservation.builder().venue(saha).reservationDate(tarih).startTime(saat)
                .purpose(temizAmac).user(sahip).status(durum).build();
        try {
            return randevuRepository.saveAndFlush(r);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }

    public VenueReservation iptal(Long id, String kullaniciAdi, boolean admin) {
        VenueReservation r = randevuRepository.kilitliBul(id)
                .orElseThrow(() -> new BusinessRuleException("Randevu bulunamadı: " + id));
        if (!admin && !r.getUser().getUsername().equalsIgnoreCase(kullaniciAdi)) {
            throw new BusinessRuleException(YETKI_MESAJ);
        }
        if (VenueReservation.IPTAL.equals(r.getStatus())) {
            throw new BusinessRuleException(IPTAL_EDILMIS_MESAJ);
        }
        if (VenueReservation.REDDEDILDI.equals(r.getStatus())) {
            throw new BusinessRuleException(REDDEDILMIS_MESAJ);
        }
        if (!ileride(r.getReservationDate(), r.getStartTime())) {
            throw new BusinessRuleException(BASLAMIS_MESAJ);
        }
        r.setStatus(VenueReservation.IPTAL);
        r.setCancelledAt(LocalDateTime.now(clock));
        return randevuRepository.saveAndFlush(r);
    }

    @Transactional(readOnly = true)
    public List<RandevuSatiri> bekleyenler() {
        return randevuRepository.bekleyenler(LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public long bekleyenSayisi() {
        return randevuRepository.bekleyenSayisi(LocalDateTime.now(clock));
    }

    /**
     * Onay (yalnızca ADMIN): istek AKTIF olur ve aynı dilimdeki diğer bekleyen istekler reddedilir.
     * Saat dolduysa (maç ya da onaylı başka randevu) onaylanmaz; DB'de ux_venue_reservations_slot ve SL011 son sözü söyler.
     */
    public VenueReservation onayla(Long id, String yoneticiAdi) {
        VenueReservation r = bekleyenIstek(id);
        if (!ileride(r.getReservationDate(), r.getStartTime())) {
            throw new BusinessRuleException(GECMIS_ISTEK_MESAJ);
        }
        Long sahaId = r.getVenue().getId();
        Optional<String> mac = randevuRepository.dilimdekiMac(sahaId, r.getReservationDate(), r.getStartTime());
        if (mac.isPresent()) {
            throw new BusinessRuleException("Saha bu saatte dolu: " + mac.get() + " maçı var.");
        }
        if (randevuRepository.aktifRandevuVar(sahaId, r.getReservationDate(), r.getStartTime())) {
            throw new BusinessRuleException(DbErrorTranslator.RANDEVU_DOLU_MESAJ);
        }
        User yonetici = kullanici(yoneticiAdi);
        LocalDateTime simdi = LocalDateTime.now(clock);
        r.setStatus(VenueReservation.AKTIF);
        r.setReviewedAt(simdi);
        r.setReviewedBy(yonetici);
        try {
            randevuRepository.saveAndFlush(r);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
        randevuRepository.digerIstekleriReddet(sahaId, r.getReservationDate(), r.getStartTime(), r.getId(),
                BASKA_ISTEGE_VERILDI, simdi, yonetici.getId());
        return r;
    }

    /** Ret (yalnızca ADMIN), gerekçe isteğe bağlı. */
    public VenueReservation reddet(Long id, String yoneticiAdi, String gerekce) {
        VenueReservation r = bekleyenIstek(id);
        String not = gerekce == null || gerekce.isBlank() ? null : gerekce.trim().replaceAll("\\s+", " ");
        if (not != null && not.length() > 200) {
            throw new BusinessRuleException(GEREKCE_MESAJ);
        }
        r.setStatus(VenueReservation.REDDEDILDI);
        r.setReviewNote(not);
        r.setReviewedAt(LocalDateTime.now(clock));
        r.setReviewedBy(kullanici(yoneticiAdi));
        return randevuRepository.saveAndFlush(r);
    }

    private VenueReservation bekleyenIstek(Long id) {
        VenueReservation r = randevuRepository.kilitliBul(id)
                .orElseThrow(() -> new BusinessRuleException("Randevu bulunamadı: " + id));
        if (!VenueReservation.BEKLEMEDE.equals(r.getStatus())) {
            throw new BusinessRuleException(BEKLEMIYOR_MESAJ);
        }
        return r;
    }

    private User kullanici(String kullaniciAdi) {
        return userRepository.adIleBul(kullaniciAdi)
                .orElseThrow(() -> new BusinessRuleException("Kullanıcı bulunamadı: " + kullaniciAdi));
    }
}
