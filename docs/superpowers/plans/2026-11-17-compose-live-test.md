# Compose live/test implementation plan

The requested writing-plans skill is unavailable; this records the plan directly.

1. Probe TCP 57777 with a bounded, no-files HTTP listener before implementation.
   **Result:** server-local HTTP passed; VPN HTTP timed out. Listeners closed.
   Keep the selected port and report the blocker rather than opening firewall
   rules or changing the URL silently.
2. Add tested backend configuration for cookie names, Docker resource isolation,
   SSH port ranges, and loopback SSH publication. Preserve native defaults.
3. Add frontend cookie selection and real terminal-container handling, tests,
   and build-time public URL arguments. Exclude secret files from image contexts.
4. Add shared deployment Compose configuration, explicit build overlay, live/test
   environment examples, Nginx templates, and a guarded deployment script.
5. Gate branch deployments on hosted validation. Only trusted pushes to `test`
   and `master` reach the self-hosted runner. Preserve explicit live bootstrap
   protection and serialize deployment work.
6. Add configuration self-checks and a migration/rollback runbook with the
   university-admin URL reminder and confirmed port-access blocker.
7. Run backend/frontend checks, deployment self-checks, syntax/YAML checks, and
   feasible image builds. Report baseline failures and unverified server facts.
   Do not commit/push, alter Nginx/firewall, provision secrets, or migrate live
   data without the required follow-up authorization/maintenance confirmation.

## Result

Implementation and local verification are complete: 132 backend tests, 51
frontend tests, and 7 deployment tests pass. All three images build; Actionlint,
ShellCheck, Nginx syntax checks, TypeScript, and lint pass (existing hook warnings
remain). An isolated disposable four-service Compose smoke test passed runtime
cookie/SSR/CORS/health/Docker-access assertions and was cleaned up.

At the end of initial implementation, server bootstrap, real LDAP/terminal
acceptance, external reachability, and production migration were pending. See
`docs/14-compose-deployment.md` for the firewall observation, dependency-security
warnings, university-admin reminder, and exact migration/rollback boundaries.
The user subsequently authorized test bootstrap, commit, and push to `test`.

## Authorized test rollout

Test bootstrap and real LDAP/challenge/WebSocket/flag/start-stop/logout
acceptance passed on the university server. The initial implementation commit
is `d9178b4`, and GitHub environment `test` is restricted to branch `test`.
The user's pre-existing edits in `docs/08-deployment.md` and
`tests/docs/TestPlan_v1.0.md` stay uncommitted.

Direct VPN access to 57777 still times out; no incoming SYN reached the server
during capture, and no host-firewall change was made. SSH SOCKS access to the
unchanged test URL passed. Production services/data and the existing live site
were not modified; live Compose migration still needs its separate window.
