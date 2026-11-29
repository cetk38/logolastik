-- Dükkân (kiracı) ve kullanıcı tabloları.

CREATE TABLE tenant (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name                 TEXT        NOT NULL,
    phone                VARCHAR(20),
    city                 TEXT,
    status               VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    subscription_ends_on DATE        NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT tenant_status_check CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

CREATE TABLE app_user (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Yalnızca PLATFORM_ADMIN için boştur.
    tenant_id     BIGINT REFERENCES tenant (id),
    full_name     TEXT         NOT NULL,
    -- Giriş adı. Yalnızca rakam, 5XXXXXXXXX biçiminde; tüm dükkânlar arasında benzersiz.
    phone         VARCHAR(10)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(16)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT true,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT app_user_phone_key UNIQUE (phone),
    CONSTRAINT app_user_phone_format_check CHECK (phone ~ '^5[0-9]{9}$'),
    CONSTRAINT app_user_role_check CHECK (role IN ('PLATFORM_ADMIN', 'OWNER', 'STAFF')),
    CONSTRAINT app_user_tenant_matches_role_check
        CHECK ((role = 'PLATFORM_ADMIN') = (tenant_id IS NULL))
);

CREATE INDEX app_user_tenant_id_idx ON app_user (tenant_id);
