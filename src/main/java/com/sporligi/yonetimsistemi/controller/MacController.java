package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.FiksturSatiri;
import com.sporligi.yonetimsistemi.dto.IstatistikFormSatiri;
import com.sporligi.yonetimsistemi.dto.KadroSatiri;
import com.sporligi.yonetimsistemi.dto.MacTakimOzeti;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.PlayerMatchStatRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.MatchResultService;
import com.sporligi.yonetimsistemi.service.MatchResultService.IstatistikGirdisi;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Maç detayı ve sonuç + oyuncu istatistiği girişi/düzeltmesi. Kurallar MatchResultService'te.
 * Yetki kontrolü 20. adımda (ADMIN ve REFEREE).
 *
 * Form alanları: ev, dep (skor); oynadi (işaretli oyuncu id'leri); gol_{id}, asist_{id}, puan_{id}.
 * Yalnızca "oynadı" işaretli oyuncuların satırları kaydedilir.
 */
@Controller
public class MacController {

    private final MatchResultService matchResultService;
    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final PlayerMatchStatRepository playerMatchStatRepository;

    public MacController(MatchResultService matchResultService, MatchRepository matchRepository,
                         TournamentRepository tournamentRepository,
                         PlayerMatchStatRepository playerMatchStatRepository) {
        this.matchResultService = matchResultService;
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.playerMatchStatRepository = playerMatchStatRepository;
    }

    @GetMapping("/mac/{id}")
    public String detay(@PathVariable Long id, Model model) {
        FiksturSatiri mac = mac(id);
        Tournament t = turnuva(id);
        model.addAttribute("mac", mac);
        model.addAttribute("turnuva", t);
        model.addAttribute("sonucEngeli", sonucEngeli(mac));
        model.addAttribute("birim", birim(t));
        Map<Long, MacTakimOzeti> ozetler = playerMatchStatRepository.takimOzetleri(id).stream()
                .collect(Collectors.toMap(MacTakimOzeti::getTeamId, Function.identity()));
        model.addAttribute("evOzeti", ozetler.get(mac.getHomeTeamId()));
        model.addAttribute("depOzeti", ozetler.get(mac.getAwayTeamId()));
        model.addAttribute("macinOyuncusu", playerMatchStatRepository.macinOyuncusu(id)
                .filter(o -> o.getAdlar() != null).orElse(null));
        return "mac/detay";
    }

    /** Sonuç formu: PLANLANDI maçta giriş, OYNANDI maçta düzeltme (mevcut skor ve istatistikler dolu gelir). */
    @GetMapping("/mac/{id}/sonuc")
    public String sonucFormu(@PathVariable Long id, Model model, RedirectAttributes redirect) {
        FiksturSatiri mac = mac(id);
        if (!duzeltme(mac)) {
            String engel = sonucEngeli(mac);
            if (engel != null) {
                redirect.addFlashAttribute("hata", engel);
                return "redirect:/mac/" + id;
            }
        }
        List<IstatistikFormSatiri> satirlar = new ArrayList<>();
        for (KadroSatiri k : matchResultService.kadro(id)) {
            boolean oynadi = Boolean.TRUE.equals(k.getOynadi());
            satirlar.add(new IstatistikFormSatiri(k.getPlayerId(), k.getTeamId(), k.getAd(), k.getJerseyNumber(), oynadi,
                    oynadi ? String.valueOf(k.getGoals()) : "0",
                    oynadi ? String.valueOf(k.getAssists()) : "0",
                    oynadi && k.getRating() != null ? k.getRating().stripTrailingZeros().toPlainString() : ""));
        }
        return formuGoster(mac, turnuva(id), metin(mac.getHomeScore()), metin(mac.getAwayScore()), satirlar, null, model);
    }

    @PostMapping("/mac/{id}/sonuc")
    public String sonucKaydet(@PathVariable Long id,
                              @RequestParam(required = false) String ev,
                              @RequestParam(required = false) String dep,
                              @RequestParam(name = "oynadi", required = false) List<Long> oynadi,
                              @RequestParam Map<String, String> form,
                              Model model, RedirectAttributes redirect) {
        FiksturSatiri mac = mac(id);
        boolean duzeltme = duzeltme(mac);
        Set<Long> oynayanlar = oynadi == null ? Set.of() : new HashSet<>(oynadi);

        // Girilen değerler (hata olursa aynen geri gösterilir)
        List<IstatistikFormSatiri> satirlar = new ArrayList<>();
        for (KadroSatiri k : matchResultService.kadro(id)) {
            Long pid = k.getPlayerId();
            satirlar.add(new IstatistikFormSatiri(pid, k.getTeamId(), k.getAd(), k.getJerseyNumber(),
                    oynayanlar.contains(pid), deger(form, "gol_" + pid), deger(form, "asist_" + pid),
                    deger(form, "puan_" + pid)));
        }

        try {
            Integer evSkor = tamSayi(ev, "Ev sahibi skoru");
            Integer depSkor = tamSayi(dep, "Deplasman skoru");
            List<IstatistikGirdisi> girdiler = new ArrayList<>();
            for (IstatistikFormSatiri s : satirlar) {
                if (s.isOynadi()) {
                    girdiler.add(new IstatistikGirdisi(s.getOyuncuId(),
                            tamSayi(s.getGol(), s.getAd() + " gol/sayı"),
                            tamSayi(s.getAsist(), s.getAd() + " asist"),
                            ondalik(s.getPuan(), s.getAd() + " puan")));
                }
            }
            if (duzeltme) {
                matchResultService.sonucDuzelt(id, evSkor, depSkor, girdiler);
            } else {
                matchResultService.sonucGir(id, evSkor, depSkor, girdiler);
            }
            redirect.addFlashAttribute("basari", (duzeltme ? "Sonuç düzeltildi: " : "Sonuç kaydedildi: ")
                    + mac.getHomeTeam() + " " + evSkor + " – " + depSkor + " " + mac.getAwayTeam()
                    + " (" + girdiler.size() + " oyuncu istatistiği).");
            return "redirect:/mac/" + id;
        } catch (BusinessRuleException e) {
            return formuGoster(mac, turnuva(id), ev, dep, satirlar, e.getMessage(), model);
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    private String formuGoster(FiksturSatiri mac, Tournament t, String ev, String dep,
                               List<IstatistikFormSatiri> satirlar, String formHatasi, Model model) {
        model.addAttribute("mac", mac);
        model.addAttribute("turnuva", t);
        model.addAttribute("duzeltme", duzeltme(mac));
        model.addAttribute("ev", ev);
        model.addAttribute("dep", dep);
        model.addAttribute("birim", birim(t));
        model.addAttribute("toplamKurali", MatchResultService.toplamKuraliVar(t.getSportType()));
        model.addAttribute("evSatirlari", satirlar.stream().filter(s -> s.getTakimId().equals(mac.getHomeTeamId())).toList());
        model.addAttribute("depSatirlari", satirlar.stream().filter(s -> s.getTakimId().equals(mac.getAwayTeamId())).toList());
        model.addAttribute("formHatasi", formHatasi);
        return "mac/sonuc";
    }

    /** Futbolda "Gol", basketbol ve voleybolda "Sayı". */
    private static String birim(Tournament t) {
        return "FUTBOL".equals(t.getSportType()) ? "Gol" : "Sayı";
    }

    private static String deger(Map<String, String> form, String ad) {
        String v = form.get(ad);
        return v == null ? "" : v.trim();
    }

    private static String metin(Integer sayi) {
        return sayi == null ? "" : String.valueOf(sayi);
    }

    /** Boş → null; sayı değilse Türkçe hata. */
    private static Integer tamSayi(String deger, String alan) {
        if (deger == null || deger.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(deger.trim());
        } catch (NumberFormatException e) {
            throw new BusinessRuleException(alan + ": \"" + deger + "\" geçerli bir tam sayı değil.");
        }
    }

    /** Boş → null; "6,5" ve "6.5" kabul edilir. */
    private static BigDecimal ondalik(String deger, String alan) {
        if (deger == null || deger.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(deger.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new BusinessRuleException(alan + ": \"" + deger + "\" geçerli bir sayı değil.");
        }
    }

    private static boolean duzeltme(FiksturSatiri mac) {
        return MatchStatus.OYNANDI.name().equals(mac.getStatus());
    }

    /** PLANLANDI maç için sonuç girilememe nedeni (tarih gelmemişse); diğer durumlarda null. */
    private String sonucEngeli(FiksturSatiri mac) {
        if (!MatchStatus.PLANLANDI.name().equals(mac.getStatus())) {
            return duzeltme(mac) ? null : "Sonuç yalnızca planlanmış maça girilebilir.";
        }
        return MatchResultService.sonucGirisEngeli(MatchStatus.PLANLANDI, mac.getMatchDate(),
                matchResultService.bugun()).orElse(null);
    }

    private FiksturSatiri mac(Long id) {
        Long tid = matchRepository.turnuvaIdBul(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Maç bulunamadı: " + id));
        List<FiksturSatiri> satir = matchRepository.fiksturListesi(tid, null, null, id);
        if (satir.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Maç bulunamadı: " + id);
        }
        return satir.get(0);
    }

    private Tournament turnuva(Long macId) {
        Long tid = matchRepository.turnuvaIdBul(macId).orElseThrow();
        return tournamentRepository.findById(tid).orElseThrow();
    }
}
