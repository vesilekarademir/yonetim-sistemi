package com.sporligi.yonetimsistemi.dto;

/** Maç detayında bir takımın oyuncu özeti (PlayerMatchStatRepository.takimOzetleri). */
public interface MacTakimOzeti {

    Long getTeamId();

    Integer getOyuncuSayisi();

    /** "Ali Yılmaz 2, Can Demir 1"; gol/sayı yoksa null. */
    String getGolcular();

    /** "Ali Yılmaz 1"; asist yoksa null. */
    String getAsistler();
}
