-- 24. adım: öğrenci hesabını bir oyuncuya bağlama (öğrenci numarası + yönetici onayı).
-- Öğrenci kayıtta ya da Profilim'de öğrenci numarasını yazar; eşleşen oyuncuya BEKLEMEDE bağlantı oluşur.
-- Yönetici onaylarsa ONAYLANDI; reddederse REDDEDILDI (öğrenci yeniden isteyebilir).
-- Bir oyuncu en fazla bir onaylı hesaba bağlıdır; yalnızca STUDENT hesabı oyuncuya bağlanır.

ALTER TABLE users
    ADD COLUMN player_id          BIGINT,
    ADD COLUMN player_link_status VARCHAR(12),
    ADD CONSTRAINT fk_users_player FOREIGN KEY (player_id) REFERENCES players (id),
    ADD CONSTRAINT ck_users_player_link_status
        CHECK (player_link_status IN ('BEKLEMEDE', 'ONAYLANDI', 'REDDEDILDI')),
    ADD CONSTRAINT ck_users_player_link
        CHECK ((player_id IS NULL) = (player_link_status IS NULL)),
    ADD CONSTRAINT ck_users_player_student
        CHECK (player_id IS NULL OR role = 'STUDENT');

-- Bir oyuncunun tek onaylı hesabı olur (bekleyen istekler birden çok olabilir).
CREATE UNIQUE INDEX ux_users_player_approved ON users (player_id) WHERE player_link_status = 'ONAYLANDI';
-- Onay bekleyen bağlantılar (yönetici listesi ve navbar sayısı).
CREATE INDEX ix_users_player_pending ON users (player_id) WHERE player_link_status = 'BEKLEMEDE';
