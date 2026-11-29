-- Parolanın son değiştiği an. Parola değişince ya da sıfırlanınca, bundan önce açılmış
-- oturumlar bir sonraki istekte kapanır (ör. telefonu çalınan kullanıcının parolası
-- sıfırlandığında eski oturum açık kalmasın). Yetki: app_user tablosunda UPDATE verilidir (V2).
ALTER TABLE app_user ADD COLUMN password_changed_at TIMESTAMPTZ;
