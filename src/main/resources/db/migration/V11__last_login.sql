-- Kullanıcının son başarılı girişi: platform yönetimindeki dükkân listesinde "son giriş".
-- Girişte yalnızca bu sütun yazılır (updated_at değişmez). Yetki: app_user tablosunda
-- UPDATE zaten verilidir (V2).
ALTER TABLE app_user ADD COLUMN last_login_at TIMESTAMPTZ;
