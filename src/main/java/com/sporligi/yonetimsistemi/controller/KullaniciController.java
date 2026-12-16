package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.KullaniciService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Kullanıcı yönetimi (yalnızca ADMIN; kural GuvenlikAyarlari'nda). */
@Controller
public class KullaniciController {

    private final KullaniciService kullaniciService;

    public KullaniciController(KullaniciService kullaniciService) {
        this.kullaniciService = kullaniciService;
    }

    @GetMapping("/kullanicilar")
    public String liste(Model model) {
        model.addAttribute("kullanicilar", kullaniciService.liste());
        model.addAttribute("minSifre", KullaniciService.MIN_SIFRE);
        return "kullanici/liste";
    }

    @PostMapping("/kullanicilar/hakem")
    public String hakemEkle(@RequestParam(defaultValue = "") String kullaniciAdi,
                            @RequestParam(defaultValue = "") String sifre,
                            Model model, RedirectAttributes ra) {
        try {
            User u = kullaniciService.olustur(kullaniciAdi, sifre, User.REFEREE);
            ra.addFlashAttribute("basari", "Hakem eklendi: " + u.getUsername());
            return "redirect:/kullanicilar";
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            model.addAttribute("girilenAd", kullaniciAdi);
            return liste(model);
        }
    }

    @PostMapping("/kullanicilar/{id}/sifre")
    public String sifreSifirla(@PathVariable long id, @RequestParam(defaultValue = "") String sifre, RedirectAttributes ra) {
        try {
            kullaniciService.sifreSifirla(id, sifre);
            ra.addFlashAttribute("basari", "Şifre sıfırlandı.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/kullanicilar";
    }

    @PostMapping("/kullanicilar/{id}/pasif")
    public String pasif(@PathVariable long id, Authentication kimlik, RedirectAttributes ra) {
        return aktiflik(id, false, kimlik, ra);
    }

    @PostMapping("/kullanicilar/{id}/aktif")
    public String aktif(@PathVariable long id, Authentication kimlik, RedirectAttributes ra) {
        return aktiflik(id, true, kimlik, ra);
    }

    private String aktiflik(long id, boolean aktif, Authentication kimlik, RedirectAttributes ra) {
        try {
            User u = kullaniciService.aktiflikDegistir(id, aktif, kimlik.getName());
            ra.addFlashAttribute("basari", u.getUsername() + (aktif ? " yeniden aktif." : " pasif yapıldı; artık giriş yapamaz."));
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/kullanicilar";
    }
}
