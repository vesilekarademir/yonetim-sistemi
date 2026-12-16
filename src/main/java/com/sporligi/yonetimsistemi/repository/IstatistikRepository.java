package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.dto.FormNoktasi;
import com.sporligi.yonetimsistemi.dto.KralSatiri;
import com.sporligi.yonetimsistemi.dto.KarsilasmaMaci;
import com.sporligi.yonetimsistemi.dto.KarsilasmaOzeti;
import com.sporligi.yonetimsistemi.dto.OneCikanMac;
import com.sporligi.yonetimsistemi.dto.TakimFormSatiri;
import com.sporligi.yonetimsistemi.dto.TakimIstatistikSatiri;
import com.sporligi.yonetimsistemi.dto.TakimSeriSatiri;
import com.sporligi.yonetimsistemi.dto.TurnuvaMacOzeti;
import com.sporligi.yonetimsistemi.entity.Tournament;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * İstatistik sayfasının sorguları. Hepsi native SQL; sayılar, yüzdeler, ortalamalar ve seriler
 * veritabanında hesaplanır (Java'da toplama yapılmaz).
 *
 * Takım × maç satırları V10'daki v_takim_mac_sonuclari VIEW'undan gelir: her OYNANDI maç için
 * ev ve deplasman gözünden iki satır. IPTAL, PLANLANDI ve TASLAK maçlar VIEW'da yoktur.
 * Maçların sırası her yerde tarih → saat → maç id'dir (aynı günde birden çok maç olabilir).
 * Açıklamalar: docs/rapor-notlari.md, "Adım 13".
 */
public interface IstatistikRepository extends Repository<Tournament, Long> {

    /**
     * Takım tablosu: iç saha ve deplasmanda ayrı O/G/B/M/AG/YG, genel galibiyet yüzdesi ve ortalamalar.
     * Onaylı her takım gelir (LEFT JOIN); maçı olmayan takımda sayılar 0, oranlar NULL (NULLIF ile sıfıra bölme yok).
     */
    @Query(nativeQuery = true, value = """
            SELECT t.id                                                              AS "teamId",
                   t.name                                                            AS "teamName",
                   COUNT(s.match_id) FILTER (WHERE s.ev_sahibi)                      AS "evO",
                   COUNT(s.match_id) FILTER (WHERE s.ev_sahibi AND s.sonuc = 'G')    AS "evG",
                   COUNT(s.match_id) FILTER (WHERE s.ev_sahibi AND s.sonuc = 'B')    AS "evB",
                   COUNT(s.match_id) FILTER (WHERE s.ev_sahibi AND s.sonuc = 'M')    AS "evM",
                   COALESCE(SUM(s.atilan)  FILTER (WHERE s.ev_sahibi), 0)            AS "evAg",
                   COALESCE(SUM(s.yenilen) FILTER (WHERE s.ev_sahibi), 0)            AS "evYg",
                   COUNT(s.match_id) FILTER (WHERE NOT s.ev_sahibi)                  AS "depO",
                   COUNT(s.match_id) FILTER (WHERE NOT s.ev_sahibi AND s.sonuc = 'G') AS "depG",
                   COUNT(s.match_id) FILTER (WHERE NOT s.ev_sahibi AND s.sonuc = 'B') AS "depB",
                   COUNT(s.match_id) FILTER (WHERE NOT s.ev_sahibi AND s.sonuc = 'M') AS "depM",
                   COALESCE(SUM(s.atilan)  FILTER (WHERE NOT s.ev_sahibi), 0)        AS "depAg",
                   COALESCE(SUM(s.yenilen) FILTER (WHERE NOT s.ev_sahibi), 0)        AS "depYg",
                   COUNT(s.match_id)                                                 AS "o",
                   ROUND(100.0 * COUNT(s.match_id) FILTER (WHERE s.sonuc = 'G')
                         / NULLIF(COUNT(s.match_id), 0), 1)                          AS "galibiyetYuzdesi",
                   ROUND(SUM(s.atilan)::numeric  / NULLIF(COUNT(s.match_id), 0), 2)  AS "atilanOrt",
                   ROUND(SUM(s.yenilen)::numeric / NULLIF(COUNT(s.match_id), 0), 2)  AS "yenilenOrt"
              FROM tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
              LEFT JOIN v_takim_mac_sonuclari s
                     ON s.team_id = tt.team_id
                    AND s.tournament_id = tt.tournament_id
             WHERE tt.tournament_id = :turnuvaId
               AND tt.status = 'ONAYLANDI'
             GROUP BY t.id, t.name
             ORDER BY "galibiyetYuzdesi" DESC NULLS LAST, "o" DESC, t.name COLLATE "tr-TR-x-icu"
            """)
    List<TakimIstatistikSatiri> takimIstatistikleri(@Param("turnuvaId") Long turnuvaId);

    /**
     * Form: her takımın son 5 maçı. ROW_NUMBER en yeni maça 1 verir; ilk 5 alınır ve
     * string_agg eskiden yeniye dizer (en yeni sağda). Maçı olmayan takımın formu NULL.
     */
    @Query(nativeQuery = true, value = """
            WITH sirali AS (
                SELECT s.team_id,
                       s.sonuc,
                       ROW_NUMBER() OVER (PARTITION BY s.team_id
                                          ORDER BY s.match_date DESC, s.match_time DESC, s.match_id DESC) AS yenilik
                  FROM v_takim_mac_sonuclari s
                 WHERE s.tournament_id = :turnuvaId
            )
            SELECT t.id                                         AS "teamId",
                   t.name                                       AS "teamName",
                   string_agg(x.sonuc, '' ORDER BY x.yenilik DESC) AS "form"
              FROM tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
              LEFT JOIN sirali x
                     ON x.team_id = tt.team_id
                    AND x.yenilik <= 5
             WHERE tt.tournament_id = :turnuvaId
               AND tt.status = 'ONAYLANDI'
             GROUP BY t.id, t.name
             ORDER BY t.name COLLATE "tr-TR-x-icu"
            """)
    List<TakimFormSatiri> formlar(@Param("turnuvaId") Long turnuvaId);

    /**
     * Seriler (gaps-and-islands). Her takımın maçları sırayla numaralanır (rn_tumu) ve ayrıca
     * aynı gruptaki maçlar içinde numaralanır (rn_sonuc, rn_yenilmez, rn_kazanamama).
     * Ardışık aynı-grup maçlarda iki numara birlikte artar, farkları sabit kalır: fark bir "ada" kimliğidir.
     * Adalar GROUP BY ile sayılır; en uzun G adası ve son maçı içeren adalar alınır.
     */
    @Query(nativeQuery = true, value = """
            WITH sirali AS (
                SELECT s.team_id,
                       s.sonuc,
                       ROW_NUMBER() OVER (PARTITION BY s.team_id
                                          ORDER BY s.match_date, s.match_time, s.match_id) AS rn_tumu,
                       ROW_NUMBER() OVER (PARTITION BY s.team_id, s.sonuc
                                          ORDER BY s.match_date, s.match_time, s.match_id) AS rn_sonuc,
                       ROW_NUMBER() OVER (PARTITION BY s.team_id, (s.sonuc <> 'M')
                                          ORDER BY s.match_date, s.match_time, s.match_id) AS rn_yenilmez,
                       ROW_NUMBER() OVER (PARTITION BY s.team_id, (s.sonuc <> 'G')
                                          ORDER BY s.match_date, s.match_time, s.match_id) AS rn_kazanamama
                  FROM v_takim_mac_sonuclari s
                 WHERE s.tournament_id = :turnuvaId
            ),
            sonuc_adalari AS (            -- aynı sonucun (G, B veya M) ardışık maçları
                SELECT team_id, sonuc, COUNT(*) AS uzunluk, MAX(rn_tumu) AS bitis
                  FROM sirali
                 GROUP BY team_id, sonuc, rn_tumu - rn_sonuc
            ),
            yenilmez_adalari AS (         -- ardışık yenilmeyen (G/B) ya da yenilen (M) maçlar
                SELECT team_id, BOOL_AND(sonuc <> 'M') AS yenilmedi, COUNT(*) AS uzunluk, MAX(rn_tumu) AS bitis
                  FROM sirali
                 GROUP BY team_id, (sonuc <> 'M'), rn_tumu - rn_yenilmez
            ),
            kazanamama_adalari AS (       -- ardışık kazanılamayan (B/M) ya da kazanılan (G) maçlar
                SELECT team_id, BOOL_AND(sonuc <> 'G') AS kazanamadi, COUNT(*) AS uzunluk, MAX(rn_tumu) AS bitis
                  FROM sirali
                 GROUP BY team_id, (sonuc <> 'G'), rn_tumu - rn_kazanamama
            ),
            son_mac AS (                  -- takımın son maçının sıra numarası (= maç sayısı)
                SELECT team_id, MAX(rn_tumu) AS bitis
                  FROM sirali
                 GROUP BY team_id
            ),
            en_uzun AS (
                SELECT team_id, MAX(uzunluk) AS uzunluk
                  FROM sonuc_adalari
                 WHERE sonuc = 'G'
                 GROUP BY team_id
            )
            SELECT t.id                                         AS "teamId",
                   t.name                                       AS "teamName",
                   COALESCE(sm.bitis, 0)                        AS "macSayisi",
                   COALESCE(eu.uzunluk, 0)                      AS "enUzunGalibiyet",
                   sa.sonuc                                     AS "suankiSonuc",
                   sa.uzunluk                                   AS "suankiUzunluk",
                   CASE WHEN ya.yenilmedi  THEN ya.uzunluk END  AS "yenilmezlik",
                   CASE WHEN ka.kazanamadi THEN ka.uzunluk END  AS "galibiyetsizlik"
              FROM tournament_teams tt
              JOIN teams t ON t.id = tt.team_id
              LEFT JOIN son_mac sm            ON sm.team_id = tt.team_id
              LEFT JOIN en_uzun eu            ON eu.team_id = tt.team_id
              LEFT JOIN sonuc_adalari sa      ON sa.team_id = tt.team_id AND sa.bitis = sm.bitis
              LEFT JOIN yenilmez_adalari ya   ON ya.team_id = tt.team_id AND ya.bitis = sm.bitis
              LEFT JOIN kazanamama_adalari ka ON ka.team_id = tt.team_id AND ka.bitis = sm.bitis
             WHERE tt.tournament_id = :turnuvaId
               AND tt.status = 'ONAYLANDI'
             ORDER BY t.name COLLATE "tr-TR-x-icu"
            """)
    List<TakimSeriSatiri> seriler(@Param("turnuvaId") Long turnuvaId);

    /** Turnuva özeti. "WHERE ev_sahibi" ile her maç bir kez sayılır (VIEW'da her maç iki satırdır). */
    @Query(nativeQuery = true, value = """
            SELECT COUNT(*)                                                            AS "macSayisi",
                   COALESCE(SUM(s.atilan + s.yenilen), 0)                              AS "toplamGol",
                   ROUND(SUM(s.atilan + s.yenilen)::numeric / NULLIF(COUNT(*), 0), 2)  AS "macBasinaGol",
                   COUNT(*) FILTER (WHERE s.sonuc = 'B')                               AS "beraberlik",
                   ROUND(100.0 * COUNT(*) FILTER (WHERE s.sonuc = 'B')
                         / NULLIF(COUNT(*), 0), 1)                                     AS "beraberlikOrani"
              FROM v_takim_mac_sonuclari s
             WHERE s.tournament_id = :turnuvaId
               AND s.ev_sahibi
            """)
    TurnuvaMacOzeti turnuvaOzeti(@Param("turnuvaId") Long turnuvaId);

    /**
     * En farklı galibiyet (FARK) ve en gollü maç (GOL). RANK eşit değerlere aynı sırayı verir;
     * böylece eşitlikte hepsi gelir. Beraberlik "galibiyet" sayılmaz; golsüz maç "en gollü" sayılmaz.
     */
    @Query(nativeQuery = true, value = """
            WITH maclar AS (
                SELECT s.match_id, s.match_date, s.match_time, s.round_no,
                       ev.name AS ev_takim, dep.name AS dep_takim,
                       s.atilan AS ev_skor, s.yenilen AS dep_skor,
                       abs(s.atilan - s.yenilen) AS fark,
                       s.atilan + s.yenilen      AS toplam,
                       RANK() OVER (ORDER BY abs(s.atilan - s.yenilen) DESC) AS fark_sira,
                       RANK() OVER (ORDER BY s.atilan + s.yenilen DESC)      AS gol_sira
                  FROM v_takim_mac_sonuclari s
                  JOIN teams ev  ON ev.id  = s.team_id
                  JOIN teams dep ON dep.id = s.rakip_id
                 WHERE s.tournament_id = :turnuvaId
                   AND s.ev_sahibi
            )
            SELECT tur AS "tur", match_id AS "matchId", match_date AS "matchDate", round_no AS "roundNo",
                   ev_takim AS "evTakim", dep_takim AS "depTakim", ev_skor AS "evSkor", dep_skor AS "depSkor"
              FROM (SELECT 'FARK' AS tur, m.* FROM maclar m WHERE m.fark_sira = 1 AND m.fark > 0
                    UNION ALL
                    SELECT 'GOL', m.* FROM maclar m WHERE m.gol_sira = 1 AND m.toplam > 0) x
             ORDER BY tur, match_date, match_time, match_id
            """)
    List<OneCikanMac> oneCikanMaclar(@Param("turnuvaId") Long turnuvaId);

    /**
     * İki takım arasındaki maçlar, seçili turnuvanın spor türündeki tüm turnuvalardan (sporlar karışmaz).
     * VIEW'da 1. takımın satırı alınır: sonuç 1. takımın gözündendir. En yeni maç üstte.
     */
    @Query(nativeQuery = true, value = """
            SELECT s.match_id                                          AS "matchId",
                   s.tournament_id                                     AS "tournamentId",
                   tr.name                                             AS "turnuva",
                   s.round_no                                          AS "roundNo",
                   s.match_date                                        AS "matchDate",
                   CASE WHEN s.ev_sahibi THEN t1.name ELSE t2.name END AS "evTakim",
                   CASE WHEN s.ev_sahibi THEN t2.name ELSE t1.name END AS "depTakim",
                   CASE WHEN s.ev_sahibi THEN s.atilan ELSE s.yenilen END AS "evSkor",
                   CASE WHEN s.ev_sahibi THEN s.yenilen ELSE s.atilan END AS "depSkor",
                   s.sonuc                                             AS "sonuc"
              FROM v_takim_mac_sonuclari s
              JOIN tournaments tr    ON tr.id = s.tournament_id
              JOIN tournaments secil ON secil.id = :turnuvaId AND secil.sport_type = tr.sport_type
              JOIN teams t1          ON t1.id = s.team_id
              JOIN teams t2          ON t2.id = s.rakip_id
             WHERE s.team_id = :takim1
               AND s.rakip_id = :takim2
             ORDER BY s.match_date DESC, s.match_time DESC, s.match_id DESC
            """)
    List<KarsilasmaMaci> karsilasmaMaclari(@Param("turnuvaId") Long turnuvaId,
                                           @Param("takim1") Long takim1, @Param("takim2") Long takim2);

    /** İki takım arasındaki maçların G/B/M ve gol özeti, 1. takımın gözünden (maç yoksa sıfırlar). */
    @Query(nativeQuery = true, value = """
            SELECT COUNT(*)                                AS "o",
                   COUNT(*) FILTER (WHERE s.sonuc = 'G')   AS "g",
                   COUNT(*) FILTER (WHERE s.sonuc = 'B')   AS "b",
                   COUNT(*) FILTER (WHERE s.sonuc = 'M')   AS "m",
                   COALESCE(SUM(s.atilan), 0)              AS "ag",
                   COALESCE(SUM(s.yenilen), 0)             AS "yg"
              FROM v_takim_mac_sonuclari s
              JOIN tournaments tr    ON tr.id = s.tournament_id
              JOIN tournaments secil ON secil.id = :turnuvaId AND secil.sport_type = tr.sport_type
             WHERE s.team_id = :takim1
               AND s.rakip_id = :takim2
            """)
    KarsilasmaOzeti karsilasmaOzeti(@Param("turnuvaId") Long turnuvaId,
                                    @Param("takim1") Long takim1, @Param("takim2") Long takim2);

    /**
     * Bireysel sıralamalar (krallar): gol/sayı, asist ve ortalama puan (en az :minMac puanlı maç).
     *   pt : oyuncu × takım toplamları (transfer olan oyuncunun iki satırı olur) ve takımdaki ilk maç günü.
     *   o  : oyuncu başına tek satır; takımlar string_agg ile ilk maç sırasıyla birleşir ("Eski → Yeni").
     *        Ortalama puan, takım ortalamalarının ortalaması değil, tüm puanların ortalamasıdır (SUM / COUNT).
     *   Her tür ayrı RANK() ile sıralanır; eşitler aynı sırayı alır. "İlk 10" sira <= 10 demektir,
     *   bu yüzden 10. sırada eşitlik varsa liste 10'dan uzun olabilir.
     * Yalnızca OYNANDI maçlar sayılır.
     */
    @Query(value = """
            WITH pt AS (
                SELECT s.player_id, s.team_id,
                       MIN(m.match_date)  AS ilk_mac,
                       COUNT(*)           AS mac,
                       SUM(s.goals)       AS gol,
                       SUM(s.assists)     AS asist,
                       SUM(s.rating)      AS puan_toplam,
                       COUNT(s.rating)    AS puanli_mac
                  FROM player_match_stats s
                  JOIN matches m ON m.id = s.match_id AND m.status = 'OYNANDI'
                 WHERE m.tournament_id = :turnuvaId
                 GROUP BY s.player_id, s.team_id
            ),
            o AS (
                SELECT pt.player_id,
                       string_agg(t.name, ' → ' ORDER BY pt.ilk_mac) AS takimlar,
                       COUNT(*)              AS takim_sayisi,
                       SUM(pt.mac)           AS mac,
                       SUM(pt.gol)           AS gol,
                       SUM(pt.asist)         AS asist,
                       SUM(pt.puanli_mac)    AS puanli_mac,
                       ROUND(SUM(pt.puan_toplam) / NULLIF(SUM(pt.puanli_mac), 0), 2) AS ortalama
                  FROM pt
                  JOIN teams t ON t.id = pt.team_id
                 GROUP BY pt.player_id
            ),
            siralar AS (
                SELECT 'GOL' AS tur, RANK() OVER (ORDER BY o.gol DESC) AS sira, o.player_id, o.takimlar,
                       o.takim_sayisi, o.mac, CAST(o.gol AS numeric) AS deger
                  FROM o WHERE o.gol > 0
                UNION ALL
                SELECT 'ASIST', RANK() OVER (ORDER BY o.asist DESC), o.player_id, o.takimlar,
                       o.takim_sayisi, o.mac, CAST(o.asist AS numeric)
                  FROM o WHERE o.asist > 0
                UNION ALL
                SELECT 'PUAN', RANK() OVER (ORDER BY o.ortalama DESC), o.player_id, o.takimlar,
                       o.takim_sayisi, o.mac, o.ortalama
                  FROM o WHERE o.puanli_mac >= :minMac
            )
            SELECT s.tur AS "tur", s.sira AS "sira", s.player_id AS "playerId",
                   p.first_name || ' ' || p.last_name AS "oyuncu",
                   s.takimlar AS "takimlar", s.takim_sayisi AS "takimSayisi", s.mac AS "mac", s.deger AS "deger"
              FROM siralar s
              JOIN players p ON p.id = s.player_id
             WHERE s.sira <= 10
             ORDER BY s.tur, s.sira, p.last_name COLLATE "tr-TR-x-icu", p.first_name COLLATE "tr-TR-x-icu"
            """, nativeQuery = true)
    List<KralSatiri> krallar(@Param("turnuvaId") Long turnuvaId, @Param("minMac") int minMac);

    /** Turnuvadaki bütün puanlı istatistikler, oyuncu ve maç tarihi sırasıyla (krallar tablosundaki mini sparkline'lar). */
    @Query(value = """
            SELECT s.player_id AS "playerId", m.id AS "matchId", m.match_date AS "matchDate",
                   CASE WHEN s.team_id = m.home_team_id THEN dep.name ELSE ev.name END AS "rakip",
                   s.rating AS "puan"
              FROM player_match_stats s
              JOIN matches m ON m.id = s.match_id AND m.status = 'OYNANDI'
              JOIN teams ev  ON ev.id = m.home_team_id
              JOIN teams dep ON dep.id = m.away_team_id
             WHERE m.tournament_id = :turnuvaId
               AND s.rating IS NOT NULL
             ORDER BY s.player_id, m.match_date, m.match_time, m.id
            """, nativeQuery = true)
    List<FormNoktasi> turnuvaFormNoktalari(@Param("turnuvaId") Long turnuvaId);
}
