-- V9: Oyuncu maç istatistiklerinin kuralları.
--
-- 1) Performans puanı 0,5 adımlıdır (1, 1.5, … 10): ck_player_match_stats_rating_step.
-- 2) SL010: Futbol ve basketbolda bir takımın oyuncu gol/sayı toplamı o takımın skoruna eşittir.
--    Voleybol muaf (skor set sayısıdır, oyuncu sayısı ise sayı). Kendi kalesine gol kapsam dışıdır.
--
-- Neden DEFERRABLE (constraint trigger, INITIALLY DEFERRED):
--   Skor ve istatistikler birden çok SQL cümlesiyle yazılır (sonuç satırı, sonra oyuncu satırları;
--   düzeltmede eski satırların silinip yenilerinin eklenmesi). Bu ara adımlarda toplam geçici olarak
--   skoru tutmaz. Kontrol her satırda hemen yapılsaydı doğru bir kaydı bile yazmak imkânsız olurdu.
--   Ertelenmiş trigger kontrolü transaction'ın sonuna (COMMIT) bırakır: yalnızca son durum denetlenir.
--   Servis, hatayı kendi içinde yakalayıp Türkçe mesaja çevirebilmek için yazdıktan sonra
--   SET CONSTRAINTS ... IMMEDIATE çalıştırır; bekleyen kontroller o anda yapılır.
--
-- Kapsam: Kontrol, sonucu olan ve en az bir istatistik satırı bulunan maçlarda yapılır.
--   İstatistiği hiç girilmemiş sonuç (ör. servisi atlayan eski/test verisi) DB'de reddedilmez;
--   "futbol ve basketbolda istatistik girişi zorunlu" kuralı iş akışı kuralıdır ve serviste uygulanır.
--   DB'nin garantisi: girilmiş istatistik skorla asla çelişmez.

-- Mevcut puanlar en yakın 0,5'e yuvarlanır (dev seed'i zaten yuvarlanmış hâliyle yeniden yüklenir;
-- bu UPDATE, seed'den önce çalışan bu migration'ın CHECK'i ekleyebilmesi içindir).
UPDATE player_match_stats
   SET rating = round(rating * 2) / 2
 WHERE rating IS NOT NULL
   AND rating * 2 <> trunc(rating * 2);

ALTER TABLE player_match_stats
    ADD CONSTRAINT ck_player_match_stats_rating_step
        CHECK (rating IS NULL OR rating * 2 = trunc(rating * 2));

-- Bir maçın istatistik/skor tutarlılığı. Ortak fonksiyon; iki tablonun trigger'ı da çağırır.
CREATE FUNCTION fn_mac_istatistik_tutarli(p_match_id BIGINT) RETURNS void
LANGUAGE plpgsql AS $$
DECLARE
    v_spor  VARCHAR(20);
    v_ev    BIGINT;
    v_dep   BIGINT;
    v_ev_s  INTEGER;
    v_dep_s INTEGER;
    v_ev_t  BIGINT;
    v_dep_t BIGINT;
    v_satir BIGINT;
BEGIN
    SELECT t.sport_type, m.home_team_id, m.away_team_id, r.home_score, r.away_score
      INTO v_spor, v_ev, v_dep, v_ev_s, v_dep_s
      FROM matches m
      JOIN tournaments t ON t.id = m.tournament_id
      JOIN match_results r ON r.match_id = m.id
     WHERE m.id = p_match_id;

    IF NOT FOUND OR v_spor NOT IN ('FUTBOL', 'BASKETBOL') THEN
        RETURN;  -- maç silinmiş, sonucu yok ya da voleybol
    END IF;

    SELECT count(*),
           COALESCE(sum(goals) FILTER (WHERE team_id = v_ev), 0),
           COALESCE(sum(goals) FILTER (WHERE team_id = v_dep), 0)
      INTO v_satir, v_ev_t, v_dep_t
      FROM player_match_stats
     WHERE match_id = p_match_id;

    IF v_satir > 0 AND (v_ev_t <> v_ev_s OR v_dep_t <> v_dep_s) THEN
        RAISE EXCEPTION 'Oyuncu gol/sayı toplamı skoru tutmuyor (maç: %, skor: %-%, oyuncu toplamı: %-%)',
                        p_match_id, v_ev_s, v_dep_s, v_ev_t, v_dep_t
              USING ERRCODE = 'SL010';
    END IF;
END;
$$;

-- Mevcut veri kurala uymuyorsa migration durur.
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN SELECT DISTINCT match_id FROM player_match_stats LOOP
        PERFORM fn_mac_istatistik_tutarli(r.match_id);
    END LOOP;
END $$;

CREATE FUNCTION fn_player_match_stats_tutarlilik() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        PERFORM fn_mac_istatistik_tutarli(OLD.match_id);
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE') AND (TG_OP = 'INSERT' OR NEW.match_id <> OLD.match_id) THEN
        PERFORM fn_mac_istatistik_tutarli(NEW.match_id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE FUNCTION fn_match_results_tutarlilik() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM fn_mac_istatistik_tutarli(NEW.match_id);
    IF TG_OP = 'UPDATE' AND NEW.match_id <> OLD.match_id THEN
        PERFORM fn_mac_istatistik_tutarli(OLD.match_id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_player_match_stats_tutarlilik
    AFTER INSERT OR UPDATE OF match_id, team_id, goals OR DELETE
    ON player_match_stats
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION fn_player_match_stats_tutarlilik();

CREATE CONSTRAINT TRIGGER trg_match_results_tutarlilik
    AFTER INSERT OR UPDATE OF match_id, home_score, away_score
    ON match_results
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION fn_match_results_tutarlilik();
