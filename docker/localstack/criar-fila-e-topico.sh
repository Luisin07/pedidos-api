#!/bin/bash
set -euo pipefail

# ===== BLOCO 1: cria_topico_e_dlq =====
topico_arn=$(awslocal sns create-topic --name pedidos-eventos --query TopicArn --output text)
dlq_url=$(awslocal sqs create-queue --queue-name vendas-pedidos-dlq --query QueueUrl --output text)
dlq_arn=$(awslocal sqs get-queue-attributes --queue-url "$dlq_url" --attribute-names QueueArn --query Attributes.QueueArn --output text)
fila_arn="${dlq_arn%-dlq}"

# ===== BLOCO 2: cria_fila (3 falhas vão para DLQ) =====
cat > /tmp/fila.json <<JSON
{
  "VisibilityTimeout": "30",
  "ReceiveMessageWaitTimeSeconds": "20",
  "RedrivePolicy": "{\"deadLetterTargetArn\":\"$dlq_arn\",\"maxReceiveCount\":\"3\"}",
  "Policy": "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"sns.amazonaws.com\"},\"Action\":\"sqs:SendMessage\",\"Resource\":\"$fila_arn\",\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"$topico_arn\"}}}]}"
}
JSON
awslocal sqs create-queue --queue-name vendas-pedidos --attributes file:///tmp/fila.json

# ===== BLOCO 3: assina_fila_no_topico (mensagem chega sem envelope) =====
awslocal sns subscribe \
  --topic-arn "$topico_arn" \
  --protocol sqs \
  --notification-endpoint "$fila_arn" \
  --attributes RawMessageDelivery=true

echo "Fila e topico prontos"