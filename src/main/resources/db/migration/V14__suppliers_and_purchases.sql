-- Alış ve tedarikçi takibi (SPEC Adım 9): tedarikçi kartı, satır satır alış faturası (stok
-- kendiliğinden girer), vadeli borç ve tedarikçiye ödeme.
--
-- Mali kayıt kuralı satışla aynıdır: alış ve tedarikçi ödemesi silinmez, iptal edilir; alış
-- satırları yalnızca eklenir. Uygulama kullanıcısı bu tablolarda yalnızca iptal sütunlarını
-- güncelleyebilir; tek izinli geçiş COMPLETED -> CANCELLED'dır (V7'deki tetikleyici işlevi).

CREATE TABLE supplier (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id         BIGINT      NOT NULL REFERENCES tenant (id),
    -- Toptancının adı ya da unvanı.
    name              TEXT        NOT NULL,
    -- Arama için sadeleştirilmiş ad (bkz. customer.name_search).
    name_search       TEXT        NOT NULL,
    phone             VARCHAR(10),
    tax_no            VARCHAR(11),
    tax_office        TEXT,
    -- Varsayılan vade (gün): yeni alışın vade tarihi fatura tarihi + bu kadar gün gelir.
    payment_term_days INTEGER     NOT NULL DEFAULT 0,
    note              TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT supplier_phone_format_check CHECK (phone ~ '^[2-9][0-9]{9}$'),
    CONSTRAINT supplier_tax_no_format_check CHECK (tax_no ~ '^([0-9]{10}|[0-9]{11})$'),
    CONSTRAINT supplier_payment_term_check CHECK (payment_term_days BETWEEN 0 AND 365),
    CONSTRAINT supplier_tenant_id_id_key UNIQUE (tenant_id, id)
);

CREATE INDEX supplier_tenant_name_search_idx ON supplier (tenant_id, name_search);

