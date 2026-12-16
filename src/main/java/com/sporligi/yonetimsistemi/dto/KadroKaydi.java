package com.sporligi.yonetimsistemi.dto;

import java.time.LocalDate;

/**
 * Bir kadro kaydı (team_players): takım detayında oyuncu adıyla, oyuncu detayında takım adıyla.
 * leftAt null ise aktif kayıttır.
 */
public interface KadroKaydi {

    Long getId();

    Long getTeamId();

    String getTakim();

    Long getPlayerId();

    String getOyuncu();

    Integer getForma();

    LocalDate getJoinedAt();

    LocalDate getLeftAt();
}
