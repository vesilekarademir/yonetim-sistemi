package com.sporligi.yonetimsistemi.controller;

import com.sporligi.yonetimsistemi.dto.KadroForm;
import com.sporligi.yonetimsistemi.dto.KadroKaydi;
import com.sporligi.yonetimsistemi.dto.OyuncuForm;
import com.sporligi.yonetimsistemi.entity.Player;
import com.sporligi.yonetimsistemi.service.BusinessRuleException;
import com.sporligi.yonetimsistemi.service.OyuncuService;
import com.sporligi.yonetimsistemi.service.TakimService;
import com.sporligi.yonetimsistemi.service.TransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Oyuncu ekranları (14. adım) ve kadro işlemleri (15. adım).
 * Detay sayfasındaki üç form (kadroya ekle, kadrodan çıkar, transfer) hata olursa sayfayı aynı değerlerle
 * yeniden çizer ve hatayı ilgili formun üstünde gösterir. Yetki kontrolü 20. adımda.
 */
@Controller
public class OyuncuController {

    private static final String FORM = "oyuncu/form";
    private static final String DETAY = "oyuncu/detay";
    private static final Map<String, String> ALAN_ADLARI = Map.of("takimId", "Takım", "forma", "Forma numarası", "tarih", "Tarih");

    private final OyuncuService oyuncuService;
    private final TakimService takimService;
    private final TransferService transferService;
    private final Clock clock;
    private final com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService;

    public OyuncuController(OyuncuService oyuncuService, TakimService takimService,
                            TransferService transferService, Clock clock,
                            com.sporligi.yonetimsistemi.service.OyuncuBaglantiService baglantiService) {
        this.oyuncuService = oyuncuService;
        this.takimService = takimService;
        this.transferService = transferService;
        this.clock = clock;
        this.baglantiService = baglantiService;
    }

    @GetMapping("/oyuncular")
    public String liste(@RequestParam(required = false) String arama,
                        @RequestParam(required = false) Long takim, Model model) {
        model.addAttribute("oyuncular", oyuncuService.liste(arama, takim));
        model.addAttribute("takimlar", takimService.hepsi());
        model.addAttribute("arama", arama == null ? "" : arama.trim());
        model.addAttribute("seciliTakim", takim);
        return "oyuncu/liste";
    }

    // ------------------------------------------------------------------ ekleme / düzenleme

    @GetMapping("/oyuncular/yeni")
    public String yeniForm(@RequestParam(required = false) Long takim, Model model) {
        OyuncuForm form = new OyuncuForm();
        form.setTakimId(takim);
        model.addAttribute("form", form);
        model.addAttribute("takimlar", takimService.hepsi());
        model.addAttribute("oyuncuId", null);
        return FORM;
    }

    @PostMapping("/oyuncular/yeni")
    public String olustur(@Valid @ModelAttribute("form") OyuncuForm form, BindingResult sonuc,
                          Model model, RedirectAttributes redirect) {
        model.addAttribute("oyuncuId", null);
        model.addAttribute("takimlar", takimService.hepsi());
        if (sonuc.hasErrors()) {
            return FORM;
        }
        try {
            Player p = oyuncuService.olustur(form);
            if (form.getTakimId() != null) {
                redirect.addFlashAttribute("basari", "Oyuncu eklendi ve kadroya alındı: "
                        + p.getFirstName() + " " + p.getLastName() + ".");
                return "redirect:/takimlar/" + form.getTakimId();
            }
            redirect.addFlashAttribute("basari", "Oyuncu eklendi: " + p.getFirstName() + " " + p.getLastName()
                    + ". Takım seçilmediği için kadroda değil; aşağıdaki formla ekleyebilirsiniz.");
            return "redirect:/oyuncular/" + p.getId();
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return FORM;
        }
    }

    @GetMapping("/oyuncular/{id}/duzenle")
    public String duzenleForm(@PathVariable Long id, Model model) {
        Player p = oyuncu(id);
        model.addAttribute("form", OyuncuForm.from(p));
        model.addAttribute("oyuncuId", id);
        return FORM;
    }

    @PostMapping("/oyuncular/{id}/duzenle")
    public String guncelle(@PathVariable Long id, @Valid @ModelAttribute("form") OyuncuForm form, BindingResult sonuc,
                           Model model, RedirectAttributes redirect) {
        oyuncu(id);
        model.addAttribute("oyuncuId", id);
        if (sonuc.hasErrors()) {
            return FORM;
        }
        try {
            Player p = oyuncuService.guncelle(id, form);
            redirect.addFlashAttribute("basari", "Oyuncu güncellendi: " + p.getFirstName() + " " + p.getLastName());
            return "redirect:/oyuncular/" + id;
        } catch (BusinessRuleException e) {
            model.addAttribute("formHatasi", e.getMessage());
            return FORM;
        }
    }

    // ------------------------------------------------------------------ detay

    @GetMapping("/oyuncular/{id}")
    public String detay(@PathVariable Long id, Model model) {
        return detayGoster(id, model);
    }

