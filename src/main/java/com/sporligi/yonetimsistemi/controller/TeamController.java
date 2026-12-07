package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import com.sporligi.yonetimsistemi.service.StandingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class TeamController {

    private final TeamRepository teamRepository;
    private final StandingService standingService;

    public TeamController(TeamRepository teamRepository, StandingService standingService) {
        this.teamRepository = teamRepository;
        this.standingService = standingService;
    }

    // Ana sayfa: Puan tablosunu dinamik hesaplayarak getirir
    @GetMapping("/")
    public String index(Model model) {
        model.addAttribute("standings", standingService.calculateStandings());
        return "index";
    }

    // Takım ekleme formunu açan GET isteği
    @GetMapping("/takim-ekle")
    public String showAddTeamForm(Model model) {
        model.addAttribute("team", new Team());
        return "add-team";
    }

    // Formdan gelen takımı kaydeden POST isteği
    @PostMapping("/takim-ekle")
    public String saveTeam(@ModelAttribute("team") Team team) {
        teamRepository.save(team);
        return "redirect:/";
    }
}