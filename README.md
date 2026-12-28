# Pradeep GateKeeper

Pradeep GateKeeper is a Java 21/Spring Boot microservices portfolio project for managing multi-tenant API routes and notifying a gateway when control-plane configuration changes.

## Attribution and licence status

This workspace originated from a GateKeeper codebase developed by **Coder Army**. The Phase 1 changes retain the original implementation and Apache Maven Wrapper copyright/licence headers; they add Pradeep's package namespace and project metadata only.

No repository-level `LICENSE`, `NOTICE`, `COPYING`, upstream URL, or source-file Coder Army copyright notice was supplied in this workspace. The Maven POMs also contain empty licence metadata. Therefore, the licence for the application source is **uncertain**. Before publishing, redistributing, relicensing, or presenting this project as fully original, confirm the upstream Coder Army licence and retain any required notices. This README does not grant a licence for the inherited source code.

## Architecture

```text
Control-plane UI (static files, port 8081)
                 |
                 v
API Management Service (port 8081) ----> MySQL 8 + Flyway
                 |                                  |
                 | JWT / route configuration         | audit + version history
                 v                                  v
             Kafka topic: gateway-configuration-events
                 |
                 v
Smart Gateway Service (port 8080) ---- REST with gateway-service JWT ----+
                 |                                                         |
                 +--------------------> Redis (declared dependency)       |
                                                                           |
Analytics Service (port 8082) - planned MongoDB/Kafka consumer, currently only /health
```

The management service is the control plane. It authenticates platform, tenant, and gateway-service users, stores organization/route state in MySQL, records audit entries and route-version snapshots, then publishes a Kafka event after the database transaction commits. The smart gateway consumes the event and re-fetches active routes from the management API. At present it only logs the fetched routes; it does not proxy client traffic. The analytics service is an early scaffold: MongoDB auto-configuration is explicitly excluded and no analytics consumer or persistence model exists.

## Services and ports

| Service | Port | Responsibility | Main dependencies |
| --- | ---: | --- | --- |
| `api-management-service` | 8081 | Multi-tenant control plane, JWT login, organization/tenant-admin/route CRUD, versioning and audit | MySQL, Flyway, Kafka |
| `smart-gateway-service` | 8080 | Fetches active route configuration at startup and after Kafka notifications | API Management API, Kafka, Redis dependency |
| `analytics-service` | 8082 | Health endpoint only; intended for access-event analytics | MongoDB and Kafka dependencies, not wired yet |
| Kafka (Compose) | 9092 | `gateway-configuration-events` notification channel | Apache Kafka 4.4.0 |
| Redis (Compose) | 6379 | Declared for the gateway, but not used by current code | Redis 8 Alpine |

`compose.yaml` starts only Redis and Kafka. MySQL is required by the management service but is not provided by Compose.

## API surface

All routes below are implemented by `api-management-service` except the health endpoints. The login and static UI are public; role checks are enforced by Spring Security.

| Method | Path | Access | Purpose |
| --- | --- | --- | --- |
| `GET` | `/health` | Public | Service health (`api-management-service` also checks `SELECT 1`) |
| `POST` | `/api/auth/login` | Public | Username/password login; returns HS256 JWT |
| `GET` | `/api/gateway/routes` | `GATEWAY_SERVICE` | Active routes for active organizations |
| `POST`, `GET` | `/api/platform/organizations` | `PLATFORM_ADMIN` | Create/list organizations |
| `GET`, `PUT`, `DELETE` | `/api/platform/organizations/{id}` | `PLATFORM_ADMIN` | Read/update/soft-delete an organization |
| `PATCH` | `/api/platform/organizations/{id}/status` | `PLATFORM_ADMIN` | Change organization status (except `DELETED`) |
| `POST`, `GET`, `PUT`, `DELETE` | `/api/platform/organizations/{organizationId}/tenant-admin` | `PLATFORM_ADMIN` | Manage the organization’s one tenant administrator |
| `GET`, `PUT` | `/api/tenant/organization` | `TENANT_ADMIN` | Read/update the caller’s organization name |
| `POST`, `GET` | `/api/tenant/routes` | `TENANT_ADMIN` | Create/list tenant routes |
| `GET`, `PUT`, `DELETE` | `/api/tenant/routes/{id}` | `TENANT_ADMIN` | Read/update/delete an owned route |
| `PATCH` | `/api/tenant/routes/{id}/status` | `TENANT_ADMIN` | Activate/deactivate a route |
| `GET` | `/api/tenant/route-versions/{routeId}` | `TENANT_ADMIN` | Read saved route configuration snapshots |
| `GET` | `/api/tenant/audit-records` | `TENANT_ADMIN` | Read tenant audit records |

