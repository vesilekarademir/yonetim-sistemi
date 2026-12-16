package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.KadroKaydi;
import com.sporligi.yonetimsistemi.entity.TeamPlayer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Kadro kayıtları (team_players). Aktif kayıt left_at IS NULL olandır; bir oyuncunun tek aktif kaydı olur
 * (ux_team_players_active_player), aktif kadroda bir forma numarası tek oyuncudadır (ux_team_players_active_jersey).
 */
public interface TeamPlayerRepository extends JpaRepository<TeamPlayer, Long> {

    Optional<TeamPlayer> findByPlayerIdAndLeftAtIsNull(Long playerId);

    boolean existsByTeamIdAndJerseyNumberAndLeftAtIsNull(Long teamId, Integer jerseyNumber);

    /** Oyuncunun en son ayrılış günü (geçmiş kayıtlar); yeni kayıt bundan önce başlayamaz. */
    @Query("SELECT MAX(tp.leftAt) FROM TeamPlayer tp WHERE tp.player.id = :oyuncuId AND tp.leftAt IS NOT NULL")
    Optional<LocalDate> sonAyrilis(@Param("oyuncuId") Long oyuncuId);

    /** Takımın aktif kadrosu: forma numarasına, sonra Türkçe ada göre. */
    @Query(value = """
            SELECT tp.id AS "id", tp.team_id AS "teamId", t.name AS "takim",
                   p.id AS "playerId", p.first_name || ' ' || p.last_name AS "oyuncu",
                   tp.jersey_number AS "forma", tp.joined_at AS "joinedAt", tp.left_at AS "leftAt"
              FROM team_players tp
              JOIN players p ON p.id = tp.player_id
              JOIN teams t   ON t.id = tp.team_id
             WHERE tp.team_id = :takimId
               AND tp.left_at IS NULL
             ORDER BY tp.jersey_number NULLS LAST, p.last_name COLLATE "tr-TR-x-icu", p.first_name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<KadroKaydi> aktifKadro(@Param("takimId") Long takimId);

    /** Takımdan ayrılmış oyuncular (kadro geçmişi), en son ayrılan üstte. */
    @Query(value = """
            SELECT tp.id AS "id", tp.team_id AS "teamId", t.name AS "takim",
                   p.id AS "playerId", p.first_name || ' ' || p.last_name AS "oyuncu",
                   tp.jersey_number AS "forma", tp.joined_at AS "joinedAt", tp.left_at AS "leftAt"
              FROM team_players tp
              JOIN players p ON p.id = tp.player_id
              JOIN teams t   ON t.id = tp.team_id
             WHERE tp.team_id = :takimId
               AND tp.left_at IS NOT NULL
             ORDER BY tp.left_at DESC, p.last_name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<KadroKaydi> kadroGecmisi(@Param("takimId") Long takimId);

    /** Oyuncunun takım geçmişi (aktif kayıt dahil), katılış sırasıyla. */
    @Query(value = """
            SELECT tp.id AS "id", tp.team_id AS "teamId", t.name AS "takim",
                   p.id AS "playerId", p.first_name || ' ' || p.last_name AS "oyuncu",
                   tp.jersey_number AS "forma", tp.joined_at AS "joinedAt", tp.left_at AS "leftAt"
              FROM team_players tp
              JOIN players p ON p.id = tp.player_id
              JOIN teams t   ON t.id = tp.team_id
             WHERE tp.player_id = :oyuncuId
             ORDER BY tp.joined_at, tp.id
            """, nativeQuery = true)
    List<KadroKaydi> oyuncuGecmisi(@Param("oyuncuId") Long oyuncuId);

    /**
     * Oyuncunun belirli bir günden itibaren (o gün dahil) belirli bir takım adına istatistiği olan maçlar.
     * Ayrılış günü D ise oyuncu D'de artık takımda sayılmaz; D ve sonrasındaki istatistikler SL003 ile çelişir.
     * Sonuç: "dd.MM.yyyy Ev – Deplasman" metinleri, tarih sırasıyla.
     */
    @Query(value = """
            SELECT to_char(m.match_date, 'DD.MM.YYYY') || ' ' || ev.name || ' – ' || dep.name
              FROM player_match_stats s
              JOIN matches m  ON m.id = s.match_id
              JOIN teams ev   ON ev.id = m.home_team_id
              JOIN teams dep  ON dep.id = m.away_team_id
             WHERE s.player_id = :oyuncuId
               AND s.team_id = :takimId
               AND m.match_date >= :gun
             ORDER BY m.match_date, m.id
            """, nativeQuery = true)
    List<String> gundenSonraIstatistikler(@Param("oyuncuId") Long oyuncuId, @Param("takimId") Long takimId,
                                          @Param("gun") LocalDate gun);
}
