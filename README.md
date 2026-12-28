# GateFlow GateKeeper

GateKeeper is a Java 21/Spring Boot microservices portfolio project for managing multi-tenant API routes and notifying a gateway when control-plane configuration changes.

## Attribution and licence status

This workspace originated from a GateKeeper codebase developed by **Coder Army**. The Phase 1 changes retain the original implementation and Apache Maven Wrapper copyright/licence headers; they add Pradeep's package namespace and project metadata only.

No repository-level `LICENSE`, `NOTICE`, `COPYING`, upstream URL, or source-file Coder Army copyright notice was supplied in this workspace. The Maven POMs also contain empty licence metadata. Therefore, the licence for the application source is **uncertain**. Before publishing, redistributing, relicensing, or presenting this project as fully original, confirm the upstream Coder Army licence and retain any required notices. This README does not grant a licence for the inherited source code.

## Architecture

```text
React dashboard (5173) -> Management (8081) -> MySQL (13306) + Flyway
                   |             audit + route versions
                   v
         Kafka configuration events -> Gateway (8080) -> allowlisted upstream (demo: 8090)
                                        |  |                     ^
                                        |  +-> Redis (6379)       |
                                        +-> Kafka request events -> Analytics (8082)
```

The management service authenticates users, stores organizations and routes in MySQL, records audit entries and version snapshots, and publishes Kafka notifications after commit. The gateway caches active route snapshots, checks tenant JWTs, forwards allowed methods to allowlisted upstreams, applies header rules and timeouts, and enforces optional Redis rate limits. It emits metadata-only request events to Kafka. Analytics persists valid, deduplicated events in MySQL and exposes tenant-scoped query APIs. Its Flyway history is separate from management's. MongoDB is not required.

## Services and ports

| Service                  |  Port | Responsibility                                                                                    | Main dependencies                |
| ------------------------ | ----: | ------------------------------------------------------------------------------------------------- | -------------------------------- |
| `api-management-service` |  8081 | Multi-tenant control plane, JWT login, organization/tenant-admin/route CRUD, versioning and audit | MySQL, Flyway, Kafka             |
| `smart-gateway-service`  |  8080 | Tenant-authorized forwarding, route cache, header rules, timeouts and rate limiting               | API Management API, Kafka, Redis |
| `analytics-service`      |  8082 | Persists gateway request metadata and serves tenant-scoped analytics                              | Kafka, MySQL, Flyway             |
| `frontend`               |  5173 | React dashboard, route management, playground and analytics                                       | Node.js for local development    |
| `demo-upstream`          |  8090 | Loopback-only GET, POST, delay and error simulation                                               | JDK 21                           |
| MySQL (Compose)          | 13306 | Management database `gatekeeper_management`                                                       | MySQL 8.4.7                      |
| Kafka (Compose)          |  9092 | `gateway-configuration-events` notification channel                                               | Apache Kafka 4.4.0               |
| Redis (Compose)          |  6379 | Atomic fixed-window route rate limits                                                             | Redis 8.2.1 Alpine               |

Compose runs MySQL, Kafka and Redis with health checks, a private bridge network, loopback-only published ports, and named persistent volumes. MySQL uses host port `13306` to avoid a common conflict with an existing local MySQL on `3306`. It does not start MongoDB because analytics explicitly excludes MongoDB auto-configuration. All three Spring services run on the host, bound to `127.0.0.1` by default.

## API surface

All routes below are implemented by `api-management-service` except the health endpoints. The login and static UI are public; role checks are enforced by Spring Security.

