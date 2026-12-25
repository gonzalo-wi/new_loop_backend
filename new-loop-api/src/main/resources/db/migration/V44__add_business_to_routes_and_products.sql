-- Business of each route and product (spec 012). Every existing row is Water.
ALTER TABLE routes   ADD COLUMN business VARCHAR(20) NOT NULL DEFAULT 'WATER';
ALTER TABLE products ADD COLUMN business VARCHAR(20) NOT NULL DEFAULT 'WATER';
ALTER TABLE routes   ADD CONSTRAINT ck_routes_business   CHECK (business IN ('WATER','COFFEE'));
ALTER TABLE products ADD CONSTRAINT ck_products_business CHECK (business IN ('WATER','COFFEE'));
CREATE INDEX idx_products_business_active ON products (business, active);
