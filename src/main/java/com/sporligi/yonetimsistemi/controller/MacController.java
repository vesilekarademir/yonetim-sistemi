package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.FiksturSatiri;
import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.MatchResultService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Maç detayı ve sonuç girişi/düzeltmesi. Kurallar MatchResultService'te.
 * Yetki kontrolü 20. adımda (ADMIN ve REFEREE).
 */
@Controller
public class MacController {

    private final MatchResultService matchResultService;
    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;

    public MacController(MatchResultService matchResultService, MatchRepository matchRepository,
                         TournamentRepository tournamentRepository) {
        this.matchResultService = matchResultService;
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
    }

    @GetMapping("/mac/{id}")
    public String detay(@PathVariable Long id, Model model) {
        FiksturSatiri mac = mac(id);
        model.addAttribute("mac", mac);
        model.addAttribute("turnuva", turnuva(id));
        model.addAttribute("sonucEngeli", sonucEngeli(mac));
        return "mac/detay";
    }

    /** Sonuç formu: PLANLANDI maçta giriş, OYNANDI maçta düzeltme (mevcut skor dolu gelir). */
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
        return formuGoster(mac, turnuva(id), mac.getHomeScore(), mac.getAwayScore(), null, model);
    }

    @PostMapping("/mac/{id}/sonuc")
    public String sonucKaydet(@PathVariable Long id,
                              @RequestParam(required = false) Integer ev,
                              @RequestParam(required = false) Integer dep,
                              Model model, RedirectAttributes redirect) {
        FiksturSatiri mac = mac(id);
        boolean duzeltme = duzeltme(mac);
        try {
            if (duzeltme) {
                matchResultService.sonucDuzelt(id, ev, dep);
            } else {
                matchResultService.sonucGir(id, ev, dep);
            }
        } catch (BusinessRuleException e) {
            return formuGoster(mac, turnuva(id), ev, dep, e.getMessage(), model);
        }
        redirect.addFlashAttribute("basari", (duzeltme ? "Sonuç düzeltildi: " : "Sonuç kaydedildi: ")
                + mac.getHomeTeam() + " " + ev + " – " + dep + " " + mac.getAwayTeam() + ".");
        return "redirect:/mac/" + id;
    }

    // ------------------------------------------------------------------ yardımcılar

    private String formuGoster(FiksturSatiri mac, Tournament t, Integer ev, Integer dep, String formHatasi, Model model) {
        model.addAttribute("mac", mac);
        model.addAttribute("turnuva", t);
        model.addAttribute("duzeltme", duzeltme(mac));
        model.addAttribute("ev", ev);
        model.addAttribute("dep", dep);
        model.addAttribute("formHatasi", formHatasi);
        return "mac/sonuc";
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
