-- Adım 3, 10 (V5), 11 (V6 SL006, V7 SL007), 12a (V8 SL008, SL009), 12b (V9 SL010, 0,5 adım) 13 (V10 VIEW) 22 (V12 saha randevuları) 23 (V13 randevu istekleri) ve 24 (V14 öğrenci–oyuncu bağlantısı) kısıt, trigger ve VIEW testleri.
-- Tamamı BEGIN ... ROLLBACK içinde; kalıcı değişiklik bırakmaz.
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
 (9003, 'T3 Test Turnuvası', 'FUTBOL', '2026-12-01', '2026-12-31'),  -- maçsız: başvurular açık (V5)
 (9004, 'T4 Test Turnuvası', 'FUTBOL', '2026-12-01', '2026-12-31'),  -- aynı tur (V6)
 (9005, 'T5 Test Turnuvası', 'BASKETBOL', '2026-12-01', '2026-12-31'); -- saha-spor (V7)
INSERT INTO teams (id, name) VALUES (9001,'Test A'),(9002,'Test B'),(9003,'Test C'),(9004,'Test D'),(9005,'Test E');
INSERT INTO venues (id, name) VALUES (9001,'Test Saha 1'),(9002,'Test Saha 2');
-- V7: test sahaları futbola uygun (basketbol uygunluğu senaryo 64'te eklenir)
INSERT INTO venue_sports (venue_id, sport_type) VALUES (9001, 'FUTBOL'), (9002, 'FUTBOL');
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

-- Kısaltma: maç ekleme SQL'i. Tur verilmezse maç id'si tur olur (her maç ayrı turda; V6'ya istemeden takılmaz).
CREATE FUNCTION pg_temp.m(p_id int, p_t int, p_h int, p_a int, p_v int, p_d text, p_time text, p_s text, p_r int DEFAULT NULL)
RETURNS text LANGUAGE sql AS $$
  SELECT format('INSERT INTO matches (id, tournament_id, home_team_id, away_team_id, venue_id, match_date, match_time, status, round_no) VALUES (%s,%s,%s,%s,%s,%s,%s,%L,%s)',
                p_id, p_t, p_h, p_a, coalesce(p_v::text,'NULL'),
                coalesce(quote_literal(p_d),'NULL'), coalesce(quote_literal(p_time),'NULL'), p_s, coalesce(p_r, p_id))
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

-- ---------------- Aynı tur (V6: SL006) ----------------
-- T4: maçlar TASLAK (tarihsiz); kural tarihten bağımsız, yalnızca turnuva + tur + takım.
SELECT pg_temp.t(54,'Aynı tur V6','T4: A–B tur 1 (TASLAK)',                              'OK',    pg_temp.m(9054,9004,9001,9002,NULL,NULL,NULL,'TASLAK',1));
SELECT pg_temp.t(55,'Aynı tur V6','T4: C–A tur 1 (A turda ikinci maç)',                   'SL006', pg_temp.m(9055,9004,9003,9001,NULL,NULL,NULL,'TASLAK',1));
SELECT pg_temp.t(56,'Aynı tur V6','T4: C–D tur 1 (ortak takım yok)',                      'OK',    pg_temp.m(9056,9004,9003,9004,NULL,NULL,NULL,'TASLAK',1));
SELECT pg_temp.t(57,'Aynı tur V6','T4: A–C tur 2',                                        'OK',    pg_temp.m(9057,9004,9001,9003,NULL,NULL,NULL,'TASLAK',2));
SELECT pg_temp.t(58,'Aynı tur V6','UPDATE: A–C tur 2''den tur 1''e taşınır',               'SL006', 'UPDATE matches SET round_no = 1 WHERE id = 9057');
SELECT pg_temp.t(59,'Aynı tur V6','UPDATE: C–D''nin deplasmanı B yapılır (B tur 1''de)',  'SL006', 'UPDATE matches SET away_team_id = 9002 WHERE id = 9056');
SELECT pg_temp.t(60,'Aynı tur V6','IPTAL maç aynı turda serbest: T4, A–D tur 1 IPTAL',    'OK',    pg_temp.m(9060,9004,9001,9004,NULL,NULL,NULL,'IPTAL',1));
SELECT pg_temp.t(61,'Aynı tur V6','IPTAL → TASLAK geri alınır (A ve D tur 1''de dolu)',    'SL006', 'UPDATE matches SET status = ''TASLAK'' WHERE id = 9060');
SELECT pg_temp.t(62,'Aynı tur V6','Başka turnuvada aynı tur serbest: T2, A–B tur 1',      'OK',    pg_temp.m(9062,9002,9001,9002,NULL,NULL,NULL,'TASLAK',1));

-- ---------------- Saha-spor uyumu (V7: SL007) ----------------
-- T5 basketbol; test sahaları yalnızca futbola uygun.
SELECT pg_temp.t(63,'Saha-spor V7','T5 (basketbol) maçı futbol sahasında',                'SL007', pg_temp.m(9063,9005,9001,9002,9001,'2026-12-20','15:00','PLANLANDI'));
SELECT pg_temp.t(64,'Saha-spor V7','Saha 2 basketbola da uygun yapılır; aynı maç Saha 2''de', 'OK', 'INSERT INTO venue_sports VALUES (9002, ''BASKETBOL''); ' || pg_temp.m(9064,9005,9001,9002,9002,'2026-12-20','15:00','PLANLANDI'));
SELECT pg_temp.t(65,'Saha-spor V7','UPDATE: maçın sahası Saha 1 yapılır',                 'SL007', 'UPDATE matches SET venue_id = 9001 WHERE id = 9064');
SELECT pg_temp.t(66,'Saha-spor V7','Sahasız TASLAK maç kontrol dışı',                     'OK',    pg_temp.m(9066,9005,9003,9004,NULL,NULL,NULL,'TASLAK'));
SELECT pg_temp.t(67,'Saha-spor V7','IPTAL maçta uygunsuz saha kontrol dışı',              'OK',    pg_temp.m(9067,9005,9003,9004,9001,'2026-12-21','15:00','IPTAL'));
SELECT pg_temp.t(68,'Saha-spor V7','IPTAL → PLANLANDI uygunsuz sahayla',                  'SL007', 'UPDATE matches SET status = ''PLANLANDI'' WHERE id = 9067');
SELECT pg_temp.t(69,'Saha-spor V7','Geçersiz spor türü TENIS',                            'ck_venue_sports_sport_type', 'INSERT INTO venue_sports VALUES (9001, ''TENIS'')');

-- ---------------- Maç sonucu kuralları (V8: SL008, SL009) ----------------
-- 9064: T5 basketbol, A–B. 9004: T2 futbol, A–C. Trigger yalnızca turnuvanın spor türüne bakar.
SELECT pg_temp.t(70,'Sonuç V8','Basketbol berabere 80-80',                               'SL008', 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9064, 80, 80)');
SELECT pg_temp.t(71,'Sonuç V8','Basketbol 81-80',                                        'OK',    'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9064, 81, 80)');
SELECT pg_temp.t(72,'Sonuç V8','UPDATE: basketbol skoru 81-81 yapılır',                  'SL008', 'UPDATE match_results SET away_score = 81 WHERE match_id = 9064');
SELECT pg_temp.t(73,'Sonuç V8','Futbol beraberlik 1-1 serbest (T2, A–C, istatistiksiz)',  'OK',    'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9004, 1, 1)');
SELECT pg_temp.t(74,'Sonuç V8','Futbol negatif skor',                                    'ck_match_results_scores', 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9005, -1, 0)');
SELECT pg_temp.t(75,'Sonuç V8','T6 voleybol turnuvası ve TASLAK maç (hazırlık)',         'OK',    'INSERT INTO tournaments (id, name, sport_type, start_date, end_date) VALUES (9006, ''T6 Test Turnuvası'', ''VOLEYBOL'', ''2026-12-01'', ''2026-12-31''); ' || pg_temp.m(9075,9006,9001,9002,NULL,NULL,NULL,'TASLAK'));
SELECT pg_temp.t(76,'Sonuç V8','Voleybol 3-3',                                           'SL009', 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9075, 3, 3)');
SELECT pg_temp.t(77,'Sonuç V8','Voleybol 2-1 (kazanan 3 set almamış)',                   'SL009', 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9075, 2, 1)');
SELECT pg_temp.t(78,'Sonuç V8','Voleybol 4-0',                                           'SL009', 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9075, 4, 0)');
SELECT pg_temp.t(79,'Sonuç V8','Voleybol 2-3',                                           'OK',    'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9075, 2, 3)');
SELECT pg_temp.t(80,'Sonuç V8','UPDATE: voleybol skoru 3-3 yapılır',                     'SL009', 'UPDATE match_results SET home_score = 3 WHERE match_id = 9075');

-- ---------------- Oyuncu istatistiği kuralları (V9: SL010, 0,5 adım) ----------------
-- 9006: T1 futbol, C–D, 10.12; P3 C adına 2 gol (senaryo 31), sonuç yok.
-- SL010 ertelenmiş (DEFERRABLE INITIALLY DEFERRED): her senaryo ertelemeyi açıkça kurar, sonda
-- SET CONSTRAINTS ALL IMMEDIATE ile bekleyen kontrolleri o anda çalıştırır (COMMIT'in yerine).
SELECT pg_temp.t(81,'İstatistik V9','Puan 7.3 (0,5 adım değil)',                       'ck_player_match_stats_rating_step', 'INSERT INTO player_match_stats (match_id, player_id, team_id, rating) VALUES (9005, 9003, 9003, 7.3)');
SELECT pg_temp.t(82,'İstatistik V9','UPDATE: P3''ün M3 puanı 8.4 yapılır',              'ck_player_match_stats_rating_step', 'UPDATE player_match_stats SET rating = 8.4 WHERE match_id = 9006 AND player_id = 9003');
SELECT pg_temp.t(83,'İstatistik V9','M3 sonucu 2-0 (C toplamı 2, D 0) → tutarlı',       'OK',    'SET CONSTRAINTS ALL DEFERRED; INSERT INTO match_results (match_id, home_score, away_score) VALUES (9006, 2, 0); SET CONSTRAINTS ALL IMMEDIATE');
SELECT pg_temp.t(84,'İstatistik V9','P3''ün golü 3 yapılır (skor 2)',                    'SL010', 'SET CONSTRAINTS ALL DEFERRED; UPDATE player_match_stats SET goals = 3 WHERE match_id = 9006 AND player_id = 9003; SET CONSTRAINTS ALL IMMEDIATE');
SELECT pg_temp.t(85,'İstatistik V9','Skor 1-0 yapılır (C toplamı 2)',                   'SL010', 'SET CONSTRAINTS ALL DEFERRED; UPDATE match_results SET home_score = 1 WHERE match_id = 9006; SET CONSTRAINTS ALL IMMEDIATE');
SELECT pg_temp.t(86,'İstatistik V9','Ara adımda tutarsız, sonda tutarlı: skor 3-0, sonra P3 golü 3', 'OK', 'SET CONSTRAINTS ALL DEFERRED; UPDATE match_results SET home_score = 3 WHERE match_id = 9006; UPDATE player_match_stats SET goals = 3 WHERE match_id = 9006 AND player_id = 9003; SET CONSTRAINTS ALL IMMEDIATE');
SELECT pg_temp.t(87,'İstatistik V9','Aynı ara adım ertelemeden (IMMEDIATE) yapılırsa',   'SL010', 'SET CONSTRAINTS ALL IMMEDIATE; UPDATE match_results SET home_score = 4 WHERE match_id = 9006; UPDATE player_match_stats SET goals = 4 WHERE match_id = 9006 AND player_id = 9003');
SELECT pg_temp.t(88,'İstatistik V9','Voleybolda toplam kontrolü yok: T6 maçına (2-3) P1 B adına 25 sayı', 'OK', 'SET CONSTRAINTS ALL DEFERRED; INSERT INTO venue_sports VALUES (9002, ''VOLEYBOL''); UPDATE matches SET status = ''PLANLANDI'', venue_id = 9002, match_date = ''2026-12-22'', match_time = ''15:00'' WHERE id = 9075; INSERT INTO player_match_stats (match_id, player_id, team_id, goals, rating) VALUES (9075, 9001, 9002, 25, 8.5); SET CONSTRAINTS ALL IMMEDIATE');
SELECT pg_temp.t(89,'İstatistik V9','Maçın tüm istatistiği silinir → kontrol dışı (zorunluluk serviste)', 'OK', 'SET CONSTRAINTS ALL DEFERRED; DELETE FROM player_match_stats WHERE match_id = 9006; SET CONSTRAINTS ALL IMMEDIATE');

-- ---------------- Takım gözünden maç sonuçları (V10: v_takim_mac_sonuclari) ----------------
-- T7 futbol: 9090 A–B OYNANDI 3-1; 9091 B–A PLANLANDI ve 9092 A–B IPTAL (ikisine de sonuç satırı yazılır).
-- pg_temp.k(koşul): koşul sağlanmazsa VW001 hatası veren DO bloğu (beklenen 'OK').
CREATE FUNCTION pg_temp.k(p_kosul text) RETURNS text LANGUAGE sql AS $$
  SELECT format('DO $x$ BEGIN IF NOT (%s) THEN RAISE EXCEPTION ''VIEW beklenen sonucu vermedi'' USING ERRCODE = ''VW001''; END IF; END $x$', p_kosul)
$$;
SELECT pg_temp.t(90,'VIEW V10','T7, OYNANDI/PLANLANDI/IPTAL maçlar ve sonuçları (hazırlık)', 'OK',
       'INSERT INTO tournaments (id, name, sport_type, start_date, end_date) VALUES (9007, ''T7 Test Turnuvası'', ''FUTBOL'', ''2026-12-01'', ''2026-12-31''); '
       || pg_temp.m(9090,9007,9001,9002,9001,'2026-12-28','19:00','OYNANDI') || '; '
       || pg_temp.m(9091,9007,9002,9001,9001,'2026-12-29','19:00','PLANLANDI') || '; '
       || pg_temp.m(9092,9007,9001,9002,9001,'2026-12-30','19:00','IPTAL') || '; '
       || 'INSERT INTO match_results (match_id, home_score, away_score) VALUES (9090, 3, 1), (9091, 5, 0), (9092, 0, 4)');
SELECT pg_temp.t(91,'VIEW V10','Yalnızca OYNANDI maç; her maç için iki satır',          'OK', pg_temp.k('(SELECT count(*) FROM v_takim_mac_sonuclari WHERE tournament_id = 9007) = 2 AND NOT EXISTS (SELECT 1 FROM v_takim_mac_sonuclari WHERE match_id IN (9091, 9092))'));
SELECT pg_temp.t(92,'VIEW V10','Ev satırı: A, rakip B, ev sahibi, 3-1, G',               'OK', pg_temp.k('EXISTS (SELECT 1 FROM v_takim_mac_sonuclari WHERE match_id = 9090 AND team_id = 9001 AND rakip_id = 9002 AND ev_sahibi AND atilan = 3 AND yenilen = 1 AND sonuc = ''G'')'));
SELECT pg_temp.t(93,'VIEW V10','Deplasman satırı ters: B, rakip A, 1-3, M',              'OK', pg_temp.k('EXISTS (SELECT 1 FROM v_takim_mac_sonuclari WHERE match_id = 9090 AND team_id = 9002 AND rakip_id = 9001 AND NOT ev_sahibi AND atilan = 1 AND yenilen = 3 AND sonuc = ''M'')'));
SELECT pg_temp.t(94,'VIEW V10','Skor 3-3 yapılır: iki satır da B (VIEW veri saklamaz)',  'OK', 'UPDATE match_results SET away_score = 3 WHERE match_id = 9090; ' || pg_temp.k('(SELECT count(*) FROM v_takim_mac_sonuclari WHERE match_id = 9090 AND sonuc = ''B'') = 2'));
SELECT pg_temp.t(95,'VIEW V10','Maç IPTAL edilince VIEW''dan çıkar',                     'OK', 'UPDATE matches SET status = ''IPTAL'' WHERE id = 9090; ' || pg_temp.k('NOT EXISTS (SELECT 1 FROM v_takim_mac_sonuclari WHERE tournament_id = 9007)'));

-- ---------------- Saha randevuları (V12: SL011, SL012, ux_venue_reservations_slot) ----------------
-- Hazırlıkta Saha 1'e 23.12 15:00 maçı (9096, T2 D–E) eklenir. Randevu bir saatlik dilimdir; maç başladığı saatin dilimine düşer.
CREATE FUNCTION pg_temp.r(p_v int, p_d text, p_time text, p_s text DEFAULT 'AKTIF') RETURNS text LANGUAGE sql AS $$
  SELECT format('INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status, cancelled_at) VALUES (%s, %L, %L, ''Test randevu'', 9001, %L, %s)',
                p_v, p_d, p_time, p_s, CASE WHEN p_s = 'IPTAL' THEN 'now()' ELSE 'NULL' END)
$$;
SELECT pg_temp.t( 96,'Randevu V12','Randevu sahibi kullanıcı ve 23.12 15:00 maçı (hazırlık)', 'OK', 'INSERT INTO users (id, username, password, role) VALUES (9001, ''test_randevu'', ''-'', ''REFEREE''); ' || pg_temp.m(9096,9002,9004,9005,9001,'2026-12-23','15:00','PLANLANDI'));
SELECT pg_temp.t( 97,'Randevu V12','Maçlı dilime randevu: Saha 1, 23.12 15:00',               'SL011', pg_temp.r(9001,'2026-12-23','15:00'));
SELECT pg_temp.t( 98,'Randevu V12','Boş dilime randevu: Saha 1, 24.12 10:00',                 'OK',    pg_temp.r(9001,'2026-12-24','10:00'));
SELECT pg_temp.t( 99,'Randevu V12','Aynı dilime ikinci aktif randevu',                       'ux_venue_reservations_slot', pg_temp.r(9001,'2026-12-24','10:00'));
SELECT pg_temp.t(100,'Randevu V12','Randevulu dilime maç: T2, D–E, 24.12 10:45 (aynı dilim)', 'SL012', pg_temp.m(9100,9002,9004,9005,9001,'2026-12-24','10:45','PLANLANDI'));
SELECT pg_temp.t(101,'Randevu V12','Aynı maç bir sonraki dilimde: 24.12 11:00',               'OK',    pg_temp.m(9101,9002,9004,9005,9001,'2026-12-24','11:00','PLANLANDI'));
SELECT pg_temp.t(102,'Randevu V12','UPDATE: maçın saati randevulu 10:00 yapılır',             'SL012', 'UPDATE matches SET match_time = ''10:00'' WHERE id = 9101');
SELECT pg_temp.t(103,'Randevu V12','IPTAL maç randevulu dilime yazılabilir',                  'OK',    pg_temp.m(9103,9002,9004,9005,9001,'2026-12-24','10:00','IPTAL'));
SELECT pg_temp.t(104,'Randevu V12','IPTAL maç PLANLANDI yapılır (randevulu dilim)',           'SL012', 'UPDATE matches SET status = ''PLANLANDI'' WHERE id = 9103');
SELECT pg_temp.t(105,'Randevu V12','Randevu iptal edilir; aynı dilime yeni randevu',          'OK',    'UPDATE venue_reservations SET status = ''IPTAL'', cancelled_at = now() WHERE venue_id = 9001 AND reservation_date = ''2026-12-24''; ' || pg_temp.r(9001,'2026-12-24','10:00'));
SELECT pg_temp.t(106,'Randevu V12','Buçuklu saat 10:30',                                     'ck_venue_reservations_hour', pg_temp.r(9001,'2026-12-25','10:30'));
SELECT pg_temp.t(107,'Randevu V12','09–21 dışı: 22:00',                                      'ck_venue_reservations_hour', pg_temp.r(9001,'2026-12-25','22:00'));
SELECT pg_temp.t(108,'Randevu V12','IPTAL ama iptal zamanı boş',                             'ck_venue_reservations_cancel', 'INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status) VALUES (9001, ''2026-12-25'', ''10:00'', ''Test randevu'', 9001, ''IPTAL'')');
SELECT pg_temp.t(109,'Randevu V12','İptal edilmiş randevu maçlı dilimde tutulabilir; AKTIF yapılamaz', 'SL011', pg_temp.r(9001,'2026-12-23','15:00','IPTAL') || '; UPDATE venue_reservations SET status = ''AKTIF'', cancelled_at = NULL WHERE reservation_date = ''2026-12-23''');

-- ---------------- Randevu istekleri (V13: STUDENT, BEKLEMEDE/REDDEDILDI) ----------------
SELECT pg_temp.t(110,'İstek V13','STUDENT rolü (öğrenci)',                                'OK',    'INSERT INTO users (id, username, password, role) VALUES (9002, ''test_ogrenci'', ''-'', ''STUDENT''), (9003, ''test_ogrenci2'', ''-'', ''STUDENT'')');
SELECT pg_temp.t(111,'İstek V13','Geçersiz rol',                                          'ck_users_role', 'INSERT INTO users (username, password, role) VALUES (''test_x'', ''-'', ''VELI'')');
SELECT pg_temp.t(112,'İstek V13','Bekleyen istek maçlı dilime yazılabilir (slotu doldurmaz)', 'OK',  'INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status) VALUES (9001, ''2026-12-23'', ''15:00'', ''Istek'', 9002, ''BEKLEMEDE'')');
SELECT pg_temp.t(113,'İstek V13','Aynı öğrenci aynı saate ikinci bekleyen istek',           'ux_venue_reservations_pending_user', 'INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status) VALUES (9001, ''2026-12-23'', ''15:00'', ''Istek'', 9002, ''BEKLEMEDE'')');
SELECT pg_temp.t(114,'İstek V13','Başka öğrenci aynı saate istek',                          'OK',    'INSERT INTO venue_reservations (venue_id, reservation_date, start_time, purpose, user_id, status) VALUES (9001, ''2026-12-23'', ''15:00'', ''Istek'', 9003, ''BEKLEMEDE'')');
SELECT pg_temp.t(115,'İstek V13','Maçlı dilimdeki istek onaylanır (AKTIF)',                 'SL011', 'UPDATE venue_reservations SET status = ''AKTIF'', reviewed_at = now() WHERE user_id = 9002');
SELECT pg_temp.t(116,'İstek V13','Bekleyen istekte gerekçe',                               'ck_venue_reservations_review', 'UPDATE venue_reservations SET review_note = ''x'' WHERE user_id = 9002');
SELECT pg_temp.t(117,'İstek V13','Ret gerekçeyle',                                          'OK',    'UPDATE venue_reservations SET status = ''REDDEDILDI'', review_note = ''Saha dolu'', reviewed_at = now(), reviewed_by = 9001 WHERE user_id = 9002');
SELECT pg_temp.t(118,'İstek V13','Geçersiz durum ONAY',                                     'ck_venue_reservations_status', 'UPDATE venue_reservations SET status = ''ONAY'' WHERE user_id = 9003');

-- ---------------- Öğrenci–oyuncu bağlantısı (V14) ----------------
SELECT pg_temp.t(119,'Bağlantı V14','Öğrenci bekleyen bağlantı',                     'OK',    'UPDATE users SET player_id = 9001, player_link_status = ''BEKLEMEDE'' WHERE id = 9002');
SELECT pg_temp.t(120,'Bağlantı V14','Oyuncusuz durum',                                'ck_users_player_link', 'UPDATE users SET player_link_status = ''BEKLEMEDE'' WHERE id = 9003');
SELECT pg_temp.t(121,'Bağlantı V14','Hakem hesabı oyuncuya bağlanır',                 'ck_users_player_student', 'UPDATE users SET player_id = 9002, player_link_status = ''BEKLEMEDE'' WHERE id = 9001');
SELECT pg_temp.t(122,'Bağlantı V14','Aynı oyuncuya iki onaylı hesap',                 'ux_users_player_approved', 'UPDATE users SET player_link_status = ''ONAYLANDI'' WHERE id = 9002; UPDATE users SET player_id = 9001, player_link_status = ''ONAYLANDI'' WHERE id = 9003');
SELECT pg_temp.t(123,'Bağlantı V14','Geçersiz bağlantı durumu',                       'ck_users_player_link_status', 'UPDATE users SET player_link_status = ''TAMAM'' WHERE id = 9002');
SET CONSTRAINTS ALL DEFERRED;

SELECT no AS "#", grup, senaryo, beklenen, gercek,
       CASE WHEN gercek = beklenen OR gercek LIKE beklenen || ' %' OR gercek LIKE '% ' || beklenen
            THEN '✅' ELSE '❌' END AS durum
  FROM sonuc ORDER BY no;

SELECT count(*) FILTER (WHERE gercek = beklenen OR gercek LIKE beklenen || ' %' OR gercek LIKE '% ' || beklenen) AS gecen,
       count(*) AS toplam
  FROM sonuc;

ROLLBACK;
