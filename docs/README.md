# InnoLab CTF Platform — Documentation

**System:** CTF Training Platform @ FH Technikum Wien

---

## Index

| # | Document | Description |
|---|----------|-------------|
| 01 | [Architecture Overview](01-architecture.md) | System context, component diagram, request flows, network topology |
| 02 | [Backend Reference](02-backend-reference.md) | Package structure, controllers, services, entities, repositories, security |
| 03 | [Frontend Reference](03-frontend-reference.md) | Page tree, component hierarchy, API client, hooks, server actions |
| 04 | [API Specification](04-api-specification.md) | Complete REST API reference — all endpoints, request/response schemas |
| 05 | [Database Schema](05-database-schema.md) | All 11 tables with columns, types, constraints, relationships |
| 06 | [Terminal Gateway](06-terminal-gateway.md) | WebSocket ↔ SSH bridge, connection flow, retry logic |
| 09 | [User Guide](09-user-guide.md) | Student features — challenges, terminal, hints, scoreboard, courses |
| 10 | [Admin Guide](10-admin-guide.md) | Challenge CRUD, course management, user administration |
| 11 | [Development Guide](11-development-guide.md) | Local setup, coding standards, adding challenges, testing |
| 12 | [Course Editor Guide](12-course-editor-guide.md) | Creating educational course lessons with code examples |
| 13 | [SonarQube](13-sonarqube.md) | Coverage reports and Docker-based SonarScanner workflow |
| 14 | [Compose Live/Test Deployment](14-compose-deployment.md) | Isolated live/test stacks, port-access status, migration, CI, and rollback |

---

**FH Technikum Wien — InnoLab Program**

Keep host-specific deployment instructions and incident notes in the private
team runbook. Local copies named `07-operations-runbook.md` and `08-deployment.md`
are ignored. If an active credential was shared in a runbook or committed,
rotate it through the service owner before removing the old copy; Git history
still contains previously tracked versions.

The terminal gateway uses `TERMINAL_BACKEND_URL` to check the browser's
session and instance ownership (native default: `http://127.0.0.1:8080`).
Set it to the internal backend address for containerized deployments.
The backend's `APP_CORS_ALLOWED_ORIGINS` must include the exact browser origin.
Existing challenge instances must be stopped and restarted after applying the
per-instance SSH credential and network changes. Each challenge uses its own
internal Docker bridge and publishes no SSH port. Native Linux terminals reach
the instance through the local Docker bridge; with Docker Desktop, use the
Compose gateway on the same daemon (`CTF_TERMINAL_CONTAINER` set to its container name).
