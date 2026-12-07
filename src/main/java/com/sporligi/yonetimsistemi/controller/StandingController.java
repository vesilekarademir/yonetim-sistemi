package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.StandingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

/** Puan tablosu ekranı: ana sayfa varsayılan turnuvayı, /turnuva/{id}/puan-durumu seçileni gösterir. */
@Controller
public class StandingController {

    private final StandingService standingService;
    private final TournamentRepository tournamentRepository;

    public StandingController(StandingService standingService, TournamentRepository tournamentRepository) {
        this.standingService = standingService;
        this.tournamentRepository = tournamentRepository;
    }

    @GetMapping("/")
    public String anaSayfa(Model model) {
        Tournament turnuva = standingService.varsayilanTurnuva(LocalDate.now()).orElse(null);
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
        model.addAttribute("standings", turnuva == null ? java.util.List.of() : standingService.puanDurumu(turnuva.getId()));
        return "index";
    }
}