    // ------------------------------------------------------------------ kadro işlemleri

    @PostMapping("/oyuncular/{id}/kadroya-ekle")
    public String kadroyaEkle(@PathVariable Long id, @Valid @ModelAttribute("kadroForm") KadroForm form,
                              BindingResult sonuc, Model model, RedirectAttributes redirect) {
        return islem(id, sonuc, model, redirect, "kadroHatasi", () -> {
            var kayit = transferService.kadroyaEkle(id, form);
            return "Oyuncu " + kayit.getTeam().getName() + " kadrosuna eklendi (forma " + kayit.getJerseyNumber() + ").";
        });
    }

    @PostMapping("/oyuncular/{id}/kadrodan-cikar")
    public String kadrodanCikar(@PathVariable Long id, @Valid @ModelAttribute("cikisForm") KadroForm form,
                                BindingResult sonuc, Model model, RedirectAttributes redirect) {
        return islem(id, sonuc, model, redirect, "cikisHatasi", () -> {
            transferService.kadrodanCikar(id, form.getTarih());
            return "Oyuncu kadrodan çıkarıldı (ayrılış " + TarihBicimi.gun(form.getTarih()) + ").";
        });
    }

    @PostMapping("/oyuncular/{id}/transfer")
    public String transfer(@PathVariable Long id, @Valid @ModelAttribute("transferForm") KadroForm form,
                           BindingResult sonuc, Model model, RedirectAttributes redirect) {
        return islem(id, sonuc, model, redirect, "transferHatasi", () -> {
            var kayit = transferService.transfer(id, form);
            return "Transfer tamamlandı: oyuncu " + TarihBicimi.gun(form.getTarih()) + " itibarıyla "
                    + kayit.getTeam().getName() + " kadrosunda (forma " + kayit.getJerseyNumber() + ").";
        });
    }

    // ------------------------------------------------------------------ yardımcılar

    /** Biçim hatası veya kural ihlalinde detayı aynı form değerleriyle yeniden çizer. */
    private String islem(Long id, BindingResult sonuc, Model model, RedirectAttributes redirect,
                         String hataAdi, java.util.function.Supplier<String> is) {
        oyuncu(id);
        if (sonuc.hasErrors()) {
            model.addAttribute(hataAdi, ilkHata(sonuc));
            return detayGoster(id, model);
        }
        try {
            redirect.addFlashAttribute("basari", is.get());
            return "redirect:/oyuncular/" + id;
        } catch (BusinessRuleException e) {
            model.addAttribute(hataAdi, e.getMessage());
            return detayGoster(id, model);
        }
    }

    private String detayGoster(Long id, Model model) {
        Player p = oyuncu(id);
        LocalDate bugun = LocalDate.now(clock);
        List<KadroKaydi> gecmis = oyuncuService.takimGecmisi(id);
        KadroKaydi aktif = gecmis.stream().filter(k -> k.getLeftAt() == null).findFirst().orElse(null);
        model.addAttribute("oyuncu", p);
        model.addAttribute("gecmis", gecmis);
        model.addAttribute("aktifKayit", aktif);
        model.addAttribute("maclar", oyuncuService.macIstatistikleri(id));
        model.addAttribute("toplamlar", oyuncuService.sezonToplamlari(id));
        var formOzeti = oyuncuService.formOzeti(id);
        model.addAttribute("formOzeti", formOzeti);
        model.addAttribute("sparkline", oyuncuService.sparkline(id, formOzeti));
        model.addAttribute("takimlar", takimService.hepsi());
        model.addAttribute("hesapliOyuncular", baglantiService.hesapliOyuncular());
        var kimlik = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (kimlik != null && kimlik.getAuthorities().stream().anyMatch(a -> "ROLE_STUDENT".equals(a.getAuthority()))) {
            model.addAttribute("benimOyuncuId", baglantiService.onayliOyuncu(kimlik.getName()).orElse(null));
        }
        model.addAttribute("bugun", bugun);
        for (String ad : List.of("kadroForm", "cikisForm", "transferForm")) {
            if (!model.containsAttribute(ad)) {
                KadroForm f = new KadroForm();
                f.setTarih(bugun);
                model.addAttribute(ad, f);
            }
        }
        return DETAY;
    }

    /** Bean Validation veya tür dönüştürme hatasının Türkçe metni. */
    private static String ilkHata(BindingResult sonuc) {
        FieldError h = sonuc.getFieldError();
        if (h == null) {
            return "Form geçersiz.";
        }
        if (h.isBindingFailure()) {
            return ALAN_ADLARI.getOrDefault(h.getField(), h.getField()) + " geçersiz.";
        }
        return h.getDefaultMessage();
    }

    private Player oyuncu(Long id) {
        return oyuncuService.bul(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Oyuncu bulunamadı: " + id));
    }

    /** Flash mesajlarındaki tarih biçimi. */
    static final class TarihBicimi {
        private static final java.time.format.DateTimeFormatter GUN = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");

        static String gun(LocalDate d) {
            return d == null ? "" : GUN.format(d);
        }
    }
}
