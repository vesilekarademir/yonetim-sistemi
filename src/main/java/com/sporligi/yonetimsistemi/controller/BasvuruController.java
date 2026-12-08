package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.TournamentTeam;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.RegistrationService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.function.Supplier;

/**
 * Turnuva detay sayfasındaki başvuru işlemleri: başvuru ekleme, onay, ret, yeniden değerlendirme.
 * Her işlemden sonra flash mesajla detay sayfasına (seçili filtre korunarak) dönülür.
 * Yetki kontrolü 20. adımda eklenecek (onay/red yalnızca ADMIN).
 */
@Controller
@RequestMapping("/turnuvalar/{turnuvaId}/basvurular")
public class BasvuruController {

    private final RegistrationService registrationService;

    public BasvuruController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @PostMapping
    public String basvur(@PathVariable Long turnuvaId, @RequestParam(required = false) Long takimId,
                         @RequestParam(required = false) String durum, RedirectAttributes redirect) {
        if (takimId == null) {
            redirect.addFlashAttribute("hata", "Başvuru için bir takım seçin.");
            return geriDon(turnuvaId, durum);
        }
        return islem(turnuvaId, durum, redirect, () -> registrationService.basvur(turnuvaId, takimId),
                "başvurusu alındı (beklemede).");
    }

    @PostMapping("/{basvuruId}/onayla")
    public String onayla(@PathVariable Long turnuvaId, @PathVariable Long basvuruId,
                         @RequestParam(required = false) String durum, RedirectAttributes redirect) {
        return islem(turnuvaId, durum, redirect, () -> registrationService.onayla(turnuvaId, basvuruId),
                "başvurusu onaylandı.");
    }

    @PostMapping("/{basvuruId}/reddet")
    public String reddet(@PathVariable Long turnuvaId, @PathVariable Long basvuruId,
                         @RequestParam(required = false) String gerekce,
                         @RequestParam(required = false) String durum, RedirectAttributes redirect) {
        return islem(turnuvaId, durum, redirect, () -> registrationService.reddet(turnuvaId, basvuruId, gerekce),
                "başvurusu reddedildi.");
    }

    @PostMapping("/{basvuruId}/yeniden-degerlendir")
    public String yenidenDegerlendir(@PathVariable Long turnuvaId, @PathVariable Long basvuruId,
                                     @RequestParam(required = false) String durum, RedirectAttributes redirect) {
        return islem(turnuvaId, durum, redirect, () -> registrationService.yenidenDegerlendir(turnuvaId, basvuruId),
                "başvurusu yeniden değerlendirmeye alındı (beklemede).");
    }

    // ------------------------------------------------------------------ yardımcılar

    private String islem(Long turnuvaId, String durum, RedirectAttributes redirect,
                         Supplier<TournamentTeam> is, String basariSonu) {
        try {
            TournamentTeam b = is.get();
            redirect.addFlashAttribute("basari", b.getTeam().getName() + " " + basariSonu);
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
        }
        return geriDon(turnuvaId, durum);
    }

    private static String geriDon(Long turnuvaId, String durum) {
        RegistrationStatus filtre = durumFiltresi(durum);
        return "redirect:/turnuvalar/" + turnuvaId + (filtre == null ? "" : "?durum=" + filtre.name()) + "#basvurular";
    }

    /** Filtre parametresini çözer; boş veya tanınmayan değer "Tümü" (null) sayılır. */
    static RegistrationStatus durumFiltresi(String durum) {
        if (durum == null || durum.isBlank()) {
            return null;
        }
        try {
            return RegistrationStatus.valueOf(durum.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
