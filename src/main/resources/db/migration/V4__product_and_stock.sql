-- Ürün, lastik bilgisi ve stok hareketleri.
--
-- Stok kuralı: product.quantity doğrudan değiştirilemez. Uygulama yalnızca
-- stock_movement satırı ekler; adedi bu dosyadaki tetikleyici günceller. Uygulamanın
-- veritabanı kullanıcısına quantity sütununda ekleme ve güncelleme yetkisi verilmez,
-- hareket satırlarını da değiştiremez ve silemez.

-- Hareketi yazan kullanıcının aynı dükkândan olması için (bileşik yabancı anahtar).
ALTER TABLE app_user ADD CONSTRAINT app_user_tenant_id_id_key UNIQUE (tenant_id, id);

CREATE TABLE product (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id            BIGINT        NOT NULL REFERENCES tenant (id),
    kind                 VARCHAR(16)   NOT NULL,
    name                 TEXT          NOT NULL,
    -- Arama için: ad ve markanın sadeleştirilmiş hâli (bkz. customer.name_search).
    name_search          TEXT          NOT NULL,
    brand                TEXT,
    active               BOOLEAN       NOT NULL DEFAULT true,
    -- Fiyatlar KDV dahildir.
    sale_price_gross     NUMERIC(12,2) NOT NULL,
    vat_rate             NUMERIC(5,2)  NOT NULL,
    -- Son alış fiyatı (KDV dahil); isteğe bağlı.
    purchase_price_gross NUMERIC(12,2),
    -- Yalnızca stok hareketiyle değişir. Eksiye düşebilir (mal vardır ama girilmemiştir).
    -- SERVICE türünde kullanılmaz.
    quantity             INTEGER       NOT NULL DEFAULT 0,
    min_quantity         INTEGER       NOT NULL DEFAULT 0,
    shelf_code           VARCHAR(30),
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT product_kind_check CHECK (kind IN ('TIRE', 'SERVICE', 'OTHER')),
    CONSTRAINT product_sale_price_check CHECK (sale_price_gross >= 0),
    CONSTRAINT product_purchase_price_check CHECK (purchase_price_gross >= 0),
    CONSTRAINT product_vat_rate_check CHECK (vat_rate >= 0 AND vat_rate <= 100),
    CONSTRAINT product_min_quantity_check CHECK (min_quantity >= 0),
    CONSTRAINT product_tenant_id_id_key UNIQUE (tenant_id, id)
);

CREATE INDEX product_tenant_name_search_idx ON product (tenant_id, name_search);
CREATE INDEX product_tenant_kind_idx ON product (tenant_id, kind);

-- Lastiğe özgü alanlar ayrı tabloda durur; ürün çekirdeği sektörden bağımsız kalır.
CREATE TABLE tire_spec (
    product_id   BIGINT       PRIMARY KEY,
    tenant_id    BIGINT       NOT NULL REFERENCES tenant (id),
    pattern      TEXT,
    width        INTEGER      NOT NULL,
    aspect_ratio INTEGER      NOT NULL,
    rim          NUMERIC(3,1) NOT NULL,
    load_index   VARCHAR(10),
    speed_index  VARCHAR(3),
    season       VARCHAR(16)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT tire_spec_width_check CHECK (width BETWEEN 125 AND 395),
    CONSTRAINT tire_spec_aspect_ratio_check CHECK (aspect_ratio BETWEEN 20 AND 95),
    CONSTRAINT tire_spec_rim_check CHECK (rim BETWEEN 10 AND 26),
    CONSTRAINT tire_spec_season_check CHECK (season IN ('SUMMER', 'WINTER', 'ALL_SEASON')),
    CONSTRAINT tire_spec_product_fkey
        FOREIGN KEY (tenant_id, product_id) REFERENCES product (tenant_id, id)
);

CREATE INDEX tire_spec_tenant_size_idx ON tire_spec (tenant_id, width, aspect_ratio, rim);

CREATE TABLE stock_movement (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id       BIGINT        NOT NULL REFERENCES tenant (id),
    product_id      BIGINT        NOT NULL,
    type            VARCHAR(16)   NOT NULL,
    -- İşaretli: giriş artı, çıkış eksi.
    quantity        INTEGER       NOT NULL,
    -- Stok girişinde birim alış fiyatı (KDV dahil); isteğe bağlı.
    unit_cost_gross NUMERIC(12,2),
    note            TEXT,
    created_by      BIGINT        NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT stock_movement_type_check CHECK (type IN ('PURCHASE', 'SALE', 'SALE_CANCEL', 'ADJUSTMENT')),
    CONSTRAINT stock_movement_quantity_check CHECK (quantity <> 0),
    CONSTRAINT stock_movement_unit_cost_check CHECK (unit_cost_gross >= 0),
    CONSTRAINT stock_movement_product_fkey
        FOREIGN KEY (tenant_id, product_id) REFERENCES product (tenant_id, id),
    CONSTRAINT stock_movement_created_by_fkey
        FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX stock_movement_tenant_product_idx ON stock_movement (tenant_id, product_id, id DESC);

-- Her hareket eklendiğinde ürünün adedini günceller. Tablo sahibinin yetkisiyle çalışır,
-- çünkü uygulama kullanıcısı quantity sütununu güncelleyemez. Hareket ile ürün aynı
-- dükkânda olmalıdır (yabancı anahtar bunu zaten zorlar; burada da koşuldur).
CREATE FUNCTION stock_movement_apply() RETURNS trigger
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = public, pg_temp
AS $$
DECLARE
    product_kind varchar;
BEGIN
    UPDATE product
       SET quantity = quantity + NEW.quantity
     WHERE id = NEW.product_id
       AND tenant_id = NEW.tenant_id
    RETURNING kind INTO product_kind;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'stock_movement: product % not found for tenant %', NEW.product_id, NEW.tenant_id;
    END IF;
    IF product_kind = 'SERVICE' THEN
        RAISE EXCEPTION 'stock_movement: product % is a service; stock is not tracked', NEW.product_id;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER stock_movement_apply
    AFTER INSERT ON stock_movement
    FOR EACH ROW
    EXECUTE FUNCTION stock_movement_apply();

-- İş tabloları: yalnızca dükkân bağlamı. Platform dalı yoktur.
ALTER TABLE product ENABLE ROW LEVEL SECURITY;

CREATE POLICY product_tenant_all ON product
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE tire_spec ENABLE ROW LEVEL SECURITY;

CREATE POLICY tire_spec_tenant_all ON tire_spec
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE stock_movement ENABLE ROW LEVEL SECURITY;

CREATE POLICY stock_movement_tenant_all ON stock_movement
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

-- Yetkiler. DELETE ve TRUNCATE hiçbir tabloda verilmez.
--
-- product: quantity dışındaki sütunlar. kind ve tenant_id kayıttan sonra değişmez.
GRANT SELECT ON product TO "${app_role}";
GRANT INSERT (tenant_id, kind, name, name_search, brand, active, sale_price_gross, vat_rate,
              purchase_price_gross, min_quantity, shelf_code, created_at, updated_at)
    ON product TO "${app_role}";
GRANT UPDATE (name, name_search, brand, active, sale_price_gross, vat_rate,
              purchase_price_gross, min_quantity, shelf_code, updated_at)
    ON product TO "${app_role}";

GRANT SELECT, INSERT, UPDATE ON tire_spec TO "${app_role}";

-- stock_movement: yalnızca eklenir ve okunur.
GRANT SELECT, INSERT ON stock_movement TO "${app_role}";
