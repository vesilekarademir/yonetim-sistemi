package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.Venue;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.RandevuService;
import com.sporligi.yonetimsistemi.service.SahaService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Saha randevuları (22. adım): randevu formu, "Randevularım" listesi ve iptal. Bütün adresler giriş ister
 * (ADMIN veya REFEREE; GuvenlikAyarlari). ADMIN listede herkesin randevusunu görür ve iptal edebilir.
 */
@Controller
public class RandevuController {

    private final RandevuService randevuService;
    private final SahaService sahaService;
    private final Clock clock;

    public RandevuController(RandevuService randevuService, SahaService sahaService, Clock clock) {
        this.randevuService = randevuService;
        this.sahaService = sahaService;
        this.clock = clock;
    }

    @GetMapping("/sahalar/{id}/randevu")
    public String form(@PathVariable Long id,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tarih,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "HH:mm") LocalTime saat,
                       Model model) {
        formuDoldur(model, saha(id), tarih != null ? tarih : LocalDate.now(clock).plusDays(1),
                saat != null ? saat : LocalTime.of(SahaService.ILK_SAAT, 0), "");
        return "randevu/form";
    }

    @PostMapping("/sahalar/{id}/randevu")
    public String randevuAl(@PathVariable Long id,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tarih,
                            @RequestParam(required = false) @DateTimeFormat(pattern = "HH:mm") LocalTime saat,
                            @RequestParam(required = false) String amac,
                            Authentication kimlik, Model model, RedirectAttributes redirect) {
        Venue saha = saha(id);
        try {
            randevuService.randevuAl(id, tarih, saat, amac, kimlik.getName());
        } catch (BusinessRuleException e) {
            formuDoldur(model, saha, tarih, saat, amac);
            model.addAttribute("formHatasi", e.getMessage());
            return "randevu/form";
        }
        redirect.addFlashAttribute("basari", "Randevu alındı: " + saha.getName() + ", "
                + tarih.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) + " "
                + saat + ".");
        return "redirect:/sahalar/" + id + "/takvim?hafta=" + tarih;
    }

    @GetMapping("/randevular")
    public String liste(Authentication kimlik, Model model) {
        boolean admin = admin(kimlik);
        model.addAttribute("randevular", randevuService.liste(kimlik.getName(), admin));
        model.addAttribute("hepsi", admin);
        model.addAttribute("sahalar", sahaService.hepsi());
        return "randevu/liste";
    }

    @PostMapping("/randevular/{id}/iptal")
    public String iptal(@PathVariable Long id, Authentication kimlik, RedirectAttributes redirect) {
        try {
            randevuService.iptal(id, kimlik.getName(), admin(kimlik));
            redirect.addFlashAttribute("basari", "Randevu iptal edildi; saat yeniden boş.");
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/randevular";
    }

    private void formuDoldur(Model model, Venue saha, LocalDate tarih, LocalTime saat, String amac) {
        model.addAttribute("saha", saha);
        model.addAttribute("sahalar", sahaService.hepsi());
        model.addAttribute("tarih", tarih);
        model.addAttribute("saat", saat);
        model.addAttribute("amac", amac);
        model.addAttribute("saatler", RandevuService.saatler());
        model.addAttribute("bugun", LocalDate.now(clock));
    }

    private Venue saha(Long id) {
        return sahaService.bul(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static boolean admin(Authentication kimlik) {
        return kimlik.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
