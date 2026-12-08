package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Match;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;

public interface MatchRepository extends JpaRepository<Match, Long> {

    /** Maç satırını SELECT … FOR UPDATE ile okur: aynı maça eşzamanlı sonuç girişi/düzeltmesi sıraya girer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Match m WHERE m.id = :id")
    Optional<Match> kilitliBul(@Param("id") Long id);

    /**
     * Aynı turnuvada aynı gün kuralının servis tarafı (DB tarafı: trg_matches_same_day, SL001).
     * İki takımdan biri o turnuvada o gün iptal edilmemiş başka bir maçta var mı?
     * excludeMatchId: güncellenen maçın kendisi (yeni maç için 0).
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.tournament.id = :tournamentId
               AND m.matchDate = :matchDate
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.id <> :excludeMatchId
               AND (m.homeTeam.id IN (:homeTeamId, :awayTeamId)
                 OR m.awayTeam.id IN (:homeTeamId, :awayTeamId))
            """)
    boolean existsByTeamAndMatchDate(@Param("tournamentId") Long tournamentId,
                                     @Param("homeTeamId") Long homeTeamId,
                                     @Param("awayTeamId") Long awayTeamId,
                                     @Param("matchDate") LocalDate matchDate,
                                     @Param("excludeMatchId") long excludeMatchId);

    /**
     * Saha müsaitliği (DB tarafı: ux_matches_venue_slot). Aynı saha, tarih ve saatte
     * iptal edilmemiş başka bir maç var mı? Turnuvadan bağımsızdır.
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.venue.id = :venueId
               AND m.matchDate = :matchDate
               AND m.matchTime = :matchTime
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.id <> :excludeMatchId
            """)
    boolean existsVenueSlotTaken(@Param("venueId") Long venueId,
                                 @Param("matchDate") LocalDate matchDate,
                                 @Param("matchTime") LocalTime matchTime,
                                 @Param("excludeMatchId") long excludeMatchId);

    List<Match> findByTournamentId(Long tournamentId);

    long countByTournamentId(Long tournamentId);

    /** Turnuvada iptal edilmemiş maç var mı (fikstür oluşmuş mu)? DB tarafı: trg_tournament_teams_rules, SL004. */
    boolean existsByTournamentIdAndStatusNot(Long tournamentId, com.sporligi.yonetimsistemi.entity.MatchStatus status);

    /**
     * Turnuvanın tarih aralığı daraltılırken: iptal edilmemiş, tarihli bir maç yeni aralığın dışında kalıyor mu?
     * (MatchService maç tarihini turnuva aralığında tutar; düzenleme bu kuralı bozmamalı.)
     */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.tournament.id = :tournamentId
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.matchDate IS NOT NULL
               AND (m.matchDate < :baslangic OR m.matchDate > :bitis)
            """)
    boolean existsMatchOutsideRange(@Param("tournamentId") Long tournamentId,
                                    @Param("baslangic") LocalDate baslangic,
                                    @Param("bitis") LocalDate bitis);

    /** Turnuvada verilen durumlardan birinde maç var mı (ör. PLANLANDI/OYNANDI: fikstür yeniden oluşturulamaz)? */
    boolean existsByTournamentIdAndStatusIn(Long tournamentId, java.util.Collection<com.sporligi.yonetimsistemi.entity.MatchStatus> statuses);

    /**
     * Fikstür yeniden oluşturulurken turnuvanın tüm maçlarını siler (FixtureService yalnızca TASLAK/IPTAL
     * maç varken çağırır). Sonuç ve istatistik satırları FK'deki ON DELETE CASCADE ile gider.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM matches WHERE tournament_id = :tournamentId", nativeQuery = true)
    int turnuvaMaclariniSil(@Param("tournamentId") Long tournamentId);

    /**
     * Fikstür ekranı: turnuvanın maçları tur sırasıyla; ev ve deplasman takımı (teams'e iki JOIN),
     * saha (LEFT JOIN, TASLAK maçta yok) ve skor (LEFT JOIN, yalnızca oynanmış maçta var).
     * tur, durum ve macId isteğe bağlı filtrelerdir (NULL ise uygulanmaz).
     */
    @Query(value = """
            SELECT m.id           AS "id",
                   m.round_no     AS "roundNo",
                   ev.name        AS "homeTeam",
                   dep.name       AS "awayTeam",
                   m.home_team_id AS "homeTeamId",
                   m.away_team_id AS "awayTeamId",
                   m.status       AS "status",
                   m.venue_id     AS "venueId",
                   v.name         AS "venueName",
                   m.match_date   AS "matchDate",
                   m.match_time   AS "matchTime",
                   r.home_score   AS "homeScore",
                   r.away_score   AS "awayScore"
              FROM matches m
              JOIN teams ev  ON ev.id  = m.home_team_id
              JOIN teams dep ON dep.id = m.away_team_id
              LEFT JOIN venues v        ON v.id = m.venue_id
              LEFT JOIN match_results r ON r.match_id = m.id
             WHERE m.tournament_id = :tournamentId
               AND (CAST(:tur AS INTEGER)   IS NULL OR m.round_no = CAST(:tur AS INTEGER))
               AND (CAST(:durum AS VARCHAR) IS NULL OR m.status = CAST(:durum AS VARCHAR))
               AND (CAST(:macId AS BIGINT)  IS NULL OR m.id = CAST(:macId AS BIGINT))
             ORDER BY m.round_no, m.match_date NULLS LAST, m.match_time NULLS LAST, m.id
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.FiksturSatiri> fiksturListesi(@Param("tournamentId") Long tournamentId,
                                                                        @Param("tur") Integer tur,
                                                                        @Param("durum") String durum,
                                                                        @Param("macId") Long macId);

