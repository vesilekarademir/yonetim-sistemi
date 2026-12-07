package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

/**
 * Oyuncunun bir maçtaki istatistiği. goals: futbolda gol, basketbol/voleybolda sayı.
 * Takımın maçta oynadığı ve oyuncunun maç tarihinde kadroda olduğu
 * trg_player_match_stats_check trigger'ı ile denetlenir.
 */
@Entity
@Table(name = "player_match_stats")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlayerMatchStat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_id", nullable = false)
    private Match match;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;

    @Column(nullable = false)
    @Builder.Default
    private Integer goals = 0;

    @Column(nullable = false)
    @Builder.Default
    private Integer assists = 0;

    // 1.0 - 10.0 (ck_player_match_stats_rating)
    @Column(precision = 3, scale = 1)
    private BigDecimal rating;
}
