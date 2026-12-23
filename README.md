# pedidos-api

[![CI](https://github.com/Luisin07/pedidos-api/actions/workflows/ci.yml/badge.svg)](https://github.com/Luisin07/pedidos-api/actions/workflows/ci.yml)

API de Pedidos em **Java 21 + Spring Boot 4**, parte de um e-commerce em microsserviços. Ela cria pedidos conversando com a [API de Estoque e Frete em Laravel](https://github.com/Luisin07/estoque-frete-api) e publica eventos no SNS, que o [vendas-worker](https://github.com/Luisin07/vendas-worker) lê de uma fila SQS para calcular a receita do dia.

## Como os serviços conversam

```mermaid
flowchart LR
    C[Cliente] -->|POST /api/pedidos| P[pedidos-api]
    P -->|cota frete e baixa estoque| E[Laravel]
    P -->|pedido + evento + reserva| B[(Postgres)]
    B -->|publicador, a cada 1 s| S[SNS pedidos-eventos]
    S --> F[SQS vendas-pedidos]
    F --> W[vendas-worker]
    F -->|3 falhas| D[DLQ]
    W --> R[(receita_diaria)]
    B -->|reconciliador, a cada 10 s| E
```

## O que acontece ao criar um pedido

```mermaid
sequenceDiagram
    participant C as Cliente
    participant P as pedidos-api
    participant B as Postgres
    participant E as Laravel
    C->>P: POST /api/pedidos + Idempotency-Key
    P->>E: cota o frete
    P->>B: grava a reserva ABERTA (commit)
    P->>E: cria o pedido e baixa o estoque
    P->>B: numa transação: pedido, evento e reserva CONFIRMADA
    P-->>C: 201 Created
```

Se algo falhar depois da reserva, ela continua no banco. O reconciliador encontra as que ficaram paradas por mais de 60 segundos, desfaz no Laravel e marca como `COMPENSADA`.

## Stack

Java 21 · Spring Boot 4.2 · PostgreSQL 16 · Flyway · RestClient · AWS SDK v2 (SNS) · LocalStack · springdoc-openapi (Swagger) · JUnit 5 · Mockito · MockMvc · Testcontainers · Docker Compose · GitHub Actions

## Como rodar

Pré-requisito: Docker.

**Tudo, sem precisar do Laravel** (frete e preços fixos):

```bash
git clone https://github.com/Luisin07/pedidos-api.git
cd pedidos-api
API_PROFILE=fake docker compose --profile completo up -d --build
```

Crie um pedido e veja a receita do dia mudar:

```bash
curl -X POST localhost:8080/api/pedidos \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: teste-1" \
  -d '{"clienteNome":"Ana","cep":"01310100","itens":[{"variacaoId":1,"quantidade":1}]}'

curl "localhost:8081/vendas/receita?data=$(TZ=America/Sao_Paulo date +%F)"
```

**Com o Laravel de verdade:** rode a [API Laravel](https://github.com/Luisin07/estoque-frete-api) na porta 8000 com `php artisan serve --host=0.0.0.0 --port=8000`, copie `.env.example` para `.env`, preencha `ESTOQUE_API_TOKEN` com o token de um usuário de serviço e suba sem o `API_PROFILE=fake`.

- Swagger: http://localhost:8080/swagger-ui.html
- Saúde: http://localhost:8080/actuator/health

O banco `vendas` é criado só quando o volume do Postgres é novo. Se você já tinha o volume de antes, crie na mão: `docker compose exec postgres createdb -U pedidos vendas`.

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

## Evento publicado

```json
{
  "eventId": "a4f08600-7c81-4517-8d00-9846f68610f3",
  "tipo": "PEDIDO_CRIADO",
  "pedidoId": 5,
  "total": 65.00,
  "dataPedido": "2026-12-23",
  "ocorridoEm": "2026-12-23T20:42:55.418553Z"
}
```

Os tipos são `PEDIDO_CRIADO` e `PEDIDO_CANCELADO`. O cancelamento leva o dia em que o pedido foi **criado**, para abater da receita do dia certo.

## Regras de negócio

1. O total é sempre calculado no servidor: preços vêm do Laravel, e qualquer preço enviado pelo cliente é ignorado.
2. O pedido precisa de pelo menos 1 item, com quantidade maior que zero.
3. Só pedido `PENDENTE` pode ser cancelado.
4. Transição de status inválida (ex.: `CANCELADO → PAGO`) retorna 409.
5. A mesma `Idempotency-Key` devolve o pedido já criado, sem duplicar e sem baixar estoque de novo.
6. Se faltar estoque, o pedido não é criado e o motivo do Laravel volta como 422.

## Decisões técnicas

- **Por que gravar a intenção antes de chamar o Laravel.** Antes, se a compensação falhasse, sobrava só um log. Gravar a pendência só na hora da falha não resolve: a compensação roda justamente porque o banco acabou de falhar. E, num timeout, a API nem sabe se o Laravel criou o pedido. Com a reserva gravada antes, sempre existe um rastro para o reconciliador seguir.
- **Por que outbox.** Publicar no SNS logo depois de salvar pode perder o evento se a API cair no meio. Aqui o evento é gravado na mesma transação do pedido, e um job publica depois. Com o SNS fora, ele espera no banco.
- **Por que o worker ignora evento repetido.** Se a API cair depois de publicar e antes de marcar como publicado, o mesmo evento sai de novo. A entrega é "pelo menos uma vez", então quem lê precisa reconhecer o `eventId`.
- **Por que a mudança de status é condicional.** Confirmar ou desfazer uma reserva é um `UPDATE ... WHERE status = 'ABERTA'`. Se a API e o reconciliador disputarem a mesma reserva, só um altera a linha.
- **Por que o 422 não apaga a reserva.** Com a última unidade em estoque, uma chamada que estourou o tempo pode ter criado o pedido, e a repetição receber "sem estoque". Apagar ali prenderia o estoque.
- **Por que o LocalStack tem versão fixa.** Desde março de 2026, a tag `latest` exige token de autenticação. A `4.14.0` roda sem cadastro.
- **Idempotência de ponta a ponta.** A `Idempotency-Key` é repassada ao Laravel, então um retry depois de timeout não baixa estoque em dobro. A mesma chave com um corpo diferente retorna 422 (comparação por hash SHA-256).
- **Timeout de 3 segundos e chamadas fora de transação.** Se o Laravel ficar lento, a API responde 503 rápido e não segura conexão do banco esperando outro serviço.
- **Concorrência.** Chave de idempotência com índice único no banco e `@Version` (optimistic locking) para duas alterações simultâneas não se sobrescreverem.

## Testes

38 testes, todos rodando no CI a cada push:

| Camada | Ferramentas | Testes |
|---|---|---|
| Domínio (regras do pedido) | JUnit 5 | 4 |
| Service (idempotência, compensação, falhas) | Mockito | 11 |
| Cliente HTTP (timeout, 422, 503) | servidor HTTP local | 4 |
| API completa com PostgreSQL real | MockMvc + Testcontainers | 7 |
| Reserva e outbox na mesma transação | Testcontainers | 6 |
| Reconciliador e publicador | Testcontainers + servidor HTTP local | 6 |

```bash
./mvnw verify
```

Depois dos testes, o CI sobe os quatro containers do zero, cria um pedido e confere se a receita do dia mudou no worker.

## Limitações conhecidas

- **Cancelamento.** O estoque é devolvido no Laravel antes de o pedido mudar de status aqui. Se o banco falhar nesse intervalo, o pedido continua `PENDENTE`. Repetir o cancelamento resolve, porque o Laravel não devolve o estoque duas vezes, mas só enquanto ninguém marcar o pedido como `PAGO`.
- **Chave que falhou expira.** Depois de um 422 ou 503, a mesma `Idempotency-Key` pode ser repetida por 60 segundos. Passado isso, o reconciliador encerra a reserva e a chave passa a responder 409.
- **Um publicador só.** Com duas instâncias da API, o mesmo evento poderia sair duas vezes. O worker aguenta, mas o certo seria `FOR UPDATE SKIP LOCKED`.
- **A fila padrão não garante ordem.** O cancelamento pode chegar antes da criação, e a receita fica errada até a outra mensagem chegar.
- **Sem limpeza.** Eventos publicados e reservas encerradas ficam no banco.
- No Laravel a reserva é baixa definitiva, sem expiração. Marcar como `PAGO` não chama o Laravel.
- Autenticação fica para o futuro serviço de gateway. A API de Pedidos usa um usuário de serviço no Laravel.
- Sem circuit breaker por enquanto.