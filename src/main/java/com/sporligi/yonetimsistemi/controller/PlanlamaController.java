package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.FiksturSatiri;
import com.sporligi.yonetimsistemi.entity.Match;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.repository.VenueRepository;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.MatchService;
import com.sporligi.yonetimsistemi.service.PlanlamaService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Fikstür planlama: tek maça saha/tarih/saat atama, iptal ve toplu otomatik planlama.
 * Kurallar MatchService ve PlanlamaService'te; buradaki iş form ve mesaj. Yetki kontrolü 20. adımda (ADMIN).
 */
@Controller
public class PlanlamaController {

    static final DateTimeFormatter TARIH = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final DateTimeFormatter SAAT = DateTimeFormatter.ofPattern("HH:mm");

    /** Form sırası Pazartesi–Pazar; etiketler Türkçe. */
    static final Map<DayOfWeek, String> GUN_ADLARI = new LinkedHashMap<>();
    static {
        String[] adlar = {"Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar"};
        for (DayOfWeek g : DayOfWeek.values()) {
            GUN_ADLARI.put(g, adlar[g.ordinal()]);
        }
    }

    private final MatchService matchService;
    private final PlanlamaService planlamaService;
    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final VenueRepository venueRepository;

    public PlanlamaController(MatchService matchService, PlanlamaService planlamaService,
                              MatchRepository matchRepository, TournamentRepository tournamentRepository,
                              VenueRepository venueRepository) {
        this.matchService = matchService;
        this.planlamaService = planlamaService;
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.venueRepository = venueRepository;
    }

    // ------------------------------------------------------------------ tek maç

    /**
     * Planlama formu. sahaId ve tarih verilmişse ("Dolu saatleri göster") sahanın o günkü dolu saatleri
     * ve turnuvanın o günkü maçları da gösterilir. Değer verilmemişse maçın mevcut değerleri gelir.
     */
    @GetMapping("/turnuva/{tid}/fikstur/mac/{macId}/planla")
    public String planlaFormu(@PathVariable Long tid, @PathVariable Long macId,
                              @RequestParam(required = false) Long sahaId,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tarih,
                              @RequestParam(required = false) @DateTimeFormat(pattern = "HH:mm") LocalTime saat,
                              Model model, RedirectAttributes redirect) {
        Tournament t = turnuva(tid);
        FiksturSatiri mac = mac(tid, macId);
        if (MatchStatus.OYNANDI.name().equals(mac.getStatus())) {
            redirect.addFlashAttribute("hata", "Oynanmış maçın tarihi, saati, sahası ve takımları değiştirilemez.");
            return fiksturAdresi(tid, mac);
        }
        boolean ilkAcilis = sahaId == null && tarih == null && saat == null;
        if (ilkAcilis) {
            sahaId = mac.getVenueId();
            tarih = mac.getMatchDate();
            saat = mac.getMatchTime();
        }
        return formuGoster(t, mac, sahaId, tarih, saat, !ilkAcilis, null, model);
    }

    @PostMapping("/turnuva/{tid}/fikstur/mac/{macId}/planla")
    public String planla(@PathVariable Long tid, @PathVariable Long macId,
                         @RequestParam(required = false) Long sahaId,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tarih,
                         @RequestParam(required = false) @DateTimeFormat(pattern = "HH:mm") LocalTime saat,
                         Model model, RedirectAttributes redirect) {
        Tournament t = turnuva(tid);
        FiksturSatiri mac = mac(tid, macId);
        try {
            Match m = matchService.planla(macId, sahaId, tarih, saat);
            redirect.addFlashAttribute("basari", "Maç planlandı: " + mac.getHomeTeam() + " – " + mac.getAwayTeam()
                    + ", " + m.getMatchDate().format(TARIH) + " " + m.getMatchTime().format(SAAT)
                    + ", " + m.getVenue().getName() + ".");
            return fiksturAdresi(tid, mac);
        } catch (BusinessRuleException e) {
            // Girilen değerler korunur; dolu saatler hatayı anlamaya yardım eder
            return formuGoster(t, mac, sahaId, tarih, saat, true, e.getMessage(), model);
        }
    }

    @PostMapping("/turnuva/{tid}/fikstur/mac/{macId}/iptal")
    public String iptal(@PathVariable Long tid, @PathVariable Long macId, RedirectAttributes redirect) {
        turnuva(tid);
        FiksturSatiri mac = mac(tid, macId);
        try {
            matchService.durumDegistir(macId, MatchStatus.IPTAL);
            redirect.addFlashAttribute("basari", "Maç iptal edildi: " + mac.getHomeTeam() + " – " + mac.getAwayTeam()
                    + ". İptal edilen maç yeniden planlanabilir.");
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
        }
        return fiksturAdresi(tid, mac);
    }