| Method                         | Path                                                        | Access            | Purpose                                                          |
| ------------------------------ | ----------------------------------------------------------- | ----------------- | ---------------------------------------------------------------- |
| `GET`                          | `/health`                                                   | Public            | Service health (`api-management-service` also checks `SELECT 1`) |
| `POST`                         | `/api/auth/login`                                           | Public            | Username/password login; returns HS256 JWT                       |
| `GET`                          | `/api/gateway/routes`                                       | `GATEWAY_SERVICE` | Active routes for active organizations                           |
| `POST`, `GET`                  | `/api/platform/organizations`                               | `PLATFORM_ADMIN`  | Create/list organizations                                        |
| `GET`, `PUT`, `DELETE`         | `/api/platform/organizations/{id}`                          | `PLATFORM_ADMIN`  | Read/update/soft-delete an organization                          |
| `PATCH`                        | `/api/platform/organizations/{id}/status`                   | `PLATFORM_ADMIN`  | Change organization status (except `DELETED`)                    |
| `POST`, `GET`, `PUT`, `DELETE` | `/api/platform/organizations/{organizationId}/tenant-admin` | `PLATFORM_ADMIN`  | Manage the organization’s one tenant administrator               |
| `GET`, `PUT`                   | `/api/tenant/organization`                                  | `TENANT_ADMIN`    | Read/update the caller’s organization name                       |
| `POST`, `GET`                  | `/api/tenant/routes`                                        | `TENANT_ADMIN`    | Create/list tenant routes                                        |
| `GET`, `PUT`, `DELETE`         | `/api/tenant/routes/{id}`                                   | `TENANT_ADMIN`    | Read/update/delete an owned route                                |
| `PATCH`                        | `/api/tenant/routes/{id}/status`                            | `TENANT_ADMIN`    | Activate/deactivate a route                                      |
| `GET`                          | `/api/tenant/route-versions/{routeId}`                      | `TENANT_ADMIN`    | Read saved route configuration snapshots                         |
| `GET`                          | `/api/tenant/audit-records`                                 | `TENANT_ADMIN`    | Read tenant audit records                                        |

The gateway also accepts configured tenant paths on port 8080. Analytics exposes `GET /health` publicly and `GET /api/analytics/overview` and `/api/analytics/recent` to `TENANT_ADMIN`. Both analytics queries derive the organization from the verified token, accept optional `from` and `to` ISO-8601 UTC timestamps and `routeId`, and support ranges of at most 90 days; recent results are limited to 100. See [OpenAPI](docs/openapi.yaml) and the [Postman collection](docs/Pradeep-GateKeeper.postman_collection.json).

## Prerequisites

- JDK **21** (all three POMs set `java.version` to 21; Spring Boot is 4.1.1).
- Apache Maven 3.9+ (Maven 3.9.12 is suitable when it runs with JDK 21).
- Node.js 22 and npm for the dashboard.
- Docker Desktop with Linux containers and the Docker Compose plugin. Start Docker Desktop and wait for its engine to be ready.
- Windows PowerShell 5.1 or PowerShell 7.
- Free local ports `5173`, `8080`, `8081`, `8082`, `8090`, `13306`, `9092`, and `6379`, or explicitly change the infrastructure ports in `.env`.

The checked-in `mvnw`/`mvnw.cmd` scripts have their Apache licence headers intact, but the required `.mvn/wrapper/maven-wrapper.properties` file is absent. Use an installed Maven for now, or restore a complete Maven Wrapper before relying on `mvnw`.

## Local setup

For the complete dashboard and demo, open PowerShell in the repository root and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start.ps1
```

This starts or reuses infrastructure and the three backend services, starts the local demo API, safely initializes its tenant and routes, and starts Vite at [http://127.0.0.1:5173](http://127.0.0.1:5173). Startup can take several minutes. The script creates `.env` only if missing and installs locked frontend dependencies when necessary. On repeat runs it retains existing demo data. The demo username is displayed by the initializer and saved in ignored `.gatekeeper-demo.json`; its generated password is the value of `GATEKEEPER_DEMO_TENANT_PASSWORD` in the ignored `.env`. The platform username is `platform-admin` and its local password is `GATEKEEPER_PLATFORM_PASSWORD` in the same file. Keep both files private.

The dashboard holds the access token in memory, so refreshing the browser signs you out. Platform admins manage organizations and tenant admins; tenant admins manage routes, view analytics and use the playground. The playground sends only to a configured tenant route. The demo route supports items, delay and error requests; its traffic button sends exactly five requests to the local demo upstream. To generate a bounded burst from PowerShell:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/generate-demo-traffic.ps1 -Count 8
```

