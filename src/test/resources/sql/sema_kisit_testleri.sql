-- Adım 3 ve 10 (V5) kısıt ve trigger testleri. Tamamı BEGIN ... ROLLBACK içinde; kalıcı değişiklik bırakmaz.
SET client_encoding = 'UTF8';
\pset footer off
BEGIN;

CREATE TEMP TABLE sonuc (no int, grup text, senaryo text, beklenen text, gercek text);

-- Senaryoyu alt transaction içinde çalıştırır. Başarılıysa etkisi kalır (sonraki senaryolar için),
-- hata verirse yalnızca o senaryo geri alınır.
CREATE FUNCTION pg_temp.t(p_no int, p_grup text, p_senaryo text, p_beklenen text, p_sql text)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_state text; v_cons text;
BEGIN
    BEGIN
        EXECUTE p_sql;
        INSERT INTO sonuc VALUES (p_no, p_grup, p_senaryo, p_beklenen, 'OK');
    EXCEPTION WHEN OTHERS THEN
        GET STACKED DIAGNOSTICS v_state = RETURNED_SQLSTATE, v_cons = CONSTRAINT_NAME;
        INSERT INTO sonuc VALUES (p_no, p_grup, p_senaryo, p_beklenen,
               v_state || CASE WHEN coalesce(v_cons, '') <> '' THEN ' ' || v_cons ELSE '' END);
    END;
END $$;

-- ---------------- Test verisi (sabit yüksek ID'ler, sequence'e dokunmaz) ----------------
INSERT INTO tournaments (id, name, sport_type, start_date, end_date) VALUES
 (9001, 'T1 Test Turnuvası', 'FUTBOL', '2026-12-01', '2026-12-31'),
 (9002, 'T2 Test Turnuvası', 'FUTBOL', '2026-12-01', '2026-12-31'),
 (9003, 'T3 Test Turnuvası', 'FUTBOL', '2026-12-01', '2026-12-31');  -- maçsız: başvurular açık (V5)
