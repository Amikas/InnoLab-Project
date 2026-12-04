# Live and test deployment with Docker Compose

## Status and university-admin reminder

For the planned switch to one-hour staging sessions, see the
[on-demand staging runbook](on-demand-staging.md).

This is the new deployment configuration; it does **not** mean the running
native production installation has already been migrated.

> **Future goal — deliberately deferred (2026-11-17):** migrate live from native
> systemd services to Docker Compose, preserving the production database and
> challenge files. The user chose to leave live unchanged for now. No migration
> or maintenance window is currently scheduled or authorized.
>
> When this work is resumed, back up and restore the data, verify the live stack,
> and switch Nginx with a rollback plan. Only then enable the intended
> `test` → acceptance → `master` → live Compose promotion flow. Do not merge the
> deployment migration into `master` assuming live is already prepared.

| Environment | Branch | URL | Compose project |
| --- | --- | --- | --- |
| Live | `master` | `http://inno1-bif3-p1-w25.cs.technikum-wien.at` | `ctf-live` (planned; currently native) |
| Test | `test` | `http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777` | `ctf-test` |

**Ask the university server admins later to provide a proper test hostname.**
Use the port-based address until then, if reachable. Port 7777 is IANA-assigned;
57777 was selected from the private-use range instead.

**Known connectivity blocker (2026-11-17):** the VPN-connected workstation can
SSH to the server. A temporary HTTP listener on 57777 worked from the server
itself, but two requests from the workstation timed out. Both listeners were
closed. After bootstrapping the actual test stack, its public-port request still
timed out. Root inspection found UFW inactive and no inbound nftables drop rule;
a bounded packet capture on `ens18` observed zero incoming SYN packets during
the workstation's request. The connection therefore did not reach the server.
Investigate the workstation/VPN/upstream network policy rather than changing
application ports or inventing a host-firewall fix.

The unchanged test URL **was verified to return HTTP 200 through an SSH SOCKS
proxy from the workstation**. The temporary verification proxy was closed.
See the proxy command below for current access. Do not claim direct VPN access
works. Ask university admins about the network path if needed, and request a
proper test hostname later. No firewall rules were changed.

When a real hostname becomes available, change its DNS/Nginx server name,
`PUBLIC_ORIGIN`, and `NEXT_PUBLIC_TERMINAL_URL` together, rebuild the frontend,
and adjust the selected origin/port policy in `deploy/check_config.py`.

## Files and isolation

- `deploy/compose.yml`: shared runtime definition; explicit project names isolate
  databases, application networks, and logs.
- `deploy/compose.build.yml`: explicit build-only overlay.
- `deploy/live.env.example` and `deploy/test.env.example`: server settings.
- `deploy/nginx/live.conf` and `deploy/nginx/test.conf`: separate host Nginx sites.
- `deploy/deploy.sh`: guarded deployment of a checked-out commit.
- `deploy/check_config.py`: validates the resolved configuration without logging
  its secrets.

Always use `-f deploy/compose.yml` explicitly. The root Compose configuration and
its optional development override are NOT used for server deployments.

### Scoreboard cache

Compose starts one Redis instance per project, on a private network shared only
with the backend. It has no published port or persistent data and needs no
extra values in `deploy.env`. Only `/api/solves/top-solvers?limit=100` is cached.
PostgreSQL remains the source of truth. New solves can take up to 30 seconds to
appear in the scoreboard; if Redis is unavailable, requests fall back to
PostgreSQL. Redis is not required for backend startup or health.

Each stack owns a database, challenge directory, logs, JWT secret, database
password, and backend/gateway SSH password. Test starts with fresh data; do not
copy live users or solve history to it. Import selected challenge content using
the existing admin import/export feature.

The two stacks use different cookie names because browsers share cookies across
ports on one hostname. Different names avoid accidental login/logout conflicts,
but do not isolate mutually untrusted apps on that hostname. CORS is not a CSRF
defense. Only trusted contributors may deploy either stack.

