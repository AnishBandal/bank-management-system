# Read Me First
The following was discovered as part of building this project:

* The original package name 'banking-transaction-management-system' is invalid and this project uses 'banking_transaction_management_system' instead.

# Getting Started

### PostgreSQL Configuration

The application reads its PostgreSQL connection settings from the ignored `.env` file in the repository root. Hibernate schema generation is disabled; the application does not create, update, or drop tables.

Fill in `BTMS_DB_URL`, `BTMS_DB_USERNAME`, and `BTMS_DB_PASSWORD` in `.env`. The file is ignored by Git so local connection details are not committed.

Authentication also requires `BTMS_JWT_SECRET`. Generate a Base64-encoded secret with `openssl rand -base64 32` and store the output in this ignored `.env` file. The secret must decode to at least 32 bytes. Optional `BTMS_JWT_ACCESS_TOKEN_MINUTES` and `BTMS_JWT_REFRESH_TOKEN_DAYS` values default to 15 minutes and 30 days.

### Authentication API

- `POST /api/auth/register` registers an existing active customer with a username and password. Registration always assigns `CUSTOMER`.
- `POST /api/auth/login` verifies credentials and returns a short-lived access JWT and an opaque refresh token.
- `POST /api/auth/refresh` rotates a refresh token. Only the SHA-256 hash is stored in PostgreSQL.
- `POST /api/auth/logout` requires a bearer access token and the current refresh token; it revokes that refresh token. The already-issued access JWT remains valid until expiry.
- `GET /api/auth/me` returns the authenticated user.

Use the access token as `Authorization: Bearer <access-token>` for protected routes. Customer-management routes require `ADMIN`; no public API assigns that role. The JWT converter also checks the user's current database status and roles, so disabled users and inactive/locked users cannot keep using an old access token.

Example registration request:

```json
{
  "customerId": "<existing-customer-uuid>",
  "username": "sample-user",
  "password": "<at-least-12-character-password>"
}
```

### Account API

Account administration requires an `ADMIN` bearer token. Customers can list and view only their own accounts; account ownership is checked against the authenticated user. SYSTEM accounts are excluded from all account API results.

- `POST /api/accounts` creates a SAVINGS or CURRENT account for an existing ACTIVE customer. The opening balance is always zero.
- `GET /api/accounts` returns paginated customer-owned accounts for administrators. Optional filters: `customerId`, `accountType`, and `status`.
- `GET /api/customers/{customerId}/accounts` returns a customer's paginated accounts. Customers can request only their own customer ID.
- `GET /api/accounts/{accountId}` returns one customer-owned account to its owner or an administrator.
- `PATCH /api/accounts/{accountId}/freeze`, `/activate`, and `/close` are administrator-only status actions. Closing requires a zero balance.

Example account creation request:

```json
{
  "customerId": "<existing-active-customer-uuid>",
  "accountType": "SAVINGS",
  "currency": "INR"
}
```

### Deposit, withdrawal, and transfer API

Only an authenticated `CUSTOMER` can use these endpoints, and the account must belong to that customer and be `ACTIVE`. An `ADMIN` role does not grant permission to move customer funds.

- `POST /api/transactions/deposit`
- `POST /api/transactions/withdrawal`
- `POST /api/transactions/transfer`

These endpoints require a unique idempotency key and accept amounts with at most two decimal places. Successful operations return a `SUCCESS` transaction; insufficient funds or an inactive account return a `REJECTED` transaction without changing balances or creating ledger entries. Reusing the same key with different request data returns a conflict.

Example deposit request:

```json
{
  "accountId": "<customer-account-uuid>",
  "amount": 5000.00,
  "description": "Cash deposit",
  "idempotencyKey": "deposit-request-001"
}
```

Example transfer request:

```json
{
  "sourceAccountId": "<customer-account-uuid>",
  "destinationAccountId": "<another-account-owned-by-the-customer>",
  "amount": 1000.00,
  "description": "Transfer between my accounts",
  "idempotencyKey": "transfer-request-001"
}
```

Transfers require two different ACTIVE accounts owned by the authenticated customer, with matching currencies. The service locks both accounts in ascending UUID order, checks available balance after locking, then updates both balances and writes the source DEBIT and destination CREDIT ledger entries atomically. Transfers do not use SYSTEM accounts. Deposits and withdrawals update the customer and currency-matched SYSTEM account in one PostgreSQL transaction. The ledger is append-only.

### Transaction reversals

