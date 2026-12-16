-- V10: Takım gözünden maç sonuçları (VIEW)
--
-- Her OYNANDI maç için iki satır: biri ev sahibinin, biri deplasmanın gözünden.
-- Puan tablosu (StandingRepository) ve istatistik sorguları (IstatistikRepository)
-- aynı "takım × maç" satırlarını kullandığı için bu satırlar tek yerde tanımlanır.
--
-- Kolonlar:
--   tournament_id            : bütün sorgular turnuvaya göre süzer
--   match_id                 : head-to-head listesi, maç bağlantısı, sıralamada son ölçüt
--   match_date, match_time   : form ve seri sıralaması (tarih → saat → id)
--   round_no                 : yalnızca gösterim (ertelenen maç turu tarihten koparabilir; sıralamada kullanılmaz)
--   team_id, rakip_id        : takım bazlı gruplama ve head-to-head
--   ev_sahibi                : iç saha / deplasman ayrımı; "WHERE ev_sahibi" her maçı bir kez sayar
--   atilan, yenilen          : takımın gözünden skor (AG, YG, averaj, ortalamalar)
--   sonuc                    : 'G' / 'B' / 'M'; form ve gaps-and-islands bu kolonu kullanır
-- Takım adı ve spor türü bilinçli olarak yok: gereken sorgu JOIN ile alır, VIEW dar kalır.
--
-- Yalnızca OYNANDI maçlar ve sonucu olanlar (INNER JOIN): IPTAL, PLANLANDI ve TASLAK maçlar
-- hiçbir istatistiğe giremez; bu koşul her sorguda ayrıca yazılmaz.
-- Bir VIEW veri saklamaz; her sorguda altındaki tablolardan yeniden hesaplanır (tutarsızlık olmaz).

CREATE VIEW v_takim_mac_sonuclari AS
SELECT m.tournament_id,
       m.id            AS match_id,
       m.match_date,
       m.match_time,
       m.round_no,
       m.home_team_id  AS team_id,
       m.away_team_id  AS rakip_id,
       TRUE            AS ev_sahibi,
       r.home_score    AS atilan,
       r.away_score    AS yenilen,
       CASE WHEN r.home_score > r.away_score THEN 'G'
            WHEN r.home_score = r.away_score THEN 'B'
            ELSE 'M' END AS sonuc
  FROM matches m
  JOIN match_results r ON r.match_id = m.id
 WHERE m.status = 'OYNANDI'
UNION ALL
SELECT m.tournament_id,
       m.id,
       m.match_date,
       m.match_time,
       m.round_no,
       m.away_team_id,
       m.home_team_id,
       FALSE,
       r.away_score,
       r.home_score,
       CASE WHEN r.away_score > r.home_score THEN 'G'
            WHEN r.away_score = r.home_score THEN 'B'
            ELSE 'M' END
  FROM matches m
  JOIN match_results r ON r.match_id = m.id
 WHERE m.status = 'OYNANDI';

COMMENT ON VIEW v_takim_mac_sonuclari IS
    'Her OYNANDI maç için iki satır (ev ve deplasman gözünden): atılan, yenilen, sonuç G/B/M.';
