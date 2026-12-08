package com.sporligi.yonetimsistemi.dto;

/** Bir turda bay geçen (o turda maçı olmayan) onaylı takım (MatchRepository.bayGecenler). */
public interface BaySatiri {

    Integer getRoundNo();

    String getTeamName();
}