INSERT INTO teams (id, name) VALUES (9001,'Test A'),(9002,'Test B'),(9003,'Test C'),(9004,'Test D'),(9005,'Test E');
INSERT INTO venues (id, name) VALUES (9001,'Test Saha 1'),(9002,'Test Saha 2');
INSERT INTO players (id, first_name, last_name) VALUES (9001,'P1','Test'),(9002,'P2','Test'),(9003,'P3','Test'),(9004,'P4','Test');
-- P1: A'da aktif (#10). P2: B'de aktif. P3: 05.12'ye kadar A'da, 05.12'den beri C'de (#7).
INSERT INTO team_players (id, team_id, player_id, jersey_number, joined_at, left_at) VALUES
 (9001, 9001, 9001, 10, '2026-01-01', NULL),
 (9002, 9002, 9002,  9, '2026-01-01', NULL),
 (9003, 9001, 9003,  7, '2026-01-01', '2026-12-05'),
 (9004, 9003, 9003,  7, '2026-12-05', NULL);
-- M1: T1, A(ev) - B(dep), 10.12 15:00, Saha 1
INSERT INTO matches (id, tournament_id, home_team_id, away_team_id, venue_id, match_date, match_time, status, round_no)
VALUES (9001, 9001, 9001, 9002, 9001, '2026-12-10', '15:00', 'PLANLANDI', 1);

-- Kısaltma: maç ekleme SQL'i
CREATE FUNCTION pg_temp.m(p_id int, p_t int, p_h int, p_a int, p_v int, p_d text, p_time text, p_s text, p_r int DEFAULT 1)
RETURNS text LANGUAGE sql AS $$
  SELECT format('INSERT INTO matches (id, tournament_id, home_team_id, away_team_id, venue_id, match_date, match_time, status, round_no) VALUES (%s,%s,%s,%s,%s,%s,%s,%L,%s)',
                p_id, p_t, p_h, p_a, coalesce(p_v::text,'NULL'),
                coalesce(quote_literal(p_d),'NULL'), coalesce(quote_literal(p_time),'NULL'), p_s, p_r)
$$;

-- ---------------- Aynı gün trigger'ı: INSERT ----------------
SELECT pg_temp.t( 1,'Trigger INSERT','Ev-ev: T1, A–C aynı gün',                'SL001', pg_temp.m(9101,9001,9001,9003,9002,'2026-12-10','16:00','PLANLANDI'));
SELECT pg_temp.t( 2,'Trigger INSERT','Ev-deplasman: T1, C–A aynı gün',         'SL001', pg_temp.m(9102,9001,9003,9001,9002,'2026-12-10','16:00','PLANLANDI'));
SELECT pg_temp.t( 3,'Trigger INSERT','Deplasman-deplasman: T1, C–B aynı gün',  'SL001', pg_temp.m(9103,9001,9003,9002,9002,'2026-12-10','16:00','PLANLANDI'));
SELECT pg_temp.t( 4,'Trigger INSERT','Farklı turnuva aynı gün: T2, A–C',       'OK',    pg_temp.m(9004,9002,9001,9003,9002,'2026-12-10','17:00','PLANLANDI'));
SELECT pg_temp.t( 5,'Trigger INSERT','Aynı turnuva ertesi gün: T1, A–C (M2)',  'OK',    pg_temp.m(9005,9001,9001,9003,9001,'2026-12-11','15:00','PLANLANDI'));
SELECT pg_temp.t( 6,'Trigger INSERT','Ortak takım yok: T1, C–D aynı gün (M3)', 'OK',    pg_temp.m(9006,9001,9003,9004,9001,'2026-12-10','18:00','PLANLANDI'));

-- ---------------- TASLAK / planlama ----------------
SELECT pg_temp.t( 7,'TASLAK','(a) Saha/tarih/saat olmadan TASLAK: T1, A–D',          'OK',    pg_temp.m(9007,9001,9001,9004,NULL,NULL,NULL,'TASLAK',2));
SELECT pg_temp.t( 8,'TASLAK','(b) TASLAK maça çakışan tarih atanır (A, 10.12)',      'SL001', 'UPDATE matches SET match_date = ''2026-12-10'' WHERE id = 9007');
SELECT pg_temp.t( 9,'TASLAK','TASLAK maça çakışmayan tarih atanır (12.12)',          'OK',    'UPDATE matches SET match_date = ''2026-12-12'' WHERE id = 9007');
SELECT pg_temp.t(10,'TASLAK','(c) PLANLANDI ama saha boş: T1, D–E',                  'ck_matches_scheduling', pg_temp.m(9110,9001,9004,9005,NULL,'2026-12-13','15:00','PLANLANDI'));
SELECT pg_temp.t(11,'TASLAK','TASLAK → PLANLANDI, saat/saha hâlâ boş',               'ck_matches_scheduling', 'UPDATE matches SET status = ''PLANLANDI'' WHERE id = 9007');
SELECT pg_temp.t(12,'TASLAK','TASLAK → PLANLANDI, saha+saat atanarak',               'OK',    'UPDATE matches SET status = ''PLANLANDI'', venue_id = 9002, match_time = ''15:00'' WHERE id = 9007');

-- ---------------- Aynı gün trigger'ı: UPDATE ----------------
SELECT pg_temp.t(13,'Trigger UPDATE','M2 tarihi 10.12 yapılır (A çakışır)',          'SL001', 'UPDATE matches SET match_date = ''2026-12-10'' WHERE id = 9005');
SELECT pg_temp.t(14,'Trigger UPDATE','M3 deplasmanı B yapılır (B çakışır)',          'SL001', 'UPDATE matches SET away_team_id = 9002 WHERE id = 9006');
SELECT pg_temp.t(15,'Trigger UPDATE','M1 saat/saha değişir, aynı tarih yeniden yazılır (trigger çalışır, kendisiyle çakışmaz)', 'OK', 'UPDATE matches SET match_date = ''2026-12-10'', match_time = ''15:30'', venue_id = 9002 WHERE id = 9001');
SELECT pg_temp.t(16,'Trigger UPDATE','M1 IPTAL edilir',                              'OK',    'UPDATE matches SET status = ''IPTAL'' WHERE id = 9001');
SELECT pg_temp.t(17,'Trigger UPDATE','M1 iptalken aynı gün T1, A–E eklenir',         'OK',    pg_temp.m(9008,9001,9001,9005,9001,'2026-12-10','19:00','PLANLANDI'));
SELECT pg_temp.t(18,'Trigger UPDATE','İptal M1 tekrar PLANLANDI yapılır',            'SL001', 'UPDATE matches SET status = ''PLANLANDI'' WHERE id = 9001');

-- ---------------- Saha slotu ve diğer maç kısıtları ----------------
SELECT pg_temp.t(19,'Saha slotu','Saha 1, 10.12 18:00 dolu (M3) → T2, D–E',          'ux_matches_venue_slot', pg_temp.m(9119,9002,9004,9005,9001,'2026-12-10','18:00','PLANLANDI'));
SELECT pg_temp.t(20,'Saha slotu','Aynı slotta yalnız IPTAL maç var (M1, Saha 2 15:30)', 'OK', pg_temp.m(9020,9002,9004,9005,9002,'2026-12-10','15:30','PLANLANDI'));
SELECT pg_temp.t(21,'Maç','round_no = 0',                                            'ck_matches_round_no', pg_temp.m(9121,9002,9002,9003,NULL,NULL,NULL,'TASLAK',0));
SELECT pg_temp.t(22,'Maç','Eski durum değeri SCHEDULED',                             'ck_matches_status',   pg_temp.m(9122,9002,9002,9003,9001,'2026-12-14','15:00','SCHEDULED'));

-- ---------------- Kadro / transfer ----------------
SELECT pg_temp.t(23,'Kadro','P1 için ikinci aktif kayıt (B)',                        'ux_team_players_active_player', 'INSERT INTO team_players (team_id, player_id, joined_at) VALUES (9002, 9001, ''2026-12-01'')');
SELECT pg_temp.t(24,'Kadro','A aktif kadrosunda #10 ikinci kez (P4)',                 'ux_team_players_active_jersey', 'INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (9001, 9004, 10, ''2026-12-01'')');
SELECT pg_temp.t(25,'Kadro','left_at < joined_at',                                   'ck_team_players_period', 'INSERT INTO team_players (team_id, player_id, joined_at, left_at) VALUES (9004, 9004, ''2026-12-10'', ''2026-12-01'')');
SELECT pg_temp.t(26,'Kadro','Transfer 1/2: P1 A''dan 20.12''de ayrılır',              'OK', 'UPDATE team_players SET left_at = ''2026-12-20'' WHERE id = 9001');
SELECT pg_temp.t(27,'Kadro','Transfer 2/2: P1 B''ye 20.12''de katılır',               'OK', 'INSERT INTO team_players (team_id, player_id, jersey_number, joined_at) VALUES (9002, 9001, 10, ''2026-12-20'')');

-- ---------------- Turnuva başvurusu ----------------
SELECT pg_temp.t(28,'Başvuru','T3 için A başvurusu (varsayılan BEKLEMEDE)',          'OK', 'INSERT INTO tournament_teams (tournament_id, team_id) VALUES (9003, 9001)');
SELECT pg_temp.t(29,'Başvuru','Aynı başvuru ikinci kez',                             'uq_tournament_teams', 'INSERT INTO tournament_teams (tournament_id, team_id) VALUES (9003, 9001)');
SELECT pg_temp.t(30,'Başvuru','Geçersiz durum IPTAL',                                'ck_tournament_teams_status', 'INSERT INTO tournament_teams (tournament_id, team_id, status) VALUES (9003, 9002, ''IPTAL'')');

-- ---------------- Oyuncu maç istatistikleri ----------------
SELECT pg_temp.t(31,'İstatistik','P3, C adına M3 (10.12, C–D), puan 8.5',            'OK',    'INSERT INTO player_match_stats (match_id, player_id, team_id, goals, assists, rating) VALUES (9006, 9003, 9003, 2, 1, 8.5)');
SELECT pg_temp.t(32,'İstatistik','Aynı maç-oyuncu ikinci satır',                     'uq_player_match_stats', 'INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (9006, 9003, 9003)');
SELECT pg_temp.t(33,'İstatistik','Takım B, M3''te oynamıyor',                         'SL002', 'INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (9006, 9002, 9002)');
SELECT pg_temp.t(34,'İstatistik','P1, D kadrosunda değil (M3)',                       'SL003', 'INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (9006, 9001, 9004)');
SELECT pg_temp.t(35,'İstatistik','P3, 05.12''de A''dan ayrıldı → A adına M2 (11.12)',  'SL003', 'INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (9005, 9003, 9001)');
SELECT pg_temp.t(36,'İstatistik','P1, A adına M2 (11.12; 20.12''ye kadar A''da)',      'OK',    'INSERT INTO player_match_stats (match_id, player_id, team_id, goals, rating) VALUES (9005, 9001, 9001, 1, 7.0)');
SELECT pg_temp.t(37,'İstatistik','Tarihi olmayan TASLAK maça istatistik',            'SL003', 'INSERT INTO matches (id, tournament_id, home_team_id, away_team_id, status, round_no) VALUES (9037, 9002, 9002, 9003, ''TASLAK'', 3); INSERT INTO player_match_stats (match_id, player_id, team_id) VALUES (9037, 9002, 9002)');
SELECT pg_temp.t(38,'İstatistik','Puan 11',                                           'ck_player_match_stats_rating', 'INSERT INTO player_match_stats (match_id, player_id, team_id, rating) VALUES (9005, 9003, 9003, 11)');
SELECT pg_temp.t(39,'İstatistik','Negatif gol',                                       'ck_player_match_stats_goals',  'INSERT INTO player_match_stats (match_id, player_id, team_id, goals) VALUES (9005, 9003, 9003, -1)');
SELECT pg_temp.t(40,'İstatistik','UPDATE: M3 istatistiğinin takımı D yapılır (P3 D''de değil)', 'SL003', 'UPDATE player_match_stats SET team_id = 9004 WHERE match_id = 9006 AND player_id = 9003');

-- ---------------- Başvuru değerlendirme (V5: SL004, SL005, ck_tournament_teams_review) ----------------
-- T1'de PLANLANDI maç var (fikstür oluşmuş); T3 maçsız. A'nın T3 başvurusu (28) BEKLEMEDE.
SELECT pg_temp.t(41,'Başvuru V5','Fikstürü olan T1''e B başvurusu',                    'SL004', 'INSERT INTO tournament_teams (tournament_id, team_id) VALUES (9001, 9002)');
SELECT pg_temp.t(42,'Başvuru V5','T3: A BEKLEMEDE → ONAYLANDI',                         'OK',    'UPDATE tournament_teams SET status = ''ONAYLANDI'', reviewed_at = now() WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(43,'Başvuru V5','T3: A ONAYLANDI → BEKLEMEDE (geçiş yok)',             'SL005', 'UPDATE tournament_teams SET status = ''BEKLEMEDE'', reviewed_at = NULL WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(44,'Başvuru V5','T3: A ONAYLANDI → REDDEDILDI (gerekçeli)',            'OK',    'UPDATE tournament_teams SET status = ''REDDEDILDI'', reviewed_at = now(), review_note = ''Eksik belge'' WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(45,'Başvuru V5','T3: A REDDEDILDI → ONAYLANDI (önce BEKLEMEDE olmalı)', 'SL005', 'UPDATE tournament_teams SET status = ''ONAYLANDI'', review_note = NULL WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(46,'Başvuru V5','T3: A → BEKLEMEDE ama gerekçe/karar zamanı kalıyor',   'ck_tournament_teams_review', 'UPDATE tournament_teams SET status = ''BEKLEMEDE'' WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(47,'Başvuru V5','T3: A REDDEDILDI → BEKLEMEDE (yeniden değerlendirme)', 'OK',    'UPDATE tournament_teams SET status = ''BEKLEMEDE'', reviewed_at = NULL, review_note = NULL WHERE tournament_id = 9003 AND team_id = 9001');
SELECT pg_temp.t(48,'Başvuru V5','T3: ONAYLANDI başvuruda gerekçe',                     'ck_tournament_teams_review', 'INSERT INTO tournament_teams (tournament_id, team_id, status, reviewed_at, review_note) VALUES (9003, 9002, ''ONAYLANDI'', now(), ''olmaz'')');
SELECT pg_temp.t(49,'Başvuru V5','T3: BEKLEMEDE başvuruda karar zamanı',                'ck_tournament_teams_review', 'INSERT INTO tournament_teams (tournament_id, team_id, reviewed_at) VALUES (9003, 9002, now())');
SELECT pg_temp.t(50,'Başvuru V5','T3''e yalnızca IPTAL maç eklenir; C başvurusu açık',    'OK',    pg_temp.m(9050,9003,9004,9005,NULL,NULL,NULL,'IPTAL') || '; INSERT INTO tournament_teams (tournament_id, team_id) VALUES (9003, 9003)');
SELECT pg_temp.t(51,'Başvuru V5','T3''e TASLAK maç eklenir (fikstür oluştu)',            'OK',    pg_temp.m(9051,9003,9004,9005,NULL,NULL,NULL,'TASLAK'));
SELECT pg_temp.t(52,'Başvuru V5','Fikstürden sonra T3''e D başvurusu',                  'SL004', 'INSERT INTO tournament_teams (tournament_id, team_id) VALUES (9003, 9004)');
SELECT pg_temp.t(53,'Başvuru V5','Fikstürden sonra C BEKLEMEDE → ONAYLANDI',            'SL004', 'UPDATE tournament_teams SET status = ''ONAYLANDI'', reviewed_at = now() WHERE tournament_id = 9003 AND team_id = 9003');

SELECT no AS "#", grup, senaryo, beklenen, gercek,
       CASE WHEN gercek = beklenen OR gercek LIKE beklenen || ' %' OR gercek LIKE '% ' || beklenen
            THEN '✅' ELSE '❌' END AS durum
  FROM sonuc ORDER BY no;

SELECT count(*) FILTER (WHERE gercek = beklenen OR gercek LIKE beklenen || ' %' OR gercek LIKE '% ' || beklenen) AS gecen,
       count(*) AS toplam
  FROM sonuc;

ROLLBACK;
