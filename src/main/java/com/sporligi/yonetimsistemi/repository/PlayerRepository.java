package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.FormNoktasi;
import com.sporligi.yonetimsistemi.dto.FormOzeti;
import com.sporligi.yonetimsistemi.dto.OyuncuListeSatiri;
import com.sporligi.yonetimsistemi.dto.OyuncuMacIstatistigi;
import com.sporligi.yonetimsistemi.dto.OyuncuSezonToplami;
import com.sporligi.yonetimsistemi.entity.Player;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    /**
     * Oyuncu satırını SELECT … FOR UPDATE ile okur: aynı oyuncu için eşzamanlı transfer, kadroya ekleme
     * ve kadrodan çıkarma sıraya girer (ikincisi ilkinin sonucunu görür).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Player p WHERE p.id = :id")
    Optional<Player> kilitliBul(@Param("id") Long id);

    /** Öğrenci numarası başka bir oyuncuda var mı; id 0 ise yeni oyuncu. */
    boolean existsByStudentNumberAndIdNot(String studentNumber, Long id);

    /**
     * Oyuncu listesi: ada veya öğrenci numarasına göre arama (Türkçe büyük-küçük harf duyarsız) ve
     * aktif takıma göre filtre. arama boş metin ise, takimId 0 ise filtre uygulanmaz.
     * Aktif kadro kaydı en fazla bir tane olduğundan LEFT JOIN satır çoğaltmaz; maç sayısı için COUNT(DISTINCT).
     */
    @Query(value = """
            SELECT p.id                                   AS "id",
                   p.first_name || ' ' || p.last_name     AS "ad",
                   p.student_number                       AS "ogrenciNo",
                   t.id                                   AS "takimId",
                   t.name                                 AS "takim",
                   tp.jersey_number                       AS "forma",
                   COUNT(DISTINCT s.match_id)             AS "macSayisi"
              FROM players p
              LEFT JOIN team_players tp      ON tp.player_id = p.id AND tp.left_at IS NULL
              LEFT JOIN teams t              ON t.id = tp.team_id
              LEFT JOIN player_match_stats s ON s.player_id = p.id
             WHERE (:arama = ''
                    OR lower((p.first_name || ' ' || p.last_name) COLLATE "tr-TR-x-icu")
                       LIKE '%' || lower(CAST(:arama AS text) COLLATE "tr-TR-x-icu") || '%'
                    OR p.student_number LIKE '%' || CAST(:arama AS text) || '%')
               AND (:takimId = 0 OR tp.team_id = :takimId)
             GROUP BY p.id, p.first_name, p.last_name, p.student_number, t.id, t.name, tp.jersey_number
             ORDER BY p.last_name COLLATE "tr-TR-x-icu", p.first_name COLLATE "tr-TR-x-icu", p.id
            """, nativeQuery = true)
    List<OyuncuListeSatiri> oyuncuListesi(@Param("arama") String arama, @Param("takimId") Long takimId);

    /** Oyuncunun maç maç istatistikleri, tarih sırasıyla (sparkline da bu sırayı kullanacak). */
    @Query(value = """
            SELECT m.id AS "matchId", m.match_date AS "matchDate", tr.name AS "turnuva", tr.sport_type AS "sporTuru",
                   t.name AS "takim", ev.name AS "evTakim", dep.name AS "depTakim",
                   r.home_score AS "evSkor", r.away_score AS "depSkor",
                   s.goals AS "gol", s.assists AS "asist", s.rating AS "puan"
              FROM player_match_stats s
              JOIN matches m          ON m.id = s.match_id
              JOIN tournaments tr     ON tr.id = m.tournament_id
              JOIN teams t            ON t.id = s.team_id
              JOIN teams ev           ON ev.id = m.home_team_id
              JOIN teams dep          ON dep.id = m.away_team_id
              LEFT JOIN match_results r ON r.match_id = m.id
             WHERE s.player_id = :oyuncuId
             ORDER BY m.match_date, m.match_time, m.id
            """, nativeQuery = true)
    List<OyuncuMacIstatistigi> macIstatistikleri(@Param("oyuncuId") Long oyuncuId);

    /**
     * Turnuva (sezon) bazında toplamlar ve spor türü toplamı. GROUP BY ROLLUP (spor, turnuva) her spor için
     * bir ara toplam (GROUPING(tr.id) = 1) ve bir genel toplam üretir. Genel toplam HAVING ile atılır:
     * futbol golü ile basketbol sayısı toplanmaz.
     */
    @Query(value = """
            SELECT tr.id                                        AS "turnuvaId",
                   CASE WHEN GROUPING(tr.id) = 1 THEN 'Toplam' ELSE MAX(tr.name) END AS "turnuva",
                   tr.sport_type                                AS "sporTuru",
                   GROUPING(tr.id) = 1                          AS "toplamSatiri",
                   COUNT(*)                                     AS "mac",
                   SUM(s.goals)                                 AS "gol",
                   SUM(s.assists)                               AS "asist",
                   ROUND(AVG(s.rating), 1)                      AS "ortalamaPuan"
              FROM player_match_stats s
              JOIN matches m      ON m.id = s.match_id
              JOIN tournaments tr ON tr.id = m.tournament_id
             WHERE s.player_id = :oyuncuId
             GROUP BY ROLLUP (tr.sport_type, tr.id)
            HAVING GROUPING(tr.sport_type) = 0
             ORDER BY tr.sport_type, GROUPING(tr.id), MIN(m.match_date)
            """, nativeQuery = true)
    List<OyuncuSezonToplami> sezonToplamlari(@Param("oyuncuId") Long oyuncuId);

    /** Oyuncunun bütün puanlı maçları, tarih sırasıyla (oyuncu detayındaki sparkline). */
    @Query(value = """
            SELECT s.player_id AS "playerId", m.id AS "matchId", m.match_date AS "matchDate",
                   CASE WHEN s.team_id = m.home_team_id THEN dep.name ELSE ev.name END AS "rakip",
                   s.rating AS "puan"
              FROM player_match_stats s
              JOIN matches m ON m.id = s.match_id AND m.status = 'OYNANDI'
              JOIN teams ev  ON ev.id = m.home_team_id
              JOIN teams dep ON dep.id = m.away_team_id
             WHERE s.player_id = :oyuncuId
               AND s.rating IS NOT NULL
             ORDER BY m.match_date, m.match_time, m.id
            """, nativeQuery = true)
    List<FormNoktasi> formNoktalari(@Param("oyuncuId") Long oyuncuId);

    /**
     * Form özeti: sezon ortalaması (bütün puanlı maçlar), son 3 maç ortalaması ve trend.
     * ROW_NUMBER() maçları yeniden eskiye numaralar; son 3 maç AVG(...) FILTER (WHERE rn <= 3) ile alınır.
     * Trend eşiği ±0,5: fark ≥ 0,5 yükseliyor, ≤ −0,5 düşüyor, arası sabit. 4 maçtan azında son 3 maç
     * sezonun neredeyse tamamı olduğu için trend gösterilmez (YETERSIZ).
     */
    @Query(value = """
            WITH p AS (
                SELECT s.rating,
                       ROW_NUMBER() OVER (ORDER BY m.match_date DESC, m.match_time DESC, m.id DESC) AS rn
                  FROM player_match_stats s
                  JOIN matches m ON m.id = s.match_id AND m.status = 'OYNANDI'
                 WHERE s.player_id = :oyuncuId
                   AND s.rating IS NOT NULL
            ),
            o AS (
                SELECT COUNT(*)                               AS mac,
                       AVG(rating)                            AS sezon,
                       AVG(rating) FILTER (WHERE rn <= 3)     AS son3
                  FROM p
            )
            SELECT mac                      AS "mac",
                   ROUND(sezon, 2)          AS "sezonOrtalamasi",
                   ROUND(son3, 2)           AS "son3Ortalamasi",
                   ROUND(son3 - sezon, 2)   AS "fark",
                   CASE WHEN mac < 4                  THEN 'YETERSIZ'
                        WHEN son3 - sezon >= 0.5      THEN 'YUKSELIYOR'
                        WHEN son3 - sezon <= -0.5     THEN 'DUSUYOR'
                        ELSE 'SABIT' END    AS "trend"
              FROM o
            """, nativeQuery = true)
    FormOzeti formOzeti(@Param("oyuncuId") Long oyuncuId);

    /** 24. adım: öğrenci hesabını bağlamak için öğrenci numarasıyla arama. */
    Optional<Player> findByStudentNumber(String studentNumber);

    /** Takım sayfasındaki "Kadroya oyuncu ekle" listesi: bu takımın aktif kadrosunda olmayan oyuncular; önce takımsızlar. */
    @Query(value = """
            SELECT p.id AS "id", p.first_name || ' ' || p.last_name AS "ad", p.student_number AS "ogrenciNo", t.name AS "takim"
            FROM players p
            LEFT JOIN team_players tp ON tp.player_id = p.id AND tp.left_at IS NULL
            LEFT JOIN teams t ON t.id = tp.team_id
            WHERE tp.team_id IS DISTINCT FROM :takimId
            ORDER BY (t.id IS NOT NULL), t.name COLLATE "tr-TR-x-icu",
                     p.first_name COLLATE "tr-TR-x-icu", p.last_name COLLATE "tr-TR-x-icu", p.id
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.KadroAdayi> kadroAdaylari(@org.springframework.data.repository.query.Param("takimId") Long takimId);
}
