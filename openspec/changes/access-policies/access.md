# Quem pode o quê hoje

Retrato das 209 rotas com login que continuam na API, em 29/12/2026, tirado do `@PreAuthorize`, das permissões do seed e das checagens dentro dos services. É o que cada matriz de teste precisa confirmar.

- **sim:** qualquer registro.
- **próprio:** só o que é da pessoa, ou de que ela faz parte (contrato, vínculo, conversa).
- **não:** recusado.

Ficam fora as 11 rotas públicas (cadastro, códigos de e-mail, senha, prévia de convite e webhook da Autentique) e as 12 de cargos e permissões, removidas na PR 15.

A PR 12 também cobre a inscrição por WebSocket nas mensagens de uma conversa, que usa a mesma regra de `GET /conversations/{token}/messages`.

## PR 2 — Avaliações (piloto)

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /client-ratings` | não | não | próprio | não |
| `GET /client-ratings` | sim | não | sim | não |
| `GET /client-ratings/{token}` | sim | não | sim | não |
| `DELETE /client-ratings/{token}` | sim | não | próprio | não |
| `POST /driver-ratings` | não | próprio | não | não |
| `GET /driver-ratings` | sim | não | não | não |
| `GET /driver-ratings/status` | não | próprio | não | não |
| `GET /driver-ratings/{token}` | sim | próprio | não | não |
| `DELETE /driver-ratings/{token}` | sim | não | não | não |

## PR 3 — Catálogos e administração

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /countries` | sim | não | não | não |
| `GET /countries` | sim | não | não | não |
| `GET /countries/{token}` | sim | não | não | não |
| `PUT /countries/{token}` | sim | não | não | não |
| `DELETE /countries/{token}` | sim | não | não | não |
| `POST /countries/{token}/restore` | sim | não | não | não |
| `GET /cities` | sim | sim | sim | sim |
| `GET /cities/{token}` | sim | sim | sim | sim |
| `GET /states` | sim | sim | sim | sim |
| `GET /states/{token}` | sim | sim | sim | sim |
| `GET /cep/{cep}` | sim | sim | sim | sim |
| `GET /schools` | sim | não | não | não |
| `GET /schools/{token}` | sim | não | não | não |
| `POST /schools` | sim | não | não | não |
| `PATCH /schools/{token}` | sim | não | não | não |
| `DELETE /schools/{token}` | sim | não | não | não |
| `POST /schools/{token}/restore` | sim | não | não | não |
| `POST /schools/resolve` | sim | sim | sim | sim |
| `POST /users/search` | sim | não | não | não |
| `GET /users/{token}` | sim | não | não | não |
| `GET /feature-flags` | próprio | próprio | próprio | próprio |
| `GET /feature-flags/settings` | sim | não | não | não |
| `PUT /feature-flags/settings/{name}` | sim | não | não | não |

## PR 4 — Cliente e conta

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `GET /clients/me` | não | próprio | não | não |
| `GET /clients` | sim | não | não | não |
| `GET /clients/{token}` | sim | próprio | não | não |
| `PATCH /clients/{token}` | sim | não | não | não |
| `DELETE /clients/{token}` | sim | não | não | não |
| `POST /clients/{token}/photo` | sim | próprio | não | não |
| `GET /clients/{token}/photo` | sim | próprio | não | não |
| `GET /clients/me/day` | não | próprio | não | não |
| `GET /user/me/address` | próprio | próprio | próprio | próprio |
| `PUT /user/me/address` | próprio | próprio | próprio | próprio |
| `DELETE /user/me/address` | próprio | próprio | próprio | próprio |
| `GET /user/me` | próprio | próprio | próprio | próprio |
| `PATCH /user/me` | próprio | próprio | próprio | próprio |
| `POST /user/me/email-change` | próprio | próprio | próprio | próprio |
| `GET /clients/me/contract-readiness` | não | próprio | não | não |

