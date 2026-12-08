-- V8: Maç sonucunun spor türüne göre geçerliliği.
--
-- SL008: Basketbolda beraberlik olmaz.
-- SL009: Voleybolda skor set sayısıdır; geçerli sonuçlar 3-0, 3-1, 3-2 ve tersleri.
-- Futbolda yalnızca negatif skor yasak; bu V1'deki ck_match_results_scores ile zaten sağlanıyor.
--
-- Neden trigger: Kural, sonucun başka bir tablodaki (tournaments.sport_type) değere göre geçerliliğidir;
-- CHECK kısıtı başka tabloya bakamaz. Maçı olan turnuvanın spor türü değiştirilemediği (servis) ve
-- maçın turnuvası değişmediği için yalnızca match_results üzerindeki yazımları denetlemek yeterlidir.
-- Kural serviste de var (MatchResultService); trigger servisi atlayan yazımlara karşı güvencedir.
-- "Tarihi gelmemiş maça sonuç girilmez" kuralı bugünün tarihine bağlı olduğu için yalnızca serviste.

-- Mevcut veri kurala uymuyorsa migration durur.
DO $$
DECLARE
    v_ihlal BIGINT;
BEGIN
    SELECT count(*) INTO v_ihlal
      FROM match_results r
      JOIN matches m     ON m.id = r.match_id
      JOIN tournaments t ON t.id = m.tournament_id
     WHERE (t.sport_type = 'BASKETBOL' AND r.home_score = r.away_score)
        OR (t.sport_type = 'VOLEYBOL'
            AND NOT (GREATEST(r.home_score, r.away_score) = 3 AND LEAST(r.home_score, r.away_score) <= 2));
    IF v_ihlal > 0 THEN
        RAISE EXCEPTION 'V8: % maç sonucu spor türünün kuralına uymuyor; önce veriyi düzeltin.', v_ihlal;
    END IF;
END $$;

CREATE FUNCTION fn_match_results_rules() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_spor VARCHAR(20);
BEGIN
    SELECT t.sport_type INTO v_spor
      FROM matches m
      JOIN tournaments t ON t.id = m.tournament_id
     WHERE m.id = NEW.match_id;

    IF NOT FOUND THEN
        RETURN NEW;  -- olmayan maç: hatayı FK kısıtı verir
    END IF;

    IF v_spor = 'BASKETBOL' AND NEW.home_score = NEW.away_score THEN
        RAISE EXCEPTION 'Basketbol maçı berabere bitemez (maç: %, skor: %-%)',
                        NEW.match_id, NEW.home_score, NEW.away_score
              USING ERRCODE = 'SL008';
    END IF;

    IF v_spor = 'VOLEYBOL'
       AND NOT (GREATEST(NEW.home_score, NEW.away_score) = 3 AND LEAST(NEW.home_score, NEW.away_score) <= 2) THEN
        RAISE EXCEPTION 'Voleybolda geçerli set skorları 3-0, 3-1, 3-2 ve tersleridir (maç: %, skor: %-%)',
                        NEW.match_id, NEW.home_score, NEW.away_score
              USING ERRCODE = 'SL009';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_match_results_rules
    BEFORE INSERT OR UPDATE OF match_id, home_score, away_score
    ON match_results
    FOR EACH ROW
    EXECUTE FUNCTION fn_match_results_rules();
