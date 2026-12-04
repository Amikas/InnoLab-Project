# Docker Compose live and test deployments

Status: implementation approved on 2026-11-17. Production cutover still requires
a confirmed maintenance window.

## Intent and agreed requirements

Deploy features to a persistent test environment before promoting them to the
live university CTF platform. There is only one university server.

- Both live and test use Docker Compose, replacing the native live app services.
- `master` remains the live branch; introduce `test` for staging.
- Test URL proposal: `http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777`.
  The user suggested 7777 only if unreserved. IANA registers TCP/UDP 7777 to
  `cbt`, so use 57777 from the dynamic/private range (49152-65535) instead.
  Source: [IANA registry](https://www.iana.org/assignments/service-names-port-numbers/service-names-port-numbers.xhtml?search=7777),
  checked 2026-11-17.
- Live URL stays `http://inno1-bif3-p1-w25.cs.technikum-wien.at`.
- After manually testing a change, merge it into `master` using a pull request.
- Do not reintroduce nonexistent `main` or `dev` deployment branches.
- Preserve existing production data and unrelated working-tree edits.

**Temporary URL and later university-admin reminder:** use the existing hostname
with port **57777** now, without waiting for a new DNS record or an administrator
meeting. Later, when the user discusses it with the university server admins,
ask them to provision a proper test hostname, for example
`inno1-bif3-p1-w25.test.cs.technikum-wien.at`, pointing to this server. Then update
the public origin, Nginx, CORS, and build-time terminal URL together so testers
can use the proper address instead of the temporary port-based URL.

Verify that port 57777 is free and externally reachable using existing access;
do not assume a nonstandard port bypasses the university firewall. Contacting
admins about the port is needed only if an actual firewall/policy blocker is
found, not a prerequisite assumed by this design. Neither DNS nor an upstream
university firewall can be configured by Compose. Port 57777 is not an
IANA-assigned service port, but that does not guarantee local availability or
permission. Do not change an occupied port silently. This document is a
persistent reminder, not a scheduled notification.

## Approaches

1. Keep native systemd deployments for both installations. This fits today's
   live setup but was superseded by the user's choice of Compose for both.
2. Maintain independent live and test Compose configurations. Straightforward,
   but duplicated definitions are likely to drift.
3. Use one deployment Compose configuration with two explicit project names
   and separate environment files. Recommended implementation choice: identical
   service definitions with separate data, addresses, and secrets.

The user selected Compose for both environments. The shared configuration and
continued use of host Nginx are proposed builder choices, not user requirements.
Do not repurpose the existing local-development Compose file or automatically
load the local `docker-compose.override.yml`.

## Scope and non-goals

Deliver tracked deployment configuration, CI/CD changes, small application
configuration changes required for isolation, verification, and a migration
runbook. Bootstrap staging before cutting production over.

Do not add Kubernetes, preview environments per feature, new application
features, a new authentication system, or a migration framework. Do not copy
production users, solve history, credentials, or active instances into staging.
Use fresh test data and the existing challenge import/export process as needed.
HTTPS and a new DNS name require separate university coordination; do not
independently enable Secure cookies or WSS while deployment remains HTTP.

## Deployment topology

Keep host Nginx as the stable entry point. Each Compose project contains a
frontend, backend, terminal gateway, and PostgreSQL 16 database.

| Setting | Live | Test |
| --- | --- | --- |
| Compose project | `ctf-live` | `ctf-test` |
| Deployment directory | `/opt/ctf-live` | `/opt/ctf-test` |
| Host Nginx public port | 80 | 57777 |
| Frontend host binding | `127.0.0.1:13000` | `127.0.0.1:23000` |
| Backend host binding | `127.0.0.1:18080` | `127.0.0.1:28080` |
| Gateway host binding | `127.0.0.1:13001` | `127.0.0.1:23001` |
| Database host binding | none | none |
| Challenge Docker network | `ctf-live-challenges` | `ctf-test-challenges` |
| Challenge resource prefix | `ctf-live-` | `ctf-test-` |
| Host-only challenge SSH range | `127.0.0.1:30000–30999` | `127.0.0.1:31000–31999` |
| Authentication cookie | `auth_token` | `auth_token_test` |

The loopback ports are proposed defaults, subject to preflight conflict checks.
Nginx proxies `/api/` to the selected backend, `/terminal/` to that environment's
gateway, and all remaining requests to that environment's frontend. Preserve
WebSocket upgrade headers, the external host including port, scheme, and
forwarded client addresses. Ensure upload limits and timeouts support existing
challenge imports and downloads rather than inheriting Nginx's 1 MB default.

Set each backend's CORS allow-list explicitly to its public origin (live HTTP
port 80, test HTTP port 57777). Set deployment-only
`SERVER_FORWARD_HEADERS_STRATEGY=native` so Spring/Tomcat uses the trusted
proxy's client address and scheme. Nginx must overwrite incoming forwarded
headers, using `$http_host` for Host, `$scheme` for X-Forwarded-Proto, and the
actual client address for X-Forwarded-For/X-Real-IP. Do not trust arbitrary
client-supplied forwarding chains. Confirm the host-to-container proxy address
matches Tomcat's trusted-proxy rules. Loopback-only publication prevents remote
clients from bypassing Nginx. Test that two clients obtain distinct IP-based
rate-limit keys and that a supplied fake forwarding header does not change one.