## PR 5 — Motorista

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `GET /drivers/search` | sim | sim | sim | sim |
| `GET /drivers/recommended` | sim | sim | sim | sim |
| `GET /drivers/{token}/profile` | sim | sim | sim | sim |
| `GET /drivers/{token}/ratings` | sim | sim | sim | sim |
| `GET /drivers/me` | não | não | próprio | não |
| `PUT /drivers/me/availability` | não | não | próprio | não |
| `GET /drivers` | sim | não | não | não |
| `GET /drivers/{token}` | sim | não | próprio | não |
| `PUT /drivers/{token}` | sim | não | próprio | não |
| `DELETE /drivers/{token}` | sim | não | próprio | não |
| `POST /drivers/{token}/restore` | sim | não | não | não |
| `POST /drivers/{token}/photo` | sim | não | próprio | não |
| `GET /drivers/{token}/photo` | sim | se aparece na busca | próprio ou da busca | se aparece na busca |
| `GET /drivers/pending` | sim | não | não | não |
| `GET /drivers/me/onboarding` | não | não | próprio | não |
| `POST /drivers/me/submit-onboarding` | não | não | próprio | não |
| `POST /drivers/{token}/approve` | sim | não | não | não |
| `POST /drivers/{token}/reject` | sim | não | não | não |
| `GET /drivers/me/service-areas` | não | não | próprio | não |
| `PUT /drivers/me/service-areas` | não | não | próprio | não |
| `GET /drivers/me/occupancy` | não | não | próprio | não |
| `GET /drivers/me/compliance` | não | não | próprio | não |
| `GET /drivers/compliance` | sim | não | não | não |
| `GET /drivers/compliance/counts` | sim | não | não | não |
| `GET /drivers/{token}/compliance` | sim | não | não | não |

## PR 6 — Vans

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /vehicles` | sim | não | não | não |
| `GET /vehicles/me` | não | não | próprio | não |
| `POST /vehicles/me` | não | não | próprio | não |
| `GET /vehicles` | sim | não | não | não |
| `GET /vehicles/{token}` | sim | não | próprio | não |
| `PUT /vehicles/{token}` | sim | não | próprio | não |
| `DELETE /vehicles/{token}` | sim | não | próprio | não |
| `POST /vehicles/{token}/restore` | sim | não | próprio | não |
| `POST /vehicles/{token}/photo-front` | sim | não | próprio | não |
| `GET /vehicles/{token}/photo-front` | sim | se aparece na busca | próprio ou da busca | se aparece na busca |
| `POST /vehicles/{token}/photo-side` | sim | não | próprio | não |
| `GET /vehicles/{token}/photo-side` | sim | se aparece na busca | próprio ou da busca | se aparece na busca |
| `GET /vehicles/{token}/documents` | sim | não | próprio | não |
| `POST /vehicles/{token}/documents` | sim | não | próprio | não |
| `GET /vehicle-documents/{token}` | sim | não | próprio | não |
| `PUT /vehicle-documents/{token}/status` | sim | não | não | não |
| `PUT /vehicle-documents/{token}/data` | sim | não | não | não |
| `DELETE /vehicle-documents/{token}` | sim | não | próprio | não |
| `POST /vehicle-documents/{token}/restore` | sim | não | não | não |
| `POST /vehicle-documents/{token}/file` | sim | não | próprio | não |
| `GET /vehicle-documents/{token}/file` | sim | não | próprio | não |

## PR 7 — Documentos do motorista

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /driver-cnhs` | sim | não | próprio | não |
| `GET /driver-cnhs` | sim | não | próprio | não |
| `GET /driver-cnhs/{token}` | sim | não | próprio | não |
| `DELETE /driver-cnhs/{token}` | sim | não | próprio | não |
| `PUT /driver-cnhs/{token}/status` | sim | não | não | não |
| `PUT /driver-cnhs/{token}/data` | sim | não | não | não |
| `POST /driver-cnhs/{token}/restore` | sim | não | próprio | não |
| `POST /driver-cnhs/{token}/file` | sim | não | próprio | não |
| `GET /driver-cnhs/{token}/file` | sim | não | próprio | não |
| `POST /driver-documents` | sim | não | próprio | não |
| `GET /driver-documents` | sim | não | próprio | não |
| `GET /driver-documents/{token}` | sim | não | próprio | não |
| `PUT /driver-documents/{token}/status` | sim | não | não | não |
| `PUT /driver-documents/{token}/data` | sim | não | não | não |
| `DELETE /driver-documents/{token}` | sim | não | próprio | não |
| `POST /driver-documents/{token}/restore` | sim | não | não | não |
| `POST /driver-documents/{token}/file` | sim | não | próprio | não |
| `GET /driver-documents/{token}/file` | sim | não | próprio | não |

