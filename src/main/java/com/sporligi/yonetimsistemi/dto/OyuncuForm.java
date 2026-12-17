package com.sporligi.yonetimsistemi.dto;

import com.sporligi.yonetimsistemi.entity.Player;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Oyuncu ekleme/düzenleme formu. Öğrenci no tekilliği serviste ve DB'de (uq_players_student_number). */
@Getter
@Setter
@NoArgsConstructor
public class OyuncuForm {

    @NotBlank(message = "Ad boş olamaz.")
    @Size(max = 50, message = "Ad en fazla 50 karakter olabilir.")
    private String ad;

    @NotBlank(message = "Soyad boş olamaz.")
    @Size(max = 50, message = "Soyad en fazla 50 karakter olabilir.")
    private String soyad;

    /** İsteğe bağlı; boş bırakılırsa NULL saklanır (tekillik yalnızca dolu değerler arasında). */
    @Size(max = 20, message = "Öğrenci numarası en fazla 20 karakter olabilir.")
    private String ogrenciNo;

    /** Yalnızca yeni oyuncuda, isteğe bağlı: oyuncu bugünün tarihiyle bu takımın kadrosuna eklenir. */
    private Long takimId;

    @jakarta.validation.constraints.Min(value = 0, message = "Forma numarası 0 ile 99 arasında olmalı.")
    @jakarta.validation.constraints.Max(value = 99, message = "Forma numarası 0 ile 99 arasında olmalı.")
    private Integer forma;

    public static OyuncuForm from(Player p) {
        OyuncuForm f = new OyuncuForm();
        f.setAd(p.getFirstName());
        f.setSoyad(p.getLastName());
        f.setOgrenciNo(p.getStudentNumber());
        return f;
    }
}
