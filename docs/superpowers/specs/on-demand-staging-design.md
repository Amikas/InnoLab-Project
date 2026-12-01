# On-demand staging

## Goal

Free server resources between QA sessions. Keep the existing staging URL and
browser tunnel. Keep live on systemd; the live admin panel gets staging
controls without a live infrastructure migration.

## Baseline and control options

Use the **curated test snapshot** selected by the user. Seed it with a few
representative test challenges, including one with a download and one with a
browser terminal. Store the database snapshot and matching challenge files
together as a read-only baseline. Exclude live data, credentials, previous
solves, and running-instance records. Capturing the current staging data would
preserve whatever is there, but would also carry over QA residue.
Before the first cutover, take and verify a one-time backup of the existing
staging database and challenge files. Keep this backup separate from the
curated baseline.

Put **Start test environment**, **Finish & reset**, and the expiry time in the
live admin panel, using the existing admin role. Use a compact card below the
dashboard stats with the existing card styles, a text status badge, and an
**Open staging** link when running. The destructive reset action asks for
confirmation. GitHub Actions starts staging
after a passing `test` push; it is not the manual QA interface. The live backend
uses an authenticated, host-local interface with fixed staging-only operations.
The browser and live app receive no Docker socket or arbitrary command access
for this feature. The host resolves the release and data paths itself.

## Session behavior

- CI builds the new `test` release before replacing a running session. Failed
  checks or image builds leave the current session alone.
- A successful rollout replaces the old session with a clean copy of the
  baseline. The hour starts when health checks pass. A manual start while
  staging is stopped uses the latest healthy release without building again.
- When staging is already running, a repeated manual start reports the
  existing session and deadline. It does not silently reset or extend it.
- Each session uses a fresh staging-only JWT signing secret so users sign in
  again after a reset. Live sessions are unaffected.
- **Finish & reset** confirms that session edits are discarded. On expiry or
  confirmed finish, stop the test stack and its own challenge containers, then
  discard its working database and challenge files. Keep the baseline and
  latest passing release for reuse.
- Use a host-side deadline that survives reboot. Serialize starts, deployments,
  and cleanup, and match cleanup to the session it was scheduled for so an
  old timer cannot stop a newer session. If a replacement starts but fails
  health checks, mark the rollout failed, clean it up, and leave staging
  stopped. The admin panel can still start the last healthy release.

## Verification and rollout

Verify admin authorization and same-origin requests, duplicate starts, failed
builds, failed health checks, snapshot resets, expiry (including after a reboot),
and a stale timer after redeploy. Verify that a new session rejects old staging
tokens and that only staging resources are stopped and discarded.
Implement and verify locally first. Enable the live dashboard control in a
separately approved app-only release; keep the live Compose migration deferred.