## PR 8 — Assistentes

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `GET /assistants/me` | não | não | não | próprio |
| `GET /assistants/me/invite` | não | não | não | próprio |
| `GET /assistants/me/vans` | não | não | não | próprio |
| `GET /assistants/me/vans/{vehicleToken}/students` | não | não | não | próprio |
| `POST /assistants/me/invite/accept` | não | não | não | próprio |
| `POST /assistants/me/invite/reject` | não | não | não | próprio |
| `POST /assistants/me/revoke` | não | não | não | próprio |
| `POST /assistants/invites` | não | não | próprio | não |
| `DELETE /assistants/invites/{token}` | não | não | próprio | não |
| `GET /assistants` | não | não | próprio | não |
| `POST /assistants/{token}/pause` | não | não | próprio | não |
| `POST /assistants/{token}/resume` | não | não | próprio | não |
| `POST /assistants/{token}/revoke` | não | não | próprio | não |
| `POST /assistants/{token}/photo` | não | não | próprio | próprio |
| `GET /assistants/{token}/photo` | não | não | próprio | próprio |

## PR 9 — Vínculos e passageiros

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /client-drivers` | sim | não | não | não |
| `GET /client-drivers` | sim | não | não | não |
| `GET /client-drivers/me` | próprio | próprio | próprio | próprio |
| `GET /client-drivers/{token}` | sim | próprio | próprio | não |
| `DELETE /client-drivers/{token}` | sim | não | não | não |
| `POST /client-drivers/{token}/restore` | sim | não | não | não |
| `POST /client-drivers/{token}/block` | não | próprio | próprio | não |
| `POST /client-drivers/{token}/unblock` | não | próprio | próprio | não |
| `GET /drivers/me/families` | não | não | próprio | não |
| `GET /drivers/me/students` | não | não | próprio | não |
| `GET /drivers/me/unlinked-passengers` | não | não | próprio | não |
| `POST /drivers/me/unlinked-passengers` | não | não | próprio | não |
| `GET /drivers/me/unlinked-passengers/{token}` | não | não | próprio | não |
| `PATCH /drivers/me/unlinked-passengers/{token}` | não | não | próprio | não |
| `PUT /drivers/me/unlinked-passengers/{token}/schedule` | não | não | próprio | não |
| `DELETE /drivers/me/unlinked-passengers/{token}` | não | não | próprio | não |
| `POST /drivers/me/unlinked-passengers/{token}/invite` | não | não | próprio | não |
| `GET /drivers/me/invite-link` | não | não | próprio | não |
| `POST /family-invites/{code}/accept` | não | próprio | não | não |
| `POST /drivers/me/unlinked-passengers/{token}/merge` | não | não | próprio | não |
| `POST /drivers/me/unlinked-passengers/{token}/family-match/dismiss` | não | não | próprio | não |

## PR 10 — Contratos

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `GET /contracts` | sim | não | não | não |
| `GET /contracts/me` | não | próprio | próprio | não |
| `GET /contracts/me/counts` | não | próprio | próprio | não |
| `GET /contracts/{token}` | sim | próprio | próprio | não |
| `PATCH /contracts/{token}` | sim | não | não | não |
| `DELETE /contracts/{token}` | sim | não | não | não |
| `POST /contracts/{token}/restore` | sim | não | não | não |
| `GET /client-drivers/{token}/contracts` | sim | próprio | próprio | não |
| `GET /contracts/{token}/document` | sim | próprio | próprio | não |
| `GET /contracts/{token}/document/signed` | sim | próprio | próprio | não |
| `GET /contracts/{token}/summary` | sim | próprio | próprio | não |
| `POST /contracts/{token}/document/retry` | sim | não | não | não |
| `GET /contracts/{token}/signature-link` | não | próprio | próprio | não |
| `POST /contracts/{token}/refuse` | não | próprio | próprio | não |
| `POST /contracts/{token}/signature/retry` | sim | não | não | não |
| `GET /vehicles/{token}/school-transport-credentials` | sim | não | próprio | não |
| `GET /contracts/{token}/school-transport-credentials` | não | próprio | próprio | não |

## PR 11 — Pedidos e propostas

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /clients/me/service-requests` | não | próprio | não | não |
| `GET /clients/me/service-requests` | não | próprio | não | não |
| `GET /clients/me/service-requests/{token}` | não | próprio | não | não |
| `POST /clients/me/service-requests/{token}/withdraw` | não | próprio | não | não |
| `GET /drivers/me/service-requests` | não | não | próprio | não |
| `GET /drivers/me/service-requests/{token}` | não | não | próprio | não |
| `POST /drivers/me/service-requests/{token}/open` | não | não | próprio | não |
| `POST /drivers/me/service-requests/{token}/decline` | não | não | próprio | não |
| `GET /clients/me/service-requests/{token}/proposals` | não | próprio | não | não |
| `GET /clients/me/proposals/{token}` | não | próprio | não | não |
| `POST /clients/me/proposals/{token}/accept` | não | próprio | não | não |
| `POST /clients/me/proposals/{token}/decline` | não | próprio | não | não |
| `POST /clients/me/proposals/{token}/adjustments` | não | próprio | não | não |
| `POST /drivers/me/service-requests/{token}/proposals` | não | não | próprio | não |
| `GET /drivers/me/service-requests/{token}/proposals` | não | não | próprio | não |
| `GET /drivers/me/proposals/{token}` | não | não | próprio | não |
| `POST /drivers/me/proposals/{token}/withdraw` | não | não | próprio | não |
| `POST /drivers/me/proposals/{token}/keep` | não | não | próprio | não |

