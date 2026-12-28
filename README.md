# GateFlow

GateFlow is a local API management project built with Java 21, Spring Boot and React. It provides a control plane for organizations and routes, a tenant-aware gateway, and an analytics dashboard backed by real request events.

## Features

- Sign in with JWT authentication and use role-based platform or tenant views.
- Manage organizations, tenant administrators and API routes; review route versions and audit records.
- Forward requests to explicitly allowlisted upstreams with route status, HTTP method, timeout and header policies.
- Apply Redis-backed per-route rate limits and inspect gateway responses in the API playground.
- View request counts, response status, latency and recent request metadata from Kafka and MySQL.
- Explore a preconfigured local demo without sending requests to arbitrary URLs.

The React dashboard uses TypeScript, Vite, Tailwind CSS, Radix/shadcn-style components, React Router, TanStack Query, Axios and Recharts. The backend uses Spring Boot, Spring Security, Spring Data, Flyway, MySQL, Kafka and Redis. Docker Compose runs the local infrastructure.

## Architecture

```text
React dashboard :5173
       |
       +--> Management :8081 ----> MySQL :13306 (organizations, routes, audit)
       |           |
       |           +--> Kafka :9092* (configuration events)
       |                            |
       +--> Gateway :8080 <---------+
       |       |       \
       |       |        +--> Demo upstream :8090
       |       +--> Redis :6379 (rate limits)
       |       +--> Kafka (request metadata events)
       |                            |
       +--> Analytics :8082 <-------+----> MySQL :13306 (analytics events)
```

`*` Kafka defaults to port 9092; your `.env` may specify a different host port. Management and analytics use separate Flyway history tables in the same MySQL database. Services run on your computer; Compose runs MySQL, Kafka and Redis in containers. MongoDB is not required.

## Prerequisites

- Windows with PowerShell 5.1 or PowerShell 7.
- JDK **21** for both `java` and `javac`; set `JAVA_HOME` to that JDK.
- Maven **3.9+** configured to use JDK 21. The checked-in Maven Wrapper is incomplete, so use an installed Maven.
- Node.js **22** and npm.
- Docker Desktop with Linux containers and the Docker Compose plugin. Start Docker Desktop before running GateFlow.
- At least **8 GB system RAM**, with **16 GB recommended**. Startup requires at least **1,536 MiB currently available physical memory**; this is a safety threshold, not a guarantee of adequate performance. Docker, Maven, Java and a browser need additional headroom.
- Available ports listed below. Existing project-owned services may be reused; do not stop unrelated applications to free ports.

## First-time setup

1. Install the prerequisites and open PowerShell in the repository root.
2. Start Docker Desktop and wait for its engine to become ready.
3. Run the startup command:

   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File .\start.ps1
   ```

On first use, the script creates an ignored root `.env` with random local credentials if one does not already exist. It starts the infrastructure, installs locked frontend packages if needed, builds and tests the backend services, starts the services and demo, initializes demo data and starts the dashboard. Flyway applies the existing database migrations. First startup can take several minutes.

The script preserves an existing `.env` and existing demo resources. `.env.example` lists the available settings; do not copy its placeholder passwords as working credentials. Never commit or share `.env`, tokens or generated logs. Keep a secure copy of `.env`: deleting it while keeping the MySQL volume can leave new credentials out of sync with existing data.

## Start and stop

From the repository root, start the complete local application:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start.ps1
```

