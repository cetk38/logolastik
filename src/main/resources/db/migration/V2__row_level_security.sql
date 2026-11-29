-- Satır düzeyi güvenlik (RLS) altyapısı.
--
-- Uygulama her işlemin başında iki ayarı işlem süresince (is_local = true) kurar:
--   app.tenant_id : oturumdaki kullanıcının dükkânı; yoksa boş
--   app.platform  : PLATFORM_ADMIN işlemi için 'true'; yoksa boş
-- Hiçbiri kurulmamışsa politikalar hiçbir satırı göstermez.
--
-- ${app_role} Flyway yer tutucusudur: uygulamanın kısıtlı veritabanı kullanıcısı.

-- Ayar hiç kurulmamışsa NULL, önceki bir işlemde kurulup bırakılmışsa '' gelir;
-- ikisi de "bağlam yok" demektir.
CREATE FUNCTION app_current_tenant_id() RETURNS bigint
    LANGUAGE sql STABLE
    RETURN NULLIF(current_setting('app.tenant_id', true), '')::bigint;

CREATE FUNCTION app_is_platform() RETURNS boolean
    LANGUAGE sql STABLE
    RETURN COALESCE(current_setting('app.platform', true), '') = 'true';

-- tenant: dükkân yalnızca kendi satırını görür; açma ve değiştirme platform yöneticisindedir.
ALTER TABLE tenant ENABLE ROW LEVEL SECURITY;

CREATE POLICY tenant_own_select ON tenant
    FOR SELECT
    USING (id = app_current_tenant_id());

CREATE POLICY tenant_platform_all ON tenant
    FOR ALL
    USING (app_is_platform())
    WITH CHECK (app_is_platform());

-- app_user: dükkân yalnızca kendi kullanıcılarını görür ve değiştirir.
-- Platform yöneticisi dükkân sahibini açabilmek için tüm kullanıcılara erişir.
-- İş tablolarında (müşteri, satış...) platform dalı OLMAYACAK.
ALTER TABLE app_user ENABLE ROW LEVEL SECURITY;

CREATE POLICY app_user_tenant_all ON app_user
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

CREATE POLICY app_user_platform_all ON app_user
    FOR ALL
    USING (app_is_platform())
    WITH CHECK (app_is_platform());

-- Giriş: parola doğrulanmadan önce kiracı bilinmez, bu yüzden kullanıcı RLS altında
-- aranamaz. Bu işlev tablo sahibi yetkisiyle çalışır ve yalnızca telefonu tam eşleşen
-- etkin kullanıcıyı döndürür. Kiracı bağlamı olmadan veri okumanın tek yolu budur.
CREATE FUNCTION auth_find_user(p_phone text)
    RETURNS TABLE (
        id            bigint,
        tenant_id     bigint,
        full_name     text,
        phone         varchar,
        password_hash varchar,
        role          varchar
    )
    LANGUAGE sql STABLE
    SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
    SELECT u.id, u.tenant_id, u.full_name, u.phone, u.password_hash, u.role
    FROM app_user u
    WHERE u.phone = p_phone
      AND u.active
$$;

REVOKE ALL ON FUNCTION auth_find_user(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION auth_find_user(text) TO "${app_role}";

-- Tablo yetkileri. DELETE ve TRUNCATE bilerek verilmez.
GRANT SELECT, INSERT, UPDATE ON tenant, app_user TO "${app_role}";
