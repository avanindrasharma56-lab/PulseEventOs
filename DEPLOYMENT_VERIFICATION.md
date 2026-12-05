# Deployment & Verification Evidence

## 1. Explicit JDBC Implementation
- Added `spring-boot-starter-jdbc` to `backend/pom.xml`.
- Implemented `com.eventflow.repository.jdbc.EventAnalyticsJdbcRepository` using `JdbcTemplate`, `NamedParameterJdbcTemplate`, `MapSqlParameterSource`, and `RowMapper` for:
  - Atomic ticket tier inventory reservation (`reserveTicketTierInventory`) preventing overselling under concurrent requests.
  - Atomic ticket tier inventory release (`releaseTicketTierInventory`).
  - Remaining capacity lookup (`findRemainingCapacity`).
  - Per-event revenue & confirmed order summary (`findEventRevenueSummaries`).

## 2. Security Configuration Hardening
- **CORS (`SecurityConfig.java`)**: Replaced wildcard origin pattern (`*`) with explicit origins parsed from `app.cors.allowed-origins` (`http://localhost:5173,http://127.0.0.1:5173` by default) while keeping `allowCredentials(true)`.
- **WebSocket (`WebSocketConfig.java`)**: Replaced wildcard `setAllowedOriginPatterns("*")` on `/ws-eventflow` STOMP and SockJS endpoints with explicit origins from `app.cors.allowed-origins`.
- **Payment Webhook Validation (`StripePaymentGatewayImpl.java`, `PaymentController.java`)**:
  - Enforced that when `stripeWebhookSecret` is configured, a missing or blank `Stripe-Signature` header is rejected as unverified.
  - Updated `POST /api/payments/webhook/{provider}` to return `401 Unauthorized` when webhook verification fails.

## 3. Automated Integration & Concurrency Testing
- `TicketInventoryConcurrencyIntegrationTest`: Verified with 12 simultaneous threads competing for 5 tickets that exactly 5 reservations succeed, 7 fail, and remaining capacity is `0` (no overselling), plus capacity release and revenue summary queries.
- `SecurityAndTransactionsIntegrationTest`: Verified CORS origin enforcement (allowed vs. disallowed), `401 Unauthorized` for unauthenticated protected requests, `403 Forbidden` for `ATTENDEE` accessing `/api/analytics/admin`, `401 Unauthorized` for unverified Stripe webhooks, and database transaction rollback on runtime exceptions.
- Added H2 (`com.h2database:h2`) in `test` scope with `backend/src/test/resources/application-test.yml` for portable CI/local test execution.

## 4. Test & Coverage Verification
Executed:
```powershell
cd backend
mvn test jacoco:report -Dtest="TicketInventoryConcurrencyIntegrationTest,SecurityAndTransactionsIntegrationTest"
```
- **Result**: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`).
- **JaCoCo Report**: Generated at `backend/target/site/jacoco/index.html` (analyzed 224 classes).
