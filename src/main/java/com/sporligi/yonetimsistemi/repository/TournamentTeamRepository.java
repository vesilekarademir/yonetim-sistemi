package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.TournamentTeam;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TournamentTeamRepository extends JpaRepository<TournamentTeam, Long> {

    List<TournamentTeam> findByTournamentId(Long tournamentId);

    long countByTournamentId(Long tournamentId);

    /** Takımın turnuvadaki başvurusu verilen durumda mı (ör. ONAYLANDI)? Serviste kontrol edilir, DB'de değil. */
    boolean existsByTournamentIdAndTeamIdAndStatus(Long tournamentId, Long teamId, RegistrationStatus status);
}
