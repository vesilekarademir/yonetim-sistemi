package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.KullaniciService;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Öğrenci kaydı (23. adım): girişsiz kullanıcı STUDENT hesabı açar; ardından giriş sayfasına yönlenir. */
@Controller
public class KayitController {

    private final KullaniciService kullaniciService;

    public KayitController(KullaniciService kullaniciService) {
        this.kullaniciService = kullaniciService;
    }

    @GetMapping("/kayit")
    public String form(Authentication kimlik) {
        return girisli(kimlik) ? "redirect:/" : "kayit";
    }

    @PostMapping("/kayit")
    public String kaydol(@RequestParam(required = false) String kullaniciAdi,
                         @RequestParam(required = false) String sifre,
                         @RequestParam(required = false) String sifreTekrar,
                         @RequestParam(required = false) String ogrenciNo,
                         Authentication kimlik, Model model, RedirectAttributes redirect) {
        if (girisli(kimlik)) {
            return "redirect:/";
        }
        try {
            kullaniciService.ogrenciKaydi(kullaniciAdi, sifre, sifreTekrar, ogrenciNo);
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            model.addAttribute("kullaniciAdi", kullaniciAdi);
            model.addAttribute("ogrenciNo", ogrenciNo);
            return "kayit";
        }
        boolean numarali = ogrenciNo != null && !ogrenciNo.isBlank();
        redirect.addFlashAttribute("basari", numarali
                ? "Öğrenci hesabınız oluşturuldu; oyuncu bağlantınız yönetici onayı bekliyor. Giriş yapıp Profilim sayfasından durumu görebilirsiniz."
                : "Öğrenci hesabınız oluşturuldu. Giriş yapıp saha randevusu isteyebilirsiniz.");
        return "redirect:/giris";
    }

    private static boolean girisli(Authentication kimlik) {
        return kimlik != null && kimlik.isAuthenticated() && !(kimlik instanceof AnonymousAuthenticationToken);
    }
}
