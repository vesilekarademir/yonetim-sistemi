package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.TurnuvaForm;
import com.sporligi.yonetimsistemi.dto.TurnuvaOzeti;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.FixtureService;
import com.sporligi.yonetimsistemi.service.RegistrationService;
import com.sporligi.yonetimsistemi.service.TournamentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;

/**
 * Turnuva ekranları: liste, oluşturma, detay, düzenleme, silme.
 * Yetki kontrolü 20. adımda eklenecek (oluştur/düzenle/sil yalnızca ADMIN).
 */
@Controller
@RequestMapping("/turnuvalar")
public class TournamentController {

    private static final String FORM = "turnuva/form";

    private final TournamentService tournamentService;
    private final RegistrationService registrationService;
    private final FixtureService fixtureService;

    public TournamentController(TournamentService tournamentService, RegistrationService registrationService,
                                FixtureService fixtureService) {
        this.tournamentService = tournamentService;
        this.registrationService = registrationService;
        this.fixtureService = fixtureService;
    }

    @GetMapping
    public String liste(Model model) {
        model.addAttribute("turnuvalar", tournamentService.liste(LocalDate.now()));
        return "turnuva/liste";
    }

    // ------------------------------------------------------------------ oluşturma

    @GetMapping("/yeni")
    public String yeniForm(Model model) {
        model.addAttribute("form", new TurnuvaForm());
        return formGoster(model, null, false);
    }

    @PostMapping("/yeni")
    public String olustur(@Valid @ModelAttribute("form") TurnuvaForm form, BindingResult sonuc,
                          Model model, RedirectAttributes redirect) {
        if (sonuc.hasErrors()) {
            return formGoster(model, null, false);
        }
        try {
            Tournament t = tournamentService.olustur(form);
            redirect.addFlashAttribute("basari", "Turnuva oluşturuldu: " + t.getName());
            return "redirect:/turnuvalar/" + t.getId();
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return formGoster(model, null, false);
        }
    }

    // ------------------------------------------------------------------ detay

    /** durum: başvuru filtresi (BEKLEMEDE | ONAYLANDI | REDDEDILDI); yoksa veya tanınmıyorsa "Tümü". */
    @GetMapping("/{id}")
    public String detay(@PathVariable Long id, @RequestParam(required = false) String durum, Model model) {
        LocalDate bugun = LocalDate.now();
        TurnuvaOzeti ozet = tournamentService.ozet(id, bugun).orElseThrow(() -> bulunamadi(id));
        RegistrationStatus filtre = BasvuruController.durumFiltresi(durum);
        model.addAttribute("t", ozet);
        model.addAttribute("silmeEngeli", tournamentService.silmeEngeli(id).orElse(null));
        model.addAttribute("filtre", filtre == null ? "" : filtre.name());
        model.addAttribute("basvurular", registrationService.liste(id, filtre));
        model.addAttribute("basvuruOzeti", registrationService.ozet(id));
        model.addAttribute("basvurabilecekTakimlar", registrationService.basvurabilecekTakimlar(id));
        model.addAttribute("basvuruKapali", registrationService.basvuruKapaliNedeni(id, bugun).orElse(null));
        model.addAttribute("kararKapali", registrationService.kararKapaliNedeni(id).orElse(null));
        model.addAttribute("fd", fixtureService.durum(id));
        return "turnuva/detay";
    }

    // ------------------------------------------------------------------ düzenleme

    @GetMapping("/{id}/duzenle")
    public String duzenleForm(@PathVariable Long id, Model model) {
        Tournament t = tournamentService.bul(id).orElseThrow(() -> bulunamadi(id));
        model.addAttribute("form", TurnuvaForm.from(t));
        return formGoster(model, id, tournamentService.sporTuruKilitli(id));
    }

    @PostMapping("/{id}/duzenle")
    public String guncelle(@PathVariable Long id, @Valid @ModelAttribute("form") TurnuvaForm form,
                           BindingResult sonuc, Model model, RedirectAttributes redirect) {
        tournamentService.bul(id).orElseThrow(() -> bulunamadi(id));
        boolean kilitli = tournamentService.sporTuruKilitli(id);
        if (sonuc.hasErrors()) {
            return formGoster(model, id, kilitli);
        }
        try {
            Tournament t = tournamentService.guncelle(id, form);
            redirect.addFlashAttribute("basari", "Turnuva güncellendi: " + t.getName());
            return "redirect:/turnuvalar/" + id;
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return formGoster(model, id, kilitli);
        }
    }

    // ------------------------------------------------------------------ silme

    @PostMapping("/{id}/sil")
    public String sil(@PathVariable Long id, RedirectAttributes redirect) {
        Tournament t = tournamentService.bul(id).orElseThrow(() -> bulunamadi(id));
        try {
            tournamentService.sil(id);
            redirect.addFlashAttribute("basari", "Turnuva silindi: " + t.getName());
            return "redirect:/turnuvalar";
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
            return "redirect:/turnuvalar/" + id;
        }
    }

    // ------------------------------------------------------------------ yardımcılar

    /** turnuvaId null ise oluşturma, değilse düzenleme formu. */
    private String formGoster(Model model, Long turnuvaId, boolean sporKilitli) {
        model.addAttribute("turnuvaId", turnuvaId);
        model.addAttribute("sporKilitli", sporKilitli);
        return FORM;
    }

    private static ResponseStatusException bulunamadi(Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id);
    }
}
