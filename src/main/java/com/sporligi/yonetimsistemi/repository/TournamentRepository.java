package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.TurnuvaOzeti;
import com.sporligi.yonetimsistemi.entity.Tournament;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TournamentRepository extends JpaRepository<Tournament, Long> {

    /**
     * Turnuva özeti: bir turnuva satırına başvuruları ve maçları LEFT JOIN ile bağlar, GROUP BY ile sayar.
     * LEFT JOIN sayesinde takımı ve maçı olmayan turnuva da 0 sayılarla görünür.
     * İki LEFT JOIN satırları çoğalttığı için (başvuru × maç) sayımlar COUNT(DISTINCT ...) ile yapılır;
     * duruma göre ayrım FILTER (WHERE ...) ile. Durum, verilen güne göre CASE ile hesaplanır;
     * NULL tarih o tarafta sınırsız sayılır (karşılaştırma NULL döner, ELSE'e düşer).
     */
    String OZET_SORGUSU = """
            SELECT t.id          AS "id",
                   t.name        AS "name",
                   t.sport_type  AS "sportType",
                   t.start_date  AS "startDate",
                   t.end_date    AS "endDate",
                   CASE WHEN t.start_date > :bugun THEN 'YAKLASAN'
                        WHEN t.end_date   < :bugun THEN 'TAMAMLANDI'
                        ELSE 'DEVAM_EDIYOR'
                   END AS "durum",
                   COUNT(DISTINCT tt.id) FILTER (WHERE tt.status = 'ONAYLANDI') AS "onayliTakim",
                   COUNT(DISTINCT tt.id)                                         AS "basvuru",
                   COUNT(DISTINCT m.id)                                          AS "tumMac",
                   COUNT(DISTINCT m.id)  FILTER (WHERE m.status <> 'IPTAL')      AS "toplamMac",
                   COUNT(DISTINCT m.id)  FILTER (WHERE m.status = 'OYNANDI')     AS "oynananMac",
                   COUNT(DISTINCT m.id)  FILTER (WHERE m.status = 'PLANLANDI')   AS "planliMac",
                   COUNT(DISTINCT m.id)  FILTER (WHERE m.status = 'TASLAK')      AS "taslakMac",
                   COUNT(DISTINCT m.id)  FILTER (WHERE m.status = 'IPTAL')       AS "iptalMac"
              FROM tournaments t
              LEFT JOIN tournament_teams tt ON tt.tournament_id = t.id
              LEFT JOIN matches m           ON m.tournament_id  = t.id
            """;

    /** Liste sırası: devam edenler, yaklaşanlar, tamamlananlar; ilk ikisinde erken başlayan, sonuncuda yeni biten üstte. */
    @Query(value = OZET_SORGUSU + """
             GROUP BY t.id
             ORDER BY CASE WHEN t.start_date > :bugun THEN 1
                           WHEN t.end_date   < :bugun THEN 2
                           ELSE 0 END,
                      CASE WHEN t.end_date < :bugun THEN t.end_date END DESC NULLS LAST,
                      t.start_date NULLS FIRST,
                      t.id
            """, nativeQuery = true)
    List<TurnuvaOzeti> turnuvaListesi(@Param("bugun") LocalDate bugun);

    @Query(value = OZET_SORGUSU + """
             WHERE t.id = :id
             GROUP BY t.id
            """, nativeQuery = true)
    Optional<TurnuvaOzeti> turnuvaOzeti(@Param("id") Long id, @Param("bugun") LocalDate bugun);

    /** Aynı ad (büyük-küçük harf farkı gözetmeden) başka bir turnuvada var mı? DB tarafı: ux_tournaments_name. */
    @Query("SELECT COUNT(t) > 0 FROM Tournament t WHERE lower(t.name) = lower(:ad) AND t.id <> :haricId")
    boolean adKullaniliyor(@Param("ad") String ad, @Param("haricId") long haricId);

    /** Verilen günü tarih aralığına alan turnuvalar; NULL tarih o tarafta sınırsız sayılır. */
    @Query("""
            SELECT t FROM Tournament t
             WHERE (t.startDate IS NULL OR t.startDate <= :gun)
               AND (t.endDate IS NULL OR t.endDate >= :gun)
             ORDER BY t.startDate ASC NULLS FIRST, t.id ASC
            """)
    List<Tournament> findActiveOn(@Param("gun") LocalDate gun);

    /** Başlangıcı verilen günden önce (veya o gün) olan turnuvalardan en yenisi. */
    Optional<Tournament> findFirstByStartDateLessThanEqualOrderByStartDateDescIdDesc(LocalDate gun);

    /** Seçim listesi için: en yeni turnuva üstte. */
    List<Tournament> findAllByOrderByStartDateDescIdDesc();

    /**
     * Turnuva kilidi: pg_advisory_xact_lock(4243, turnuvaId). Başvuru trigger'ı (trg_tournament_teams_rules)
     * aynı anahtarı alır; fikstür üretimi bu kilitle başvuru onay/ret işlemleriyle ve başka bir üretimle
     * sıraya girer. Kilit transaction sonunda kendiliğinden bırakılır. Fonksiyon void döndüğü için
     * dış sorgu sabit 1 seçer.
     */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(4243, CAST(:turnuvaId AS INTEGER))) AS kilit",
            nativeQuery = true)
    int turnuvaKilidiAl(@Param("turnuvaId") Long turnuvaId);
}