Use project-scoped persistent database and log volumes. Bind-mount each
environment's own challenge directory at the SAME absolute path inside its
backend container, and set `CHALLENGES_BASE_PATH` to that path. Specifically,
mount `/opt/ctf-live/challenges:/opt/ctf-live/challenges` for live and
`/opt/ctf-test/challenges:/opt/ctf-test/challenges` for test, never the other
environment's directory. This explicit host/container mapping simplifies
operations and any daemon-side bind mounts. Docker build itself reads the
context through the Docker CLI in the backend container; do not misdiagnose
that operation as the host daemon reading the build context directly.

Use separate application and challenge networks per project. Only the gateway
joins both; challenge containers join only their environment's challenge
network. The backend can manage challenge networks through the Docker socket
without being a member of them. PostgreSQL and frontend stay off the challenge
network. Do not use globally fixed `container_name` values.

Challenge containers remain reachable via Docker DNS from their own gateway
on port 22. Preserve allocated, positive `sshPort` values in the existing
database/API contract: live uses 30000–30999 and test uses 31000–31999.
Publish these SSH mappings on host loopback ONLY, not on the public interface.
The displayed `ssh user@localhost -p <port>` is an on-server diagnostic command,
not a connection from the tester's computer; label this existing UI accordingly.
There is no public/direct SSH access promised to testers: they use the browser
terminal. Preserve native development's current port defaults.

## Application changes needed for isolation

The existing fixed Docker network, challenge image tags, instance-name prefix,
SSH base port, and SSH publication address must become environment-configurable.
Validate configured resource names, addresses, and the full valid port range,
and preserve native defaults. Apply the resource prefix consistently to image
caches and both instance-start paths. Keep existing Docker argument validation
and redacted logging. Preflight checks must confirm the dedicated host SSH
ranges are not used by unrelated services.

The terminal must use the actual API `containerName`, never guess a
`ctf-<instanceId>` fallback that is wrong for namespaced deployments. A missing
container name should produce a clear error, not a connection to a fabricated
target. Keep the existing positive-`sshPort` requirements and response shape.

Cookies are NOT isolated by TCP port. Make the authentication-cookie name
configurable in login, logout, JWT extraction, and frontend protected-route
middleware. Keep `auth_token` as the default for native development and live.
Use `auth_token_test` for test, with a distinct JWT signing secret.
Both cookies remain HttpOnly, host-only, SameSite=Lax, and non-Secure for HTTP.
Ensure the frontend's cookie-name setting is available where middleware runs.
This prevents accidental session overwrite, not a security boundary between
mutually untrusted applications on the same hostname. Backend JWT validation
and authorization remain authoritative.

Use empty `NEXT_PUBLIC_API_URL` so browser API requests remain same-origin.
Supply each public terminal URL at frontend BUILD time:
`ws://inno1-bif3-p1-w25.cs.technikum-wien.at/terminal/` for live and the same
hostname with `:57777/terminal/` for test. Runtime environment variables alone
do not change the compiled browser bundle. Server-side API targets use the
project's backend service DNS name.

