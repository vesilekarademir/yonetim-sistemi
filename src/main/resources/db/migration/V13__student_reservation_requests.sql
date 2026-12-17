-- V13: Öğrenci hesabı ve onaylı randevu isteği (23. adım).
--
-- users.role: STUDENT (öğrenci) eklenir. Öğrenci kendisi kaydolur, yalnızca randevu isteği gönderir.
--
-- venue_reservations.status:
--   BEKLEMEDE  : hakem/öğrenci isteği; yönetici kararını bekler. Slotu DOLDURMAZ (aynı saate birden çok istek olabilir).
--   AKTIF      : onaylı randevu (yöneticinin randevusu doğrudan AKTIF). Slotu doldurur (ux_venue_reservations_slot, SL011, SL012).
--   REDDEDILDI : yönetici reddetti (gerekçe isteğe bağlı) ya da aynı saate başka istek onaylandı.
--   IPTAL      : sahibi ya da yönetici iptal etti.
-- Mevcut satırlar AKTIF/IPTAL olduğu için veri dönüşümü gerekmez.
--
-- SL011 trigger'ı (V12) yalnızca AKTIF satırı denetler; BEKLEMEDE→AKTIF onay geçişinde de çalışır
-- (UPDATE OF status). Bu yüzden onay anında maçlı dilim DB'de de reddedilir.

ALTER TABLE users DROP CONSTRAINT ck_users_role;
ALTER TABLE users ADD CONSTRAINT ck_users_role CHECK (role IN ('ADMIN', 'REFEREE', 'STUDENT'));

ALTER TABLE venue_reservations
    ADD COLUMN reviewed_at  TIMESTAMP,
    ADD COLUMN reviewed_by  BIGINT,
    ADD COLUMN review_note  VARCHAR(200),
    ADD CONSTRAINT fk_venue_reservations_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (id);

ALTER TABLE venue_reservations DROP CONSTRAINT ck_venue_reservations_status;
ALTER TABLE venue_reservations ADD CONSTRAINT ck_venue_reservations_status
    CHECK (status IN ('BEKLEMEDE', 'AKTIF', 'REDDEDILDI', 'IPTAL'));

-- Gerekçe yalnızca reddedilen istekte; bekleyen istekte karar zamanı yok.
ALTER TABLE venue_reservations ADD CONSTRAINT ck_venue_reservations_review CHECK (
    (review_note IS NULL OR status = 'REDDEDILDI')
    AND (status <> 'BEKLEMEDE' OR reviewed_at IS NULL));

-- Bir kullanıcı aynı saate ikinci bir bekleyen istek gönderemez.
CREATE UNIQUE INDEX ux_venue_reservations_pending_user
    ON venue_reservations (venue_id, reservation_date, start_time, user_id)
    WHERE status = 'BEKLEMEDE';

CREATE INDEX ix_venue_reservations_pending ON venue_reservations (status) WHERE status = 'BEKLEMEDE';
