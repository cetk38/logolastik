-- Tahsilat (veresiye borcuna karşı sonradan alınan para).
--
-- Satıştan bağımsız tahsilat bir istek kimliği taşır: aynı form iki kez gönderilirse para
-- bir kez yazılır (bkz. V5). Dükkân sahibi yanlış girilen tahsilatı nedenini yazarak iptal
-- eder; satışla alınan para ise satış iptal edilerek geri alınır.

ALTER TABLE payment ADD COLUMN request_id UUID;
ALTER TABLE payment ADD COLUMN cancel_reason TEXT;

ALTER TABLE payment ADD CONSTRAINT payment_tenant_request_key UNIQUE (tenant_id, request_id);

-- Satışa bağlı olmayan tahsilat bir müşterinin borcundan düşer; müşterisiz olamaz.
ALTER TABLE payment ADD CONSTRAINT payment_owner_check
    CHECK (sale_id IS NOT NULL OR customer_id IS NOT NULL);

-- Satıştan bağımsız tahsilatın iptalinde neden zorunludur (satışa bağlı olanın nedeni satıştadır).
ALTER TABLE payment ADD CONSTRAINT payment_cancel_reason_check
    CHECK (status = 'COMPLETED' OR sale_id IS NOT NULL OR cancel_reason IS NOT NULL);

-- Ekstre ve bakiye sorguları müşteriye göre süzer.
CREATE INDEX sale_tenant_customer_created_idx ON sale (tenant_id, customer_id, created_at DESC);
CREATE INDEX payment_tenant_customer_paid_idx ON payment (tenant_id, customer_id, paid_at DESC);

-- İptal nedeni de iptal sütunlarındandır; V7 tetikleyicisi yalnızca COMPLETED -> CANCELLED
-- geçişine izin verir, iptalden sonra neden değiştirilemez.
GRANT UPDATE (cancel_reason) ON payment TO "${app_role}";
