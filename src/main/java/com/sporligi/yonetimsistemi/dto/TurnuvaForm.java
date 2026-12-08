package com.sporligi.yonetimsistemi.dto;

import com.sporligi.yonetimsistemi.entity.Tournament;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * Turnuva oluşturma/düzenleme formu. Bean Validation kuralları formdaki ilk savunmadır;
 * aynı kurallar veritabanında da vardır (ck_tournaments_sport_type, ck_tournaments_dates, ux_tournaments_name).
 */
@Getter
@Setter
@NoArgsConstructor
public class TurnuvaForm {

    @NotBlank(message = "Turnuva adı boş olamaz.")
    @Size(max = 100, message = "Turnuva adı en fazla 100 karakter olabilir.")
    private String ad;

    @NotNull(message = "Spor türü seçilmelidir.")
    @Pattern(regexp = "FUTBOL|BASKETBOL|VOLEYBOL", message = "Spor türü seçilmelidir.")
    private String sporTuru;

    @NotNull(message = "Başlangıç tarihi gerekli.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate baslangic;

    @NotNull(message = "Bitiş tarihi gerekli.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate bitis;

    /** Alan adı: tarihAraligiGecerli (şablonda bitiş tarihinin altında gösterilir). */
    @AssertTrue(message = "Bitiş tarihi başlangıç tarihinden önce olamaz.")
    public boolean isTarihAraligiGecerli() {
        return baslangic == null || bitis == null || !bitis.isBefore(baslangic);
    }

    public static TurnuvaForm from(Tournament t) {
        TurnuvaForm f = new TurnuvaForm();
        f.setAd(t.getName());
        f.setSporTuru(t.getSportType());
        f.setBaslangic(t.getStartDate());
        f.setBitis(t.getEndDate());
        return f;
    }
}