## PR 12 — Viagens, conversas e avisos

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /trips` | sim | não | não | não |
| `GET /trips` | sim | não | não | não |
| `GET /trips/{token}` | sim | não | próprio | não |
| `PATCH /trips/{token}` | sim | não | próprio | não |
| `DELETE /trips/{token}` | sim | não | não | não |
| `POST /trips/{token}/restore` | sim | não | não | não |
| `POST /drivers/me/trips/start` | não | não | próprio | não |
| `POST /drivers/me/trips/finish` | não | não | próprio | não |
| `GET /drivers/me/trips/today` | não | não | próprio | não |
| `GET /conversations/me` | lista vazia | próprio | próprio | não |
| `GET /conversations/{token}/messages` | não | próprio | próprio | não |
| `GET /conversations/{token}/messages` | não | próprio | próprio | não |
| `POST /conversations/{token}/messages` | não | próprio | próprio | não |
| `GET /notifications` | próprio | próprio | próprio | próprio |
| `GET /notifications/unread-count` | próprio | próprio | próprio | próprio |
| `POST /notifications/{token}/read` | próprio | próprio | próprio | próprio |
| `POST /notifications/read-all` | próprio | próprio | próprio | próprio |
| `POST /devices` | próprio | próprio | próprio | próprio |
| `DELETE /devices/{fcmToken}` | próprio | próprio | próprio | próprio |

## PR 13 — Dependentes

| Rota | Admin | Cliente | Motorista | Assistente |
|---|---|---|---|---|
| `POST /dependent` | sim | próprio | não | não |
| `GET /dependent` | sim | próprio | não | não |
| `GET /dependent/{token}` | sim | próprio | não | não |
| `PATCH /dependent/{token}` | sim | próprio | não | não |
| `DELETE /dependent/{token}` | sim | próprio | não | não |
| `GET /dependent/{token}/school-days` | sim | próprio | não | não |
| `PUT /dependent/{token}/school-days` | sim | próprio | não | não |
| `POST /dependent/{token}/restore` | sim | próprio | não | não |
