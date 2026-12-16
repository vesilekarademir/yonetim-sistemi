package com.sporligi.yonetimsistemi.controller;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Türkçe giriş sayfası. Formu Spring Security işler (POST /giris); çıkış POST /cikis. */
@Controller
public class GirisController {

    @GetMapping("/giris")
    public String giris(Authentication kimlik) {
        if (kimlik != null && kimlik.isAuthenticated() && !(kimlik instanceof AnonymousAuthenticationToken)) {
            return "redirect:/";
        }
        return "giris";
    }
}
