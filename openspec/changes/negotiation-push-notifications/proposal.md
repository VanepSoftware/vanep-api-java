# Pushes da negociação, prazo acabando e textos curtos (`VAN-38`)

## Why

Parte da negociação acontece sem ninguém ser avisado no celular. Quando a família manda um pedido ou pede um ajuste, o motorista só recebe e-mail; quando o motorista recusa um pedido, a família só recebe e-mail; e quando ele retira a proposta, ela não recebe nada. Também não existe aviso de prazo acabando: o pedido, a proposta e a assinatura vencem em silêncio, e a assinatura vencida cancela o contrato.

Além disso, os textos das notificações são frases longas, e o canvas (página Globais, telas 5a e 5b) pede um título curto e uma linha.

Esta change fecha o que falta da fase 10 do spike de Propostas e Contratos no back. As decisões de produto foram fechadas com o João em 29/12/2026 e estão no D1 do `design.md`.

## What Changes

- **Quatro pushes para eventos que a API já publica:**
  - pedido recebido → motorista;
  - ajuste pedido → motorista;
  - pedido recusado → família;
  - proposta retirada → família.
- **Aviso de prazo acabando, 24 horas antes do fim:**
  - pedido sem resposta → motorista;
  - proposta sem resposta → família, ou motorista quando há ajuste sem resposta, porque a vez é dele;
  - assinatura do contrato → quem está na vez de assinar.
- **Textos curtos em todas as notificações**, as que já existem e as novas: título de poucas palavras e uma linha com o nome, o prazo ou o motivo. O push e a lista do app usam o mesmo texto.
- **Os e-mails não mudam.** Os de contrato assinado e cancelado hoje reaproveitam o texto do push; passam a ter texto próprio, igual ao atual.
- **Toque na notificação:** toda notificação leva o `deeplink` do item, e o destinatário consegue ler esse item pelo token mesmo depois de encerrado. A API já manda os links; esta change garante isso com teste para cada tipo.
- **Privacidade:** antes de existir contrato, a notificação ao motorista sobre pedido ou proposta traz só o primeiro nome do responsável, como a tela do pedido. O chat é exceção (P7 do `design.md`). Isso corrige a de solicitação encerrada, que hoje manda o nome completo.

**Fora de escopo:**

- App: abrir o item certo ao tocar (VAN-142) e a tela nova de notificações (VAN-162). São changes do `vanep-mobile`; o D7 lista o que o app precisa fazer.
- E-mail novo. A proposta retirada e os prazos avisam só por push e na lista do app.
- Aviso ao motorista quando a própria família cancela o pedido (decisão P9 da `contract-activation`).
- Aviso de que o prazo já venceu.
- Arrependimento e renovação: entram com a `contract-lifecycle` (VAN-36) e a `contract-renewal` (VAN-65).
- Preferências de notificação e horário de silêncio.

## Capabilities

### New Capabilities

- `negotiation-notifications`: os quatro pushes da negociação, quem recebe cada um e para onde o toque leva.
- `deadline-reminders`: o aviso 24 horas antes do fim do prazo do pedido, da proposta e da assinatura.
- `notification-texts`: o texto curto de cada tipo de notificação e a separação do texto dos e-mails.

### Modified Capabilities

- `notification-delivery`: o nome de quem mandou a mensagem sai do título do chat e vai para o corpo. A entrega continua igual: a notificação é gravada na transação do evento e o push sai por job.

## Impact

- **Banco:** nenhuma migration. `notification.type` é texto de 64 posições sem `CHECK`, e o lembrete usa a tabela `jobs`.
- **Código:** `notification` (tipos, ouvinte, textos), `job` (`REMIND_DEADLINE`), pacote novo `deadlinereminder`, `servicerequest`, `proposal` e `contractsignature` (agendar o lembrete), `ContractNoticeService` e `ContractSignatureEmailService` (texto do e-mail separado).
- **Configuração:** `vanep.deadline-reminder.lead-time`, com `PT24H` por padrão, pela variável `VANEP_DEADLINE_REMINDER_LEAD_TIME`. A API não sobe com valor zero ou negativo.
- **App:** nenhuma quebra. Um tipo que o app não conhece já abre pelo `deeplink`.
- **Outras changes:** a VAN-169 (PR #445) já está na `staging`. A VAN-65 (`contract-renewal`) segue em paralelo e mexe em arquivos próximos; ver R3 e R4 no `design.md`.
