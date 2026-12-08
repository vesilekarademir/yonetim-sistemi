package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Team;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TeamRepository extends JpaRepository<Team, Long> {

    /** Turnuvaya henüz başvurmamış takımlar (başvuru formundaki açılır liste), Türkçe alfabe sırasıyla. */
    @Query(value = """
            SELECT t.*
              FROM teams t
             WHERE NOT EXISTS (SELECT 1 FROM tournament_teams tt
                                WHERE tt.team_id = t.id AND tt.tournament_id = :turnuvaId)
             ORDER BY t.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<Team> basvurmamisTakimlar(@Param("turnuvaId") Long turnuvaId);

    /** Turnuvanın onaylı takımları, Türkçe alfabe sırasıyla (fikstür üretiminin varsayılan sırası). */
    @Query(value = """
            SELECT t.*
              FROM teams t
              JOIN tournament_teams tt ON tt.team_id = t.id
             WHERE tt.tournament_id = :turnuvaId
               AND tt.status = 'ONAYLANDI'
             ORDER BY t.name COLLATE "tr-TR-x-icu", t.id
            """, nativeQuery = true)
    List<Team> onayliTakimlar(@Param("turnuvaId") Long turnuvaId);
}
