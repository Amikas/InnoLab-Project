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

Server bootstrap, real LDAP/interactive-terminal acceptance, external port
reachability, and production migration remain pending. See
`docs/14-compose-deployment.md` for the firewall observation, dependency-security
warnings, university-admin reminder, and exact migration/rollback boundaries.
Nothing was committed or pushed, and the existing production services were not
modified.
