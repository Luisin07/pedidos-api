-- ===== BLOCO 1: cria_reservas_estoque (intenção gravada antes do Laravel) =====
CREATE TABLE reservas_estoque (
    id                   BIGSERIAL    PRIMARY KEY,
    chave_idempotencia   VARCHAR(100) NOT NULL,
    hash_requisicao      VARCHAR(64)  NOT NULL,
    itens                TEXT         NOT NULL,
    pedido_estoque_id    BIGINT,
    status               VARCHAR(20)  NOT NULL,
    tentativas           INTEGER      NOT NULL DEFAULT 0,
    proxima_tentativa_em TIMESTAMPTZ,
    ultimo_erro          TEXT,
    criado_em            TIMESTAMPTZ  NOT NULL,
    atualizado_em        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_reservas_chave_idempotencia UNIQUE (chave_idempotencia),
    CONSTRAINT ck_reservas_status CHECK (status IN ('ABERTA', 'CONFIRMADA', 'COMPENSANDO', 'COMPENSADA'))
);

CREATE INDEX idx_reservas_pendentes ON reservas_estoque (status, atualizado_em)
    WHERE status IN ('ABERTA', 'COMPENSANDO');

-- ===== BLOCO 2: cria_outbox_eventos (evento salvo junto com pedido) =====
CREATE TABLE outbox_eventos (
    event_id             UUID         PRIMARY KEY,
    tipo                 VARCHAR(50)  NOT NULL,
    pedido_id            BIGINT       NOT NULL,
    payload              TEXT         NOT NULL,
    status               VARCHAR(20)  NOT NULL,
    tentativas           INTEGER      NOT NULL DEFAULT 0,
    proxima_tentativa_em TIMESTAMPTZ  NOT NULL,
    criado_em            TIMESTAMPTZ  NOT NULL,
    publicado_em         TIMESTAMPTZ,
    CONSTRAINT ck_outbox_status CHECK (status IN ('PENDENTE', 'PUBLICADO'))
);

CREATE INDEX idx_outbox_pendentes ON outbox_eventos (criado_em)
    WHERE status = 'PENDENTE';