# pedidos-api

[![CI](https://github.com/Luisin07/pedidos-api/actions/workflows/ci.yml/badge.svg)](https://github.com/Luisin07/pedidos-api/actions/workflows/ci.yml)

API de Pedidos em **Java 21 + Spring Boot 4**, segundo serviço de um e-commerce em microsserviços. Ela cria pedidos conversando com a [API de Estoque e Frete em Laravel](https://github.com/Luisin07/estoque-frete-api), que cota o frete pelo CEP e baixa o estoque.

## Como os serviços conversam

```mermaid
sequenceDiagram
    participant C as Cliente
    participant P as Pedidos (Java)
    participant E as Estoque e Frete (Laravel)
    C->>P: POST /api/pedidos + Idempotency-Key
    P->>E: POST /api/freight/quote
    E-->>P: valor do frete (via ViaCEP)
    P->>E: POST /api/orders com a mesma Idempotency-Key
    E-->>P: preços oficiais e estoque baixado
    P->>P: calcula o total e salva como PENDENTE
    P-->>C: 201 Created
```

## Stack

Java 21 · Spring Boot 4.2 · PostgreSQL 16 · Flyway · RestClient · springdoc-openapi (Swagger) · JUnit 5 · Mockito · MockMvc · Testcontainers · Docker Compose · GitHub Actions

## Como rodar

Pré-requisito: Docker. Para a integração real, a [API Laravel](https://github.com/Luisin07/estoque-frete-api) rodando na porta 8000 com `php artisan serve --host=0.0.0.0 --port=8000`.

```bash
git clone https://github.com/Luisin07/pedidos-api.git
cd pedidos-api
cp .env.example .env
docker compose up -d --build
```

No `.env`, preencha `ESTOQUE_API_TOKEN` com o token de um usuário de serviço criado no Laravel.

- Swagger: http://localhost:8080/swagger-ui.html
- Saúde: http://localhost:8080/actuator/health

Sem o Laravel, dá para rodar com o perfil `fake` (frete e preços fixos):

```bash
docker compose up -d postgres
./mvnw spring-boot:run -Dspring-boot.run.profiles=fake
```

## Endpoints

| Método | Rota | O que faz | Respostas |
|---|---|---|---|
| POST | `/api/pedidos` | Cria o pedido (header `Idempotency-Key` obrigatório) | 201, 200 se repetido, 400, 409, 422, 503 |
| GET | `/api/pedidos/{id}` | Busca um pedido com os itens | 200, 404 |
| GET | `/api/pedidos?status=&page=&size=` | Lista com filtro por status e paginação | 200 |
| PATCH | `/api/pedidos/{id}/status` | Muda para `PAGO` ou `ENVIADO` | 200, 400, 404, 409 |
| POST | `/api/pedidos/{id}/cancelar` | Cancela e devolve o estoque no Laravel | 200, 404, 409, 503 |

Todo erro sai no mesmo formato:

```json
{ "status": 409, "erro": "Pedido PAGO não pode ser cancelado", "caminho": "/api/pedidos/12/cancelar" }
```

## Regras de negócio

1. O total é sempre calculado no servidor: preços vêm do Laravel, e qualquer preço enviado pelo cliente é ignorado.
2. O pedido precisa de pelo menos 1 item, com quantidade maior que zero.
3. Só pedido `PENDENTE` pode ser cancelado.
4. Transição de status inválida (ex.: `CANCELADO → PAGO`) retorna 409.
5. A mesma `Idempotency-Key` devolve o pedido já criado, sem duplicar e sem baixar estoque de novo.
6. Se faltar estoque, o pedido não é criado e o motivo do Laravel volta como 422.

## Decisões técnicas

- **Idempotência de ponta a ponta.** A `Idempotency-Key` é repassada ao Laravel, então um retry depois de timeout não baixa estoque em dobro em nenhum dos dois serviços. A mesma chave com um corpo diferente retorna 422 (comparação por hash SHA-256 da requisição).
- **Total calculado no servidor.** O cliente nunca define preço. É a diferença entre um carrinho e uma brecha.
- **Timeout de 3 segundos no cliente HTTP.** Se o Laravel ficar lento ou cair, a API responde 503 rápido em vez de prender threads e conexões. O Laravel cair não derruba a API de Pedidos.
- **Chamadas HTTP fora de transação.** A criação do pedido chama o Laravel antes de abrir transação no banco, para não segurar conexão do pool esperando outro serviço.
- **Compensação.** Se o Laravel criou o pedido e o salvamento local falhar, a API cancela o pedido no Laravel para devolver o estoque.
- **Concorrência.** Chave de idempotência com índice único no banco e `@Version` (optimistic locking) para duas alterações simultâneas não se sobrescreverem.

## Testes

25 testes, todos rodando no CI a cada push:

| Camada | Ferramentas | Testes |
|---|---|---|
| Domínio (regras do pedido) | JUnit 5 | 4 |
| Service (idempotência, compensação, falhas) | Mockito | 10 |
| Cliente HTTP (timeout, 422, 503) | servidor HTTP local | 4 |
| API completa com PostgreSQL real | MockMvc + Testcontainers | 7 |

```bash
./mvnw verify
```

O Docker precisa estar aberto: o Testcontainers sobe um PostgreSQL descartável para os testes de integração.

## Limitações conhecidas

- No Laravel a reserva é baixa definitiva, sem expiração. Marcar como `PAGO` não chama o Laravel.
- Autenticação fica para o futuro serviço de gateway. A API de Pedidos usa um usuário de serviço no Laravel.
- Se a compensação também falhar, o caso fica registrado em log de erro para devolução manual (sem outbox).
- Sem retry e sem circuit breaker por enquanto.