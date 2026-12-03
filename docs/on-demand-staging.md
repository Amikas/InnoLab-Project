# On-demand staging runbook

The live admin dashboard controls the test stack. A passing push to `test`
builds the release and starts a fresh session. The one-hour deadline starts
after health checks pass. The staging URL on port 57777 and the [browser
tunnel](14-compose-deployment.md) are unchanged.

The existing always-on stack keeps working until the separately approved
cutover. The new workflow refuses to deploy test until that cutover is
provisioned. The live Compose migration is still deferred.

## Reach the test site

The test site is reachable only through the FH VPN. Connect the FH VPN and
make sure you have an SSH login on
`inno1-bif3-p1-w25.cs.technikum-wien.at`, then run the wizard from the
repository root:

```bash
python3 deploy/staging-wizard.py
```

Pick Firefox or Chrome when asked. The wizard starts a private SSH SOCKS
tunnel and opens `http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777` in a
dedicated proxy profile, so your normal browser profile is untouched. Firefox
and Chrome (including Chromium) are supported. Keep the wizard window open
while testing; press Ctrl-C to stop the tunnel.

If no session is running, the site shows a plain "test environment is not
running" page that refreshes every 10 seconds: a page that resolves itself
means a session was still starting, one that persists means an admin has to
press **Start test environment**. The page is
`deploy/nginx/staging-unavailable.html`, installed at
`/var/www/html/staging-unavailable.html` on the host; the test Nginx site
serves it via `error_page 502 503 504` for the frontend location only, so
`/api/` keeps returning its real status codes. Nginx must be able to read the
file — do not place it under `/opt/ctf-test`, which is not world-readable.

## Prepare the curated baseline

Use an empty, isolated staging-only database and challenge directory to prepare
the fixture. Use the existing staging installation only after taking and
verifying a one-time backup of its PostgreSQL database and challenge files.
Do not use the production database, production Compose project, or live files.
Keep the backup separately for rollback and do not delete the old volumes.

With the staged app on the fixture database, sign in as an authorized test
admin and create two harmless entries:

1. **QA Download**, with `deploy/staging-fixtures/qa-download.txt` attached.
2. **QA Terminal**, requiring an instance, with `deploy/staging-fixtures/Dockerfile`.
   The backend assigns the challenge container's SSH password at launch.

Do not leave any running instances, solves, hints, or other user activity in
the fixture. Take the snapshot after stopping the staging backend and
gateway to prevent writes; leave the fixture PostgreSQL container up for the
dump. Run the capture commands with the **verified fixture** Compose checkout
and environment:

```bash
umask 077
mkdir -p /opt/ctf-test/baseline
# PROJECT_ARGS is an array containing the explicitly verified fixture project,
# env file and Compose configuration flags. Never use live arguments here.
docker compose "${PROJECT_ARGS[@]}" exec -T db pg_dump -U ctfuser -d ctf -Fc \
  --exclude-table-data=public.users \
  > /opt/ctf-test/baseline/db.dump
tar -C "$FIXTURE_CHALLENGE_DIRECTORY" -cf /opt/ctf-test/baseline/challenges.tar .
chmod 400 /opt/ctf-test/baseline/{db.dump,challenges.tar}
```

PostgreSQL custom-format dumps include the downloaded file's large object.
Only the fixture admin account should exist before the dump, and its user row
is excluded. Verify a fresh restore and the corresponding files before cutover.
Store the two snapshot files together and mark them read-only for normal
operation. The controller reads the snapshot; all writes use session-specific
working volumes.

## Enable the host controller and admin panel

1. Retain the legacy test release, database, challenge directory, and verified
   backup. Stop only legacy **test** services and test challenge instances.
   Bring the old test Compose project down without `--volumes`. Ensure there
   are no Compose containers under `ctf-test` before enabling the new controller.
2. Install `deploy/staging.py` at `/opt/ctf-test/control/staging.py` and
   `deploy/systemd/ctf-staging-control.service` in the host's systemd unit
   directory. Use the same `student` Docker-capable user as the deployment
   runner. Set `APP_STAGING_CONTROL_TOKEN` in `/etc/ctf-staging-control.env`
   to an independently generated 64-character lowercase hex secret
   (`openssl rand -hex 32`); keep the file root-owned, mode 600.
3. Keep the existing mode-600 `/opt/ctf-test/deploy.env` and Nginx test site.
   Once the baseline and backup are verified and the legacy test stack is
   stopped, create `/opt/ctf-test/on-demand-ready`. Enable and start
   `ctf-staging-control.service`. It listens only on `127.0.0.1:18777`; do
   not add an Nginx route or publish its port.
4. Deploy the first checked `test` release containing this change. Before the
   first successful test session, there may be no on-demand release to start
   manually. The controller and deploy workflow share the lifecycle lock.
5. In a separate live **app-only** release, set `APP_STAGING_CONTROL_TOKEN`
   (the same value as step 2) and `APP_STAGING_CONTROL_ORIGIN` (the exact live
   HTTP(S) origin, without a trailing slash) in the protected live backend
   environment file. The card's link defaults to the port-57777 URL; set
   `APP_STAGING_PUBLIC_URL` if that address changes. Do not copy the control
   token into any test environment or frontend configuration. The card is
   disabled until the live backend is configured. No Compose migration or
   Nginx change for live is needed. Ensure the live origin is also included in
   the existing `APP_CORS_ALLOWED_ORIGINS` list.

## Reset and recovery

**Finish & reset** and expiry remove the staging Compose containers, staging
challenge instances, and the two volumes belonging to the recorded session.
They keep the curated baseline and image tags. The test log volume is not
deleted. Users sign in again after reset. A new successful push replaces the
current session; a failed health check leaves staging stopped and eligible for
manual restart on the last healthy release.

On host reboot, the controller resumes an unexpired session after checking its
health; expired or interrupted transitions are cleaned up. The time limit is
not extended by a reboot. If cleanup fails, the controller retries. Use
`journalctl -u ctf-staging-control` for host diagnostics. Never use global
Docker cleanup commands or `down --volumes` as a substitute.

For rollout rollback, disable the live control by removing the staging
controller settings from the live backend, stop new on-demand deployments,
and stop the test session via the panel before disabling the controller.
Restore the legacy staging release and retained test data if needed. No live
data should be part of this rollback.
