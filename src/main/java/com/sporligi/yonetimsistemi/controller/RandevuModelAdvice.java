package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.service.RandevuService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Navbar rozeti (23. adım): yöneticiye her sayfada onay bekleyen randevu isteği sayısı. Diğerlerinde 0, sorgu yok. */
@ControllerAdvice
public class RandevuModelAdvice {

    private final RandevuService randevuService;

    public RandevuModelAdvice(RandevuService randevuService) {
        this.randevuService = randevuService;
    }

    @ModelAttribute("bekleyenIstek")
    public long bekleyenIstek(Authentication kimlik) {
        if (kimlik == null || kimlik.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            return 0;
        }
        return randevuService.bekleyenSayisi();
    }
}
