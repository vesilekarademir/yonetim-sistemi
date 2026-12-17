package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.service.RandevuService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Navbar rozeti (23. adım): yöneticiye her sayfada onay bekleyen randevu isteği sayısı. Diğerlerinde 0, sorgu yok. */
@ControllerAdvice
public class RandevuModelAdvice {

    private final RandevuService randevuService;
    private final com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService;

    public RandevuModelAdvice(RandevuService randevuService,
                              com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService) {
        this.randevuService = randevuService;
        this.baglantiService = baglantiService;
    }

    @ModelAttribute("bekleyenIstek")
    public long bekleyenIstek(Authentication kimlik) {
        if (kimlik == null || kimlik.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            return 0;
        }
        return randevuService.bekleyenSayisi();
    }
    /** 24. adım: yöneticiye onay bekleyen öğrenci–oyuncu bağlantısı sayısı. */
    @ModelAttribute("bekleyenBaglanti")
    public long bekleyenBaglanti(Authentication kimlik) {
        if (kimlik == null || kimlik.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            return 0;
        }
        return baglantiService.bekleyenSayisi();
    }
}
