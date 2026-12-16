package com.sporligi.yonetimsistemi.dto;

import java.util.List;

/** Bir takımın son 5 maçının sonuçları (IstatistikRepository.formlar). */
public interface TakimFormSatiri {

    Long getTeamId();

    String getTeamName();

    /** "GBMGG" gibi; en eski solda, en yeni sağda. Maç yoksa null. */
    String getForm();

    /** Rozetler için harf listesi (yalnızca dizgiyi böler; hesap SQL'dedir). */
    default List<String> getFormListesi() {
        String form = getForm();
        return form == null ? List.of() : form.chars().mapToObj(c -> String.valueOf((char) c)).toList();
    }
}