Stop the tracked application processes and this project's infrastructure:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\stop.ps1
```

The stop script checks saved process IDs before touching them and gives containers up to 90 seconds to stop. It first asks Windows to close each tracked process normally; if a console process does not respond, it warns before terminating that verified process. Docker named volumes and existing data are retained. Do not use volume deletion to troubleshoot.

## Local URLs and ports

| Component | Address or host port | Purpose |
| --- | --- | --- |
| React dashboard | http://127.0.0.1:5173 | Main interface |
| Management | http://127.0.0.1:8081/health | Login, organizations and routes |
| Gateway | http://127.0.0.1:8080/health | Tenant-authorized request forwarding |
| Analytics | http://127.0.0.1:8082/health | Request metrics and recent events |
| Demo upstream | http://127.0.0.1:8090/health | Local sample API |
| MySQL | 127.0.0.1:13306 | Management and analytics data |
| Kafka | 127.0.0.1:9092 by default | Configuration and request events |
| Redis | 127.0.0.1:6379 | Route rate limits |

Your local `.env` is authoritative for configurable infrastructure ports. For example, this workspace may use Kafka port `19092` if Windows reserves `9092`.

## Demo login

The startup script records the demo tenant username in the ignored `.gatekeeper-demo.json`. To show only the username:

```powershell
(Get-Content -Raw .\.gatekeeper-demo.json | ConvertFrom-Json).username
```

Open the ignored `.env` locally and use the value of `GATEKEEPER_DEMO_TENANT_PASSWORD` as the password. For platform administration, use username `platform-admin` and the value of `GATEKEEPER_PLATFORM_PASSWORD` from the same file. Do not paste these values into issues, screenshots or commits.

Open the dashboard and sign in with the demo tenant to manage its routes and use analytics. The platform account manages organizations and tenant administrators. The React dashboard keeps its token in memory, so a browser refresh requires signing in again.

## API playground and analytics

1. Sign in as the demo tenant and open **Playground**.
2. Select **Demo upstream**, choose **GET**, use the `items` suffix and select **Send**. A successful request returns HTTP 200 and a JSON response. Choose **POST item** to try a POST request.
3. Select **Rate limit demo** and send `GET items` repeatedly. Its initial configuration allows three requests per minute; another request in the same fixed window returns HTTP 429. The limit may reset at a window boundary.
4. Select **Timeout demo** and use the **Timeout** preset. Its initial 200 ms timeout is shorter than the simulated delay, so the gateway should return HTTP 504. The **Upstream error** preset demonstrates an upstream error response.
5. Open **Analytics**. Request counts, status distribution, latency and recent request metadata come from persisted gateway events. Refresh is periodic and Kafka processing is asynchronous, so allow a short delay. The demo button sends a bounded burst of five requests to the local demo route.

Demo initialization does not overwrite existing routes. If you previously edited the demo routes, their actual rate limits or timeouts may differ. Playground history stays in the current browser session and does not store request headers, query values or bodies.

## Troubleshooting

- **Not enough RAM:** Close other applications and wait until at least 1,536 MiB of physical memory is available. The startup script stops before starting services when the check fails. Increase Docker Desktop's memory allocation only if the host has enough RAM available.
- **Docker is unavailable:** Start Docker Desktop and wait for the Linux engine and Compose plugin. The root scripts also check Docker Desktop's standard per-user installation path.
- **A port is already in use:** Check listening processes in Windows and change the conflicting application's settings only after identifying its owner. Do not kill unrelated processes.
- **Kafka 9092 is reserved by Windows:** Run the following read-only command and inspect whether 9092 falls in a reserved range:

  ```powershell
  netsh interface ipv4 show excludedportrange protocol=tcp
  ```

  If needed, choose an available port such as `19092` and set both `GATEKEEPER_KAFKA_PORT=19092` and `GATEKEEPER_KAFKA_SERVERS=localhost:19092` in `.env`. Stop and start the project again. The Kafka volume and container-side listener remain unchanged.
- **Database login fails after editing `.env`:** MySQL initializes credentials only when its data volume is first created. Restore the matching saved credentials or deliberately update them in MySQL. Do not delete the volume to reset the problem.
- **A service fails to start:** Inspect the relevant files in ignored `.gatekeeper-run/`. Management health checks include the MySQL connection; gateway startup also needs management, Kafka and Redis.
- **Analytics is empty:** Send a request through an active tenant route, allow time for Kafka consumption and check the selected date and route filters. Requests rejected before route selection are not included.
- **The gateway returns 502:** Confirm the demo upstream is running and `GATEKEEPER_UPSTREAM_ALLOWLIST` includes its literal `127.0.0.1:8090` address. Never add sensitive destinations casually.
- **A tracked process cannot be inspected during shutdown:** The stop script leaves it and the infrastructure untouched rather than stopping an unrelated process. Inspect the PID records in `.gatekeeper-run/`.

## Current limitations

Kafka event publishing is asynchronous and does not use a transactional outbox, so analytics is eventually consistent and events can be lost during failures. Gateway idempotency is stored as configuration but is not enforced. A password change or disabled account does not immediately revoke an already issued JWT. These and the existing single-machine infrastructure should not be treated as a production security or reliability guarantee.

## Attribution and licence status

This workspace originated from a GateKeeper codebase developed by **Coder Army**. The Phase 1 changes retain the original implementation and Apache Maven Wrapper copyright/licence headers; they add Pradeep's package namespace and project metadata only.

No repository-level `LICENSE`, `NOTICE`, `COPYING`, upstream URL, or source-file Coder Army copyright notice was supplied in this workspace. The Maven POMs also contain empty licence metadata. Therefore, the licence for the application source is **uncertain**. Before publishing, redistributing, relicensing, or presenting this project as fully original, confirm the upstream Coder Army licence and retain any required notices. This README does not grant a licence for the inherited source code.