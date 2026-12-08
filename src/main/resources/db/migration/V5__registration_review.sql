-- V5: Turnuva başvurusunun değerlendirilmesi (Adım 10)
--   * review_note : ret gerekçesi (isteğe bağlı, yalnızca REDDEDILDI başvuruda)
--   * reviewed_at : karar (onay/ret) zamanı; BEKLEMEDE başvuruda boş
--   * SL004: Turnuvada iptal edilmemiş maç varsa (fikstür oluşmuşsa) başvurular kapalıdır:
--            yeni başvuru eklenemez, durum değiştirilemez.
--   * SL005: Başvuru durum geçişleri:
--              BEKLEMEDE  → ONAYLANDI, REDDEDILDI
--              ONAYLANDI  → REDDEDILDI
--              REDDEDILDI → BEKLEMEDE   (yeniden değerlendirme)
--
-- "Turnuva tamamlandıysa başvuru yapılamaz" kuralı bugünün tarihine bağlı olduğu için DB'de
-- değil, yalnızca serviste uygulanır (aynı veri bir gün geçerli, ertesi gün hatalı olmasın).
--
-- Eşzamanlılık: trigger, turnuva için transaction düzeyinde advisory lock alır
-- (anahtar alanı 4243; V3'teki takım kilitleri 4242 alanındadır, çakışmaz).
-- Otomatik fikstür üretimi (6. adım) de başta aynı kilidi alır; böylece bir onay ile
-- fikstür üretimi aynı anda yürüyemez.

ALTER TABLE tournament_teams
    ADD COLUMN review_note VARCHAR(500),
    ADD COLUMN reviewed_at TIMESTAMP;

-- Daha önce karar verilmiş başvurular için karar zamanı bilinmiyor; başvuru zamanı kullanılır.
UPDATE tournament_teams SET reviewed_at = applied_at WHERE status <> 'BEKLEMEDE';

ALTER TABLE tournament_teams
    ADD CONSTRAINT ck_tournament_teams_review CHECK (
        (status = 'BEKLEMEDE' AND reviewed_at IS NULL AND review_note IS NULL)
        OR (status <> 'BEKLEMEDE' AND (review_note IS NULL OR status = 'REDDEDILDI'))
    );

CREATE FUNCTION fn_tournament_teams_rules() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    -- Yalnızca durum değişikliği kurallıdır; aynı durumda kalan güncellemeler (ör. gerekçe) serbesttir.
    IF TG_OP = 'UPDATE' AND NEW.status = OLD.status AND NEW.tournament_id = OLD.tournament_id THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(4243, NEW.tournament_id::int);

    IF EXISTS (SELECT 1 FROM matches m
                WHERE m.tournament_id = NEW.tournament_id
                  AND m.status <> 'IPTAL') THEN
        RAISE EXCEPTION 'Turnuva % için fikstür oluşturulmuş; başvurular kapalı', NEW.tournament_id
              USING ERRCODE = 'SL004';
    END IF;

    IF TG_OP = 'UPDATE' AND NOT (
           (OLD.status = 'BEKLEMEDE'  AND NEW.status IN ('ONAYLANDI', 'REDDEDILDI'))
        OR (OLD.status = 'ONAYLANDI'  AND NEW.status = 'REDDEDILDI')
        OR (OLD.status = 'REDDEDILDI' AND NEW.status = 'BEKLEMEDE')) THEN
        RAISE EXCEPTION 'Başvuru durumu % → % yapılamaz', OLD.status, NEW.status
              USING ERRCODE = 'SL005';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_tournament_teams_rules
    BEFORE INSERT OR UPDATE OF status, tournament_id
    ON tournament_teams
    FOR EACH ROW
    EXECUTE FUNCTION fn_tournament_teams_rules();
