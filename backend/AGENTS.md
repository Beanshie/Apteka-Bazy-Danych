# Backend agent guide

## Scope and structure

This guide applies to the backend directory and its descendants. The application
uses Java 25, Spring Boot 4, Spring JDBC, MariaDB, and Flyway. Use the Maven wrapper
from this directory.

- `api/`: OpenAPI specifications for the ten resources, reports, and authentication.
- `src/main/java/pk/bd/apteka/controller/`: implementations of generated API
  interfaces and HTTP response handling.
- `src/main/java/pk/bd/apteka/service/`: parameterized SQL, transactions, and
  business validation using `NamedParameterJdbcTemplate`.
- `src/main/java/pk/bd/apteka/config/`: session security and credentialed CORS
  configuration, including `SecurityConfig`.
- `src/main/java/pk/bd/apteka/security/`: credential-free identity, account refresh,
  actor resolution, ownership predicates, and authorization locks.
- `src/main/resources/db/migration/`: schema, seed data, and database triggers.
- `src/test/java/pk/bd/apteka/`: unit, controller, service, and trigger tests.
- `target/generated-sources/openapi/`: generated API interfaces and DTOs.

Check the current implementation, migrations, and tests when changing behavior.

## API and Java conventions

- Change API contracts in `api/*.yaml`, then regenerate sources through Maven.
  Do not edit generated files under `target/`. Generation cleans the output once
  and preserves earlier resources during subsequent specification executions.
- Springdoc serves public Swagger UI at `/api/v1/swagger-ui.html` and OpenAPI JSON
  at `/api/v1/v3/api-docs`. Spring Boot uses port 8080 when run directly and
  Docker Compose publishes the backend on port 8081. Let the springdoc
  starter supply matching Swagger libraries; do not pin an older
  `swagger-annotations` version that conflicts with its Swagger core.
- Preserve the `/api/v1` API and existing Polish resource and field names unless
  the task requests a contract change. PUT replaces writable fields; retain each
  resource's documented null and omission behavior.
- Keep services independent of HTTP. Controllers map service exceptions to
  responses and log unexpected database failures without exposing SQL details.
- Use bound SQL parameters, explicit INSERT/UPDATE columns, and the existing
  DTO mapping conventions. Match surrounding formatting; avoid unrelated rewrites.
- Preserve BCrypt password hashing and write-only password fields. Null or
  omitted passwords on update retain the existing hash.
- Preserve UTC database sessions and UTC conversion of order/payment timestamps.

## Authentication

- `api/auth.yaml` defines `/auth/csrf`, `/auth/login`, `/auth/me`, and `/auth/logout`
  under `/api/v1`. Both account types use email in `identyfikator`, with
  `typ_konta` selecting the account table. Employee CRUD exposes `email`.
  Preserve existing BCrypt hashes and reject inactive staff with the same 401 as
  unknown accounts and incorrect passwords. Credential queries use bound parameters.
  Enforce the login password limit of 72 UTF-8 bytes without trimming passwords;
  retain a BCrypt comparison against a dummy hash for unknown accounts.
- `AuthService` owns credential lookup and account reloads; keep it independent of
  HTTP. Sessions store `SessionIdentity` and an authenticated security context,
  never passwords or hashes. Do not log login bodies or rejected password values.
  Preserve no-store headers on authentication responses and controller-local
  validation exception handling that avoids logging rejected passwords.
- Login explicitly invokes the session authentication strategy (ID rotation and
  CSRF reset) and saves the context through `SecurityContextRepository`. Logout
  uses Spring logout handlers to clear CSRF, authentication, session, and cookie.
  `AccountRefreshFilter` reloads account details before every protected request;
  deleted accounts or inactive staff invalidate the session and return 401.
  `/auth/me` uses that refreshed account. Password changes do not revoke sessions.
  Failed login and authentication database failures preserve an existing session;
  database failures return 500 rather than invalidating it.
- Refresh granted authorities from the database before protected requests; role
  changes must take effect in existing sessions. Never accept role grants from
  login bodies. Controllers obtain a server-derived immutable `SecurityActor`
  through `CurrentActor` and pass it explicitly into client-scoped services.
  Services remain independent of HTTP and have no unauthenticated privileged fallback.
