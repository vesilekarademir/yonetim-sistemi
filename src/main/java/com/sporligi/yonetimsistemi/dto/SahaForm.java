package com.sporligi.yonetimsistemi.dto;

import com.sporligi.yonetimsistemi.entity.Venue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** Saha ekleme/düzenleme formu. Ad tekilliği serviste ve DB'de (uq_venues_name). */
@Getter
@Setter
@NoArgsConstructor
public class SahaForm {

    @NotBlank(message = "Saha adı boş olamaz.")
    @Size(max = 100, message = "Saha adı en fazla 100 karakter olabilir.")
    private String ad;

    @Size(max = 100, message = "Konum en fazla 100 karakter olabilir.")
    private String konum;

    @Min(value = 1, message = "Kapasite sıfırdan büyük olmalı.")
    private Integer kapasite;

    /** Uygun spor türleri (FUTBOL, BASKETBOL, VOLEYBOL); kutucuklardan gelir. */
    private List<String> sporlar = new ArrayList<>();

    public static SahaForm from(Venue v) {
        SahaForm f = new SahaForm();
        f.setAd(v.getName());
        f.setKonum(v.getCampusLocation());
        f.setKapasite(v.getCapacity());
        f.setSporlar(new ArrayList<>(v.getSporlar()));
        return f;
    }
}
