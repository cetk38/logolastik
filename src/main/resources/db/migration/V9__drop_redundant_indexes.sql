-- V8'in müşteriye göre ekstre indeksleri (tenant_id, customer_id, zaman) V6'daki
-- (tenant_id, customer_id) indekslerini kapsar; eskileri yalnızca yazma maliyeti getirir.
DROP INDEX sale_tenant_customer_idx;
DROP INDEX payment_tenant_customer_idx;