The backend alone mounts the host Docker socket. Each challenge instance gets
its own internal Docker network; the backend connects the project's terminal
gateway (`<project>-terminal`) to that network so the gateway can reach the
instance by name. The gateway, frontend and database never join each other's
challenge networks. Application listeners bind to host loopback, not public
interfaces.

| Setting | Live | Test |
| --- | --- | --- |
| Frontend loopback port | 13000 | 23000 |
| Backend loopback port | 18080 | 28080 |
| Gateway loopback port | 13001 | 23001 |
| Challenge network | `ctf-live-challenges` | `ctf-test-challenges` |
| Docker resource prefix | `ctf-live-` | `ctf-test-` |
| Reserved SSH port range (contract) | 30000–30999 | 31000–31999 |
| Login cookie | `auth_token` | `auth_token_test` |
| Challenge directory | `/opt/ctf-live/challenges` | `/opt/ctf-test/challenges` |

The current backend gives every instance its own internal Docker network and
publishes no host SSH port. `CTF_SSH_PORT_BASE` and `CTF_SSH_BIND_ADDRESS` stay
in the validated deployment contract so a future port-publishing change cannot
silently reuse live's range.

Challenge directories use identical absolute host/container paths. Docker builds
read context through the CLI inside the backend container. The same-path mapping
also avoids ambiguity for daemon-side bind mounts and operational commands.
Keep those directories separate, persistent, and writable by the backend.

## Prerequisites

1. University VPN and SSH access as `student`.
2. Docker Engine, Compose supporting `up --wait`, Python 3, Bash, `flock`, curl,
   Git, and host Nginx.
3. Permission to provision `/opt/ctf-live` and `/opt/ctf-test` and edit/reload
   Nginx. The existing account has sudo permission, but Nginx operations may
   require its password. Never put passwords in chat, CI YAML, or shell history.
4. Check disk/RAM/CPU before image builds. Last read-only check found roughly
   8.4 GiB available RAM and 28 GB free disk, not a guarantee of future capacity.
   Builds run sequentially; Docker logs and service memory/CPU are bounded.
5. Confirm all listed loopback ports/SSH ranges and 57777 are free. Existing live
   challenge instances must be drained only during the approved live cutover.
6. Inspect the actual PostgreSQL version, data location, native external backend
   configuration, Nginx site, runner identity, LDAP routing, and Java trust store.
   PostgreSQL 16 is the proposed target: stop and review if the source is newer.
   Preserve required university LDAP certificates/trust configuration; never
   disable TLS validation. Add an explicit read-only trust-store mount if needed.

Shared Docker socket access is host-level privilege, not a security boundary.
Even with separate networks and service limits, many challenge containers or a
staging build can exhaust server resources and affect live.

## Provision test first

Run provisioning deliberately on the server, from the intended source checkout.
These commands create test resources only:

```bash
sudo install -d -o student -g student -m 750 /opt/ctf-test
install -d -m 750 /opt/ctf-test/challenges
install -m 600 deploy/test.env.example /opt/ctf-test/deploy.env
```

Edit the environment file without displaying its values. Replace each placeholder
with a separately generated `openssl rand -hex 32` value, set the bootstrap admin
username, and keep the file mode 600 and ownership on the deployment account.
Do not reuse live secrets. The backend and gateway intentionally consume the
same test SSH password from that file. Do not run example placeholders as secrets.

Install **only** the test Nginx site at this stage:

```bash
sudo install -m 644 deploy/nginx/test.conf /etc/nginx/sites-available/ctf-test
sudo ln -s /etc/nginx/sites-available/ctf-test /etc/nginx/sites-enabled/ctf-test
sudo nginx -t
sudo systemctl reload nginx
```

If the link/site already exists, inspect it before changing it. Do not replace
the live Nginx site during test bootstrap.

After implementation is committed and checks pass, deploy that exact test commit
from its checkout:

```bash
bash deploy/deploy.sh test "$(git rev-parse HEAD)"
```

The script checks configuration and secrets, labels/creates the dedicated
challenge network, builds commit-tagged images sequentially, and starts the
stack with health checks. It then checks all three Nginx routes locally. A failed
check fails the deployment; it is not proof of a working externally accessible
test website. Look at `candidate-release` and bounded container logs, avoiding
credentials or flags in pasted diagnostics.

The backend creates fresh tables. Manually verify LDAP login, test-admin access,
challenge import/download/start/stop, terminal WebSocket connection, solve
submission, and concurrent live/test sessions. Verify real client IPs for rate
limiting and that spoofed forwarded headers do not affect them.

If 57777 is still blocked, an SSH SOCKS proxy can be used for temporary testing
by people who already have SSH access:

```bash
ssh -N -D 127.0.0.1:1080 student@inno1-bif3-p1-w25.cs.technikum-wien.at
```

Configure a separate browser profile to use SOCKS5 `127.0.0.1:1080`, including
proxy DNS and WebSockets, then visit the unchanged test URL. Stop the SSH process
when done. This is a temporary operator workaround, not an externally reachable
deployment or a firewall fix. Plain localhost port forwarding alone does not
fix the compiled WebSocket hostname.

## Live migration: separate maintenance window

Do not run a routine live deployment against a fresh, empty database. The live
deployment script refuses to proceed until `/opt/ctf-live/bootstrap-complete`
exists AND the `ctf-live_pgdata` volume exists. Create that marker only AFTER the
following migration and acceptance. A missing live volume is an error, not an
invitation to initialize an empty replacement.

1. Announce/confirm a maintenance window. Record the native release, systemd
   units, Nginx site and enabled links, active challenge instances, PostgreSQL
   version, and exact challenge storage path. Back up existing configuration
   outside both deployment directories. Keep the old `/opt/ctf` tree.
2. Provision `/opt/ctf-live` and its challenge directory like test. Copy the live
   environment example with mode 600, replace placeholders, and preserve the
   current live JWT secret unless deliberately logging users out. Do not print
   or paste the existing `/opt/ctf/ctf.env` values.
3. Build live images BEFORE pausing production. At the repository root, use:

   ```bash
   export RELEASE_SHA="$(git rev-parse HEAD)"
   docker compose --project-name ctf-live --env-file /opt/ctf-live/deploy.env \
     -f deploy/compose.yml -f deploy/compose.build.yml build
   ```

   On this single server build individual services sequentially if the Compose
   builder parallelizes them. Validate resolved configuration as in the script;
   never print `docker compose config` because it contains secrets.
4. Pause the old automatic native deploy path, prevent new writes, and drain
   existing challenge containers deliberately using existing application/admin
   controls. Stop only the three native CTF app services, not PostgreSQL/Nginx.
   Mark remaining active-instance records stopped/expired consistently; preserve
   users, challenges, and solves. Do not globally stop/delete Docker containers.
5. Take a consistent PostgreSQL custom-format dump and a challenge-storage backup
   at this write-quiescent point. Use the actual source database credentials via
   a protected file or local peer access, not command-line passwords. Store the
   backups mode 600 outside the app directories. Verify dump readability with
   `pg_restore --list` and verify that the file backup includes downloads and
   Dockerfiles. Do not assume a backup succeeds merely because a file exists.
6. Label/create `ctf-live-challenges` with `ctf.environment=live`. Start only the
   new live database. Restore the dump into its otherwise empty `ctf` database
   with `pg_restore --no-owner --no-acl` as the container's `ctfuser`, and check
   the return status. Use `--exit-on-error`. Copy the quiescent challenge tree
   into `/opt/ctf-live/challenges`, preserving content and making it writable by
   the backend. Verify user/challenge/solve counts and sample file checksums.
