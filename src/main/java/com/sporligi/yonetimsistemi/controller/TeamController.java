package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.repository.TeamRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class TeamController {

    private final TeamRepository teamRepository;

    public TeamController(TeamRepository teamRepository) {
        this.teamRepository = teamRepository;
    }

    // Takım ekleme formunu açan GET isteği
    @GetMapping("/takim-ekle")
    public String showAddTeamForm(Model model) {
        model.addAttribute("team", new Team());
        return "add-team";
    }

    // Formdan gelen takımı kaydeden POST isteği.
    // Not: Aynı adlı takım uq_teams_name nedeniyle şimdilik 500 sayfasına düşer; form içi mesaj 14. adımda.
    @PostMapping("/takim-ekle")
    public String saveTeam(@ModelAttribute("team") Team team, RedirectAttributes redirectAttributes) {
        Team kayitli = teamRepository.save(team);
        redirectAttributes.addFlashAttribute("basari", "Takım eklendi: " + kayitli.getName()
                + ". Puan tablosunda görünmesi için turnuvaya başvurusunun onaylanması gerekir.");
        return "redirect:/";
    }
}