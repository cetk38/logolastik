-- Satış, satış satırı ve tahsilat.
--
-- Mali kayıt kuralı: satış ve tahsilat silinmez, iptal edilir. Uygulamanın veritabanı
-- kullanıcısı bu tablolarda yalnızca iptal alanlarını güncelleyebilir; tutarları, satırları
-- ve kimin ne zaman yazdığını sonradan değiştiremez.

-- Satışın araca bağlanabilmesi için (bileşik yabancı anahtar).
ALTER TABLE vehicle ADD CONSTRAINT vehicle_tenant_id_id_key UNIQUE (tenant_id, id);

-- Dükkân başına sıralı numaralar (satış no). Numara satışla aynı işlemde alınır; işlem
-- geri alınırsa numara da geri alınır, böylece sırada boşluk kalmaz.
CREATE TABLE tenant_counter (
    tenant_id  BIGINT      NOT NULL REFERENCES tenant (id),
    name       VARCHAR(30) NOT NULL,
    last_value BIGINT      NOT NULL,
    PRIMARY KEY (tenant_id, name)
);

-- Sıradaki numarayı verir. Dükkân, işlemin bağlamından alınır (parametre olarak gelmez);
-- bağlam yoksa hata verir. Çağıranın yetkisiyle çalışır, RLS geçerlidir. Aynı anda gelen
-- iki çağrıdan ikincisi, ilkinin işlemi bitene kadar bekler.
CREATE FUNCTION app_next_counter(counter_name text) RETURNS bigint
    LANGUAGE sql VOLATILE
AS $$
    INSERT INTO tenant_counter (tenant_id, name, last_value)
    VALUES (app_current_tenant_id(), counter_name, 1)
    ON CONFLICT (tenant_id, name) DO UPDATE SET last_value = tenant_counter.last_value + 1
    RETURNING last_value
$$;

