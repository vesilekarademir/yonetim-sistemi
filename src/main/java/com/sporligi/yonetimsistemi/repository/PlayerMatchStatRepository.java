package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.KadroSatiri;
import com.sporligi.yonetimsistemi.dto.MacTakimOzeti;
import com.sporligi.yonetimsistemi.dto.MacinOyuncusu;
import com.sporligi.yonetimsistemi.entity.PlayerMatchStat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PlayerMatchStatRepository extends JpaRepository<PlayerMatchStat, Long> {

    List<PlayerMatchStat> findByMatchId(Long matchId);

    /**
     * Maç tarihinde iki takımın kadrosu ve oyuncuların bu maçtaki istatistiği.
     * Kadro: joined_at <= tarih AND (left_at IS NULL OR left_at > tarih); transfer olan oyuncu
     * maç gününde hangi takımdaysa orada listelenir. Önce ev sahibi, sonra forma numarası.
     */
    @Query(value = """
            SELECT tp.team_id       AS teamId,
                   p.id             AS playerId,
                   p.first_name     AS firstName,
                   p.last_name      AS lastName,
                   tp.jersey_number AS jerseyNumber,
                   (s.id IS NOT NULL) AS oynadi,
                   s.goals          AS goals,
                   s.assists        AS assists,
                   s.rating         AS rating
              FROM matches m
              JOIN team_players tp
                ON tp.team_id IN (m.home_team_id, m.away_team_id)
               AND tp.joined_at <= m.match_date
               AND (tp.left_at IS NULL OR tp.left_at > m.match_date)
              JOIN players p ON p.id = tp.player_id
              LEFT JOIN player_match_stats s
                ON s.match_id = m.id AND s.player_id = p.id AND s.team_id = tp.team_id
             WHERE m.id = :macId
             ORDER BY (tp.team_id = m.home_team_id) DESC, tp.jersey_number NULLS LAST,
                      p.last_name COLLATE "tr-TR-x-icu", p.first_name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<KadroSatiri> macKadrosu(@Param("macId") Long macId);

    /** Takım başına gol/sayı ve asist listeleri (string_agg + FILTER, GROUP BY takım). */
    @Query(value = """
            SELECT s.team_id AS teamId,
                   count(*)  AS oyuncuSayisi,
                   string_agg(p.first_name || ' ' || p.last_name || ' ' || s.goals, ', '
                              ORDER BY s.goals DESC, p.last_name, p.first_name)
                       FILTER (WHERE s.goals > 0)   AS golcular,
                   string_agg(p.first_name || ' ' || p.last_name || ' ' || s.assists, ', '
                              ORDER BY s.assists DESC, p.last_name, p.first_name)
                       FILTER (WHERE s.assists > 0) AS asistler
              FROM player_match_stats s
              JOIN players p ON p.id = s.player_id
             WHERE s.match_id = :macId
             GROUP BY s.team_id
            """, nativeQuery = true)
    List<MacTakimOzeti> takimOzetleri(@Param("macId") Long macId);

    /**
     * Maçın oyuncusu: en yüksek puan; eşitlikte daha çok gol, sonra daha çok asist.
     * Üçünde de eşit olanların hepsi listelenir (RANK aynı sırayı verir). İstatistik yoksa adlar ve puan null.
     */
    @Query(value = """
            WITH sirali AS (
                SELECT s.player_id, s.team_id, s.rating,
                       RANK() OVER (ORDER BY s.rating DESC, s.goals DESC, s.assists DESC) AS sira
                  FROM player_match_stats s
                 WHERE s.match_id = :macId
                   AND s.rating IS NOT NULL
            )
            SELECT string_agg(p.first_name || ' ' || p.last_name || ' (' || t.name || ')', ', '
                              ORDER BY p.last_name, p.first_name) AS adlar,
                   max(s.rating) AS puan
              FROM sirali s
              JOIN players p ON p.id = s.player_id
              JOIN teams t   ON t.id = s.team_id
             WHERE s.sira = 1
            """, nativeQuery = true)
    Optional<MacinOyuncusu> macinOyuncusu(@Param("macId") Long macId);

    /** Düzeltmede eski satırlar hemen silinir (Hibernate'in INSERT'leri DELETE'ten önce yazmasını önler). */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("DELETE FROM PlayerMatchStat s WHERE s.match.id = :macId")
    int macIstatistikleriniSil(@Param("macId") Long macId);
}
