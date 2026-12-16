package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.OneCikanMac;
import com.sporligi.yonetimsistemi.dto.TakimFormSatiri;
import com.sporligi.yonetimsistemi.dto.TakimSeriSatiri;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.IstatistikService;
import com.sporligi.yonetimsistemi.service.StandingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * İstatistik sayfası: /istatistikler varsayılan turnuvaya yönlendirir, /turnuva/{id}/istatistikler
 * seçilen turnuvanın takım tablosunu, formları, serileri, özetini ve isteğe bağlı karşılaştırmayı gösterir.
 */
@Controller
public class IstatistikController {

    private final IstatistikService istatistikService;
    private final StandingService standingService;
    private final TournamentRepository tournamentRepository;
    private final Clock clock;

    public IstatistikController(IstatistikService istatistikService, StandingService standingService,
                                TournamentRepository tournamentRepository, Clock clock) {
        this.istatistikService = istatistikService;
        this.standingService = standingService;
        this.tournamentRepository = tournamentRepository;
        this.clock = clock;
    }

    /** Navbar bağlantısı: varsayılan turnuvanın (puan tablosundakiyle aynı kural) istatistikleri. */
    @GetMapping("/istatistikler")
    public String varsayilan(Model model) {
        Tournament t = standingService.varsayilanTurnuva(LocalDate.now(clock)).orElse(null);
        if (t != null) {
            return "redirect:/turnuva/" + t.getId() + "/istatistikler";
        }
        model.addAttribute("turnuvalar", tournamentRepository.findAllByOrderByStartDateDescIdDesc());
        model.addAttribute("seciliTurnuva", null);
        return "istatistik/sayfa";
    }

    @GetMapping("/turnuva/{id}/istatistikler")
    public String istatistikler(@PathVariable Long id,
                                @RequestParam(required = false) Long takim1,
                                @RequestParam(required = false) Long takim2,
                                Model model) {
        Tournament t = tournamentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id));

        model.addAttribute("turnuvalar", tournamentRepository.findAllByOrderByStartDateDescIdDesc());
        model.addAttribute("seciliTurnuva", t);
        model.addAttribute("birim", birim(t.getSportType()));
        model.addAttribute("futbol", "FUTBOL".equals(t.getSportType()));

        model.addAttribute("takimlar", istatistikService.takimIstatistikleri(id));
        // Form ve seriler ayrı sorgulardan gelir; takım id'sine göre aynı satırda gösterilir (toplama yok)
        List<TakimSeriSatiri> seriler = istatistikService.seriler(id);
        Map<Long, TakimFormSatiri> formlar = istatistikService.formlar(id).stream()
                .collect(Collectors.toMap(TakimFormSatiri::getTeamId, Function.identity()));
        model.addAttribute("seriler", seriler);
        model.addAttribute("formlar", formlar);

        model.addAttribute("ozet", istatistikService.turnuvaOzeti(id));
        model.addAttribute("krallar", istatistikService.krallar(id));
        model.addAttribute("kralMinMac", IstatistikService.KRAL_MIN_MAC);
        List<OneCikanMac> oneCikan = istatistikService.oneCikanMaclar(id);
        model.addAttribute("enFarkli", oneCikan.stream().filter(m -> "FARK".equals(m.getTur())).toList());
        model.addAttribute("enGollu", oneCikan.stream().filter(m -> "GOL".equals(m.getTur())).toList());

        model.addAttribute("takim1", takim1);
        model.addAttribute("takim2", takim2);
        if (takim1 != null && takim2 != null) {
            try {
                model.addAttribute("karsilasma", istatistikService.karsilastir(id, takim1, takim2));
                model.addAttribute("takim1Adi", ad(seriler, takim1));
                model.addAttribute("takim2Adi", ad(seriler, takim2));
            } catch (BusinessRuleException e) {
                model.addAttribute("karsilasmaHatasi", e.getMessage());
            }
        }
        return "istatistik/sayfa";
    }

    private static String ad(List<TakimSeriSatiri> takimlar, Long id) {
        return takimlar.stream().filter(s -> s.getTeamId().equals(id)).map(TakimSeriSatiri::getTeamName)
                .findFirst().orElse("");
    }

    /** Skor biriminin etiketi: futbolda gol, basketbolda sayı, voleybolda set. */
    static String birim(String spor) {
        return switch (spor) {
            case "BASKETBOL" -> "Sayı";
            case "VOLEYBOL" -> "Set";
            default -> "Gol";
        };
    }
}
