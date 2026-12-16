package com.sporligi.yonetimsistemi.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * Oyuncu detayındaki kadro formları. Aynı nesne üç işte kullanılır:
 *   kadroya ekle: takimId + forma + tarih (katılış)
 *   transfer    : takimId (hedef) + forma (yeni) + tarih (transfer günü)
 *   kadrodan çık: yalnızca tarih (ayrılış)
 * Alanların zorunluluğu işe göre serviste denetlenir; burada yalnızca biçim.
 */
@Getter
@Setter
@NoArgsConstructor
public class KadroForm {

    private Long takimId;

    @Min(value = 0, message = "Forma numarası 0 ile 99 arasında olmalı.")
    @Max(value = 99, message = "Forma numarası 0 ile 99 arasında olmalı.")
    private Integer forma;

    @NotNull(message = "Tarih gerekli.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate tarih;
}
