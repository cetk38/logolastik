-- İptal geri alınamaz ve iptal kaydı sonradan değiştirilemez.
--
-- V6 uygulama kullanıcısına sale ve payment tablolarında yalnızca iptal sütunlarını
-- güncelleme yetkisi verir; ama bu sütunlarla iptal geri alınabilir ya da iptalin nedeni
-- ve yapanı yeniden yazılabilirdi. Tetikleyici tek geçişe izin verir: COMPLETED -> CANCELLED.

CREATE FUNCTION financial_record_cancel_only() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'COMPLETED' OR NEW.status <> 'CANCELLED' THEN
        RAISE EXCEPTION '% kaydı yalnızca bir kez iptal edilebilir; iptal geri alınamaz', TG_TABLE_NAME
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER sale_cancel_only
    BEFORE UPDATE ON sale
    FOR EACH ROW
    EXECUTE FUNCTION financial_record_cancel_only();

CREATE TRIGGER payment_cancel_only
    BEFORE UPDATE ON payment
    FOR EACH ROW
    EXECUTE FUNCTION financial_record_cancel_only();

-- Değişen tablolarda created_at ve updated_at bulunur (CLAUDE.md).
ALTER TABLE tenant_counter
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE OR REPLACE FUNCTION app_next_counter(counter_name text) RETURNS bigint
    LANGUAGE sql VOLATILE
AS $$
    INSERT INTO tenant_counter (tenant_id, name, last_value)
    VALUES (app_current_tenant_id(), counter_name, 1)
    ON CONFLICT (tenant_id, name) DO UPDATE
        SET last_value = tenant_counter.last_value + 1, updated_at = now()
    RETURNING last_value
$$;
