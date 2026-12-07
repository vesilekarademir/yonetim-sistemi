package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;

/**
 * Kadro kaydı ve transfer geçmişi.
 * Aktif kayıt: leftAt == null. Bir oyuncunun tek aktif kaydı olabilir (ux_team_players_active_player).
 * leftAt: ayrılış günü; oyuncu o gün artık bu takımda sayılmaz.
 */
@Entity
@Table(name = "team_players")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TeamPlayer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @Column(name = "jersey_number")
    private Integer jerseyNumber;

    @Column(name = "joined_at", nullable = false)
    @Builder.Default
    private LocalDate joinedAt = LocalDate.now();

    @Column(name = "left_at")
    private LocalDate leftAt;
}
