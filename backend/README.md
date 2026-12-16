# Apteka-Bazy-Danych

## MariaDB migrations

Configure the datasource and start the application to run Flyway. V01–V05 are
the migrations from `main`. On an existing `main` database at V05, Flyway
applies V06 for order and prescription rules and V07 for reports and routines.
Fresh databases apply all seven migrations. Development databases initialized
with the earlier consolidated branch migrations need a fresh schema because
their Flyway history has different checksums.

The Docker Compose MariaDB service persists its database in the `mariadb_data`
volume. Restarting its container does not create an empty database.

Backend services and controllers implement the new schema (for example,
`Lek` is now `Produkt`).

### Reporting views and order procedures

Flyway applies [`V07__widoki_funkcje_procedury.sql`](src/main/resources/db/migration/V07__widoki_funkcje_procedury.sql)
after V06. It installs the reporting views, order procedures, and archive
tables. Customer ranking and category sales count paid, non-cancelled orders.
The catalog, above-average prices, and unordered
products reports use active products. Order summaries include pickups without
an address and return `adres_dostawy` as null for those orders.

The SQL function `fn_laczne_wydatki_klienta(id_klienta)` sums the customer's
paid, non-cancelled order totals and returns `0.00` if none qualify.

`sp_zloz_zamowienie` creates a courier order, one item, and a pending payment
in a single transaction and returns the new order ID after commit. V03
validates the prescription, sets the price snapshot, and updates stock and
totals. `sp_archiwizuj_zamowienia` copies old order headers and item snapshots
before deleting the live headers in the same transaction. V03 restores active
reservations and the foreign keys remove live items and payments and clear
prescription links.

In a disposable development database, `CALL sp_wyczysc_baze()` clears live
order, customer, and catalog data, including all product and prescription
version history. The reset rolls back every deletion if a statement fails.
The procedure definer needs `DELETE HISTORY` on both versioned tables.

## OpenAPI contracts

The resource, report, and authentication specifications in `api/` are generated independently. Run
`./mvnw generate-sources` to generate Spring interfaces and DTOs. Maven uses one
execution per specification and resource tags to generate separate interfaces
in `target/generated-sources/openapi`. The first execution cleans that directory;
subsequent executions preserve previously generated files.

