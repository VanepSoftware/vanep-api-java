## Context

Audit performed on 2026-11-23 across `vanep-api-java`, `vanep-mobile`, and `vanep-frontend`:

- **API (`vanep-api-java`):**
  - 296 `ResponseStatusException` usages across 51 files in `src/main/java` (plus 4 in security/web/media helpers).
  - 5 `@RestControllerAdvice` beans (`ApiErrorAdvice`, `AuthErrorAdvice`, `ProfileErrorAdvice`, `LocationErrorAdvice`, `CepLookupErrorAdvice`), plus manual `setProperty("code", ...)` in `DependentService`, `AddressCatalogResolverService`, `AddressService`, and `CepLookupService`.
  - Bean Validation annotations across DTOs: 210 total (115 with `{key}`, 25 with literal pt-BR strings, 70 without `message`).
  - `messages.properties` and `messages_pt_BR.properties` share 317 keys with 1:1 parity, except both duplicate `driver_service_area.areas.too_many`.
  - `RateLimitingFilter` responds `429` in `text/plain` on `/api/auth/**`; `/api/**` resource-server `401`/`403` responses have no JSON body.
- **Mobile (`vanep-mobile`):**
  - 23 repository files handle `DioException` alongside 5 dedicated failure mappers.
  - Text-matching mappers: `driver_service_area_repository_impl.dart` (`'bairro'`, `'máximo'`) and `assistant_failure_mapper.dart` (`contains(...)`).
  - Status-only/detail mappers: `negotiation_call_guard.dart`, `school_repository_impl.dart`, `driver_student_repository_impl.dart`, and sibling repositories.
  - Legacy envelopes: `auth_api_error_dto.dart` + `account_failure_mapper.dart`, and `profile_error_dto.dart` + `profile_edit_failure_mapper.dart`.
- **Admin (`vanep-frontend`):**
  - `src/lib/server/api.ts` proxies status codes and response bodies transparently under `/api/admin/**`.
  - `main` already includes `src/lib/admin/api-problem.ts` (`readApiProblem`, `API_PROBLEM_CODES`) and `src/lib/admin/fetch-json.ts` (`fetchJson`, `ApiProblemError`) from VAN-86, which parse `ProblemDetail` and branch on `code` in `admin/drivers/**`.
  - Remaining admin pages (`admin/clients/page.tsx`, `admin/permissions/page.tsx`, `admin/roles/page.tsx`) still branch on HTTP status (`409`, `403`, `404`, `400`, `413`) or `!res.ok`; Phase A1 MUST build on the existing `src/lib/admin/api-problem.ts` and `src/lib/admin/fetch-json.ts` helpers rather than introducing a parallel parser or status checks.

## Decisions

### Unified `ProblemDetail` contract

All `4xx` and `5xx` responses under `/api/**` use RFC 9457 `ProblemDetail` (`application/problem+json`) with `type = about:blank` and:

- `status`, `title`, `detail` (pt-BR via fixed locale), `code` (required on every `/api/**` error).
- Optional `field`, `errors` (`[{field, code, message}]` on validation failures), and endpoint-specific extras (`retryAfter`, `blockers`, etc.).

### Single exception and advice architecture

- `ApiProblemException` (`br.com.vanep.shared.error`) extends Spring's `ErrorResponseException`, populates `code` on its `ProblemDetail`, sets `detailMessageCode` to the message key so `ResponseEntityExceptionHandler` resolves `detail` through `MessageSource`, and supports `.with(key, value)` extras.
- `ApiErrorAdvice` is the sole `@RestControllerAdvice`:
  - `handleExceptionInternal` guarantees `code` (and pt-BR `detail` for generic Spring MVC errors) on every response.
  - `@ExceptionHandler(AccessDeniedException.class)` ensures `@PreAuthorize` denials emit `403` with `code = auth.forbidden` instead of falling into the `500` catch-all.
  - `@ExceptionHandler(Exception.class)` logs the full exception and returns `500` with `code = internal.error` and a generic pt-BR message (no stack trace, class name, or SQL).
- `ApiProblemResponseWriter` writes the same `ProblemDetail` JSON for filter-level security errors (`401` `auth.unauthenticated` keeping `WWW-Authenticate`, `403` `auth.forbidden`, and `429` `request.rate_limited` on `/api/**`). Non-`/api/**` web routes keep HTML redirects and plain-text responses. `/oauth2/token` keeps its RFC 6749 OAuth2 error format.

### Auth & Profile migration sequencing

Retiring `AuthErrorResponseDTO`/`AuthErrorAdvice` and `ProfileErrorResponseDTO`/`ProfileErrorAdvice` happens in Phase N+1, only after `vanep-mobile` ships M1 (dual-format parser). The normative code mapping lives in `specs/api-error-contract/spec.md` under **Legacy Auth and Profile envelopes migrate to ProblemDetail codes**.

### Contract enforcement inside `./mvnw verify`

Final enforcement decision (updating the initial no-dependency note): instead of maintaining an external shell script (`scripts/check-error-contract.sh` with single-line `grep`), enforce the error contract directly inside `./mvnw verify` so `make test-coverage` and CI run the exact same checks without an extra pipeline step:

- **ArchUnit** (added strictly in `<scope>test</scope>`) analyzing bytecode in `br.com.vanep`:
  - No production class depends on `ResponseStatusException` (excluding `ApiErrorAdvice` when bridging `ErrorResponseException`/framework handling if needed, or zero usages once unneeded).
  - Exactly one class annotated with `@ControllerAdvice` (which catches both `@ControllerAdvice` and `@RestControllerAdvice` via meta-annotation).
- **JUnit contract tests** running with `surefire`:
  - `MessagesParityTest` (1:1 parity without duplicate keys) plus a multiline scan of `src/main/java` checking every `ApiProblemException.<factory>("...")` and domain `super(HttpStatus.*, "...")` key against both `messages.properties` and `messages_pt_BR.properties`.
  - `DtoValidationContractTest` checking DTO fields, record components, class-level constraint annotations, and controller method parameters (`@RequestParam`/`@PathVariable`) for `{key}` message templates present in both bundles.
