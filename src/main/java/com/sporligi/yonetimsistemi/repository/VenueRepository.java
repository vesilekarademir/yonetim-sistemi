package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.SlotSatiri;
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
}