- Use in-memory HttpSession with cookie-only tracking. Preserve HttpOnly,
  SameSite=Lax, host-only cookies scoped to `/api/v1`, configurable idle timeout,
  and the configurable Secure flag. Enable Secure for HTTPS deployment.
- Every POST/PUT/DELETE requires `X-CSRF-TOKEN` from `/auth/csrf`, including public
  client registration. Fetch a fresh token after login/logout. Query/form parameters
  cannot replace the header; missing/invalid tokens return 403. CSRF headers remain
  in OpenAPI but are omitted from generated Java arguments using `implicitHeaders`.
- Public routes are catalog GETs, documentation GETs, authentication entrypoints,
  and client registration. Keep route policy and account-refresh exclusions aligned
  through `PublicEndpoints`; deny unlisted routes. Permit ERROR dispatches only to
  preserve response handling, never as a public normal-request route.
- `POST /klienci` creates a client record and returns 201. The client establishes
  an authenticated session through `POST /auth/login`. Keep `GET /klienci`
  protected and scope it to the caller's own profile for a `KLIENT` session.
- Enforce the README permission matrix: managers/admins mutate catalog and suppliers;
  pharmacists/managers/admins handle operational data; only admins manage employees.
  Clients read their own payments and create one pending payment for an owned
  NOWE order. Only the client or ADMIN changes client passwords.
- Client payment creation locks the parent and accepts only OCZEKUJACA with a
  null payment date. Keep payment PUT/DELETE staff-only. The dedicated demo POST
  requires the dev profile and explicit opt-in. It locks the order before the
  payment and commits OPLACONE and OPLACONA together using a server UTC timestamp.
- Client reads and collections must use ownership predicates. Reject foreign owner
  fields/filters with 403; individual foreign records return 404. Clients create
  NOWE orders and change/delete orders/items only while NOWE; cancellation preserves
  the owner and all delivery fields. Client prescriptions start NOWA and can be
  edited/deleted only while NOWA. Only staff write `powod_odrzucenia`. Client
  prescription writes with an order link check and lock the owned order before
  the prescription authorization lock.
- Client order/item writes take a targeted parent authorization lock within the
  mutation transaction; prescription edits/deletes similarly lock the prescription.
  Check current ownership/status under those locks. Keep staff trigger lock behavior
  and all trigger business validation. Do not select from a trigger-updated table
  inside an INSERT/UPDATE just to check authorization: MariaDB can reject it.
- Provision a known-password active ADMIN before enabling RBAC. There is no public
  bootstrap endpoint. Preserve seed BCrypt hashes when adjusting seed identities.
- Preserve explicit credentialed CORS origins; never combine credentials with a
  wildcard origin. Disable default login pages, HTTP Basic, and request redirects.
- Verify with `./mvnw -Dtest=AuthSessionTest,AuthSecurityTest,RbacRoutesTest,RbacOwnershipTest,ApiContextTest,SpringdocTest test`.
  Session/ownership MariaDB tests require Docker; the HTTP role matrix, security
  configuration, database-error, and Swagger checks also run without Docker.
  `RbacRoutesTest` covers resource, report, and order action routes for anonymous
  users and all roles using mocked services. `RbacOwnershipTest` verifies actual database
  scoping, live role changes, and concurrent ownership/status changes.

## Database and order invariants

- Add new numbered Flyway migrations for database changes. Do not rewrite
  migrations already applied to a database or repair checksums to hide changes.
  Keep migrations compatible with MariaDB and the existing InnoDB constraints.
  Preserve V01–V05 from main. V06 replaces the order header validation and
  cancellation triggers and adds the prescription order-link triggers. V07
  installs reporting views, order procedures, and archive tables. Databases
  with the earlier consolidated branch history require a fresh development schema.
- Keep seed values stable when installing V07. The order summary includes
  orders without customer addresses. `RaportyService` reads named projections
  from the views. Keep reports staff-only and apply the README role matrix.
