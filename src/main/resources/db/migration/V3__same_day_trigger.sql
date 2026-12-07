-- V3: Veritabanı seviyesindeki iş kuralı trigger'ları
--   SL001: Bir takım aynı turnuvada aynı gün ikinci maça çıkamaz (ev/deplasman fark etmez)
--   SL002: İstatistik satırındaki takım, maçın iki takımından biri olmalı
--   SL003: Oyuncu, maç tarihinde o takımın kadrosunda olmalı (maçın tarihi olmalı)
--
-- Eşzamanlılık: Uygulama READ COMMITTED ile çalışır. Kontrol sorgusundan önce iki takım
-- için de transaction düzeyinde advisory lock alınır (önce küçük id, deadlock olmasın).
-- Aynı takımı içeren eşzamanlı iki işlemden ikincisi, birincisi bitene kadar bekler.
-- Kilidi aldıktan sonra çalışan kontrol sorgusu yeni bir snapshot ile birincinin
-- commit ettiği satırı görür.

-- ---------------------------------------------------------------
-- Aynı gün iki maç yok
-- ---------------------------------------------------------------
CREATE FUNCTION fn_matches_same_day_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_conflict_id BIGINT;
BEGIN
    -- Tarihi atanmamış (TASLAK) veya iptal edilmiş maçlar kontrol edilmez
    IF NEW.match_date IS NULL OR NEW.status = 'IPTAL' THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(4242, LEAST(NEW.home_team_id, NEW.away_team_id)::int);
    PERFORM pg_advisory_xact_lock(4242, GREATEST(NEW.home_team_id, NEW.away_team_id)::int);

    SELECT m.id INTO v_conflict_id
      FROM matches m
     WHERE m.tournament_id = NEW.tournament_id
       AND m.match_date    = NEW.match_date
       AND m.status       <> 'IPTAL'
       AND m.id           <> NEW.id
       AND (m.home_team_id IN (NEW.home_team_id, NEW.away_team_id)
         OR m.away_team_id IN (NEW.home_team_id, NEW.away_team_id))
     LIMIT 1;

    IF v_conflict_id IS NOT NULL THEN
        RAISE EXCEPTION 'Bir takım aynı turnuvada aynı gün iki maça çıkamaz (tarih: %, çakışan maç: %)',
                        NEW.match_date, v_conflict_id
              USING ERRCODE = 'SL001';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_matches_same_day
    BEFORE INSERT OR UPDATE OF tournament_id, home_team_id, away_team_id, match_date, status
    ON matches
    FOR EACH ROW
    EXECUTE FUNCTION fn_matches_same_day_check();

-- ---------------------------------------------------------------
-- Oyuncu maç istatistiği tutarlılığı
-- ---------------------------------------------------------------
CREATE FUNCTION fn_player_match_stats_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_home BIGINT;
    v_away BIGINT;
    v_date DATE;
BEGIN
    SELECT home_team_id, away_team_id, match_date
      INTO v_home, v_away, v_date
      FROM matches
     WHERE id = NEW.match_id;

    IF NOT FOUND THEN
        RETURN NEW;  -- olmayan maç: hatayı FK kısıtı verir
    END IF;

    IF NEW.team_id NOT IN (v_home, v_away) THEN
        RAISE EXCEPTION 'Takım % bu maçta oynamıyor (maç: %)', NEW.team_id, NEW.match_id
              USING ERRCODE = 'SL002';
    END IF;

    IF v_date IS NULL THEN
        RAISE EXCEPTION 'Tarihi atanmamış maça istatistik girilemez (maç: %)', NEW.match_id
              USING ERRCODE = 'SL003';
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM team_players tp
         WHERE tp.player_id = NEW.player_id
           AND tp.team_id   = NEW.team_id
           AND tp.joined_at <= v_date
           AND (tp.left_at IS NULL OR tp.left_at > v_date)
    ) THEN
        RAISE EXCEPTION 'Oyuncu % maç tarihinde (%) takım % kadrosunda değil',
                        NEW.player_id, v_date, NEW.team_id
              USING ERRCODE = 'SL003';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_player_match_stats_check
    BEFORE INSERT OR UPDATE OF match_id, player_id, team_id
    ON player_match_stats
    FOR EACH ROW
    EXECUTE FUNCTION fn_player_match_stats_check();
