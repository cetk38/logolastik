-- Müşteri ve araç tabloları.

CREATE TABLE customer (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id   BIGINT      NOT NULL REFERENCES tenant (id),
    full_name   TEXT        NOT NULL,
    -- Arama için: adın küçük harfe çevrilmiş, Türkçe harfleri sadeleştirilmiş hâli
    -- ("Şükrü Çağlar" -> "sukru caglar"). Uygulama full_name ile birlikte günceller.
    name_search TEXT        NOT NULL,
    -- İsteğe bağlı. Yalnızca rakam, baştaki 0 olmadan 10 hane (cep ya da sabit hat).
    phone       VARCHAR(10),
    type        VARCHAR(16) NOT NULL DEFAULT 'INDIVIDUAL',
    tax_no      VARCHAR(11),
    note        TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT customer_type_check CHECK (type IN ('INDIVIDUAL', 'COMMERCIAL')),
    CONSTRAINT customer_phone_format_check CHECK (phone ~ '^[2-9][0-9]{9}$'),
    CONSTRAINT customer_tax_no_format_check CHECK (tax_no ~ '^([0-9]{10}|[0-9]{11})$'),
    -- Başka tabloların (tenant_id, customer_id) ile bağlanabilmesi için.
    CONSTRAINT customer_tenant_id_id_key UNIQUE (tenant_id, id)
);

CREATE INDEX customer_tenant_name_search_idx ON customer (tenant_id, name_search);
CREATE INDEX customer_tenant_phone_idx ON customer (tenant_id, phone);
CREATE INDEX customer_tenant_created_at_idx ON customer (tenant_id, created_at DESC);

CREATE TABLE vehicle (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id   BIGINT      NOT NULL REFERENCES tenant (id),
    customer_id BIGINT      NOT NULL,
    -- Boşluksuz ve büyük harf saklanır (34ABC123); ekranda "34 ABC 123" gösterilir.
    plate       VARCHAR(10) NOT NULL,
    description TEXT,
    tire_size   VARCHAR(30),
    note        TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT vehicle_plate_format_check CHECK (plate ~ '^[A-Z0-9]{2,10}$'),
    -- Plaka dükkân içinde benzersizdir; farklı dükkânlar aynı plakayı kaydedebilir.
    CONSTRAINT vehicle_tenant_plate_key UNIQUE (tenant_id, plate),
    -- Bileşik anahtar: araç yalnızca kendi dükkânının müşterisine bağlanabilir.
    CONSTRAINT vehicle_customer_fkey
        FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id)
);

CREATE INDEX vehicle_tenant_customer_idx ON vehicle (tenant_id, customer_id);

-- İş tabloları: yalnızca dükkân bağlamı. Platform dalı yoktur.
ALTER TABLE customer ENABLE ROW LEVEL SECURITY;

CREATE POLICY customer_tenant_all ON customer
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE vehicle ENABLE ROW LEVEL SECURITY;

CREATE POLICY vehicle_tenant_all ON vehicle
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

-- DELETE ve TRUNCATE bilerek verilmez.
GRANT SELECT, INSERT, UPDATE ON customer, vehicle TO "${app_role}";
