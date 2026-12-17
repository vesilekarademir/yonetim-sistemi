package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.SahaListeSatiri;
import com.sporligi.yonetimsistemi.dto.SlotSatiri;
import com.sporligi.yonetimsistemi.dto.TakvimSatiri;
import com.sporligi.yonetimsistemi.entity.Venue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface VenueRepository extends JpaRepository<Venue, Long> {

    /** Saha bu spor türüne uygun mu (venue_sports, V7)? DB tarafı: trg_matches_venue_sport, SL007. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM venue_sports
                            WHERE venue_id = :sahaId AND sport_type = :spor)
            """, nativeQuery = true)
    boolean sporaUygun(@Param("sahaId") Long sahaId, @Param("spor") String spor);

    /** Spor türüne uygun sahalar (venue_sports ile JOIN), Türkçe alfabe sırasıyla. */
    @Query(value = """
            SELECT v.*
              FROM venues v
              JOIN venue_sports vs ON vs.venue_id = v.id
             WHERE vs.sport_type = :spor
             ORDER BY v.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<Venue> uygunSahalar(@Param("spor") String spor);

    /**
     * Sahanın verilen gündeki dolu saatleri: tüm turnuvalardaki iptal edilmemiş maçlar
     * (saha slotu turnuvadan bağımsızdır, ux_matches_venue_slot). Maç ve takım adları JOIN ile gelir.
     */
    @Query(value = """
            SELECT m.id         AS "matchId",
                   m.match_time AS "matchTime",
                   v.name       AS "venueName",
                   t.name       AS "tournamentName",
                   ev.name      AS "homeTeam",
                   dep.name     AS "awayTeam"
              FROM matches m
              JOIN venues v      ON v.id = m.venue_id
              JOIN tournaments t ON t.id = m.tournament_id
              JOIN teams ev      ON ev.id = m.home_team_id
              JOIN teams dep     ON dep.id = m.away_team_id
             WHERE m.venue_id = :sahaId
               AND m.match_date = :tarih
               AND m.status <> 'IPTAL'
             ORDER BY m.match_time
            """, nativeQuery = true)
    List<SlotSatiri> doluSaatler(@Param("sahaId") Long sahaId, @Param("tarih") LocalDate tarih);

    /** Turnuvanın verilen gündeki iptal edilmemiş maçları (aynı gün kuralı, SL001, önceden görülsün diye). */
    @Query(value = """
            SELECT m.id         AS "matchId",
                   m.match_time AS "matchTime",
                   v.name       AS "venueName",
                   t.name       AS "tournamentName",
                   ev.name      AS "homeTeam",
                   dep.name     AS "awayTeam"
              FROM matches m
              JOIN venues v      ON v.id = m.venue_id
              JOIN tournaments t ON t.id = m.tournament_id
              JOIN teams ev      ON ev.id = m.home_team_id
              JOIN teams dep     ON dep.id = m.away_team_id
             WHERE m.tournament_id = :turnuvaId
               AND m.match_date = :tarih
               AND m.status <> 'IPTAL'
             ORDER BY m.match_time, v.name
            """, nativeQuery = true)
    List<SlotSatiri> gununMaclari(@Param("turnuvaId") Long turnuvaId, @Param("tarih") LocalDate tarih);

    /** Bütün sahalar, Türkçe alfabe sırasıyla (seçim kutuları). */
    @Query(value = "SELECT * FROM venues ORDER BY name COLLATE \"tr-TR-x-icu\", id", nativeQuery = true)
    List<Venue> alfabetik();

    /** Aynı ad (Türkçe büyük-küçük harf farkı gözetmeden) başka bir sahada var mı; id 0 ise yeni saha. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM venues
                            WHERE lower(name COLLATE "tr-TR-x-icu") = lower(CAST(:ad AS text) COLLATE "tr-TR-x-icu")
                              AND id <> :haric)
            """, nativeQuery = true)
    boolean adKullaniliyor(@Param("ad") String ad, @Param("haric") Long haric);

    /**
     * Saha listesi. Sporlar alt sorguda string_agg ile birleşir (maçlarla aynı JOIN'de olsaydı
     * satırlar çoğalırdı); maç sayıları LEFT JOIN + COUNT FILTER ile.
     */
    @Query(value = """
            SELECT v.id               AS "id",
                   v.name             AS "ad",
                   v.campus_location  AS "konum",
                   v.capacity         AS "kapasite",
                   (SELECT string_agg(vs.sport_type, ',' ORDER BY vs.sport_type)
                      FROM venue_sports vs WHERE vs.venue_id = v.id)                              AS "sporlar",
                   COUNT(m.id) FILTER (WHERE m.status <> 'IPTAL')                                 AS "aktifMac",
                   COUNT(m.id) FILTER (WHERE m.status = 'PLANLANDI' AND m.match_date >= :bugun)   AS "yaklasanMac",
                   COUNT(m.id)                                                                    AS "tumMac"
              FROM venues v
              LEFT JOIN matches m ON m.venue_id = v.id
             GROUP BY v.id, v.name, v.campus_location, v.capacity
             ORDER BY v.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<SahaListeSatiri> sahaListesi(@Param("bugun") LocalDate bugun);

    /** Sahaya atanmış bütün maçlar (IPTAL dahil): fk_matches_venue silmeyi engeller. */
    @Query(value = "SELECT COUNT(*) FROM matches WHERE venue_id = :sahaId", nativeQuery = true)
    long macSayisi(@Param("sahaId") Long sahaId);

    /** Sahadaki, verilen spor türündeki iptal edilmemiş maç sayısı (spor türü kaldırılırsa SL007 ile çelişir). */
    @Query(value = """
            SELECT COUNT(*)
              FROM matches m
              JOIN tournaments t ON t.id = m.tournament_id
             WHERE m.venue_id = :sahaId
               AND t.sport_type = :spor
               AND m.status <> 'IPTAL'
            """, nativeQuery = true)
    long sporMacSayisi(@Param("sahaId") Long sahaId, @Param("spor") String spor);

    /**
     * Haftalık takvim ızgarası: 7 gün (generate_series) × saat dilimleri (ilkSaat–sonSaat arası tam saatler,
     * artı o hafta bu aralığın dışında maç olan saatler). LEFT JOIN ile boş slotlar da bir satır olarak gelir.
     * Maç, başladığı saatin dilimine düşer (14:30 → 14:00). İptal edilen maçlar slotu boşaltır.
     */
    @Query(value = """
            WITH gunler AS (
                SELECT CAST(g AS date) AS gun
                  FROM generate_series(CAST(:pazartesi AS date), CAST(:pazartesi AS date) + 6, interval '1 day') AS g
            ),
            saatler AS (
                SELECT make_time(h, 0, 0) AS saat
                  FROM generate_series(:ilkSaat, :sonSaat) AS h
                UNION
                SELECT make_time(CAST(EXTRACT(hour FROM m.match_time) AS int), 0, 0)
                  FROM matches m
                 WHERE m.venue_id = :sahaId
                   AND m.match_date BETWEEN CAST(:pazartesi AS date) AND CAST(:pazartesi AS date) + 6
                   AND m.match_time IS NOT NULL
                   AND m.status <> 'IPTAL'
            )
            SELECT g.gun AS "gun", s.saat AS "saat", CAST(:sahaId AS bigint) AS "sahaId", CAST(NULL AS text) AS "saha",
                   m.id AS "matchId", m.match_time AS "matchTime", m.status AS "durum",
                   t.id AS "turnuvaId", t.name AS "turnuva", t.sport_type AS "sporTuru",
                   ev.name AS "evTakim", dep.name AS "depTakim", r.home_score AS "evSkor", r.away_score AS "depSkor",
                   rv.id AS "randevuId", rv.purpose AS "randevuAmac", ru.username AS "randevuSahibi"
              FROM gunler g
             CROSS JOIN saatler s
              LEFT JOIN matches m       ON m.venue_id = :sahaId
                                       AND m.match_date = g.gun
                                       AND m.status <> 'IPTAL'
                                       AND make_time(CAST(EXTRACT(hour FROM m.match_time) AS int), 0, 0) = s.saat
              LEFT JOIN tournaments t   ON t.id = m.tournament_id
              LEFT JOIN teams ev        ON ev.id = m.home_team_id
              LEFT JOIN teams dep       ON dep.id = m.away_team_id
              LEFT JOIN match_results r ON r.match_id = m.id
              LEFT JOIN venue_reservations rv ON rv.venue_id = :sahaId
                                       AND rv.reservation_date = g.gun
                                       AND rv.start_time = s.saat
                                       AND rv.status = 'AKTIF'
              LEFT JOIN users ru        ON ru.id = rv.user_id
             ORDER BY s.saat, g.gun, m.match_time, m.id
            """, nativeQuery = true)
    List<TakvimSatiri> haftalikTakvim(@Param("sahaId") Long sahaId, @Param("pazartesi") LocalDate pazartesi,
                                      @Param("ilkSaat") int ilkSaat, @Param("sonSaat") int sonSaat);

    /** Günlük doluluk ızgarası: bütün sahalar × saat dilimleri (haftalık takvimle aynı kurallar). */
    @Query(value = """
            WITH saatler AS (
                SELECT make_time(h, 0, 0) AS saat
                  FROM generate_series(:ilkSaat, :sonSaat) AS h
                UNION
                SELECT make_time(CAST(EXTRACT(hour FROM m.match_time) AS int), 0, 0)
                  FROM matches m
                 WHERE m.match_date = :tarih
                   AND m.match_time IS NOT NULL
                   AND m.venue_id IS NOT NULL
                   AND m.status <> 'IPTAL'
            )
            SELECT CAST(:tarih AS date) AS "gun", s.saat AS "saat", v.id AS "sahaId", v.name AS "saha",
                   m.id AS "matchId", m.match_time AS "matchTime", m.status AS "durum",
                   t.id AS "turnuvaId", t.name AS "turnuva", t.sport_type AS "sporTuru",
                   ev.name AS "evTakim", dep.name AS "depTakim", r.home_score AS "evSkor", r.away_score AS "depSkor",
                   rv.id AS "randevuId", rv.purpose AS "randevuAmac", ru.username AS "randevuSahibi"
              FROM venues v
             CROSS JOIN saatler s
              LEFT JOIN matches m       ON m.venue_id = v.id
                                       AND m.match_date = :tarih
                                       AND m.status <> 'IPTAL'
                                       AND make_time(CAST(EXTRACT(hour FROM m.match_time) AS int), 0, 0) = s.saat
              LEFT JOIN tournaments t   ON t.id = m.tournament_id
              LEFT JOIN teams ev        ON ev.id = m.home_team_id
              LEFT JOIN teams dep       ON dep.id = m.away_team_id
              LEFT JOIN match_results r ON r.match_id = m.id
              LEFT JOIN venue_reservations rv ON rv.venue_id = v.id
                                       AND rv.reservation_date = :tarih
                                       AND rv.start_time = s.saat
                                       AND rv.status = 'AKTIF'
              LEFT JOIN users ru        ON ru.id = rv.user_id
             ORDER BY s.saat, v.name COLLATE "tr-TR-x-icu", v.id, m.match_time, m.id
            """, nativeQuery = true)
    List<TakvimSatiri> gunlukTakvim(@Param("tarih") LocalDate tarih,
                                    @Param("ilkSaat") int ilkSaat, @Param("sonSaat") int sonSaat);
}