To stop only the tracked application processes, preserving containers and volumes:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/stop-services.ps1
docker compose stop
```

The commands below provide the individual startup steps and backend checks when troubleshooting.

1. Install JDK 21, Maven, and Docker Desktop. Set `JAVA_HOME` to JDK 21 and put its `bin`, Maven, and Docker on `PATH`. Open PowerShell in the repository root. Check prerequisites and listening ports:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/check-environment.ps1
   ```

2. Start infrastructure and wait for the MySQL database, Kafka broker and Redis readiness checks:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/start-infrastructure.ps1
   ```

   On first use the script creates an ignored `.env` containing randomly generated development credentials. It never overwrites an existing `.env`. Review it locally before starting services; do not share or commit it. `.env.example` documents the keys. The Compose MySQL image creates the configured database and non-root user on first initialization only.

3. Build and start the services. This script imports `.env` into its process environment, runs Maven `package` with tests for each service, starts individual Java processes, and waits for health and management logins:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/start-services.ps1
   powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
   powershell -ExecutionPolicy Bypass -File scripts/check-health.ps1
   ```

4. The older static control plane remains available at `http://localhost:8081/`. Gateway health is `http://localhost:8080/health`, management health is `http://localhost:8081/health`, and analytics health is `http://localhost:8082/health`. Use `start.ps1` for the new React dashboard and demo initialization.

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts/stop-services.ps1
   docker compose stop
   ```

   Stop uses PID, start time and jar command line checks and leaves unrelated processes alone. Compose stop preserves its containers and named volumes. Logs and PID metadata live under ignored `.gatekeeper-run/`. If startup fails part-way, use the same stop script before retrying.

5. To rerun clean tests individually:

   ```powershell
   mvn -B -ntp -f api-management-service/pom.xml clean test
   mvn -B -ntp -f smart-gateway-service/pom.xml clean test
   mvn -B -ntp -f analytics-service/pom.xml clean test
   ```

## Local environment and authentication

The scripts load the root `.env` as process environment variables; merely creating `.env` does **not** make Spring Boot load it when launching Java manually. Use the scripts, or explicitly export the variables in the launching shell. Accepted entries use `GATEKEEPER_NAME=value`, without quotes, whitespace, or inline comments. Never commit `.env` or generated logs.

| Variables                                                                                                                                           | Purpose                                                                                                                                 |
| --------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| `GATEKEEPER_DB_HOST`, `GATEKEEPER_DB_PORT`, `GATEKEEPER_DB_NAME`, `GATEKEEPER_DB_USERNAME`, `GATEKEEPER_DB_PASSWORD`, `GATEKEEPER_DB_ROOT_PASSWORD` | Host JDBC connection and initial Compose MySQL setup. `DB_ROOT_PASSWORD` is only for MySQL initialization.                              |
| `GATEKEEPER_JWT_SECRET`                                                                                                                             | Shared HS256 signing/verification secret; use at least 32 random characters.                                                            |
| `GATEKEEPER_PLATFORM_PASSWORD`, `GATEKEEPER_GATEWAY_USERNAME`, `GATEKEEPER_GATEWAY_PASSWORD`                                                        | Local platform login and gateway service login.                                                                                         |
| `GATEKEEPER_LOCAL_BOOTSTRAP`                                                                                                                        | When `true`, replaces only the two original V3 demo password hashes with BCrypt hashes of the local credentials; default is `false`.    |
| `GATEKEEPER_KAFKA_PORT`, `GATEKEEPER_KAFKA_SERVERS`, `GATEKEEPER_CONFIGURATION_TOPIC`, `GATEKEEPER_CONFIGURATION_GROUP`                             | Broker port, host bootstrap address, existing topic, and consumer group. Keep port and bootstrap address consistent if changing either. |
| `GATEKEEPER_REDIS_HOST`, `GATEKEEPER_REDIS_PORT`                                                                                                    | Gateway Redis connection settings.                                                                                                      |
| `GATEKEEPER_UPSTREAM_ALLOWLIST`                                                                                                                     | Comma-separated literal IPv4:port destinations allowed for forwarding. New local `.env` files allow only `127.0.0.1:8090` for the demo. |
| `GATEKEEPER_ANALYTICS_TOPIC`, `GATEKEEPER_ANALYTICS_PERSIST_GROUP`                                                                                  | Request event topic and persistent analytics consumer group; a distinct group can replay events retained by Kafka.                      |
| `GATEKEEPER_DEMO_TENANT_PASSWORD`                                                                                                                   | Locally generated demo tenant password, kept in ignored `.env`.                                                                         |
| `VITE_MANAGEMENT_BASE`, `VITE_GATEWAY_BASE`, `VITE_ANALYTICS_BASE`                                                                                  | Optional browser API prefixes; defaults use same-origin `/management`, `/gateway`, `/analytics` through Vite or Nginx.                  |
| `GATEKEEPER_DEMO_PORT`                                                                                                                              | Demo upstream port; update the allowlist and route target to match if changed.                                                          |
| `GATEKEEPER_MANAGEMENT_URL`, `GATEKEEPER_BIND_ADDRESS`                                                                                              | Gateway-to-management URL and service bind address.                                                                                     |
| `GATEKEEPER_MONGODB_URI`                                                                                                                            | Reserved for future analytics. MongoDB is currently disabled; the URI does not enable it.                                               |

Flyway migrations `V1`–`V3` remain unchanged. On a fresh local database, the explicitly enabled bootstrap replaces V3's known seeded demo hashes for `platform-admin` and `gateway-service` with the generated passwords. Sign in as `platform-admin` using the value of `GATEKEEPER_PLATFORM_PASSWORD` in your local `.env`. The gateway uses `GATEKEEPER_GATEWAY_PASSWORD`. The code leaves already changed hashes untouched; for an existing database set `.env` to the existing passwords. Changing `.env` alone does not rotate MySQL credentials or previously initialized application passwords. Back up `.env` securely: deleting it while keeping volumes generates mismatched credentials. Do not use local defaults or bootstrap mode in production.

## Security and messaging behaviour

- The management service issues and validates HMAC-SHA256 JWTs using the same externally supplied secret.
- Roles are `PLATFORM_ADMIN`, `TENANT_ADMIN`, and `GATEWAY_SERVICE`. Tenant requests require an `organizationId` JWT claim and an active organization.
- Route writes create a configuration-version record and an audit record in the same database transaction. A `@TransactionalEventListener(AFTER_COMMIT)` then sends an asynchronous Kafka notification keyed by organization and route.
- A gateway receiving a configuration notification fetches a fresh active route snapshot over authenticated REST. Notifications are shared by the configured consumer group; each instance also reconciles its cache after 15 seconds on the next request.
- The gateway verifies the management JWT's signature, issuer, expiry and `TENANT_ADMIN` role, then matches the organization claim to the route. Its route cache refreshes on configuration events and on requests after 15 seconds; if the refresh fails, stale configuration is not used. A changed user password or disabled user does not revoke an already-issued JWT; wait for its expiry or rotate the signing key if needed.
- Upstream destinations must be explicit literal IPv4 addresses and ports in `GATEKEEPER_UPSTREAM_ALLOWLIST`. No DNS names, redirects, encoded paths or arbitrary destinations are followed. Give each entry only to a trusted upstream; adding a sensitive internal address explicitly authorizes access to it. Request/response bodies are limited to 1 MiB. Authorization, cookies, hop-by-hop headers and spoofable forwarding headers are stripped, and header rules cannot reintroduce them. Logs contain request ID, tenant/route identifiers, method, status and duration, never headers, query strings or bodies.
- A route's optional `requestsPerMinute` uses an atomic Redis fixed window shared across requests for that route and tenant. Redis failure returns 503 for rate-limited routes. Other gateway errors include 400 invalid path, 404 unknown/inactive/foreign route, 405 unsupported method, 429 limit, 502 invalid/unavailable upstream and 504 timeout.
- For matched routes, gateway request events contain request ID, organization ID, route ID, method, status, duration and timestamp only. Requests rejected before route selection, including authentication failures, do not emit these route events. Kafka publishing is asynchronous; delivery is not guaranteed across broker failures. Analytics stores valid events idempotently by request ID; its API only returns events for the caller's token organization.

## Demo and verification

1. Start infrastructure, the three services and `scripts/start-demo.ps1` as above. Existing `.env` files are never automatically rewritten: ensure `GATEKEEPER_UPSTREAM_ALLOWLIST=127.0.0.1:8090` is present before starting the gateway.
2. Use the management UI or [Postman collection](docs/Pradeep-GateKeeper.postman_collection.json) to create an organization, activate it, create a tenant admin, log in as that tenant and create an active route with path `/<slug>/demo/**`, target `http://127.0.0.1:8090`, and target path prefix `/`.
3. Send a tenant bearer token to `GET http://localhost:8080/<slug>/demo/items` or `POST` to the same path. The demo also offers `GET /delay?ms=3000` and `GET /error` through the configured route. Configure a shorter response timeout to observe 504 and set `requestsPerMinute` to observe 429.
4. For an automated end-to-end check, run `powershell -ExecutionPolicy Bypass -File scripts/verify-gateway.ps1`. It creates uniquely named temporary organizations, administrators and a route, exercises JWT roles, tenant isolation, Kafka refresh, analytics events, GET/POST, header rules, timeout, rate limiting and route deactivation, then deletes its route/admins and soft-deletes its organizations. Audit/history rows remain by design; existing data is not removed.

## Existing static frontend audit

The management service serves `src/main/resources/static/index.html`, `styles.css`, and `app.js` at port 8081. It is a vanilla JavaScript control-plane UI with a login page, role-based platform/tenant navigation, organization and tenant-admin management, tenant route management, route version history, and audit views. `app.js` calls `/api/auth/login`, `/api/platform/organizations/**`, and `/api/tenant/**`; it stores the bearer token in browser `sessionStorage` and uses same-origin `fetch`. Reusable pieces include the navigation, dialogs, form controls, status badges, tables, route-policy editor, toast messages, and HTML escaping helpers.

Its role-based visibility is presentation only; server authorization remains decisive. This older UI is separate from the new React dashboard and does not provide analytics dashboards. Session storage exposes its token to scripts running in the page; a production security review is still needed.

## Troubleshooting

- `Docker CLI not found` or daemon unavailable: install/start Docker Desktop and enable Linux containers. Run `docker version` and `docker compose version`.
- Port in use: check `Get-NetTCPConnection -State Listen` and identify the owner. Do not stop another application without checking. Change the relevant `.env` port and matching connection address if needed; service ports are currently fixed in application properties.
- MySQL login fails after changing `.env`: the image applies its initialization settings only on an empty data volume. Restore the original credentials or deliberately change them inside MySQL; do not delete the volume to troubleshoot.
- Gateway fails startup: check management health and the gateway credentials, then inspect `.gatekeeper-run/smart-gateway-service.*.log`; startup fetches routes immediately.
- If the stop script cannot inspect a PID through CIM, it leaves that process untouched; run it in a PowerShell session permitted to inspect your own processes.
- Flyway validation failure: inspect management logs and the existing `flyway_schema_history`; do not edit already applied migrations or drop the database.
- Kafka connectivity: `docker compose ps` and `docker compose logs kafka`; verify the host address and exposed port. Kafka is configured with separate host and container listeners.
- Run `scripts/check-health.ps1` for HTTP health. Management reports HTTP 200 even when its `dbStatus` is `DOWN`; the script explicitly checks that field.
- Dashboard does not load: check port 5173, Node 22 and `.gatekeeper-run/frontend.*.log`; run `npm ci` inside `frontend` if dependencies are missing. The development proxy requires the backend services to be reachable on their documented loopback ports.
- Analytics is empty: send a request through an active tenant route, allow Kafka consumption time, and check the selected date/route filters and analytics logs. Requests rejected before route selection are not counted. Analytics Flyway uses `analytics_schema_history` in the existing database; do not delete or alter management's migration history.
- A demo route returns 502: ensure the demo upstream is running and its literal address is in `GATEKEEPER_UPSTREAM_ALLOWLIST`. A 429 on the limited route and a 504 on the timeout route are expected demonstrations.

## Frontend verification and container deployment

```powershell
Push-Location frontend
npm ci
npm run lint
npm run typecheck
npm run build
Pop-Location
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-ui-tests.ps1
```

The browser suite requires the local stack and initialized demo, plus Chrome or Edge; the script reads local credentials without printing them. Tests create and delete a uniquely named organization and route; management audit records remain. The original static frontend is untouched. The React dashboard uses Vite, TypeScript, Tailwind, Radix/shadcn-style components, React Router, TanStack Query, Axios, Lucide and Recharts.

For a separate containerized installation, multi-stage Dockerfiles and `compose.production.yaml` provide a single Nginx entry point at `127.0.0.1:8088` with same-origin reverse proxies and a private backend network. It uses a **different Compose project and different named volumes** from the local infrastructure, so it does not automatically contain your local demo or data. Supply strong, distinct values for every required secret in a private environment file and an explicit `GATEKEEPER_PRODUCTION_UPSTREAM_ALLOWLIST` of trusted literal IPv4:port targets. On first initialization the management container enables the existing bootstrap logic; subsequent changes to environment passwords do not rotate initialized credentials. Demo loopback targets do not point to the host from inside the gateway container.

```powershell
docker compose -f compose.production.yaml config --quiet
docker compose -f compose.production.yaml build
docker compose -f compose.production.yaml up -d
docker compose -f compose.production.yaml ps
docker compose -f compose.production.yaml stop
```

This configuration is a deployment starting point, not a completed production security review. It binds only to loopback, does not configure public TLS, uses a single Kafka broker and permits local bootstrap. Before any public exposure, configure TLS at a trusted reverse proxy, managed secrets, backups, monitoring, broker security, restricted network access and a reviewed account lifecycle. Never commit `.env`, publish its values, or remove volumes as a troubleshooting step.

For HTTPS on a Linux host, first obtain a certificate for a domain you control and install a separately managed Nginx reverse proxy on that host. Keep the Compose frontend bound to loopback; configure the host proxy with your actual domain and certificate paths, for example:

```nginx
server {
    listen 443 ssl;
    server_name gatekeeper.example.com;
    ssl_certificate /etc/ssl/gatekeeper/fullchain.pem;
    ssl_certificate_key /etc/ssl/gatekeeper/privkey.pem;
    location / {
        proxy_pass http://127.0.0.1:8088;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
    }
}
```

Protect the private key, arrange certificate renewal, configure firewall access and HTTP-to-HTTPS redirection as appropriate, then run `sudo nginx -t` and `sudo systemctl reload nginx` on that host. This example does not provision a domain or certificate, and the deployment still requires the security review described above.

## Current gaps

- Gateway idempotency is stored as configuration but is not enforced. Its 15-second cache reconciliation bounds missed-notification staleness only while management is reachable; the shared Kafka consumer group delivers a notification to one gateway instance, so other replicas rely on reconciliation.
- Analytics is eventually consistent and includes only events that reach Kafka; there is no retention policy, pagination for recent events, or production-scale aggregation. There is no MongoDB integration.
- There is no multi-service build parent/aggregator POM.
- Automated unit and context tests cover core forwarding and H2-backed management; `scripts/verify-gateway.ps1` exercises real MySQL, Kafka, Redis and route synchronization when the stack is running.
- Kafka publishing has no outbox, retry, dead-letter strategy, delivery confirmation handling, or observability. Console logging is used in several failure/demo paths.
- Production hardening is still needed: stronger identity/revocation design, distributed configuration consistency, secrets management, TLS, monitoring, load controls, pagination, and audit failure records. The literal-IP allowlist is deliberately restrictive; it is not service discovery.

## Phase 1 branding changes

- Java namespace: `in.coderarmy.gatekeeper` → `in.pradeep.gatekeeper`.
- Maven group ID: `in.coderarmy.gatekeeper` → `in.pradeep.gatekeeper`.
- Maven names/descriptions and `info.app.*` values now identify the project as Pradeep GateKeeper.
- Business rules, schema, endpoint paths, Kafka topic defaults, static UI behaviour, and existing Apache licence notices are unchanged.
