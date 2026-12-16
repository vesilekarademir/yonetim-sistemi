package com.sporligi.yonetimsistemi.dto;

import com.sporligi.yonetimsistemi.entity.Team;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Takım ekleme/düzenleme formu. Ad tekilliği serviste ve DB'de (uq_teams_name) denetlenir. */
@Getter
@Setter
@NoArgsConstructor
public class TakimForm {

    @NotBlank(message = "Takım adı boş olamaz.")
    @Size(max = 100, message = "Takım adı en fazla 100 karakter olabilir.")
    private String ad;

    @Size(max = 100, message = "Fakülte / bölüm en fazla 100 karakter olabilir.")
    private String fakulte;

    public static TakimForm from(Team t) {
        TakimForm f = new TakimForm();
        f.setAd(t.getName());
        f.setFakulte(t.getFacultyOrCity());
        return f;
    }
}