7. Start the new live stack using `--no-build --wait` and verify backend/LDAP,
   gateway, frontend, and new challenge instances through the proposed loopback
   bindings. Never run the native backend concurrently against the restored
   writable database. Test full routing through a temporary loopback-only Nginx
   site before switching the public one.
8. Replace the current live Nginx site with `deploy/nginx/live.conf` (not an
   additional duplicate server block). Run `nginx -t` before reloading. Keep
   the test site and old live site backup. Verify the unchanged public live
   address, API, downloads, login, scoreboard, solve submission, and terminal
   WebSocket upgrade. Test a real challenge container, not just health endpoints.
9. Save the runtime Compose file to
   `/opt/ctf-live/releases/$RELEASE_SHA/compose.yml`, record `$RELEASE_SHA` in
   `/opt/ctf-live/current-release`, then create the `bootstrap-complete` marker.
   Reopen writes only after acceptance. Disable native app units after cutover
   is accepted so a reboot cannot start a second backend. Keep them available
   for deliberate rollback and do not delete the old database or backups.
10. Enable the new branch flow and repository protections. Do not push migration
    changes to `master` assuming the new bootstrap guard has already migrated
    production: the guard intentionally fails instead of replacing live data.

The runbook deliberately does not guess the source PostgreSQL service name,
credentials, or existing Nginx site filename. Inspect them on the actual host
before turning these steps into maintenance commands.

## Branch flow and GitHub settings

1. Create/push `test` from the intended base only when explicitly authorized.
2. Push feature changes to `test` (normally through reviewed feature PRs).
3. CI runs security checks, backend tests, frontend lint/TypeScript/tests, and
   deployment-configuration tests on hosted runners.
4. Only a successful branch push invokes the reusable Compose deployment workflow
   on the self-hosted runner. PRs never deploy. Both environments share a single
   deployment concurrency group and script lock. Superseded branch SHAs are skipped.
5. Manually accept the tested feature, then open a PR from `test` to `master`.
   Merging it deploys live only after checks pass and live bootstrap is complete.

Configure GitHub environments `test` and `live` with appropriate deployment branch
restrictions (`test` and `master`, respectively); require approval for live if
desired. Protect `master` from direct pushes and require the validation jobs.
YAML alone does not configure branch protection. Restrict use of the self-hosted
runner and deployment branches to trusted contributors.

Deployment does not automatically enforce that every master change was manually
tested, or attest to a specific deployed staging SHA. Reviewers must compare the
PR's changes with the tested release. The Docker Hub publication job remains
separate; this single-server deployment uses locally built SHA-tagged images.

## Release records and rollback

Each project directory contains `releases/<sha>/compose.yml`, `candidate-release`,
`current-release`, and (after another successful deploy) `previous-release`.
Runtime Compose files contain variable references, not copied secret values.

For a routine image rollback, first establish that the database schema remains
backward-compatible. Set `RELEASE_SHA` to the reviewed previous SHA and run the
saved runtime file with the same project and protected environment file:

```bash
export RELEASE_SHA="$(cat /opt/ctf-test/previous-release)"
docker compose --project-name ctf-test --env-file /opt/ctf-test/deploy.env \
  -f "/opt/ctf-test/releases/$RELEASE_SHA/compose.yml" \
  up -d --no-build --wait --wait-timeout 240
```

Verify all routes and authenticated challenge/terminal behavior before updating
release records. Use the equivalent live paths/project for a live rollback.
Do not blindly rerun `deploy.sh` with a different checkout; it verifies HEAD.

During the first migration, if acceptance fails BEFORE writes reopen, stop the
Compose live app services, restore the old Nginx site, re-enable/restart native
app units against the untouched source database, and verify. Do not start two
backends against one writable database.

After live writes resume, restoring an old database loses new data. Pause writes
and plan a data-preserving reverse migration or compatible image rollback.
Hibernate schema changes are not automatically reversible.

