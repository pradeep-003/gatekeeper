# GateFlow deployment preparation

The inherited application licence is uncertain; preserve the Coder Army attribution and confirm redistribution rights before publishing or deploying publicly. These instructions prepare a private, single-host deployment. The Compose frontend binds only to host loopback; MySQL, Kafka and Redis have no published host ports. The default production Compose file contains no demo service.

## Ubuntu prerequisites and configuration

Use a supported Ubuntu LTS host with Docker Engine, the Compose plugin, Git, Python 3 and an administrator-managed host Nginx installation. Install and update those components from their official sources. Allocate adequate disk space for Docker images, database files, Kafka logs and separately stored backups. Limit SSH access and use a non-root deployment account with appropriate Docker access. Docker group membership is effectively root access.

In a private reviewed checkout at `/opt/gateflow`:

```bash
cd /opt/gateflow
cp .env.production.example .env.production
chmod 600 .env.production
```

Edit `.env.production` privately. Set separate random URL-safe database-user, MySQL-root, platform-admin and gateway-service passwords of at least 16 characters, and a distinct JWT key of at least 32 characters. `openssl rand -hex 32` can generate each value; generate each separately and do not print or commit the resulting file. Set `GATEKEEPER_PRODUCTION_UPSTREAM_ALLOWLIST` to trusted literal IPv4:port destinations reachable from the gateway container. Each allowed address grants outbound access to that destination. DNS names, redirects and arbitrary targets are not allowed by the gateway. Environment variables are accessible to host and Docker administrators; use a managed secret mechanism for a hardened deployment.

```bash
python3 deploy/validate-env.py .env.production
bash deploy/deploy.sh
docker compose --env-file .env.production -f compose.production.yaml ps
docker stats --no-stream
```

The script builds locally, starts services and waits for health. Production uses the existing Compose project and named volumes; do not remove them to repair a failure. The management container enables the inherited one-time initializer to replace only the original migration's two known seed hashes with the supplied distinct passwords. It does not rotate previously changed passwords. Changing `.env.production` does not change credentials already stored in an initialized MySQL volume. For the first boot, keep the stack private while validating credentials; disable public access until security and licensing reviews are complete.

## HTTPS and reverse proxy

Keep port 8088 bound to loopback. On a host with a domain and a valid certificate, adapt `deploy/nginx-https.example.conf` with your own hostname and certificate paths. Install it in the host Nginx configuration, arrange automatic certificate renewal, restrict firewall access, run `sudo nginx -t`, then `sudo systemctl reload nginx`. No certificate, DNS or cloud resources are created by this repository. Both host and container proxy disable access logs to avoid logging tokens in URLs. The container proxy also limits login attempts; behind a host proxy multiple clients may share the proxy's source address and therefore its limit. Configure a trusted real-IP chain or edge rate limiting deliberately before public use; never trust arbitrary forwarded headers.

The React UI uses same-origin proxy paths, so no broad CORS policy is required. JWTs are held in browser memory by the React UI, while the retained legacy console uses session storage. JWTs are not immediately revoked after user disablement, password changes or tenant deactivation. Protect the signing key and implement a revocation strategy before public use.

## Backup, restore and rollback

Run backups to a private directory outside the checkout and encrypt/store copies off-host. A backup contains sensitive tenant configuration and must be access controlled. The dump includes management and analytics tables from the shared database. It is not a backup of Redis, Kafka, `.env.production`, certificates or the application release.

```bash
bash deploy/backup.sh /secure/backups/gateflow-$(date -u +%Y%m%dT%H%M%SZ).sql
```

Test restore only into an isolated database first. A real restore overwrites tables: take a fresh backup, stop management, gateway and analytics, and obtain operator approval for the selected backup and target. The restore script refuses to run while those application services are running.

```bash
docker compose --env-file .env.production -f compose.production.yaml stop management gateway analytics
bash deploy/restore.sh --confirm-overwrite /secure/backups/APPROVED_BACKUP.sql
docker compose --env-file .env.production -f compose.production.yaml up -d --wait
```

For code rollback, keep a previously reviewed release commit and matching image artifacts. First inspect migration compatibility and back up the database; Flyway migrations are forward-only and an older release may not work with a newer schema. In a clean release checkout, stage the approved previous revision and rerun `bash deploy/deploy.sh`. Database restoration is a separate destructive decision and is not automatic. Verify health, login, gateway routing and analytics after rollback.

## CI/CD and validation

`ci.yml` runs Java and frontend checks and builds each image without pushing it. `deploy.yml` is manual-only and targets a GitHub `production` environment; configure environment reviewers, host/user variables, a restricted SSH key and pinned known-hosts secret before use. It expects an already staged `/opt/gateflow` checkout whose commit exactly matches the dispatched revision. It does not purchase resources or publish images. Do not trigger it until licence, security, backup and deployment approvals are complete.

`deploy/compose.validation.yaml` and `deploy/smoke.py` are for a separate loopback-only local validation project; they add an isolated demo upstream with a fixed private IP and generated test credentials. Never use the validation override in a public deployment. The demo UI controls are disabled in production builds by default. Test load is bounded, but production still needs edge abuse controls, authentication monitoring, Kafka delivery guarantees, TLS between services where required, log and secret review, a retention policy and incident response. Treat CPU and memory figures as starting points; load-test with real traffic and size the VM with headroom.

## Oracle Cloud Always Free and Vercel Hobby planning

As checked on 2026-12-28, Oracle documents an Always Free Ampere A1 allowance of 1,500 OCPU hours and 9,000 GB-hours per month, equivalent to 2 OCPUs and 12 GB RAM for Always Free tenancies. These allowances are shared across the tenancy, must be used in its home region, and capacity is not guaranteed. Boot and block volumes share the documented 200 GB allowance. Oracle may reclaim idle Always Free compute. Check the current account-specific limits and eligibility before provisioning; exceeding an allowance on a paid account can incur charges. See [Oracle Always Free resources](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm).

Vercel Hobby is restricted to personal, non-commercial use and has usage limits; projects can be paused after limits are exceeded. See [Vercel terms](https://vercel.com/legal/terms) and [Hobby limits](https://vercel.com/docs/plans/hobby). A zero monthly bill cannot be guaranteed by this repository: select only eligible free resources, avoid paid upgrades and add-ons, set account limits or alerts where available, and monitor usage. Do not create a paid resource or deploy without approval.

For later Vercel evaluation, `frontend/vercel.json.example` is an **inactive template**. Replace its deliberately invalid backend origin with the approved HTTPS origin and copy it to `frontend/vercel.json` only when public deployment is authorized. It places the three API rewrites before the SPA fallback, keeping browser API calls same-origin; the remote host proxy must preserve `/management`, `/gateway` and `/analytics`. Follow [Vercel rewrite documentation](https://vercel.com/docs/routing/rewrites), keep API responses uncached, and verify login throttling and trusted client-IP handling across the additional proxy. This configuration has not been deployed or tested on Vercel. ARM64 image manifest availability alone is not an ARM64 application build or runtime verification.
