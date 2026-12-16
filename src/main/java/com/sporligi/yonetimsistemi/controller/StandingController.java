package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.TakimFormSatiri;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.IstatistikService;
import com.sporligi.yonetimsistemi.service.StandingService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Puan tablosu ekranı: ana sayfa varsayılan turnuvayı, /turnuva/{id}/puan-durumu seçileni gösterir.
 * Üstte hero (turnuva adı ve seçimi), altında "Sıradaki maç" ve "Son sonuçlar" kartları, ardından
 * son 5 maç form rozetli puan tablosu. Bütün veriler native SQL'den gelir.
 */
@Controller
public class StandingController {

    /** static/img/stadyum.jpg varsa hero onu arka plan olarak kullanır; yoksa CSS saha deseni görünür. */
    private static final boolean STADYUM_GORSELI = new ClassPathResource("static/img/stadyum.jpg").exists();

    private final StandingService standingService;
    private final IstatistikService istatistikService;
    private final TournamentRepository tournamentRepository;
    private final Clock clock;

    public StandingController(StandingService standingService, IstatistikService istatistikService,
                              TournamentRepository tournamentRepository, Clock clock) {
        this.standingService = standingService;
        this.istatistikService = istatistikService;
        this.tournamentRepository = tournamentRepository;
        this.clock = clock;
    }

    @GetMapping("/")
    public String anaSayfa(Model model) {
        Tournament turnuva = standingService.varsayilanTurnuva(LocalDate.now(clock)).orElse(null);
        return goster(turnuva, model);
    }

    @GetMapping("/turnuva/{id}/puan-durumu")
    public String puanDurumu(@PathVariable Long id, Model model) {
        Tournament turnuva = tournamentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id));
        return goster(turnuva, model);
    }

    private String goster(Tournament turnuva, Model model) {
        model.addAttribute("turnuvalar", tournamentRepository.findAllByOrderByStartDateDescIdDesc());
        model.addAttribute("seciliTurnuva", turnuva);
        model.addAttribute("stadyumGorseli", STADYUM_GORSELI);
        if (turnuva == null) {
            model.addAttribute("standings", List.of());
            model.addAttribute("formlar", Map.of());
            model.addAttribute("sonSonuclar", List.of());
            return "index";
        }
        Long id = turnuva.getId();
        model.addAttribute("standings", standingService.puanDurumu(id));
        model.addAttribute("formlar", istatistikService.formlar(id).stream()
                .collect(Collectors.toMap(TakimFormSatiri::getTeamId, Function.identity())));
        model.addAttribute("siradakiMac", standingService.siradakiMac(id, LocalDate.now(clock)).orElse(null));
        model.addAttribute("sonSonuclar", standingService.sonSonuclar(id));
        return "index";
    }
}