- `fn_laczne_wydatki_klienta` is SQL-only. Match the customer ranking's filters
  for paid, non-cancelled orders and return `0.00` if no orders qualify. Its
  precision accommodates totals across multiple orders.
- `sp_zloz_zamowienie` relies on V03 for the price snapshot, prescription
  validation, stock, and totals while creating an order, one item, and a pending
  payment in one transaction. Return the ID from the call's result set. Client
  placement checks ownership before the call, and the order-value query uses
  an ownership predicate with the order-total function.
- `sp_archiwizuj_zamowienia` locks eligible headers in ID order, copies old
  orders and item snapshots, and deletes live headers so V03 restores stock
  and foreign keys handle their live records. Keep archiving ADMIN-only.
  Both write routines own the transaction, so run their service calls outside
  a Spring transaction. Run procedure tests against isolated databases.
  `sp_wyczysc_baze` is a SQL-only development reset. It deletes live data and
  product and prescription history in one transaction with foreign-key checks
  enabled. The procedure definer needs `DELETE HISTORY` on both versioned tables.
- V03 owns item price defaults, insert/update prescription validation, stock
  changes, and order totals. V06 implements delivery and ownership validation
  and payment status updates on cancellation. Mutations rely on these
  checks inside their SQL statements. Do not duplicate database validation or
  stock/total updates in Java services.
- Header triggers require an owned address for KURIER and a nonblank pickup point
  for PACZKOMAT. For ODBIOR_OSOBISTY both fields may be null. Validate ownership
  of any supplied address using shared locks on the customer and address. Header
  updates check changed delivery fields and check address ownership when the
  customer or address changes. Item total adjustments skip these lookups.
- Prescription codes are four-digit strings. `data_wystawienia` uses the SQL
  DATE default on create and preserves the stored date on omitted or null PUT
  input. `Recepta.id_zamowienia` is an optional same-customer order link,
  independent of the item-level prescription. Prescription triggers validate the
  link while locking the referenced order. Header customer changes also verify
  linked prescriptions.
- `zapisane` and product `aktywny` are data fields. Both default to true on
  creation and retain their value on omitted or null PUT input.
- On insert, a NULL `cena_jednostkowa` asks the BEFORE INSERT trigger to copy
  `Produkt.cena`; an explicitly supplied price is preserved. Avoid selecting from
  `Produkt` in an INSERT whose trigger also updates `Produkt`: MariaDB rejects
  that combination.
- The BEFORE INSERT trigger locks the referenced order, product, and optional
  prescription, in that order. Every supplied prescription must belong to the
  order's customer and be NOWA or ZWERYFIKOWANA, including optional prescriptions
  and cancelled-order inserts. Products requiring prescriptions must receive one.
- On update, NULL `cena_jednostkowa` preserves the old snapshot if the product is
  unchanged or selects the new product's current price. Direct SQL can supply an
  explicit non-NULL price. The BEFORE UPDATE trigger locks old/new orders and
  products in ascending ID order, followed by the prescription. It always checks
  prescription ownership; status and prescription requirements are revalidated
  when the product, prescription, or parent changes, or quantity increases.
  Unchanged items and reductions with unchanged associations can retain their
  existing prescription status.
- Item triggers maintain totals and stock using atomic arithmetic updates.
  `chk_produkt_stan` in V01 enforces nonnegative stock. Cancelled (`ANULOWANE`)
  orders retain their totals but do not reserve stock.
- Item deletion executes a DELETE restricted by item and parent order IDs, with
  stock/total changes handled by the AFTER DELETE trigger. Staff mutations perform
  no preliminary Java order/product locking; client mutations additionally lock the
  parent for authorization before executing the DELETE. If no item is deleted,
  the service checks whether the parent exists. A missing parent returns HTTP 404.
  An absent item under an accessible parent returns HTTP 204.
- Orders expose header fields only. Create an empty header (total zero), then use
  `/zamowienia/{id_zamowienia}/pozycje` for item CRUD. Order get/list responses do
  not embed items. Header updates preserve item IDs, quantities, price snapshots,
  and totals; do not delete/reinsert items or refresh their prices on header edits.
  Separate header and item requests have separate transactions: a failed item
  request leaves the previously created header intact.