Keep LDAP authentication. Verify university DNS, LDAP routing, and the Java
trust store in the backend container before cutover. The native deployment's
trust material or host mapping must be preserved if the university requires
them; do not disable TLS verification to make LDAP work.

## CI/CD and promotion

Run validation for push and pull requests targeting `test` or `master`.
Use one dependency-gated workflow, or a reusable deployment workflow invoked
by it, rather than the current independent production workflow that can deploy
despite failed checks. Deployment must depend on passing backend tests, frontend
lint, explicit TypeScript checking, frontend tests, and the required security
check. Advisory dependency scans remain explicitly advisory.

Only branch pushes deploy: `test` to test, `master` to live. PRs run checks but
never deploy or access deployment secrets. Run untrusted checks on hosted
runners; only trusted branch deployment jobs use the self-hosted server.
Use one shared server-deployment concurrency group, without cancellation of an
in-progress deployment, to serialize live/test image builds and host changes.
Check that a queued deployment still corresponds to its target branch tip
before modifying the stack.

Build environment-specific images tagged with the Git commit SHA; public
terminal URLs differ, so the frontend images cannot be blindly reused between
environments. Pin the active release to those tags rather than `latest`.
Build before replacing running services. Health-check database, backend,
gateway, and frontend, then check the host Nginx routes. A failed deployment
must fail the workflow and leave the prior release reference available.
Do not perform global Docker prune or delete volumes during deployment.

Recommend protecting `master` against direct pushes, requiring checks and PR
review, and using a reviewed PR from `test` for normal promotion. GitHub
repository/environment settings are configured explicitly during bootstrap;
YAML cannot make branch protection exist. This first version does not enforce
an exact deployed-staging-SHA attestation; reviewers must verify that the PR
contains the changes they tested. Do not claim a manual test occurred merely
because a CI job passed.

## Secrets, capacity, and recovery

Read-only server preflight after connecting to the university VPN (2026-11-17):

- SSH as `student` works; the account is in the Docker and sudo groups.
- Docker daemon 29.9.2 and Docker Compose v5.6.1 are available to this account.
- About 8.4 GiB RAM is available and `/opt` has about 28 GB free. Recheck before
  building; this is enough to proceed with planning, not unlimited challenge
  capacity.
- No listener currently occupies 57777 or the proposed application loopback
  ports. This does NOT prove upstream firewall reachability.
- Nginx and all three native app services are active. PostgreSQL listens on
  host loopback 5432; identify its actual service/storage before migration.
- A live challenge container is running. Do not stop it during preparation.
- `/opt/ctf` is student-owned; Nginx configuration directories are root-owned.
  The account has general sudo permission, but only the existing listed CTF
  service commands and secret-file read are passwordless. Nginx configuration
  may require the user's sudo password, supplied through a secret prompt, not
  chat.
- No services, files, or firewall rules were changed by these checks.

Connectivity test after approval: a self-expiring HTTP listener on 57777
responded successfully to a request from the server itself, but requests from
the VPN-connected workstation timed out twice. Both probe listeners closed.
The temporary port URL is therefore NOT currently verified as usable; firewall
or network-policy investigation is needed. Do not claim a successful externally
reachable staging deployment until a real request succeeds. Implementation and
local tests can continue without changing firewall rules or production services.

Provision separate server-side environment files outside the checkout, readable
only by the deployment identity and necessary service users. Never commit or
print real secrets. Document all new settings in `.env.example`; ignore any new
local secret-file patterns. Pass only variables consumed by each service.
Give each environment a distinct database password, JWT secret, and shared
backend/gateway SSH password. Preserve the current production JWT secret during
migration if feasible; rotate only intentionally, with the logout consequence
documented.

Exclude `.env*`, secret files, local build output, and dependency directories
from Docker build contexts where applicable. In particular, the frontend's
existing `COPY . .` must not bake a developer's `.env.local` into an image.
Build arguments may contain public URLs/cookie names, never credentials.

