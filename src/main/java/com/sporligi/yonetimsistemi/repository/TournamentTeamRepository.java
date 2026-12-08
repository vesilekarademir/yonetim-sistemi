package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.BasvuruOzetSatiri;
import com.sporligi.yonetimsistemi.dto.BasvuruSatiri;
import com.sporligi.yonetimsistemi.entity.RegistrationStatus;
import com.sporligi.yonetimsistemi.entity.TournamentTeam;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TournamentTeamRepository extends JpaRepository<TournamentTeam, Long> {

    List<TournamentTeam> findByTournamentId(Long tournamentId);

    long countByTournamentId(Long tournamentId);

    Optional<TournamentTeam> findByIdAndTournamentId(Long id, Long tournamentId);

    boolean existsByTournamentIdAndTeamId(Long tournamentId, Long teamId);

    /** Takımın turnuvadaki başvurusu verilen durumda mı (ör. ONAYLANDI)? Serviste kontrol edilir, DB'de değil. */
    boolean existsByTournamentIdAndTeamIdAndStatus(Long tournamentId, Long teamId, RegistrationStatus status);

    /**
     * Turnuvanın başvuruları, takım bilgisiyle (JOIN). durum NULL ise filtre uygulanmaz.
     * Sıra: önce bekleyenler, sonra onaylılar, sonra reddedilenler; her grupta başvuru zamanına göre.
     */
    @Query(value = """
            SELECT tt.id            AS "id",
                   t.id             AS "teamId",
                   t.name           AS "teamName",
                   t.faculty_or_city AS "facultyOrCity",
                   tt.status        AS "status",
                   tt.applied_at    AS "appliedAt",
                   tt.reviewed_at   AS "reviewedAt",
                   tt.review_note   AS "reviewNote"
              FROM tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
             WHERE tt.tournament_id = :turnuvaId
               AND (CAST(:durum AS VARCHAR) IS NULL OR tt.status = CAST(:durum AS VARCHAR))
             ORDER BY CASE tt.status WHEN 'BEKLEMEDE' THEN 0 WHEN 'ONAYLANDI' THEN 1 ELSE 2 END,
                      tt.applied_at, tt.id
            """, nativeQuery = true)
    List<BasvuruSatiri> basvuruListesi(@Param("turnuvaId") Long turnuvaId, @Param("durum") String durum);

    /**
     * Durum başına başvuru sayısı (GROUP BY). Üç durum sabit bir VALUES listesinden gelir ve başvurulara
     * LEFT JOIN ile bağlanır; böylece hiç başvurusu olmayan durum da 0 ile döner.
     * GROUPING SETS'in boş kümesi () toplam satırını (durum = NULL) SQL'de üretir.
     */
    @Query(value = """
            SELECT s.durum      AS "durum",
                   COUNT(tt.id) AS "sayi"
              FROM (VALUES ('BEKLEMEDE', 1), ('ONAYLANDI', 2), ('REDDEDILDI', 3)) AS s(durum, sira)
              LEFT JOIN tournament_teams tt
                     ON tt.status = s.durum
                    AND tt.tournament_id = :turnuvaId
             GROUP BY GROUPING SETS ((s.sira, s.durum), ())
             ORDER BY s.sira NULLS FIRST
            """, nativeQuery = true)
    List<BasvuruOzetSatiri> basvuruOzeti(@Param("turnuvaId") Long turnuvaId);

    long countByTournamentIdAndStatus(Long tournamentId, RegistrationStatus status);
}
