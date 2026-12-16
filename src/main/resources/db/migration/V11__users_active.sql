-- 20. adım: giriş ve roller.
-- Kullanıcı silinmez, pasif yapılır (active = false); pasif kullanıcı giriş yapamaz.
-- Kullanıcı adı büyük-küçük harf farkı gözetilmeden tekildir ("Hakem" ile "hakem" aynı kişi sayılır).
ALTER TABLE users
    ADD COLUMN active     BOOLEAN   NOT NULL DEFAULT TRUE,
    ADD COLUMN created_at TIMESTAMP NOT NULL DEFAULT now();

CREATE UNIQUE INDEX ux_users_username_lower ON users (lower(username));

ALTER TABLE users
    ADD CONSTRAINT ck_users_username CHECK (username ~ '^[A-Za-z0-9._-]{3,50}$');
