-- Satış anındaki birim maliyet (KDV dahil alış fiyatı); ana ekrandaki brüt kâr bundan hesaplanır.
-- Hizmetin maliyeti 0 yazılır. Alış fiyatı bilinmeyen üründe NULL kalır ve kâra katılmaz.
-- Bu göçten önceki satışlarda maliyet bilinmez: NULL.
-- Uygulama kullanıcısının sale_item üzerindeki INSERT yetkisi tablo düzeyindedir (V6), yeni sütunu da kapsar.
ALTER TABLE sale_item ADD COLUMN unit_cost_gross NUMERIC(12, 2);
ALTER TABLE sale_item ADD CONSTRAINT sale_item_unit_cost_check CHECK (unit_cost_gross IS NULL OR unit_cost_gross >= 0);
