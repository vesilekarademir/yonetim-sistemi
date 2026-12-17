package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.KadroKaydi;
import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.OyuncuBaglantiService;
import com.sporligi.yonetimsistemi.service.OyuncuService;
import com.sporligi.yonetimsistemi.service.TakimService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Profilim (24. adım, yalnızca STUDENT): oyuncu bağlantısının durumu; onaylıysa takımı, aktif kadrosu,
 * son maçları ve kendi istatistikleri (oyuncu ve takım sayfalarının kartları th:fragment olarak yeniden kullanılır).
 */
@Controller
public class ProfilController {

    private final OyuncuBaglantiService baglantiService;
    private final OyuncuService oyuncuService;
    private final TakimService takimService;
    private final com.sporligi.yonetimsistemi.repository.StandingRepository standingRepository;
    private final java.time.Clock clock;

    public ProfilController(OyuncuBaglantiService baglantiService, OyuncuService oyuncuService, TakimService takimService,
                            com.sporligi.yonetimsistemi.repository.StandingRepository standingRepository, java.time.Clock clock) {
        this.standingRepository = standingRepository;
        this.clock = clock;
        this.baglantiService = baglantiService;
        this.oyuncuService = oyuncuService;
        this.takimService = takimService;
    }

    @GetMapping("/profilim")
    public String profil(Authentication kimlik, Model model) {
        User u = baglantiService.profil(kimlik.getName());
        model.addAttribute("kullanici", u);
        if (User.BAGLANTI_ONAYLANDI.equals(u.getPlayerLinkStatus())) {
            Long id = u.getPlayer().getId();
            List<KadroKaydi> gecmis = oyuncuService.takimGecmisi(id);
            KadroKaydi aktif = gecmis.stream().filter(k -> k.getLeftAt() == null).findFirst().orElse(null);
            model.addAttribute("oyuncu", u.getPlayer());
            model.addAttribute("aktifKayit", aktif);
            model.addAttribute("maclar", oyuncuService.macIstatistikleri(id));
            model.addAttribute("toplamlar", oyuncuService.sezonToplamlari(id));
            var formOzeti = oyuncuService.formOzeti(id);
            model.addAttribute("formOzeti", formOzeti);
            model.addAttribute("sparkline", oyuncuService.sparkline(id, formOzeti));
            if (aktif != null) {
                model.addAttribute("takim", takimService.bul(aktif.getTeamId()).orElseThrow());
                model.addAttribute("aktifKadro", takimService.aktifKadro(aktif.getTeamId()));
                model.addAttribute("sonMaclar", takimService.sonMaclar(aktif.getTeamId()));
                model.addAttribute("siradakiMaclar",
                        standingRepository.takimSiradakiMaclari(aktif.getTeamId(), java.time.LocalDate.now(clock)));
                model.addAttribute("hesapliOyuncular", baglantiService.hesapliOyuncular());
            }
        }
        return "profil";
    }

    @PostMapping("/profilim/baglanti")
    public String baglantiIste(@RequestParam(required = false) String ogrenciNo, Authentication kimlik,
                               RedirectAttributes redirect) {
        try {
            User u = baglantiService.iste(kimlik.getName(), ogrenciNo);
            redirect.addFlashAttribute("basari", "Bağlantı isteğiniz gönderildi (" + u.getPlayer().getFirstName() + " "
                    + u.getPlayer().getLastName() + "). Yönetici onaylayınca takımınızı ve istatistiklerinizi burada görürsünüz.");
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:/profilim";
    }
}
