package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.KullaniciService;
import com.sporligi.yonetimsistemi.service.OyuncuBaglantiService;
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
    private final OyuncuBaglantiService baglantiService;

    public KullaniciController(KullaniciService kullaniciService, OyuncuBaglantiService baglantiService) {
        this.kullaniciService = kullaniciService;
        this.baglantiService = baglantiService;
    }

    @GetMapping("/kullanicilar")
    public String liste(Model model) {
        model.addAttribute("kullanicilar", kullaniciService.liste());
        model.addAttribute("bekleyenBaglantilar", baglantiService.bekleyenler());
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

    @PostMapping("/kullanicilar/{id}/baglanti-onayla")
    public String baglantiOnayla(@PathVariable long id, RedirectAttributes ra) {
        try {
            User u = baglantiService.onayla(id);
            ra.addFlashAttribute("basari", u.getUsername() + " hesabı " + u.getPlayer().getFirstName() + " " + u.getPlayer().getLastName()
                    + " oyuncusuna bağlandı.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/kullanicilar";
    }

    @PostMapping("/kullanicilar/{id}/baglanti-reddet")
    public String baglantiReddet(@PathVariable long id, RedirectAttributes ra) {
        try {
            User u = baglantiService.reddet(id);
            ra.addFlashAttribute("basari", u.getUsername() + " hesabının oyuncu bağlantısı reddedildi.");
        } catch (BusinessRuleException e) {
            ra.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/kullanicilar";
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