`smart-gateway-service` and `analytics-service` each currently expose only `GET /health`.

## Prerequisites

- JDK **21** (all three POMs set `java.version` to 21; Spring Boot is 4.1.1).
- Apache Maven 3.9+ (Maven 3.9.12 is suitable when it runs with JDK 21).
- Docker Desktop with Compose, for Redis and Kafka.
- MySQL 8+ running locally or reachable from the management service.

The checked-in `mvnw`/`mvnw.cmd` scripts have their Apache licence headers intact, but the required `.mvn/wrapper/maven-wrapper.properties` file is absent. Use an installed Maven for now, or restore a complete Maven Wrapper before relying on `mvnw`.

## Local setup

1. Install JDK 21 and set `JAVA_HOME` to it. Confirm with `java -version` and `mvn -version`; both should report Java 21 for Maven builds.
2. Start the available infrastructure:

   ```powershell
   docker compose up -d
   ```

3. Create a local MySQL database. The committed development configuration expects `root` / `123456`; change these outside source control for any non-demo environment.

   ```sql
   CREATE DATABASE gatekeeper_management;
   ```

   The management service runs Flyway migrations `V1`–`V3` automatically and seeds the roles plus `platform-admin` and `gateway-service` accounts. The gateway's default credentials are configured through `GATEKEEPER_GATEWAY_USERNAME` / `GATEKEEPER_GATEWAY_PASSWORD` (default password: `gateway123`).

4. Optionally set runtime configuration before starting services:

   ```powershell
   $env:GATEKEEPER_KAFKA_SERVERS = 'localhost:9092'
   $env:GATEKEEPER_MANAGEMENT_URL = 'http://localhost:8081'
   $env:GATEKEEPER_GATEWAY_USERNAME = 'gateway-service'
   $env:GATEKEEPER_GATEWAY_PASSWORD = 'gateway123'
   $env:GATEKEEPER_CONFIGURATION_TOPIC = 'gateway-configuration-events'
   ```

5. Run services in this order, using separate terminals:

   ```powershell
   mvn -f api-management-service/pom.xml spring-boot:run
   mvn -f smart-gateway-service/pom.xml spring-boot:run
   mvn -f analytics-service/pom.xml spring-boot:run
   ```

6. Compile/test individual services:

   ```powershell
   mvn -f api-management-service/pom.xml test
   mvn -f smart-gateway-service/pom.xml test
   mvn -f analytics-service/pom.xml test
   ```

## Security and messaging behaviour

- The management service issues and validates HMAC-SHA256 JWTs. Its configured signing secret is a demo value and must be externalized/rotated before deployment.
- Roles are `PLATFORM_ADMIN`, `TENANT_ADMIN`, and `GATEWAY_SERVICE`. Tenant requests require an `organizationId` JWT claim and an active organization.
- Route writes create a configuration-version record and an audit record in the same database transaction. A `@TransactionalEventListener(AFTER_COMMIT)` then sends an asynchronous Kafka notification keyed by organization and route.
- The gateway consumes every notification in the configured consumer group and fetches all active routes over authenticated REST. It currently does not deserialize or act on the event payload beyond logging it.

## Current gaps (intentionally not implemented in Phase 1)

- No actual HTTP reverse proxy/data plane exists in the smart gateway. Route matching, target forwarding, header-rule application, timeout enforcement, rate limiting, idempotency, and Redis caching are not implemented.
- Analytics has no event producer/consumer contract, MongoDB configuration, persistence, queries, dashboards, or tests beyond application context loading.
- There is no MySQL Compose service, no Dockerfiles, and no multi-service build parent/aggregator POM.
- Tests are minimal: analytics and gateway only have `contextLoads`; the management service has H2 test properties but no Java test class. There are no API, Kafka, security, or end-to-end tests.
- Kafka publishing has no outbox, retry, dead-letter strategy, delivery confirmation handling, or observability. Console logging is used in several failure/demo paths.
- Production hardening is still needed: secrets management, TLS/CORS policy, actuator/metrics, structured logs, correlation-ID generation, authorization test coverage, input/SSRF safeguards for target URLs, pagination, and audit failure records.

## Phase 1 branding changes

- Java namespace: `in.coderarmy.gatekeeper` → `in.pradeep.gatekeeper`.
- Maven group ID: `in.coderarmy.gatekeeper` → `in.pradeep.gatekeeper`.
- Maven names/descriptions and `info.app.*` values now identify the project as Pradeep GateKeeper.
- Business rules, schema, endpoint paths, Kafka topic defaults, static UI behaviour, and existing Apache licence notices are unchanged.
