-- Adım 9: Turnuva adı tekil olmalı.
-- Büyük-küçük harf farkı gözetilmez ("Güz Ligi" ile "güz ligi" aynı ad sayılır); bu yüzden
-- düz UNIQUE kısıtı yerine lower(name) üzerinde tekil bir ifade indeksi kullanılır.
-- Servis kayıttan önce aynı kontrolü yapar; indeks eşzamanlı kayıtlara karşı son savunmadır
-- ve ihlali (23505) DbErrorTranslator Türkçe mesaja çevirir.
CREATE UNIQUE INDEX ux_tournaments_name ON tournaments (lower(name));
