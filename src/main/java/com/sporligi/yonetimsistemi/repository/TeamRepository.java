package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.TakimBagimliliklari;
import com.sporligi.yonetimsistemi.dto.TakimListeSatiri;
import com.sporligi.yonetimsistemi.dto.TakimMaci;
import com.sporligi.yonetimsistemi.dto.TakimTurnuvasi;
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

    /** Bütün takımlar, Türkçe alfabe sırasıyla (seçim kutuları). */
    @Query(value = "SELECT * FROM teams ORDER BY name COLLATE \"tr-TR-x-icu\", id", nativeQuery = true)
    List<Team> alfabetik();

    /** Aynı ad (büyük-küçük harf farkı gözetmeden) başka bir takımda var mı; id 0 ise yeni takım. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM teams
                            WHERE lower(name COLLATE "tr-TR-x-icu") = lower(CAST(:ad AS text) COLLATE "tr-TR-x-icu")
                              AND id <> :haric)
            """, nativeQuery = true)
    boolean adKullaniliyor(@Param("ad") String ad, @Param("haric") Long haric);

    /**
     * Takım listesi: aktif oyuncu ve onaylı turnuva sayıları tek sorguda.
     * İki LEFT JOIN satırları çoğalttığı için COUNT(DISTINCT …) kullanılır; FILTER yalnızca ilgili satırları sayar.
     */
    @Query(value = """
            SELECT t.id                                                              AS "id",
                   t.name                                                            AS "ad",
                   t.faculty_or_city                                                 AS "fakulte",
                   COUNT(DISTINCT tp.player_id) FILTER (WHERE tp.left_at IS NULL)    AS "aktifOyuncu",
                   COUNT(DISTINCT tt.tournament_id) FILTER (WHERE tt.status = 'ONAYLANDI') AS "turnuvaSayisi"
              FROM teams t
              LEFT JOIN team_players tp     ON tp.team_id = t.id
              LEFT JOIN tournament_teams tt ON tt.team_id = t.id
             GROUP BY t.id, t.name, t.faculty_or_city
             ORDER BY t.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<TakimListeSatiri> takimListesi();

    /** Silme engelleri: maç (ev veya deplasman), başvuru (herhangi bir durumda), kadro kaydı (aktif veya geçmiş). */
    @Query(value = """
            SELECT (SELECT COUNT(*) FROM matches m WHERE :id IN (m.home_team_id, m.away_team_id)) AS "macSayisi",
                   (SELECT COUNT(*) FROM tournament_teams tt WHERE tt.team_id = :id)             AS "basvuruSayisi",
                   (SELECT COUNT(*) FROM team_players tp WHERE tp.team_id = :id)                 AS "kadroKaydi"
            """, nativeQuery = true)
    TakimBagimliliklari bagimliliklar(@Param("id") Long id);

    /** Takımın başvurduğu turnuvalar ve başvuru durumları, en yeni turnuva üstte. */
    @Query(value = """
            SELECT tr.id AS "turnuvaId", tr.name AS "turnuva", tr.sport_type AS "sporTuru",
                   tt.status AS "durum", tt.review_note AS "gerekce"
              FROM tournament_teams tt
              JOIN tournaments tr ON tr.id = tt.tournament_id
             WHERE tt.team_id = :id
             ORDER BY tr.start_date DESC NULLS LAST, tr.id DESC
            """, nativeQuery = true)
    List<TakimTurnuvasi> turnuvalari(@Param("id") Long id);

    /** Takımın tüm turnuvalardaki son 5 oynanmış maçı (v_takim_mac_sonuclari), en yeni üstte. */
    @Query(value = """
            SELECT s.match_id AS "matchId", tr.name AS "turnuva", s.match_date AS "matchDate",
                   r.name AS "rakip", s.ev_sahibi AS "evSahibi",
                   s.atilan AS "atilan", s.yenilen AS "yenilen", s.sonuc AS "sonuc"
              FROM v_takim_mac_sonuclari s
              JOIN tournaments tr ON tr.id = s.tournament_id
              JOIN teams r        ON r.id = s.rakip_id
             WHERE s.team_id = :id
             ORDER BY s.match_date DESC, s.match_time DESC, s.match_id DESC
             LIMIT 5
            """, nativeQuery = true)
    List<TakimMaci> sonMaclar(@Param("id") Long id);
}
