package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.PuanSatiri;
import com.sporligi.yonetimsistemi.entity.Tournament;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Puan tablosu: tamamen veritabanında, tek bir native SQL sorgusuyla hesaplanır
 * (JOIN + GROUP BY + aggregate). Java tarafında toplama yapılmaz.
 * Takım × maç satırları V10'daki v_takim_mac_sonuclari VIEW'undan gelir.
 *
 * Yalnızca okuma yapar; bu yüzden CRUD metodu olmayan Repository arayüzünden türetilir.
 * Açıklama: docs/rapor-notlari.md, "Puan tablosu sorgusu satır satır".
 */
public interface StandingRepository extends Repository<Tournament, Long> {

    @Query(nativeQuery = true, value = """
            -- v_takim_mac_sonuclari (V10): her OYNANDI maç için ev ve deplasman gözünden iki satır
            SELECT t.id                                                AS "teamId",
                   t.name                                              AS "teamName",
                   t.faculty_or_city                                   AS "facultyOrCity",
                   COUNT(s.team_id)                                    AS "played",
                   SUM(CASE WHEN s.sonuc = 'G' THEN 1 ELSE 0 END)      AS "won",
                   SUM(CASE WHEN s.sonuc = 'B' THEN 1 ELSE 0 END)      AS "drawn",
                   SUM(CASE WHEN s.sonuc = 'M' THEN 1 ELSE 0 END)      AS "lost",
                   COALESCE(SUM(s.atilan), 0)                          AS "goalsFor",
                   COALESCE(SUM(s.yenilen), 0)                         AS "goalsAgainst",
                   COALESCE(SUM(s.atilan - s.yenilen), 0)              AS "goalDifference",
                   SUM(CASE
                         -- Puan kuralı spor türüne göre (tournaments.sport_type, ck_tournaments_sport_type)
                         --   FUTBOL    G 3 / B 1 / M 0
                         --   BASKETBOL G 2 / M 1   (beraberlik olmaz; olursa 0)
                         --   VOLEYBOL  G 3 / M 0   (beraberlik olmaz; olursa 0)
                         WHEN s.sonuc = 'G' THEN CASE tr.sport_type WHEN 'BASKETBOL' THEN 2 ELSE 3 END
                         WHEN s.sonuc = 'B' THEN CASE tr.sport_type WHEN 'FUTBOL'    THEN 1 ELSE 0 END
                         WHEN s.sonuc = 'M' THEN CASE tr.sport_type WHEN 'BASKETBOL' THEN 1 ELSE 0 END
                         ELSE 0   -- hiç maçı olmayan takımın LEFT JOIN satırı (s.* NULL)
                       END)                                            AS "points"
              FROM tournament_teams tt
              JOIN tournaments tr ON tr.id = tt.tournament_id
              JOIN teams t        ON t.id  = tt.team_id
              -- Turnuva koşulu ON'da: WHERE'e yazılsaydı maçı olmayan takımın NULL satırı elenirdi
              LEFT JOIN v_takim_mac_sonuclari s
                     ON s.team_id = tt.team_id
                    AND s.tournament_id = tt.tournament_id
             WHERE tt.tournament_id = :turnuvaId
               AND tt.status = 'ONAYLANDI'
             GROUP BY t.id, t.name, t.faculty_or_city
             ORDER BY "points" DESC, "goalDifference" DESC, "goalsFor" DESC,
                      t.name COLLATE "tr-TR-x-icu"
            """)
    List<PuanSatiri> puanDurumu(@Param("turnuvaId") Long turnuvaId);
}
