## Purpose

The batch renewal screen needs the official 12-month accumulated IPCA rate from Banco Central do Brasil (BCB SGS series `13522`) at zero cost, cached for 24 hours, without ever breaking contract renewal listing when the external endpoint is unreachable.

## ADDED Requirements

### Requirement: Official 12-month IPCA lookup uses BCB SGS series 13522 with 24h cache

`BcbIpcaClient` MUST query `${vanep.bcb.base-url}/dados/serie/bcdata.sgs.13522/dados/ultimos/1?formato=json` and parse the `valor` field of the first array entry as a `BigDecimal` with scale 2. Successful responses MUST be cached under cache `bcb-ipca` (`FailSafeCache`) for `${vanep.bcb.cache-ttl-minutes}` (default `1440` minutes).

#### Scenario: Valid BCB response is parsed and cached

- **WHEN** the BCB endpoint returns `[{"data":"01/11/2026","valor":"4.50"}]`
- **THEN** `findLatestAnnualRate()` returns `4.50`
- **AND** a second call within the cache TTL returns `4.50` without issuing a second HTTP request

### Requirement: External BCB failures degrade gracefully to null

When the BCB endpoint returns an HTTP error, times out, returns an empty body/array, or returns a non-numeric `valor`, `BcbIpcaClient` MUST log a warning, MUST NOT store anything in the cache, and MUST return `null`.

#### Scenario: BCB timeout or HTTP 503 returns null

- **WHEN** the BCB endpoint responds with HTTP `503` or times out
- **THEN** `findLatestAnnualRate()` returns `null`
- **AND** no value is cached

### Requirement: Test suite never calls the real BCB API (Constitution Rule 50)

`application-test.properties` MUST pin `vanep.bcb.base-url` to `http://localhost:1/bcb`, and unit/slice tests MUST use `MockWebServer` or stubbed `RestClient` with the recorded fixture `src/test/resources/fixtures/bcb-ipca-13522.json`.

#### Scenario: Unmocked call in tests fails fast locally

- **WHEN** `BcbIpcaClient` is invoked in the `test` profile without a stub or local `MockWebServer`
- **THEN** it attempts to connect to `http://localhost:1/bcb` and returns `null` without any external network call
