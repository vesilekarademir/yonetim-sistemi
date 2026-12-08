package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/** Takımın turnuvaya başvurusu / kaydı. (tournament_id, team_id) tekildir. */
@Entity
@Table(name = "tournament_teams")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TournamentTeam {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tournament_id", nullable = false)
    private Tournament tournament;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private RegistrationStatus status = RegistrationStatus.BEKLEMEDE;

    @Column(name = "applied_at", nullable = false)
    @Builder.Default
    private LocalDateTime appliedAt = LocalDateTime.now();

    /** Ret gerekçesi (isteğe bağlı; yalnızca REDDEDILDI başvuruda, ck_tournament_teams_review). */
    @Column(name = "review_note", length = 500)
    private String reviewNote;

    /** Karar (onay/ret) zamanı; BEKLEMEDE başvuruda boştur. */
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
}