- `POST /api/transactions/{transactionId}/reverse` is available only to authenticated CUSTOMER users.
- The request accepts an optional `description` and a required `idempotencyKey`; reversals always use the full original amount.
- Only a successful, not-yet-reversed non-reversal transaction can be reversed by a customer who owns every customer account involved. ADMIN users cannot initiate reversals.

The service locks the original transaction and both accounts, with account locks acquired in ascending UUID order. A reversal swaps the original source and destination, posts one DEBIT and one CREDIT, and updates both balances atomically. Reversals of deposits and withdrawals use the same SYSTEM account involved in the original transaction. If the account funding the reversal is inactive or lacks sufficient customer funds, the reversal is returned as `REJECTED` without ledger entries or balance changes. Matching idempotent requests replay the existing reversal; reusing a key with different request data returns a conflict.

### Transaction history and account statements

- `GET /api/accounts/{accountId}/transactions` returns a page of transactions affecting a customer-owned account. It supports `page` (default `0`), `size` (default `20`, maximum `100`), `fromDate`, `toDate`, `type`, and `status`.
- `GET /api/transactions/{transactionId}` returns transaction details to an ADMIN or to a CUSTOMER who owns the source or destination account.
- `GET /api/accounts/{accountId}/statement?fromDate=2026-01-01&toDate=2026-01-31` downloads a UTF-8 CSV statement.

History is sorted newest first and reports debit/credit from the requested account's perspective. Rejected transactions appear with no debit or credit because they did not post ledger entries. Date filters use UTC calendar days and include both selected dates. SYSTEM accounts are not available for history or statements. CSV fields are quoted and descriptions are escaped and protected against spreadsheet formula injection.

### Audit logs

`GET /api/admin/audit-logs` is restricted to `ADMIN` users. It returns paginated audit records and supports `eventType`, `entityType`, `actorUserId`, `fromDate`, and `toDate` filters. Pagination defaults to `page=0` and `size=20`; page size is limited to 100. Dates are interpreted as UTC calendar days, including both selected dates.

Audit events cover authentication outcomes and lockouts, customer and account changes, successful or rejected financial transactions, and captured authorization denials. Financial-operation audit records share the transaction with the corresponding database changes. Audit details use an allowlist of non-secret fields; passwords, tokens, request payloads, client IP addresses, and correlation IDs are not recorded. The existing database triggers keep audit rows append-only.

PostgreSQL transaction integration tests commit financial entries, so they run only when `BTMS_TRANSACTION_TEST_DB_URL` points to a separate disposable database with the approved Revision 3 schema. Do not set it to a development or production database. Without this variable, those integration tests are skipped; the remaining Maven tests still run.

For PostgreSQL-backed tests, load the ignored env file into the shell before Maven:

```sh
cd backend
set -a
. ../.env
set +a
./mvnw test
```

```sh
cd backend
./mvnw spring-boot:run
```

The PostgreSQL connectivity integration test runs when `BTMS_DB_URL` is set in the process environment and executes a read-only `SELECT 1`.

### Reference Documentation
For further reference, please consider the following sections:

* [Official Apache Maven documentation](https://maven.apache.org/guides/index.html)
* [Spring Boot Maven Plugin Reference Guide](https://docs.spring.io/spring-boot/4.2.0/maven-plugin)
* [Create an OCI image](https://docs.spring.io/spring-boot/4.2.0/maven-plugin/build-image.html)
* [Spring Web](https://docs.spring.io/spring-boot/4.2.0/reference/web/servlet.html)
* [Spring Boot DevTools](https://docs.spring.io/spring-boot/4.2.0/reference/using/devtools.html)
* [Validation](https://docs.spring.io/spring-boot/4.2.0/reference/io/validation.html)

### Guides
The following guides illustrate how to use some features concretely:

* [Building a RESTful Web Service](https://spring.io/guides/gs/rest-service/)
* [Serving Web Content with Spring MVC](https://spring.io/guides/gs/serving-web-content/)
* [Building REST services with Spring](https://spring.io/guides/tutorials/rest/)
* [Validation](https://spring.io/guides/gs/validating-form-input/)

### Maven Parent overrides

Due to Maven's design, elements are inherited from the parent POM to the project POM.
While most of the inheritance is fine, it also inherits unwanted elements like `<license>` and `<developers>` from the parent.
To prevent this, the project POM contains empty overrides for these elements.
If you manually switch to a different parent and actually want the inheritance, you need to remove those overrides.