CREATE TABLE sale (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id     BIGINT        NOT NULL REFERENCES tenant (id),
    -- Dükkân içinde 1'den başlayan sıralı numara; iptal edilen satış numarasını korur.
    sale_no       BIGINT        NOT NULL,
    customer_id   BIGINT,
    vehicle_id    BIGINT,
    status        VARCHAR(16)   NOT NULL DEFAULT 'COMPLETED',
    -- Tutarlar KDV dahildir; total_vat satırların KDV toplamıdır.
    total_gross   NUMERIC(12,2) NOT NULL,
    total_vat     NUMERIC(12,2) NOT NULL,
    note          TEXT,
    -- Satışı kaydeden formun istek kimliği (tekrar koruması, bkz. V5).
    request_id    UUID,
    created_by    BIGINT        NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    cancelled_by  BIGINT,
    cancelled_at  TIMESTAMPTZ,
    cancel_reason TEXT,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT sale_status_check CHECK (status IN ('COMPLETED', 'CANCELLED')),
    CONSTRAINT sale_totals_check CHECK (total_gross >= 0 AND total_vat >= 0 AND total_vat <= total_gross),
    -- İptal edilen satışta kim, ne zaman ve neden bilgisi zorunludur; edilmeyende boştur.
    CONSTRAINT sale_cancel_check CHECK (
        (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_at IS NOT NULL
             AND cancel_reason IS NOT NULL)
        OR (status = 'COMPLETED' AND cancelled_by IS NULL AND cancelled_at IS NULL
             AND cancel_reason IS NULL)),
    CONSTRAINT sale_tenant_sale_no_key UNIQUE (tenant_id, sale_no),
    CONSTRAINT sale_tenant_id_id_key UNIQUE (tenant_id, id),
    CONSTRAINT sale_tenant_request_key UNIQUE (tenant_id, request_id),
    CONSTRAINT sale_customer_fkey FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id),
    CONSTRAINT sale_vehicle_fkey FOREIGN KEY (tenant_id, vehicle_id) REFERENCES vehicle (tenant_id, id),
    CONSTRAINT sale_created_by_fkey FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id),
    CONSTRAINT sale_cancelled_by_fkey FOREIGN KEY (tenant_id, cancelled_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX sale_tenant_created_at_idx ON sale (tenant_id, created_at DESC);
CREATE INDEX sale_tenant_customer_idx ON sale (tenant_id, customer_id);

CREATE TABLE sale_item (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id        BIGINT        NOT NULL REFERENCES tenant (id),
    sale_id          BIGINT        NOT NULL,
    -- Fişteki sıra.
    line_no          INTEGER       NOT NULL,
    product_id       BIGINT        NOT NULL,
    -- Ürünün satış anındaki adı; ürün sonradan değişse de fiş değişmez.
    description      TEXT          NOT NULL,
    quantity         INTEGER       NOT NULL,
    unit_price_gross NUMERIC(12,2) NOT NULL,
    vat_rate         NUMERIC(5,2)  NOT NULL,
    line_total_gross NUMERIC(12,2) NOT NULL,
    -- Satır tutarının içindeki KDV (HALF_UP ile yuvarlanmış).
    line_vat         NUMERIC(12,2) NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT sale_item_quantity_check CHECK (quantity > 0),
    CONSTRAINT sale_item_price_check CHECK (unit_price_gross >= 0),
    CONSTRAINT sale_item_vat_rate_check CHECK (vat_rate >= 0 AND vat_rate <= 100),
    CONSTRAINT sale_item_total_check CHECK (line_total_gross = quantity * unit_price_gross),
    CONSTRAINT sale_item_vat_check CHECK (line_vat >= 0 AND line_vat <= line_total_gross),
    CONSTRAINT sale_item_sale_line_key UNIQUE (tenant_id, sale_id, line_no),
    CONSTRAINT sale_item_sale_fkey FOREIGN KEY (tenant_id, sale_id) REFERENCES sale (tenant_id, id),
    CONSTRAINT sale_item_product_fkey FOREIGN KEY (tenant_id, product_id) REFERENCES product (tenant_id, id)
);

CREATE TABLE payment (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id    BIGINT        NOT NULL REFERENCES tenant (id),
    customer_id  BIGINT,
    -- Yalnızca satış anında alınan parada doludur; sonradan alınan tahsilat satışa bağlanmaz.
    sale_id      BIGINT,
    method       VARCHAR(16)   NOT NULL,
    amount       NUMERIC(12,2) NOT NULL,
    paid_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    status       VARCHAR(16)   NOT NULL DEFAULT 'COMPLETED',
    note         TEXT,
    created_by   BIGINT        NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    cancelled_by BIGINT,
    cancelled_at TIMESTAMPTZ,
    updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT payment_method_check CHECK (method IN ('CASH', 'CARD', 'TRANSFER')),
    CONSTRAINT payment_amount_check CHECK (amount > 0),
    CONSTRAINT payment_status_check CHECK (status IN ('COMPLETED', 'CANCELLED')),
    CONSTRAINT payment_cancel_check CHECK (
        (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_at IS NOT NULL)
        OR (status = 'COMPLETED' AND cancelled_by IS NULL AND cancelled_at IS NULL)),
    CONSTRAINT payment_customer_fkey FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id),
    CONSTRAINT payment_sale_fkey FOREIGN KEY (tenant_id, sale_id) REFERENCES sale (tenant_id, id),
    CONSTRAINT payment_created_by_fkey FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id),
    CONSTRAINT payment_cancelled_by_fkey FOREIGN KEY (tenant_id, cancelled_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX payment_tenant_sale_idx ON payment (tenant_id, sale_id);
CREATE INDEX payment_tenant_customer_idx ON payment (tenant_id, customer_id);
CREATE INDEX payment_tenant_paid_at_idx ON payment (tenant_id, paid_at DESC);

-- Satış ve satış iptali hareketleri satışa bağlıdır; diğer hareketler bağlı değildir.
ALTER TABLE stock_movement ADD COLUMN sale_id BIGINT;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_sale_fkey
    FOREIGN KEY (tenant_id, sale_id) REFERENCES sale (tenant_id, id);
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_sale_check
    CHECK ((type IN ('SALE', 'SALE_CANCEL')) = (sale_id IS NOT NULL));
CREATE INDEX stock_movement_tenant_sale_idx ON stock_movement (tenant_id, sale_id);

-- İş tabloları: yalnızca dükkân bağlamı. Platform dalı yoktur.
ALTER TABLE tenant_counter ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_counter_tenant_all ON tenant_counter
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE sale ENABLE ROW LEVEL SECURITY;
CREATE POLICY sale_tenant_all ON sale
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE sale_item ENABLE ROW LEVEL SECURITY;
CREATE POLICY sale_item_tenant_all ON sale_item
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE payment ENABLE ROW LEVEL SECURITY;
CREATE POLICY payment_tenant_all ON payment
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

-- Yetkiler. DELETE ve TRUNCATE hiçbir tabloda verilmez.
GRANT SELECT, INSERT, UPDATE ON tenant_counter TO "${app_role}";

-- sale: eklenir ve okunur; sonradan yalnızca iptal alanları yazılabilir.
GRANT SELECT, INSERT ON sale TO "${app_role}";
GRANT UPDATE (status, cancelled_by, cancelled_at, cancel_reason, updated_at) ON sale TO "${app_role}";

-- sale_item: yalnızca eklenir ve okunur.
GRANT SELECT, INSERT ON sale_item TO "${app_role}";

-- payment: eklenir ve okunur; sonradan yalnızca iptal alanları yazılabilir.
GRANT SELECT, INSERT ON payment TO "${app_role}";
GRANT UPDATE (status, cancelled_by, cancelled_at, updated_at) ON payment TO "${app_role}";
