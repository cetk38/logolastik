-- Lastik oteli (emanet lastik). Lastiğe özgüdür; çekirdek tablolar bunu bilmez.
--
-- Emanet numarası dükkân içinde sıralıdır (app_next_counter('STORAGE_NO'), bkz. V6).
-- Etiketteki QR, tahmin edilemeyen label_token ile kaydı açar; adres giriş ister ve
-- başka dükkânın kaydını RLS göstermez. Teslim edilen kayıt bir daha değiştirilemez.

CREATE TABLE tire_storage (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id      BIGINT        NOT NULL REFERENCES tenant (id),
    storage_no     BIGINT        NOT NULL,
    customer_id    BIGINT        NOT NULL,
    vehicle_id     BIGINT        NOT NULL,
    -- Büyük harfle saklanır (ör. "A-12"); aynı rafta birden çok takım olabilir.
    shelf_code     VARCHAR(20)   NOT NULL,
    -- Tanınan ebat "205/55 R16" biçiminde, tanınmayan yazıldığı gibi saklanır.
    tire_size      VARCHAR(30)   NOT NULL,
    brand          VARCHAR(60),
    season         VARCHAR(16)   NOT NULL,
    quantity       INTEGER       NOT NULL DEFAULT 4,
    with_rims      BOOLEAN       NOT NULL DEFAULT false,
    tread_depth_mm NUMERIC(3,1),
    note           TEXT,
    status         VARCHAR(16)   NOT NULL DEFAULT 'STORED',
    checked_in_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    checked_out_at TIMESTAMPTZ,
    returned_by    BIGINT,
    -- Etiketteki QR'ın açtığı adres: /lastik-oteli/e/{label_token}. 128 bit rastgele, base64url.
    label_token    VARCHAR(32)   NOT NULL,
    -- Emanet formunun istek kimliği (tekrar koruması, bkz. V5).
    request_id     UUID,
    created_by     BIGINT        NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT tire_storage_season_check CHECK (season IN ('SUMMER', 'WINTER', 'ALL_SEASON')),
    CONSTRAINT tire_storage_quantity_check CHECK (quantity BETWEEN 1 AND 10),
    CONSTRAINT tire_storage_tread_check CHECK (tread_depth_mm IS NULL OR tread_depth_mm BETWEEN 0 AND 30),
    CONSTRAINT tire_storage_shelf_check CHECK (length(btrim(shelf_code)) > 0),
    CONSTRAINT tire_storage_size_check CHECK (length(btrim(tire_size)) > 0),
    CONSTRAINT tire_storage_token_check CHECK (label_token ~ '^[A-Za-z0-9_-]{22}$'),
    CONSTRAINT tire_storage_status_check CHECK (status IN ('STORED', 'RETURNED')),
    -- Teslim edilen kayıtta kim ve ne zaman bilgisi zorunludur; raftakinde boştur.
    CONSTRAINT tire_storage_return_check CHECK (
        (status = 'STORED' AND checked_out_at IS NULL AND returned_by IS NULL)
        OR (status = 'RETURNED' AND checked_out_at IS NOT NULL AND returned_by IS NOT NULL)),
    CONSTRAINT tire_storage_tenant_no_key UNIQUE (tenant_id, storage_no),
    CONSTRAINT tire_storage_tenant_token_key UNIQUE (tenant_id, label_token),
    CONSTRAINT tire_storage_tenant_request_key UNIQUE (tenant_id, request_id),
    CONSTRAINT tire_storage_customer_fkey FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id),
    CONSTRAINT tire_storage_vehicle_fkey FOREIGN KEY (tenant_id, vehicle_id) REFERENCES vehicle (tenant_id, id),
    CONSTRAINT tire_storage_created_by_fkey FOREIGN KEY (tenant_id, created_by) REFERENCES app_user (tenant_id, id),
    CONSTRAINT tire_storage_returned_by_fkey FOREIGN KEY (tenant_id, returned_by) REFERENCES app_user (tenant_id, id)
);

CREATE INDEX tire_storage_tenant_status_idx ON tire_storage (tenant_id, status, checked_in_at DESC);
CREATE INDEX tire_storage_tenant_customer_idx ON tire_storage (tenant_id, customer_id);
CREATE INDEX tire_storage_tenant_vehicle_idx ON tire_storage (tenant_id, vehicle_id);
CREATE INDEX tire_storage_tenant_shelf_idx ON tire_storage (tenant_id, shelf_code);

-- Teslim kalıcıdır: teslim edilen kayıt bir daha değiştirilemez (geri alma yok).
CREATE FUNCTION tire_storage_returned_is_final() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'RETURNED' THEN
        RAISE EXCEPTION 'Teslim edilen emanet değiştirilemez'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER tire_storage_returned_is_final
    BEFORE UPDATE ON tire_storage
    FOR EACH ROW
    EXECUTE FUNCTION tire_storage_returned_is_final();

-- İş tablosu: yalnızca dükkân bağlamı. Platform dalı yoktur.
ALTER TABLE tire_storage ENABLE ROW LEVEL SECURITY;
CREATE POLICY tire_storage_tenant_all ON tire_storage
    FOR ALL
    USING (tenant_id = app_current_tenant_id())
    WITH CHECK (tenant_id = app_current_tenant_id());

-- Eklenir ve okunur; sonradan yalnızca emanetin bilgileri ve teslim sütunları yazılabilir.
-- Müşteri, araç, numara, etiket kimliği ve kimin ne zaman aldığı değişmez. DELETE verilmez.
GRANT SELECT, INSERT ON tire_storage TO "${app_role}";
GRANT UPDATE (shelf_code, tire_size, brand, season, quantity, with_rims, tread_depth_mm, note,
              status, checked_out_at, returned_by, updated_at) ON tire_storage TO "${app_role}";