- Header status transitions across `ANULOWANE` adjust reservations through the
  AFTER UPDATE trigger, using atomic arithmetic on referenced products in ascending
  ID order. Cancellation restores stock; reactivation reserves it. Repeated status
  updates and transitions between active statuses do not change reservations.
  Entering ANULOWANE also changes OCZEKUJACA payments to ANULOWANA and OPLACONA
  payments to ZWROCONA. A failure rolls back the header, reservations, and payment
  together. Repeated cancellations and reactivation leave the payment status intact.
- The header BEFORE UPDATE trigger validates prescription ownership on customer
  changes. Reactivation also validates prescription requirements and NOWA or
  ZWERYFIKOWANA status. Ordinary header edits and cancellation can retain fulfilled
  or rejected prescriptions. Header item checks and stock adjustments must skip
  total-only updates issued by item triggers, avoiding recursive item-table reads.
- Delete an order with a single header DELETE. Its BEFORE DELETE trigger restores
  active-order stock using atomic arithmetic in ascending product ID order, then
  foreign keys remove items and payments and clear `Recepta.id_zamowienia`.
  Cancelled orders release no
  stock. Cascades do not execute the item-delete trigger; keep that trigger for
  standalone item deletion. Stock overflow rolls back the entire deletion.
  Order creation needs no Java row locks. Staff header UPDATE/DELETE acquire their
  own database locks; client mutations first lock/check their owned NOWE header
  within the same transaction for authorization.
  Do not lock the product catalog or duplicate trigger validation in Java.
- Keep multi-step order/item mutations transactional, including prescription
  ownership and status checks. Review existing lock order before changing
  concurrent mutations. A rejected mutation must leave items, totals, and stock
  unchanged.
- Staff item UPDATE/DELETE statements lock their target rows before their triggers
  lock the parent order; client authorization, header status changes and order
  deletion lock the parent first. Concurrent mutations can therefore surface
  database deadlocks. Verify committed results and rollback of rejected operations.
  The caller receives the database error through the existing error handling.
- Preserve the trigger error-code contract with `OrderItemConstraintErrors`:
  `30001` means insufficient stock, `30002` excessive order total, `30003` wrong
  prescription customer, `30004` invalid prescription status, and `30005` a
  required prescription missing. These become `IllegalArgumentException`
  business errors (HTTP 400). Code `30006` means a referenced prescription does
  not exist; `30007` means a product referenced by an update does not exist. Both
  become `NoSuchElementException` (HTTP 404). Code `30008` means an address belongs
  to another customer (HTTP 400), and `30009` means an address is missing (HTTP 404).
  Code `30010` means invalid delivery details and `30011` means mismatched owners
  for a linked prescription and order (both HTTP 400). Code `30012` means the
  linked order is missing (HTTP 404).
  Preserve the separate handling of other integrity and database failures.
- Deploy changes that transfer responsibilities between services and triggers
  together, with application writes stopped during the transition.

## Build and verification

```sh
./mvnw generate-sources
./mvnw test
```

For changes affecting springdoc dependencies, documentation routes, or Swagger UI, run:

```sh
./mvnw -Dtest=SpringdocTest,ApiContextTest test
```

These checks run without Docker or a database connection and cover documentation
generation, UI resources, context-path URLs, and application route registration.

For changes affecting orders, item mutations, or triggers, run:

```sh
./mvnw -Dtest=SzczegolZamowieniaTriggersTest,SzczegolZamowieniaServiceTest,ZamowienieServiceTest,AptekaApplicationTests,ZamowienieControllerTest test
```

Integration tests use isolated MariaDB 11.4 Testcontainers databases initialized
by Flyway. Docker must be available; these tests are skipped when it is absent.
Inspect test results and report skips separately from passes. Database changes
should be checked through direct SQL tests as well as the affected service tests,
including rollback and concurrency behavior when relevant.

Before editing, inspect `git status` and preserve unrelated workspace changes.
Run checks appropriate to the change and `git diff --check`; documentation-only
changes do not require application tests. Report what changed, which checks ran,
and any failures or limitations. Do not claim tests passed when they were skipped
or not run.