CREATE TABLE purchase (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id     BIGINT        NOT NULL REFERENCES tenant (id),
    -- Dükkân içinde 1'den başlayan sıralı alış numarası (app_next_counter('PURCHASE_NO')).
    purchase_no   BIGINT        NOT NULL,
    supplier_id   BIGINT        NOT NULL,
    -- Toptancının fatura (ya da irsaliye) numarası; isteğe bağlı.
    document_no   VARCHAR(30),
    invoice_date  DATE          NOT NULL,
    -- Ödeme günü. Peşin alışta fatura tarihidir.
    due_date      DATE          NOT NULL,
    -- Tutarlar KDV dahildir; total_vat satırların KDV toplamıdır.
    total_gross   NUMERIC(12,2) NOT NULL,
    total_vat     NUMERIC(12,2) NOT NULL,
    note          TEXT,
    status        VARCHAR(16)   NOT NULL DEFAULT 'COMPLETED',
    request_id    UUID,
    created_by    BIGINT        NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    cancelled_by  BIGINT,
    cancelled_at  TIMESTAMPTZ,
    cancel_reason TEXT,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT purchase_status_check CHECK (status IN ('COMPLETED', 'CANCELLED')),
    CONSTRAINT purchase_totals_check CHECK (total_gross >= 0 AND total_vat >= 0 AND total_vat <= total_gross),
    CONSTRAINT purchase_due_date_check CHECK (due_date >= invoice_date),
    CONSTRAINT purchase_cancel_check CHECK (
        (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_at IS NOT NULL
             AND cancel_reason IS NOT NULL)
        OR (status = 'COMPLETED' AND cancelled_by IS NULL AND cancelled_at IS NULL
             AND cancel_reason IS NULL)),
    CONSTRAINT purchase_tenant_purchase_no_key UNIQUE (tenant_id, purchase_no),
    CONSTRAINT purchase_tenant_id_id_key UNIQUE (tenant_id, id),
    CONSTRAINT purchase_tenant_request_key UNIQUE (tenant_id, request_id),
    CONSTRAINT purchase_supplier_fkey FOREIGN KEY (tenant_id, supplier_id) REFERENCES supplier (tenant_id, id),
    CONSTRAINT purchase_created_by_fkey FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id),
    CONSTRAINT purchase_cancelled_by_fkey FOREIGN KEY (tenant_id, cancelled_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX purchase_tenant_invoice_date_idx ON purchase (tenant_id, invoice_date DESC, id DESC);
CREATE INDEX purchase_tenant_supplier_idx ON purchase (tenant_id, supplier_id, due_date);

CREATE TABLE purchase_item (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id        BIGINT        NOT NULL REFERENCES tenant (id),
    purchase_id      BIGINT        NOT NULL,
    line_no          INTEGER       NOT NULL,
    product_id       BIGINT        NOT NULL,
    -- Ürünün alış anındaki adı.
    description      TEXT          NOT NULL,
    quantity         INTEGER       NOT NULL,
    -- Birim alış fiyatı (KDV dahil).
    unit_cost_gross  NUMERIC(12,2) NOT NULL,
    vat_rate         NUMERIC(5,2)  NOT NULL,
    line_total_gross NUMERIC(12,2) NOT NULL,
    line_vat         NUMERIC(12,2) NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT purchase_item_quantity_check CHECK (quantity > 0),
    CONSTRAINT purchase_item_cost_check CHECK (unit_cost_gross >= 0),
    CONSTRAINT purchase_item_vat_rate_check CHECK (vat_rate >= 0 AND vat_rate <= 100),
    CONSTRAINT purchase_item_total_check CHECK (line_total_gross = quantity * unit_cost_gross),
    CONSTRAINT purchase_item_vat_check CHECK (line_vat >= 0 AND line_vat <= line_total_gross),
    CONSTRAINT purchase_item_line_key UNIQUE (tenant_id, purchase_id, line_no),
    CONSTRAINT purchase_item_purchase_fkey FOREIGN KEY (tenant_id, purchase_id) REFERENCES purchase (tenant_id, id),
    CONSTRAINT purchase_item_product_fkey FOREIGN KEY (tenant_id, product_id) REFERENCES product (tenant_id, id)
);

CREATE TABLE supplier_payment (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id     BIGINT        NOT NULL REFERENCES tenant (id),
    supplier_id   BIGINT        NOT NULL,
    -- Yalnızca peşin alışta, alışla birlikte yapılan ödemede doludur; sonradan yapılan ödeme
    -- bir faturaya bağlanmaz, en eski vadeli borçtan düşülür.
    purchase_id   BIGINT,
    method        VARCHAR(16)   NOT NULL,
    amount        NUMERIC(12,2) NOT NULL,
    paid_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    status        VARCHAR(16)   NOT NULL DEFAULT 'COMPLETED',
    note          TEXT,
    request_id    UUID,
    created_by    BIGINT        NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    cancelled_by  BIGINT,
    cancelled_at  TIMESTAMPTZ,
    cancel_reason TEXT,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT supplier_payment_method_check CHECK (method IN ('CASH', 'CARD', 'TRANSFER')),
    CONSTRAINT supplier_payment_amount_check CHECK (amount > 0),
    CONSTRAINT supplier_payment_status_check CHECK (status IN ('COMPLETED', 'CANCELLED')),
    CONSTRAINT supplier_payment_cancel_check CHECK (
        (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_at IS NOT NULL
             AND cancel_reason IS NOT NULL)
        OR (status = 'COMPLETED' AND cancelled_by IS NULL AND cancelled_at IS NULL
             AND cancel_reason IS NULL)),
    CONSTRAINT supplier_payment_tenant_request_key UNIQUE (tenant_id, request_id),
    CONSTRAINT supplier_payment_supplier_fkey FOREIGN KEY (tenant_id, supplier_id) REFERENCES supplier (tenant_id, id),
    CONSTRAINT supplier_payment_purchase_fkey FOREIGN KEY (tenant_id, purchase_id) REFERENCES purchase (tenant_id, id),
    CONSTRAINT supplier_payment_created_by_fkey FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id),
    CONSTRAINT supplier_payment_cancelled_by_fkey FOREIGN KEY (tenant_id, cancelled_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX supplier_payment_tenant_supplier_idx ON supplier_payment (tenant_id, supplier_id, paid_at DESC);
CREATE INDEX supplier_payment_tenant_paid_at_idx ON supplier_payment (tenant_id, paid_at DESC);
CREATE INDEX supplier_payment_tenant_purchase_idx ON supplier_payment (tenant_id, purchase_id);

-- Alış faturasıyla giren stok alışa bağlıdır; alış iptali ters hareketle geri düşer.
-- Elle yapılan stok girişi (PURCHASE, alışsız) bugünkü gibi kalır.
ALTER TABLE stock_movement ADD COLUMN purchase_id BIGINT;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_purchase_fkey
    FOREIGN KEY (tenant_id, purchase_id) REFERENCES purchase (tenant_id, id);
ALTER TABLE stock_movement DROP CONSTRAINT stock_movement_type_check;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_type_check
    CHECK (type IN ('PURCHASE', 'SALE', 'SALE_CANCEL', 'ADJUSTMENT', 'PURCHASE_CANCEL'));
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_purchase_check
    CHECK ((type = 'PURCHASE_CANCEL' AND purchase_id IS NOT NULL)
        OR (type = 'PURCHASE')
        OR (type NOT IN ('PURCHASE', 'PURCHASE_CANCEL') AND purchase_id IS NULL));
CREATE INDEX stock_movement_tenant_purchase_idx ON stock_movement (tenant_id, purchase_id);

-- İptal yalnızca bir kez ve geri alınamaz (V7).
CREATE TRIGGER purchase_cancel_only
    BEFORE UPDATE ON purchase
    FOR EACH ROW
    EXECUTE FUNCTION financial_record_cancel_only();

CREATE TRIGGER supplier_payment_cancel_only
    BEFORE UPDATE ON supplier_payment
    FOR EACH ROW
    EXECUTE FUNCTION financial_record_cancel_only();

-- İş tabloları: yalnızca dükkân bağlamı. Platform dalı yoktur.
ALTER TABLE supplier ENABLE ROW LEVEL SECURITY;
CREATE POLICY supplier_tenant_all ON supplier
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE purchase ENABLE ROW LEVEL SECURITY;
CREATE POLICY purchase_tenant_all ON purchase
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE purchase_item ENABLE ROW LEVEL SECURITY;
CREATE POLICY purchase_item_tenant_all ON purchase_item
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

ALTER TABLE supplier_payment ENABLE ROW LEVEL SECURITY;
CREATE POLICY supplier_payment_tenant_all ON supplier_payment
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

-- Yetkiler. DELETE ve TRUNCATE hiçbir tabloda verilmez.
GRANT SELECT, INSERT, UPDATE ON supplier TO "${app_role}";

-- purchase ve supplier_payment: eklenir ve okunur; sonradan yalnızca iptal alanları yazılabilir.
GRANT SELECT, INSERT ON purchase TO "${app_role}";
GRANT UPDATE (status, cancelled_by, cancelled_at, cancel_reason, updated_at) ON purchase TO "${app_role}";

GRANT SELECT, INSERT ON purchase_item TO "${app_role}";

GRANT SELECT, INSERT ON supplier_payment TO "${app_role}";
GRANT UPDATE (status, cancelled_by, cancelled_at, cancel_reason, updated_at) ON supplier_payment TO "${app_role}";
