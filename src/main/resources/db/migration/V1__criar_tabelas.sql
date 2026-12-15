-- ===== BLOCO 1: cria_tabela_pedidos =====
CREATE TABLE pedidos (
    id                 BIGSERIAL      PRIMARY KEY,
    cliente_nome       VARCHAR(150)   NOT NULL,
    cep                VARCHAR(8)     NOT NULL,
    status             VARCHAR(20)    NOT NULL,
    subtotal           NUMERIC(12, 2) NOT NULL,
    valor_frete        NUMERIC(12, 2) NOT NULL,
    total              NUMERIC(12, 2) NOT NULL,
    chave_idempotencia VARCHAR(100)   NOT NULL,
    hash_requisicao    VARCHAR(64)    NOT NULL,
    pedido_estoque_id  BIGINT,
    versao             BIGINT         NOT NULL DEFAULT 0,
    criado_em          TIMESTAMPTZ    NOT NULL,
    atualizado_em      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_pedidos_chave_idempotencia UNIQUE (chave_idempotencia),
    CONSTRAINT ck_pedidos_status CHECK (status IN ('PENDENTE', 'PAGO', 'ENVIADO', 'CANCELADO'))
);

CREATE INDEX idx_pedidos_status ON pedidos (status);

-- ===== BLOCO 2: cria_tabela_itens_pedido =====
CREATE TABLE itens_pedido (
    id             BIGSERIAL      PRIMARY KEY,
    pedido_id      BIGINT         NOT NULL REFERENCES pedidos (id) ON DELETE CASCADE,
    variacao_id    BIGINT         NOT NULL,
    sku_variacao   VARCHAR(100),
    quantidade     INTEGER        NOT NULL CHECK (quantidade > 0),
    preco_unitario NUMERIC(12, 2) NOT NULL
);

CREATE INDEX idx_itens_pedido_pedido_id ON itens_pedido (pedido_id);