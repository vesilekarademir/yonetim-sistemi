-- V6: SL006 - Bir takım aynı turnuvada aynı turda (round_no) iptal edilmemiş ikinci bir maça çıkamaz.
--
-- 6. adımda bu kuralı yalnızca round-robin algoritması garanti ediyordu. 11. adımda maçlar elle
-- planlanıp yeniden planlanabildiği ve iptal edilen maçlar geri açılabildiği için kural DB'ye taşındı.
-- İptal maçlar kontrol dışıdır (iptal maçın takımı aynı turda başka maça çıkabilir).
--
-- Eşzamanlılık: V3'teki aynı gün trigger'ıyla aynı yöntem. İki takım için 4242 anahtar alanında
-- transaction düzeyinde advisory lock alınır (önce küçük id). Aynı işlemde V3 trigger'ı da aynı
-- kilitleri almış olabilir; advisory lock aynı oturumda tekrar alınabilir, bekleme olmaz.
-- Trigger'lar ada göre sırayla çalışır: trg_matches_same_day (SL001), sonra trg_matches_same_round (SL006).

-- Mevcut veri kurala uymuyorsa migration durur (trigger yalnızca yeni yazımları denetler).
DO $$
DECLARE
    v_ihlal BIGINT;
BEGIN
    SELECT count(*) INTO v_ihlal
      FROM (SELECT m.tournament_id, m.round_no, t.takim
              FROM matches m
             CROSS JOIN LATERAL (VALUES (m.home_team_id), (m.away_team_id)) AS t(takim)
             WHERE m.status <> 'IPTAL'
             GROUP BY m.tournament_id, m.round_no, t.takim
            HAVING count(*) > 1) x;
    IF v_ihlal > 0 THEN
        RAISE EXCEPTION 'V6: % takım aynı turnuvada aynı turda birden fazla maça çıkıyor; önce veriyi düzeltin.', v_ihlal;
    END IF;
END $$;

CREATE FUNCTION fn_matches_same_round_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_conflict_id BIGINT;
BEGIN
    IF NEW.status = 'IPTAL' THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(4242, LEAST(NEW.home_team_id, NEW.away_team_id)::int);
    PERFORM pg_advisory_xact_lock(4242, GREATEST(NEW.home_team_id, NEW.away_team_id)::int);

    SELECT m.id INTO v_conflict_id
      FROM matches m
     WHERE m.tournament_id = NEW.tournament_id
       AND m.round_no      = NEW.round_no
       AND m.status       <> 'IPTAL'
       AND m.id           <> NEW.id
       AND (m.home_team_id IN (NEW.home_team_id, NEW.away_team_id)
         OR m.away_team_id IN (NEW.home_team_id, NEW.away_team_id))
     LIMIT 1;

    IF v_conflict_id IS NOT NULL THEN
        RAISE EXCEPTION 'Bir takım aynı turnuvada aynı turda iki maça çıkamaz (tur: %, çakışan maç: %)',
                        NEW.round_no, v_conflict_id
              USING ERRCODE = 'SL006';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_matches_same_round
    BEFORE INSERT OR UPDATE OF tournament_id, round_no, home_team_id, away_team_id, status
    ON matches
    FOR EACH ROW
    EXECUTE FUNCTION fn_matches_same_round_check();