    default List<com.sporligi.yonetimsistemi.dto.FiksturSatiri> fiksturListesi(Long tournamentId) {
        return fiksturListesi(tournamentId, null, null, null);
    }

    /** Maçın turnuvası (kilit, maç entity'si okunmadan önce alınabilsin diye). */
    @Query("SELECT m.tournament.id FROM Match m WHERE m.id = :macId")
    java.util.Optional<Long> turnuvaIdBul(@Param("macId") Long macId);

    /** Aynı tur kuralının servis tarafı (DB tarafı: trg_matches_same_round, SL006). */
    @Query("""
            SELECT COUNT(m) > 0 FROM Match m
             WHERE m.tournament.id = :tournamentId
               AND m.roundNo = :turNo
               AND m.status <> com.sporligi.yonetimsistemi.entity.MatchStatus.IPTAL
               AND m.id <> :excludeMatchId
               AND (m.homeTeam.id IN (:homeTeamId, :awayTeamId)
                 OR m.awayTeam.id IN (:homeTeamId, :awayTeamId))
            """)
    boolean existsByTeamInRound(@Param("tournamentId") Long tournamentId,
                                @Param("homeTeamId") Long homeTeamId,
                                @Param("awayTeamId") Long awayTeamId,
                                @Param("turNo") Integer turNo,
                                @Param("excludeMatchId") long excludeMatchId);

    /** Otomatik planlamanın girdisi: turnuvanın TASLAK maçları, tur ve id sırasıyla. */
    List<Match> findByTournamentIdAndStatusOrderByRoundNoAscIdAsc(Long tournamentId,
                                                                  com.sporligi.yonetimsistemi.entity.MatchStatus status);

    /**
     * Planlama ilerlemesi: tek satır, COUNT(*) FILTER ile. İptal maçlar toplamdan düşülür;
     * PLANLANDI ve OYNANDI maçlar "planlanmış" sayılır.
     */
    @Query(value = """
            SELECT COUNT(*) FILTER (WHERE m.status <> 'IPTAL')                     AS "toplam",
                   COUNT(*) FILTER (WHERE m.status IN ('PLANLANDI', 'OYNANDI'))    AS "planlanan",
                   COUNT(*) FILTER (WHERE m.status = 'TASLAK')                     AS "taslak",
                   COUNT(*) FILTER (WHERE m.status = 'OYNANDI')                    AS "oynanan",
                   COUNT(*) FILTER (WHERE m.status = 'IPTAL')                      AS "iptal"
              FROM matches m
             WHERE m.tournament_id = :tournamentId
            """, nativeQuery = true)
    com.sporligi.yonetimsistemi.dto.PlanlamaOzeti planlamaOzeti(@Param("tournamentId") Long tournamentId);

