## ADDED Requirements

### Requirement: Driver opens a request
`POST /api/drivers/me/service-requests/{token}/open` SHALL record the first time the driver opened the request and answer 204. The driver's request response SHALL carry `openedAt`; the client's SHALL NOT. Reading a request SHALL NOT write it.

#### Scenario: First time
- **WHEN** the driver opens a request for the first time
- **THEN** `openedAt` is the current time and `updatedAt` does not change

#### Scenario: Opened again
- **WHEN** the driver opens it again
- **THEN** the API answers 204 and `openedAt` keeps the first value

#### Scenario: Not the driver's request
- **WHEN** the request belongs to another driver, or a client calls the route
- **THEN** the API answers as it does for the driver's own `GET` of that request