Check available disk, memory, CPU, Docker/Compose versions, runner identity,
file permissions, existing database topology, and actual Nginx/systemd
configuration before bootstrap. Set Compose service memory/CPU limits and log
rotation based on measured capacity, leaving headroom for live challenge
containers. Existing per-challenge limits remain. A shared rootful Docker
daemon/socket is host-level privilege: networks and names prevent accidental
collisions, not malicious isolation. A runaway staging build or many challenges
can still affect live; only trusted project contributors may deploy.

## One-time migration and rollback

1. Record the current production release, service definitions, proxy config,
   secret-file contract, PostgreSQL version/location, and storage ownership.
   Check all proposed listeners, especially 57777, and verify backups can be
   read. Do not expose secrets in diagnostics.
2. Provision isolated test storage/secrets and deploy the test stack. Validate
   LDAP login, challenge import/download, start/stop, terminal WebSockets, solve
   submission, and concurrent browsing of live and test without session loss.
   Check both local Nginx reachability and external university-network access.
3. Build and health-check live images before the maintenance window. Arrange a
   short, explicitly announced maintenance window; no zero-downtime promise.
4. Pause native automatic deployment and new production writes. Drain/stop
   existing live challenge instances deliberately: they are not transparently
   moved between Docker networks. Mark expired/stopped instance records
   consistently without deleting users, challenges, or solve history.
5. Back up PostgreSQL and challenge files at the same write-quiescent point.
   Restore into the live Compose PostgreSQL volume, copy challenge storage with
   correct ownership, and verify counts/content. Keep the old database and
   native deployment intact and stopped, not deleted.
6. Start live Compose services with the migrated data, verify health and LDAP,
   test app/terminal routes through a temporary loopback-only Nginx listener,
   and then switch the existing port-80 Nginx upstreams after `nginx -t`.
7. Verify public health, login, files, new challenge instances, terminal, and
   scoreboard. Enable the new branch deployment flow only after successful
   bootstrap; disable the old native auto-deploy workflow before normal pushes.
8. If acceptance fails before writes reopen, restore Nginx upstreams and restart
   the untouched native deployment. Do not run two backends against one writable
   database. After new production writes, rollback must preserve or deliberately
   migrate those writes; restoring an older database loses data. Treat schema
   rollback as a maintenance operation, not an automatic image-tag change.

No first workflow run may silently create an empty replacement production
database. Require an explicit live-bootstrap completion marker/guard before
ordinary production auto-deployment. Never run `compose down -v` in this process.

## Expected tracked deliverables and verification

- A dedicated deployment Compose file and environment examples.
- Nginx live/test configuration templates and bootstrap/migration/rollback
  instructions under tracked deployment/docs paths, not ignored `scripts/`.
- Gated `test`/`master` workflows replacing the native production deploy path.
- Minimal configurable Docker resources, SSH ranges/bind address, and cookies.
- Tests for cookie selection/logout/JWT extraction and frontend route handling;
  tests for Docker names, network selection, loopback SSH publication, port
  validation, and using an actual rather than guessed terminal container name.
- Compose configuration checks for both projects, distinct volumes/networks,
  loopback-only app/SSH ports, no published database ports, resource limits,
  required secrets, and correct build-time frontend settings.
- Backend tests, frontend lint/TypeScript/Vitest, and image-build checks.
- Server smoke tests and backup/restore evidence before calling the migration
  complete. Local checks alone cannot prove university firewall access or LDAP.

The frontend install was previously reported to have package/lockfile drift.
A read-only offline `npm ci --dry-run --ignore-scripts` succeeded during design
reconnaissance on 2026-11-17; the older warning alone does not justify changing
dependencies. Still verify a real clean image install and fix only reproducible
deployment blockers rather than adding unrelated upgrades. Read the installed
Next.js version's deployment and middleware guidance before changing its
Docker build or cookie config.

## Builder discretion and approval boundary

The implementer chooses exact filenames, small property names, workflow
factoring, health-check commands, and measured resource limits within the
contracts above. Reuse existing code and dependencies. Stop rather than invent
server facts, work around missing privileges, or replace live data.

Approval authorizes implementation of this design and preparation of the
migration. Schedule/confirm the actual production maintenance window before
stopping services or transferring the authoritative live database. Do not
commit, push deployment-triggering branches, or alter university DNS/firewall
settings without an explicit request.