    private String formuGoster(Tournament t, FiksturSatiri mac, Long sahaId, LocalDate tarih, LocalTime saat,
                               boolean doluGoster, String formHatasi, Model model) {
        List<Venue> sahalar = venueRepository.uygunSahalar(t.getSportType());
        model.addAttribute("turnuva", t);
        model.addAttribute("mac", mac);
        model.addAttribute("sahalar", sahalar);
        model.addAttribute("sahaId", sahaId);
        model.addAttribute("tarih", tarih);
        model.addAttribute("saat", saat == null ? null : saat.format(SAAT));
        model.addAttribute("formHatasi", formHatasi);
        if (doluGoster && tarih != null) {
            model.addAttribute("gununMaclari", venueRepository.gununMaclari(t.getId(), tarih));
            if (sahaId != null) {
                model.addAttribute("doluSaatler", venueRepository.doluSaatler(sahaId, tarih));
                model.addAttribute("seciliSahaAdi", sahalar.stream().filter(v -> v.getId().equals(sahaId))
                        .map(Venue::getName).findFirst().orElse("Seçilen saha"));
            }
        }
        return "turnuva/planla";
    }

    // ------------------------------------------------------------------ otomatik

    @GetMapping("/turnuva/{id}/fikstur/otomatik")
    public String otomatikFormu(@PathVariable Long id, Model model) {
        Tournament t = turnuva(id);
        LocalDate bugun = LocalDate.now();
        LocalDate baslangic = t.getStartDate() != null && t.getStartDate().isAfter(bugun) ? t.getStartDate() : bugun;
        List<Venue> sahalar = venueRepository.uygunSahalar(t.getSportType());
        return otomatikGoster(t, baslangic, EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), "14:00, 16:00",
                sahalar.stream().map(Venue::getId).toList(), null, null, model);
    }

    /** Önizleme: hiçbir şey kaydedilmez; atamalar gizli alanlarla kaydet formuna taşınır. */
    @PostMapping("/turnuva/{id}/fikstur/otomatik")
    public String onizle(@PathVariable Long id,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate baslangic,
                         @RequestParam(name = "gun", required = false) List<DayOfWeek> gunler,
                         @RequestParam(required = false) String saatler,
                         @RequestParam(name = "saha", required = false) List<Long> sahalar,
                         Model model) {
        Tournament t = turnuva(id);
        Set<DayOfWeek> gunSet = gunler == null || gunler.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(gunler);
        List<Long> sahaListe = sahalar == null ? List.of() : sahalar;
        try {
            PlanlamaService.Onizleme o = planlamaService.onizle(id,
                    new PlanlamaService.Istek(baslangic, gunSet, saatler, sahaListe));
            return otomatikGoster(t, baslangic, gunSet, saatler, sahaListe, o, null, model);
        } catch (BusinessRuleException e) {
            return otomatikGoster(t, baslangic, gunSet, saatler, sahaListe, null, e.getMessage(), model);
        }
    }

    @PostMapping("/turnuva/{id}/fikstur/otomatik/kaydet")
    public String otomatikKaydet(@PathVariable Long id,
                                 @RequestParam(name = "atama", required = false) List<String> atamalar,
                                 RedirectAttributes redirect) {
        turnuva(id);
        try {
            PlanlamaService.KayitSonucu s = planlamaService.kaydet(id, atamalar);
            redirect.addFlashAttribute("basari", s.macSayisi() + " maç planlandı ("
                    + s.ilkTarih().format(TARIH) + " – " + s.sonTarih().format(TARIH) + ").");
            return "redirect:/turnuva/" + id + "/fikstur";
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
            return "redirect:/turnuva/" + id + "/fikstur/otomatik";
        }
    }

    private String otomatikGoster(Tournament t, LocalDate baslangic, Set<DayOfWeek> gunler, String saatler,
                                  List<Long> seciliSahalar, PlanlamaService.Onizleme onizleme, String formHatasi,
                                  Model model) {
        model.addAttribute("turnuva", t);
        model.addAttribute("ozet", matchRepository.planlamaOzeti(t.getId()));
        model.addAttribute("sahalar", venueRepository.uygunSahalar(t.getSportType()));
        model.addAttribute("gunAdlari", GUN_ADLARI);
        model.addAttribute("baslangic", baslangic);
        model.addAttribute("gunler", gunler);
        model.addAttribute("saatler", saatler);
        model.addAttribute("seciliSahalar", seciliSahalar);
        model.addAttribute("formHatasi", formHatasi);
        model.addAttribute("onizleme", onizleme);
        if (onizleme != null) {
            // Önizleme tablosu tur tur
            model.addAttribute("onizlemeTurlari", onizleme.atamalar().stream()
                    .collect(Collectors.groupingBy(PlanlamaService.AtamaSatiri::tur, java.util.TreeMap::new, Collectors.toList())));
        }
        return "turnuva/otomatik-planla";
    }

    // ------------------------------------------------------------------ yardımcılar

    private Tournament turnuva(Long id) {
        return tournamentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id));
    }

    /** Maç bu turnuvaya ait olmalı; değilse 404 (başka turnuvanın maçı adres değiştirilerek açılamaz). */
    private FiksturSatiri mac(Long tid, Long macId) {
        List<FiksturSatiri> satir = matchRepository.fiksturListesi(tid, null, null, macId);
        if (satir.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Maç bulunamadı: " + macId);
        }
        return satir.get(0);
    }

    private static String fiksturAdresi(Long tid, FiksturSatiri mac) {
        return "redirect:/turnuva/" + tid + "/fikstur?tur=" + mac.getRoundNo() + "#mac-" + mac.getId();
    }
}
