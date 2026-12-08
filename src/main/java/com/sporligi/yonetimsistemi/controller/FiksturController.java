package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.entity.MatchStatus;
import com.sporligi.yonetimsistemi.entity.Tournament;
import com.sporligi.yonetimsistemi.repository.MatchRepository;
import com.sporligi.yonetimsistemi.repository.TournamentRepository;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.FixtureService;
import com.sporligi.yonetimsistemi.service.StandingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Fikstür: görüntüleme (/fikstur, /turnuva/{id}/fikstur) ve otomatik üretim (turnuva detayındaki form).
 * Yetki kontrolü 20. adımda eklenecek (üretim yalnızca ADMIN).
 */
@Controller
public class FiksturController {

    static final String ONAY_MESAJ = "Fikstür oluşturmak için onay kutusunu işaretleyin.";

    private final FixtureService fixtureService;
    private final StandingService standingService;
    private final TournamentRepository tournamentRepository;
    private final MatchRepository matchRepository;

    public FiksturController(FixtureService fixtureService, StandingService standingService,
                             TournamentRepository tournamentRepository, MatchRepository matchRepository) {
        this.matchRepository = matchRepository;
        this.fixtureService = fixtureService;
        this.standingService = standingService;
        this.tournamentRepository = tournamentRepository;
    }

    /** Navbar bağlantısı: varsayılan turnuvanın (puan tablosundakiyle aynı kural) fikstürü. */
    @GetMapping("/fikstur")
    public String varsayilan(Model model) {
        Tournament t = standingService.varsayilanTurnuva(LocalDate.now()).orElse(null);
        if (t != null) {
            return "redirect:/turnuva/" + t.getId() + "/fikstur";
        }
        return goster(null, model);
    }

    @GetMapping("/turnuva/{id}/fikstur")
    public String fikstur(@PathVariable Long id,
                          @RequestParam(required = false) Integer tur,
                          @RequestParam(required = false) String durum,
                          Model model) {
        Tournament t = tournamentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id));
        // Geçersiz durum değeri filtresiz sayılır (başvurulardaki ?durum= ile aynı davranış)
        String d = durum != null && DURUMLAR.contains(durum) ? durum : null;
        model.addAttribute("seciliTur", tur);
        model.addAttribute("seciliDurum", d);
        model.addAttribute("ozet", matchRepository.planlamaOzeti(id));
        model.addAttribute("durumSayilari", matchRepository.durumSayilari(id, tur));
        // Tur numarasına göre: tur seçimi ve tur başlığındaki tarihler
        model.addAttribute("turBilgileri", matchRepository.turBilgileri(id).stream()
                .collect(java.util.stream.Collectors.toMap(com.sporligi.yonetimsistemi.dto.TurBilgisi::getRoundNo,
                        b -> b, (a, b) -> a, java.util.LinkedHashMap::new)));
        model.addAttribute("turlar", fixtureService.turlar(id, tur, d));
        model.addAttribute("turnuvalar", tournamentRepository.findAllByOrderByStartDateDescIdDesc());
        model.addAttribute("seciliTurnuva", t);
        return "turnuva/fikstur";
    }

    private static final java.util.Set<String> DURUMLAR = java.util.Arrays.stream(MatchStatus.values())
            .map(Enum::name).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /**
     * devre: TEK | CIFT. karistir: takım sırası rastgele bir seed ile karıştırılır.
     * yeniden: mevcut TASLAK/IPTAL maçlar silinip baştan üretilir. onay: kullanıcı uyarıyı onayladı.
     */
    @PostMapping("/turnuvalar/{id}/fikstur")
    public String olustur(@PathVariable Long id,
                          @RequestParam(defaultValue = "TEK") String devre,
                          @RequestParam(defaultValue = "false") boolean karistir,
                          @RequestParam(defaultValue = "false") boolean yeniden,
                          @RequestParam(defaultValue = "false") boolean onay,
                          RedirectAttributes redirect) {
        tournamentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Turnuva bulunamadı: " + id));
        if (!onay) {
            redirect.addFlashAttribute("hata", ONAY_MESAJ);
            return "redirect:/turnuvalar/" + id + "#fikstur";
        }
        boolean cift = "CIFT".equals(devre);
        Long seed = karistir ? ThreadLocalRandom.current().nextLong() : null;
        try {
            FixtureService.Sonuc s = fixtureService.olustur(id, cift, yeniden, seed);
            StringBuilder mesaj = new StringBuilder("Fikstür oluşturuldu (")
                    .append(cift ? "çift devre" : "tek devre").append("): ")
                    .append(s.turSayisi()).append(" tur, ").append(s.macSayisi()).append(" maç.");
            if (s.bayVar()) {
                mesaj.append(" Her turda bir takım bay geçer.");
            }
            if (s.silinenMac() > 0) {
                mesaj.append(" Önceki ").append(s.silinenMac()).append(" maç silindi.");
            }
            redirect.addFlashAttribute("basari", mesaj.toString());
            return "redirect:/turnuva/" + id + "/fikstur";
        } catch (BusinessRuleException e) {
            redirect.addFlashAttribute("hata", e.getMessage());
            return "redirect:/turnuvalar/" + id + "#fikstur";
        }
    }

    private String goster(Tournament t, Model model) {
        model.addAttribute("turnuvalar", tournamentRepository.findAllByOrderByStartDateDescIdDesc());
        model.addAttribute("seciliTurnuva", t);
        model.addAttribute("turlar", t == null ? java.util.List.of() : fixtureService.turlar(t.getId()));
        return "turnuva/fikstur";
    }
}