With the backend running on its default port 8080, open
[Swagger UI](http://localhost:8080/api/v1/swagger-ui.html) or
[OpenAPI JSON](http://localhost:8080/api/v1/v3/api-docs).
Docker Compose exposes the backend on port 8081 and Adminer on port 8080.
For Compose, open [Swagger UI on port 8081](http://localhost:8081/api/v1/swagger-ui.html)
or [OpenAPI JSON on port 8081](http://localhost:8081/api/v1/v3/api-docs).
Both documentation endpoints are public.
The springdoc starter supplies matching Swagger libraries, including annotations;
do not override them with an older `swagger-annotations` dependency.

The version 2.0.0 contracts use `/api/v1`, database field names, `/produkty`
instead of `/leki`, and `/zamowienia/{id_zamowienia}/pozycje` for order items.
CRUD collections support GET/POST and individual resources support GET/PUT/DELETE.
PUT replaces all writable fields. Required fields must be supplied; nullable
fields are cleared when omitted or null. Omitting `zapisane`, product `aktywny`,
`data_wystawienia`, or a password on PUT preserves the stored value, as does
passing null for those fields.
Order CRUD requests and responses contain header fields only. `POST /zamowienia` creates an empty
order with total zero; add and fetch items through the nested item endpoints.
Each request is a separate transaction, so a failed item request leaves its order
intact. PUT changes header fields while preserving item IDs and price snapshots. Payments
and customer addresses have separate resources. Passwords are write-only.

An order defaults to `KURIER` and requires an address belonging to the customer.
`PACZKOMAT` requires a nonblank `punkt_odbioru`. `ODBIOR_OSOBISTY` can omit
both fields. Any supplied address must belong to the customer. Address
`zapisane` and product `aktywny` default to true and can be set independently
of listing and deletion. Products also expose `zdjecia_url`,
`skladniki_aktywne`, `dawkowanie`, and `opis`.

Prescription codes are four-digit strings such as `"0123"`. Prescriptions can
link to a same-client order through `id_zamowienia`, separately from the
prescription used to validate an order item. `data_wystawienia` is a calendar
date that defaults to the current database date on create. Staff manage
`powod_odrzucenia`.

These are breaking contract changes. Frontend clients need adaptation to the new API.

## Backend behavior and tests

Resource controller endpoints handle invalid arguments (400), integrity conflicts
(409), and other database failures (500) with local try/catch blocks. Database
errors are logged without exposing their details in responses. Missing records and
references return 404 through controller-local handling of NoSuchElementException. Spring handles request validation and malformed JSON.
DELETE usually returns 204 for an absent target. Client address, prescription, and
order deletes return 404 when the requested record is missing or belongs to
another client. Item DELETE requires an accessible parent order and treats an
absent item under that order as already deleted.

Each resource has a JDBC service with only its API operations: create, get, list,
update, and delete. Controllers pass a server-derived actor to services that
scope data by client. These services apply ownership predicates and use targeted
authorization locks for status-sensitive writes. Controllers own HTTP responses.
V03 database triggers enforce address and prescription relationships and maintain
price snapshots, stock, and totals for order and item mutations.
Updates replace the full writable object; nullable fields may be cleared.
Null or omitted passwords preserve the existing hash. Account passwords are hashed with BCrypt and never included in responses.
MariaDB sessions and API timestamp conversions use UTC.

Creating an order header does not reserve stock. Adding items reserves stock for
active orders and calculates totals using catalog price snapshots. Cancellation
releases stock while retaining items and totals; reactivation reserves it again.
Header status changes through either the service or direct SQL follow these rules.
Only transitions across ANULOWANE affect reservations. Deletion uses a single
header DELETE. The order BEFORE DELETE trigger restores active-order stock.
Foreign keys remove items and payments and clear linked prescriptions' order IDs.
Cancelled orders release no stock.
Stock-restoration overflow rolls back the entire deletion.
Prescription-required items accept customer-owned NOWA or ZWERYFIKOWANA
prescriptions. Reactivation revalidates these rules; ordinary header edits and
cancellation can retain fulfilled or rejected prescriptions. Changing the customer
checks ownership of linked and item-level prescriptions. Entering `ANULOWANE`
updates the related payment atomically with the stock adjustment. `OCZEKUJACA`
becomes `ANULOWANA`, and `OPLACONA` becomes `ZWROCONA`. Repeat cancellations
and reactivation leave the payment as recorded.
Triggers lock referenced rows rather than the entire product catalog. Header and
item operations can acquire row locks in different orders; deadlocks are surfaced
through existing database error handling, without automatic retries.
These payment transitions record the status in MariaDB.

Run `./mvnw test` for service/controller tests. MariaDB integration tests run in an
isolated Testcontainers database using Flyway; they are skipped if Docker is unavailable.

Service methods use typed filter arguments and BeanPropertyRowMapper DTO mapping,
with inline row mapping for order and payment timestamps to preserve UTC.
Only order-item methods take an `idZamowienia` parent identifier. INSERT and UPDATE
statements list their columns explicitly; creation defaults are supplied by each
service. Validation operates directly on DTOs; maps are used only for SQL parameters.

## Authentication sessions

The backend provides cookie-based email login for `KLIENT` and `PRACOWNIK`.
Resource endpoints enforce role and client ownership checks.
Staff roles are `FARMACEUTA`, `KIEROWNIK`, and `ADMIN`; customers have a null role
in API responses and receive the internal `KLIENT` authority. Inactive employees
cannot sign in. Client registration through `POST /api/v1/klienci` remains public,
but requires CSRF protection. Only admins manage employee accounts.

The credentials, session, and cookie have different jobs:

| Data | Stored in | Purpose |
| --- | --- | --- |
| BCrypt password hash | Database | Verify the password during login. |
| Authenticated session | Backend memory | Retain the account reference and granted role without credentials. |
| `JSESSIONID` cookie | Browser | Send the opaque session ID with subsequent requests. |

All authentication routes are under `/api/v1`:

1. `GET /auth/csrf` returns `{ "token": "...", "headerName": "X-CSRF-TOKEN" }`
   and establishes an anonymous session if needed. Retain its session cookie.
2. `POST /auth/login` with that token in `X-CSRF-TOKEN` and JSON such as
   `{ "typ_konta": "KLIENT", "identyfikator": "you@example.com", "haslo": "your-password" }`.
   Use `PRACOWNIK` and the employee email for staff. Passwords are checked against
   existing BCrypt hashes and may use up to 72 UTF-8 bytes. Successful login
   rotates the session ID and returns `id`, `typ_konta`, `identyfikator`, `imie`,
   `nazwisko`, and `rola`, without credentials. Fetch a new CSRF token after login.
3. `GET /auth/me` returns current account data. A missing or expired authenticated
   session returns 401. Before every protected request, the backend reloads the
   account and refreshes authorities. Deleted accounts and inactive employees
   invalidate their session; role changes take effect without another login.
4. `POST /auth/logout` with the current CSRF token invalidates the session and
   expires its cookie, returning 204. It also accepts an anonymous session with a
   valid token. Fetch a new token before another login or logout.

Malformed login requests return 400. Unknown accounts, incorrect passwords, and
inactive employees all return the same empty 401 response. A failed login preserves
any existing authenticated session. Missing or invalid CSRF tokens return 403,
including when a session has expired; fetch a new token
to start again. Send the token in `X-CSRF-TOKEN`; query or form parameters cannot
replace this header. Database failures during login or account refresh return an
empty 500 response without invalidating an existing authenticated session.
Every POST, PUT, and DELETE requires CSRF, including registration. An unauthenticated
protected request returns 401 when CSRF validation succeeds; authenticated role or
field restrictions return 403. Foreign client records return 404.

The browser stores an opaque `JSESSIONID` cookie: HttpOnly, SameSite=Lax,
host-only, path `/api/v1`, with no persistent expiry. Session IDs are never
accepted through URLs. Server-side sessions are in application memory, expire
after 30 idle minutes, and are lost on restart. Multiple backend instances need
sticky routing; this implementation does not provide shared session storage.
There is no remember-me support or automatic revocation on password changes.

For browser requests, use `fetch(url, { credentials: 'include', ... })` or Axios
`withCredentials: true`. Attach the current session's token as the `X-CSRF-TOKEN`
header for each POST, PUT, and DELETE. To register a client, get an anonymous
session and token from `GET /auth/csrf`, then send `POST /klienci` with that
cookie and header. Registration returns 201. Use `POST /auth/login` to establish
an authenticated session. For a `KLIENT` session, `GET /auth/me` returns the client
ID in `id`.

Configuration:

- `SESSION_TIMEOUT` sets the idle timeout (default `30m`).
- `SESSION_COOKIE_SECURE=true` is required for HTTPS deployment. Its local default
  is `false` so cookies work over HTTP. Use HTTPS for the public application.
- `CORS_ALLOWED_ORIGINS` is a comma-separated list of explicit browser origins,
  defaulting to `http://localhost:5173`. Credentialed CORS is enabled for this list;
  do not use a wildcard. SameSite=Lax supports the existing local setup and
  same-site deployments; hosting the frontend on an unrelated site requires a
  separate cookie policy change.

On a disposable database initialized by Flyway, the seed password is
`haslo123`. For example, sign in as `PRACOWNIK` with
`t.zarzadca@apteka.pl` or as `KLIENT` with `j.kowalski@example.com`.

### Client checkout and demo payments

After creating a `NOWE` order and its items, a client can register one payment
with `POST /platnosci`. Send `id_zamowienia` and `metoda_platnosci` with the
session and CSRF token. The server verifies ownership and creates an
`OCZEKUJACA` payment with an empty payment date.

To enable the local demo, start the backend with `SPRING_PROFILES_ACTIVE=dev`
and `APP_PAYMENT_SIMULATION_ENABLED=true`. Start the frontend with
`VITE_PAYMENT_SIMULATION_ENABLED=true`. For Spring Boot running directly with
the default Vite proxy, set `SERVER_PORT=8081`. The frontend fetches a CSRF
token before each API write. The client can then call
`POST /platnosci/{id_platnosci}/symuluj-oplacenie` to confirm an eligible
test payment. The server records the UTC payment time and commits
`OPLACONA` and `OPLACONE` together. The simulator is disabled by default.

Run `./mvnw -Dtest=AuthSessionTest,AuthSecurityTest,RbacRoutesTest,RbacOwnershipTest,ApiContextTest,SpringdocTest test`
for sessions, cookies, CSRF, CORS, role permissions, ownership, and registration.
`AuthSessionTest` and `RbacOwnershipTest` need Docker; security configuration,
database-error responses, the HTTP role matrix, and Swagger checks also run
without it.

## Access permissions

| Resource | Anonymous | Client | FARMACEUTA | KIEROWNIK | ADMIN |
| --- | --- | --- | --- | --- | --- |
| Products and categories | Read | Read | Read | CRUD | CRUD |
| Suppliers | Denied | Denied | Read | CRUD | CRUD |
| Client accounts | Register | Own profile | Manage clients* | Manage clients* | CRUD |
| Addresses | Denied | Own CRUD | CRUD | CRUD | CRUD |
| Prescriptions | Denied | Own, restricted | CRUD | CRUD | CRUD |
| Orders and items | Denied | Own, restricted | CRUD | CRUD | CRUD |
| Payments | Denied | Read own, create pending, confirm in demo | CRUD | CRUD | CRUD |
| Employee accounts | Denied | Denied | Denied | Denied | CRUD |
| Customer ranking, category sales, above-average prices, unordered products | Denied | Denied | Denied | Read | Read |
| Catalog, prescription orders, order summaries | Denied | Denied | Read | Read | Read |
| Order value and single-item placement | Denied | Own orders | Read and place | Read and place | Read and place |
| Order archiving | Denied | Denied | Denied | Denied | Run |

*Only the client or an admin can change a client's password. Other staff may edit
client details with `haslo` omitted or null. Password changes retain existing sessions.

Client collections are always scoped to the logged-in client, even without a filter;
`GET /klienci` returns only that profile. Supplying another client ID as an owner
filter or writable owner field returns 403. Individual foreign records return 404.
Clients can create `NOWE` orders and edit/delete orders and items only while `NOWE`.
Cancellation changes `NOWE` to `ANULOWANE` and preserves the order's client,
address, delivery method, and pickup point. Staff manage payment and fulfillment.
Clients submit prescriptions as `NOWA` and edit/delete them only while `NOWA`;
staff control verification. Existing foreign-key constraints may prevent deletion.

Ownership predicates protect reads and writes. Client order/item writes lock the
specific parent order, and prescription changes lock the prescription, inside the
mutation transaction before checking ownership/status. This prevents a concurrent
staff change from bypassing the rules. Staff retain the existing trigger lock flow;
deadlocks remain possible and are surfaced without automatic retries.

Swagger UI and OpenAPI JSON remain public; other unlisted application routes are denied.
The OpenAPI contracts document cookie authentication and required CSRF headers.
The generated controller interfaces omit explicit header arguments because the
security filter validates those headers.

Provision an active `ADMIN` during trusted local database setup with an
`email` and a BCrypt password hash. Once signed in, administrators can create
another employee through the API using `email`, `haslo`, `imie`, `nazwisko`,
`rola`, and `aktywny`.

## Reports and order actions

The report routes return JSON arrays. Prepend `/api/v1` to each path.

| GET path | Access |
| --- | --- |
| `/raporty/ranking-klientow` | `KIEROWNIK`, `ADMIN` |
| `/raporty/sprzedaz-wg-kategorii` | `KIEROWNIK`, `ADMIN` |
| `/raporty/produkty-drozsze-od-sredniej` | `KIEROWNIK`, `ADMIN` |
| `/raporty/niezamawiane-produkty` | `KIEROWNIK`, `ADMIN` |
| `/raporty/katalog-produktow` | Staff |
| `/raporty/zamowienia-rx` | Staff |
| `/raporty/podsumowanie-zamowien` | Staff |

Use `GET /api/v1/zamowienia/{id_zamowienia}/wartosc` to calculate the value
from the saved item prices. The response has `id_zamowienia` and `wartosc`.
Empty orders return zero. Clients can read only their own orders.

`POST /api/v1/zamowienia/zloz` places a courier order with one item and an
`OCZEKUJACA` payment. A client submits their own `id_klienta`. Staff can
submit any customer's ID. Use the same session cookie and `X-CSRF-TOKEN`.
The response is `201 Created` with `id_zamowienia` and a `Location` header
for the order. Include `id_recepty` when the product requires a prescription.

```json
{
  "id_klienta": 1,
  "id_adresu": 1,
  "id_produktu": 1,
  "ilosc": 2,
  "metoda_platnosci": "KARTA"
}
```

`POST /api/v1/zamowienia/archiwizuj` requires an `ADMIN` session and
`X-CSRF-TOKEN`. It archives live orders in any status whose creation timestamp
is earlier than midnight UTC on `data_graniczna`, then returns `204 No Content`.
Order headers and items are copied to the archive. Live payments are removed
with their orders.

```json
{"data_graniczna": "2025-01-01"}
```
