-- Tekrar koruması. Aynı form iki kez gönderilirse (çift dokunuş ya da yanıtı kaybolan
-- isteğin yenilenmesi) ikinci kayıt yazılmaz: form açılırken üretilen istek kimliği
-- kayıtla birlikte saklanır ve dükkân içinde benzersizdir.
--
-- Düzeltme (ADJUSTMENT) hedef adede getirdiği için tekrarda zarar vermez; kimlik taşımaz.

ALTER TABLE product ADD COLUMN request_id UUID;
ALTER TABLE product ADD CONSTRAINT product_tenant_request_key UNIQUE (tenant_id, request_id);

ALTER TABLE stock_movement ADD COLUMN request_id UUID;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_tenant_request_key UNIQUE (tenant_id, request_id);

-- product tablosunda yetki sütun düzeyindedir; yeni sütun yalnızca kayıt açılırken yazılır.
GRANT INSERT (request_id) ON product TO "${app_role}";
