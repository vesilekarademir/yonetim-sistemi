package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.SahaForm;
import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.SahaService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Saha ekranları (18. adım): liste, ekleme, düzenleme, silme, haftalık saha takvimi ve günlük doluluk tablosu.
 * Yetki kontrolü 20. adımda (yönetim yalnızca ADMIN; takvimler herkese açık).
 */
@Controller
public class SahaController {

    private static final String FORM = "saha/form";

    private final SahaService sahaService;
    private final Clock clock;

    public SahaController(SahaService sahaService, Clock clock) {
        this.sahaService = sahaService;
        this.clock = clock;
    }

    @GetMapping("/sahalar")
    public String liste(Model model) {
        model.addAttribute("sahalar", sahaService.liste());
        model.addAttribute("bugun", LocalDate.now(clock));
        return "saha/liste";
    }

    // ------------------------------------------------------------------ takvimler

    /** Günlük doluluk: seçilen gün (varsayılan bugün) için bütün sahalar × saat dilimleri. */
    @GetMapping("/sahalar/takvim")
    public String gunluk(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tarih,
                         Model model) {
        LocalDate gun = tarih != null ? tarih : LocalDate.now(clock);
        model.addAttribute("tarih", gun);
        model.addAttribute("takvim", sahaService.gunluk(gun));
        model.addAttribute("simdi", java.time.LocalDateTime.now(clock));
        model.addAttribute("bugun", LocalDate.now(clock));
        return "saha/gunluk";
    }

    /** Haftalık saha takvimi: hafta, verilen günü (varsayılan bugün) içeren pazartesi–pazar haftasıdır. */
    @GetMapping("/sahalar/{id}/takvim")
    public String haftalik(@PathVariable Long id,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hafta,
                           Model model) {
        Venue v = saha(id);
        LocalDate pazartesi = SahaService.haftaBasi(hafta != null ? hafta : LocalDate.now(clock));
        model.addAttribute("saha", v);
        model.addAttribute("pazartesi", pazartesi);
        model.addAttribute("pazar", pazartesi.plusDays(6));
        model.addAttribute("oncekiHafta", pazartesi.minusWeeks(1));
        model.addAttribute("sonrakiHafta", pazartesi.plusWeeks(1));
        model.addAttribute("buHafta", SahaService.haftaBasi(LocalDate.now(clock)));
        model.addAttribute("takvim", sahaService.haftalik(id, pazartesi));
        model.addAttribute("simdi", java.time.LocalDateTime.now(clock));
        model.addAttribute("sahalar", sahaService.hepsi());
        return "saha/takvim";
    }

    // ------------------------------------------------------------------ ekleme / düzenleme / silme

    @GetMapping("/sahalar/yeni")
    public String yeniForm(Model model) {
        model.addAttribute("form", new SahaForm());
        return formGoster(null, model);
    }

    @PostMapping("/sahalar/yeni")
    public String olustur(@Valid @ModelAttribute("form") SahaForm form, BindingResult sonuc,
                          Model model, RedirectAttributes redirect) {
        if (sonuc.hasErrors()) {
            return formGoster(null, model);
        }
        try {
            Venue v = sahaService.olustur(form);
            redirect.addFlashAttribute("basari", "Saha eklendi: " + v.getName());
            return "redirect:/sahalar";
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return formGoster(null, model);
        }
    }

    @GetMapping("/sahalar/{id}/duzenle")
    public String duzenleForm(@PathVariable Long id, Model model) {
        model.addAttribute("form", SahaForm.from(saha(id)));
        return formGoster(id, model);
    }

    @PostMapping("/sahalar/{id}/duzenle")
    public String guncelle(@PathVariable Long id, @Valid @ModelAttribute("form") SahaForm form, BindingResult sonuc,
                           Model model, RedirectAttributes redirect) {
        saha(id);
        if (sonuc.hasErrors()) {
            return formGoster(id, model);
        }
        try {
            Venue v = sahaService.guncelle(id, form);
            redirect.addFlashAttribute("basari", "Saha güncellendi: " + v.getName());
            return "redirect:/sahalar";
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return formGoster(id, model);
        }
    }

    @PostMapping("/sahalar/{id}/sil")
    public String sil(@PathVariable Long id, RedirectAttributes redirect) {
        Venue v = saha(id);
        try {
            sahaService.sil(id);
            redirect.addFlashAttribute("basari", "Saha silindi: " + v.getName());
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/sahalar";
    }

    private String formGoster(Long id, Model model) {
        model.addAttribute("sahaId", id);
        model.addAttribute("sporSecenekleri", SahaService.SPORLAR);
        return FORM;
    }

    private Venue saha(Long id) {
        return sahaService.bul(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saha bulunamadı: " + id));
    }
}
