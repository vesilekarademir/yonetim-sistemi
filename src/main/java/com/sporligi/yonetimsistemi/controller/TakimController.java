package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.TakimForm;
import com.sporligi.yonetimsistemi.entity.Team;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.TakimService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Takım ekranları (14. adım): liste, detay, ekleme, düzenleme, silme.
 * Eski /takim-ekle adresi yeni forma yönlendirir. Yetki kontrolü 20. adımda (yönetim yalnızca ADMIN).
 */
@Controller
public class TakimController {

    private static final String FORM = "takim/form";

    private final TakimService takimService;
    private final com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService;

    public TakimController(TakimService takimService,
                           com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService) {
        this.takimService = takimService;
        this.baglantiService = baglantiService;
    }

    /** Eski adres (8. adımdan kalma bağlantılar için). */
    @GetMapping("/takim-ekle")
    public String eskiEkleme() {
        return "redirect:/takimlar/yeni";
    }

    @GetMapping("/takimlar")
    public String liste(Model model) {
        model.addAttribute("takimlar", takimService.liste());
        return "takim/liste";
    }

    @GetMapping("/takimlar/yeni")
    public String yeniForm(Model model) {
        model.addAttribute("form", new TakimForm());
        model.addAttribute("takimId", null);
        return FORM;
    }

    @PostMapping("/takimlar/yeni")
    public String olustur(@Valid @ModelAttribute("form") TakimForm form, BindingResult sonuc,
                          Model model, RedirectAttributes redirect) {
        model.addAttribute("takimId", null);
        if (sonuc.hasErrors()) {
            return FORM;
        }
        try {
            Team t = takimService.olustur(form);
            redirect.addFlashAttribute("basari", "Takım eklendi: " + t.getName()
                    + ". Puan tablosunda görünmesi için turnuvaya başvurusunun onaylanması gerekir.");
            return "redirect:/takimlar/" + t.getId();
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return FORM;
        }
    }

    @GetMapping("/takimlar/{id}")
    public String detay(@PathVariable Long id, Model model) {
        Team t = takimService.bul(id).orElseThrow(() -> bulunamadi(id));
        model.addAttribute("takim", t);
        model.addAttribute("aktifKadro", takimService.aktifKadro(id));
        model.addAttribute("hesapliOyuncular", baglantiService.hesapliOyuncular());
        model.addAttribute("kadroGecmisi", takimService.kadroGecmisi(id));
        model.addAttribute("turnuvalar", takimService.turnuvalari(id));
        model.addAttribute("sonMaclar", takimService.sonMaclar(id));
        model.addAttribute("silmeEngeli", takimService.silmeEngeli(id).orElse(null));
        return "takim/detay";
    }

    @GetMapping("/takimlar/{id}/duzenle")
    public String duzenleForm(@PathVariable Long id, Model model) {
        Team t = takimService.bul(id).orElseThrow(() -> bulunamadi(id));
        model.addAttribute("form", TakimForm.from(t));
        model.addAttribute("takimId", id);
        return FORM;
    }

    @PostMapping("/takimlar/{id}/duzenle")
    public String guncelle(@PathVariable Long id, @Valid @ModelAttribute("form") TakimForm form, BindingResult sonuc,
                           Model model, RedirectAttributes redirect) {
        takimService.bul(id).orElseThrow(() -> bulunamadi(id));
        model.addAttribute("takimId", id);
        if (sonuc.hasErrors()) {
            return FORM;
        }
        try {
            Team t = takimService.guncelle(id, form);
            redirect.addFlashAttribute("basari", "Takım güncellendi: " + t.getName());
            return "redirect:/takimlar/" + id;
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return FORM;
        }
    }

    @PostMapping("/takimlar/{id}/sil")
    public String sil(@PathVariable Long id, RedirectAttributes redirect) {
        Team t = takimService.bul(id).orElseThrow(() -> bulunamadi(id));
        try {
            takimService.sil(id);
            redirect.addFlashAttribute("basari", "Takım silindi: " + t.getName());
            return "redirect:/takimlar";
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
            return "redirect:/takimlar/" + id;
        }
    }

    private static ResponseStatusException bulunamadi(Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Takım bulunamadı: " + id);
    }
}