**Never use `compose down -v`, global Docker prune, or broad container deletion
as deployment/rollback steps.** Retain backups and previous images until the
rollback period is over; prune only reviewed, unused project-specific resources.

## Local verification

From the repository root:

```bash
python3 -m unittest discover -s deploy -p 'test_*.py' -v
bash -n deploy/deploy.sh
node --check ctf-terminal/server.js
```

Run package checks from their own directories, as listed in `AGENTS.md`.
`npm run build` skips TypeScript errors, so `npx tsc --noEmit` is required
separately. Offline installation dry-run currently passes, but does not replace
a clean image build or real backend/LDAP/browser smoke tests.

### Implementation verification (2026-11-17)

- Backend: 132 tests passed using Java 21.
- Frontend: 51 tests passed; lint passed with 10 existing hook warnings;
  TypeScript checking and production build passed.
- Deployment configuration: 7 tests passed, including project separation,
  build-time URL wiring, secret placeholders, image tags, and rejected inputs.
- Actionlint, ShellCheck, YAML parsing, and both Nginx syntax checks passed.
- Backend, frontend, and gateway images built successfully. The backend build
  now handles the optional legacy `resources/files` directory being absent.
- A disposable local Compose stack started PostgreSQL, backend, gateway, and
  frontend healthy. HTTP assertions verified CORS, backend cookie selection,
  frontend runtime middleware/SSR cookie selection, logout, and Docker-daemon
  access from the backend. The fixture user/JWT was local-only, not an LDAP login.
  That stack and its uniquely named volumes/networks were removed afterward.
- The installed Next.js version emitted a known-vulnerability upgrade warning
  on the first native build invocation; retrying completed. Dependency upgrades
  were not part of this migration. The terminal image install also reported
  existing npm audit findings (one moderate, one high, one critical). Review
  dependency security separately before treating successful builds as security
  approval; advisory scans do not block this deployment automatically.
- Real university LDAP login, challenge lifecycle/interactive SSH terminal,
  production backup/restore, and external staging reachability remain acceptance
  checks at the end of this initial local verification phase. Subsequent
  server-side acceptance is recorded below; production migration is still pending.

### Server bootstrap and acceptance (2026-11-17)

The test stack is now provisioned under `/opt/ctf-test`, with the protected
mode-600 `deploy.env`, its own challenge storage, the separate Nginx test site,
and four healthy Compose containers. The first accepted implementation release
was `d9178b4`; `/opt/ctf-test/current-release` records the current full deployed
SHA as later CI deployments succeed. The manual bootstrap used a clean Git
checkout and the same `student` identity as the online self-hosted runner.

GitHub environment `test` allows deployment only from branch `test`. Its
deployment workflow targets the runner's `self-hosted`, `ctf`, and `deploy`
labels. Only test is authorized for pushing/deployment in this rollout; do not
push `master` or migrate native production as part of test bootstrap.

Using an authorized university LDAP account, the following checks passed
through the test Nginx routes:

- Actual LDAP login, `auth_token_test` HttpOnly/SameSite cookie, user API, and
  authenticated frontend course page.
- Admin multipart challenge/Dockerfile upload and persisted file download.
- Challenge image build, the `ctf-test-` namespace, and a 31000–31999 SSH port
  bound only to host loopback.
- Nginx WebSocket upgrade and a real interactive SSH shell command through the
  test terminal gateway.
- Dynamic flag validation, zero-point solve recording, and automatic cleanup.
- A second cached start, explicit stop/port release, and logout cookie clearing.

The temporary acceptance challenge, its image/containers, and its test-only
zero-point solve were removed. The legitimate LDAP-created test account remains
available. No LDAP password, session token, or flag was printed or committed.
Native production services, the live Nginx site, its database, and its existing
running challenge container were not modified. Adding the independent test site
required a checked, graceful Nginx reload, not a live-app restart.

The VPN/port restriction above remains separate from application acceptance.
The proper live Compose bootstrap, data migration, and maintenance window have
not been performed.