    /**
     * Durum filtresinin sayıları (seçili tur içinde). Dört durum sabit bir VALUES listesinden gelir ve
     * maçlara LEFT JOIN ile bağlanır (maçı olmayan durum 0 döner); GROUPING SETS'in () kümesi toplamı verir.
     */
    @Query(value = """
            SELECT s.durum     AS "durum",
                   COUNT(m.id) AS "sayi"
              FROM (VALUES ('TASLAK', 1), ('PLANLANDI', 2), ('OYNANDI', 3), ('IPTAL', 4)) AS s(durum, sira)
              LEFT JOIN matches m
                     ON m.status = s.durum
                    AND m.tournament_id = :tournamentId
                    AND (CAST(:tur AS INTEGER) IS NULL OR m.round_no = CAST(:tur AS INTEGER))
             GROUP BY GROUPING SETS ((s.sira, s.durum), ())
             ORDER BY s.sira NULLS FIRST
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.MacDurumSayisi> durumSayilari(@Param("tournamentId") Long tournamentId,
                                                                        @Param("tur") Integer tur);

    /**
     * Tur özetleri: GROUP BY round_no; iptal edilmemiş maçların ilk ve son tarihi (FILTER ile MIN/MAX).
     * Tur başlıklarındaki tarihler, tur seçimi ve otomatik planlamanın tur sırası bundan gelir.
     */
    @Query(value = """
            SELECT m.round_no                                         AS "roundNo",
                   MIN(m.match_date) FILTER (WHERE m.status <> 'IPTAL') AS "ilkTarih",
                   MAX(m.match_date) FILTER (WHERE m.status <> 'IPTAL') AS "sonTarih",
                   COUNT(*)                                           AS "macSayisi"
              FROM matches m
             WHERE m.tournament_id = :tournamentId
             GROUP BY m.round_no
             ORDER BY m.round_no
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.TurBilgisi> turBilgileri(@Param("tournamentId") Long tournamentId);

    /** Otomatik planlama: tarih aralığındaki dolu saha slotları (tüm turnuvalar, iptal hariç). */
    @Query(value = """
            SELECT m.venue_id AS "venueId", m.match_date AS "matchDate", m.match_time AS "matchTime"
              FROM matches m
             WHERE m.venue_id IS NOT NULL
               AND m.status <> 'IPTAL'
               AND m.match_date BETWEEN :baslangic AND :bitis
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.DoluSlot> doluSlotlar(@Param("baslangic") LocalDate baslangic,
                                                                @Param("bitis") LocalDate bitis);

    /** Otomatik planlama: turnuvada takımların maçı olan günler (ev ve deplasman UNION ile, iptal hariç). */
    @Query(value = """
            SELECT home_team_id AS "teamId", match_date AS "matchDate"
              FROM matches
             WHERE tournament_id = :tournamentId AND status <> 'IPTAL'
               AND match_date BETWEEN :baslangic AND :bitis
            UNION
            SELECT away_team_id, match_date
              FROM matches
             WHERE tournament_id = :tournamentId AND status <> 'IPTAL'
               AND match_date BETWEEN :baslangic AND :bitis
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.TakimGunu> takimGunleri(@Param("tournamentId") Long tournamentId,
                                                                  @Param("baslangic") LocalDate baslangic,
                                                                  @Param("bitis") LocalDate bitis);

    /**
     * Bay geçen takımlar: turnuvanın her turu (maçlardaki farklı round_no değerleri) ile onaylı takımlar
     * CROSS JOIN ile eşlenir; o turda ev ya da deplasman olarak hiçbir maçı olmayan (NOT EXISTS) takım
     * o turda bay geçmiştir. İptal maçlar da sayılır: maçı iptal edilen takım bay değildir.
     * Ayrı bir tablo tutulmaz; fikstürden sonra onaylı takımlar değişemediği için (SL004) sonuç tutarlıdır.
     */
    @Query(value = """
            SELECT tur.round_no AS "roundNo",
                   t.name       AS "teamName"
              FROM (SELECT DISTINCT round_no FROM matches WHERE tournament_id = :tournamentId) AS tur
             CROSS JOIN tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
             WHERE tt.tournament_id = :tournamentId
               AND tt.status = 'ONAYLANDI'
               AND NOT EXISTS (SELECT 1
                                 FROM matches m
                                WHERE m.tournament_id = :tournamentId
                                  AND m.round_no = tur.round_no
                                  AND tt.team_id IN (m.home_team_id, m.away_team_id))
             ORDER BY tur.round_no, t.name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<com.sporligi.yonetimsistemi.dto.BaySatiri> bayGecenler(@Param("tournamentId") Long tournamentId);
}
