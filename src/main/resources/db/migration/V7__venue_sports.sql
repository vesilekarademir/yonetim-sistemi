-- V7: Saha-spor uyumu.
--
-- venue_sports: bir sahanın hangi spor türlerine uygun olduğu (Venue N:N spor türü).
--   Örn. Merkez Kampüs Stadı → FUTBOL; Kapalı Spor Salonu → BASKETBOL, VOLEYBOL.
--   Ayrı tablo seçildi: bir saha birden çok spora uygun olabilir (çok değerli özellik, 1NF);
--   spor → saha türü eşlemesi kodda sabit tutulmaz.
--
-- SL007: Planlanmış/oynanmış (iptal edilmemiş) bir maçın sahası, maçın turnuvasının spor türüne
--   uygun olmalı. Serviste de kontrol edilir; trigger servisi atlayan yazımlara karşı güvencedir.

CREATE TABLE venue_sports (
    venue_id    BIGINT      NOT NULL,
    sport_type  VARCHAR(20) NOT NULL,
    CONSTRAINT pk_venue_sports PRIMARY KEY (venue_id, sport_type),
    CONSTRAINT fk_venue_sports_venue FOREIGN KEY (venue_id) REFERENCES venues (id) ON DELETE CASCADE,
    CONSTRAINT ck_venue_sports_sport_type CHECK (sport_type IN ('FUTBOL', 'BASKETBOL', 'VOLEYBOL'))
);

-- Geriye dönük doldurma: her saha, iptal edilmemiş maçlarda ağırladığı sporlara uygun sayılır.
-- (Hiç maçı olmayan sahanın uygunluğu 18. adımdaki saha yönetiminde girilir.)
INSERT INTO venue_sports (venue_id, sport_type)
SELECT DISTINCT m.venue_id, t.sport_type
  FROM matches m
  JOIN tournaments t ON t.id = m.tournament_id
 WHERE m.venue_id IS NOT NULL
   AND m.status <> 'IPTAL';

CREATE FUNCTION fn_matches_venue_sport_check() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_sport VARCHAR(20);
BEGIN
    IF NEW.venue_id IS NULL OR NEW.status = 'IPTAL' THEN
        RETURN NEW;
    END IF;

    SELECT sport_type INTO v_sport FROM tournaments WHERE id = NEW.tournament_id;

    IF NOT EXISTS (SELECT 1 FROM venue_sports vs
                    WHERE vs.venue_id = NEW.venue_id
                      AND vs.sport_type = v_sport) THEN
        RAISE EXCEPTION 'Saha % bu spor türüne (%) uygun değil (maç: %)', NEW.venue_id, v_sport, NEW.id
              USING ERRCODE = 'SL007';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_matches_venue_sport
    BEFORE INSERT OR UPDATE OF tournament_id, venue_id, status
    ON matches
    FOR EACH ROW
    EXECUTE FUNCTION fn_matches_venue_sport_check();
