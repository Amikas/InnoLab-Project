"""Check resolved deployment Compose configuration without printing secrets."""

import json
import re
import sys
from urllib.parse import urlsplit


def require(condition, message):
    if not condition:
        raise ValueError(message)


def validate(target, config):
    require(target in ("live", "test"), "Target must be live or test")
    project = "ctf-" + target
    require(config["name"] == project, "Wrong Compose project")
    services = config["services"]
    require(set(services) == {"app", "frontend", "terminal", "db", "redis"}, "Unexpected services")
    app = services["app"]["environment"]
    frontend = services["frontend"]["environment"]
    terminal = services["terminal"]["environment"]
    origin = urlsplit(app["APP_CORS_ALLOWED_ORIGINS"])
    require(
        origin.scheme == "http" and origin.hostname
        and origin.port == (57777 if target == "test" else None)
        and not origin.path and not origin.query and not origin.fragment
        and not origin.username and not origin.password,
        "Public origin must be HTTP with the selected environment port and no path",
    )
    expected_ws = "ws://" + origin.netloc + "/terminal/"
    require(app["TERMINAL_WS_URL"] == expected_ws, "Terminal URL must match the public origin")
    cookie = "auth_token_test" if target == "test" else "auth_token"
    require(app["APP_AUTH_COOKIE_NAME"] == frontend["AUTH_COOKIE_NAME"] == cookie,
            "Wrong authentication-cookie configuration")
    require(frontend["API_URL"] == frontend["API_PROXY_TARGET"] == "http://app:8080",
            "Frontend must use its own backend service")
    require(app["DATABASE_URL"] == "jdbc:postgresql://db:5432/ctf", "Wrong database target")
    require(app["APP_SCOREBOARD_CACHE_ENABLED"] == "true"
            and app["SPRING_DATA_REDIS_HOST"] == "redis", "Scoreboard cache must use its own Redis")
    require(app["SERVER_ADDRESS"] == "0.0.0.0"
            and app["SERVER_FORWARD_HEADERS_STRATEGY"] == "native",
            "Backend listener/forwarded-header configuration is missing")
    require(app["CTF_SSH_BIND_ADDRESS"] == "127.0.0.1", "SSH must be host-loopback-only")
    require(str(app["CTF_SSH_PORT_BASE"]) == ("31000" if target == "test" else "30000"),
            "Wrong SSH port range")
    require(app["CTF_DOCKER_RESOURCE_PREFIX"] == project + "-", "Wrong resource prefix")
    require(app["CTF_DOCKER_NETWORK_NAME"] == project + "-challenges", "Wrong challenge network")
    require(app["CHALLENGES_BASE_PATH"] == "/opt/" + project + "/challenges",
            "Wrong challenge storage path")
    require(terminal["USE_DOCKER_DNS"] == "true"
            and terminal["TERMINAL_BIND_ADDRESS"] == "0.0.0.0",
            "Gateway must use Docker DNS and accept container-network traffic")
    require(terminal.get("TERMINAL_BACKEND_URL") == "http://app:8080",
            "Gateway must reach the backend over the Compose network")
    require(app["CTF_TERMINAL_CONTAINER"] == services["terminal"].get("container_name"),
            "Backend must attach the project terminal gateway to instance networks")
    require(terminal["CTF_SSH_PASSWORD"] == app["CTF_SSH_PASSWORD"],
            "Backend and gateway SSH passwords must match")
    require(services["db"]["environment"]["POSTGRES_PASSWORD"]
            == app["SPRING_DATASOURCE_PASSWORD"], "Database passwords must match")
    for key in ("JWT_SECRET", "CTF_SSH_PASSWORD", "SPRING_DATASOURCE_PASSWORD"):
        value = app[key]
        require(len(value) >= 32 and not any(c.isspace() for c in value)
                and not value.startswith(("replace-", "change-me")),
                "Set a real, non-whitespace secret of at least 32 characters for " + key)

    release_tags = set()
    port_targets = {"app": (8080, 28080 if target == "test" else 18080),
                    "frontend": (3000, 23000 if target == "test" else 13000),
                    "terminal": (3001, 23001 if target == "test" else 13001)}
    for name, service in services.items():
        # The terminal gateway needs a stable name so the backend can connect it
        # to each instance network; it must stay project-scoped.
        expected_container = project + "-terminal" if name == "terminal" else None
        require(service.get("container_name") == expected_container,
                "Only the terminal may use a project-scoped container name")
        require(service.get("healthcheck", {}).get("test"), "Missing health check: " + name)
        require(int(service.get("mem_limit", 0)) > 0 and float(service.get("cpus", 0)) > 0,
                "Missing resource limits: " + name)
        require(service["logging"]["options"] == {"max-size": "10m", "max-file": "3"},
                "Missing bounded Docker logs: " + name)
        expected_networks = {
            "terminal": {"application", "challenges"},
            "app": {"application", "cache"},
            "redis": {"cache"},
        }.get(name, {"application"})
        require(set(service["networks"]) == expected_networks, "Wrong networks: " + name)
        if name == "db":
            require(not service.get("ports"), "Never publish the database")
            require(service["image"] == "postgres:16", "Review PostgreSQL version before changing it")
        elif name == "redis":
            require(not service.get("ports") and not service.get("volumes"),
                    "Redis must not publish ports or persist data")
            require("redis" not in services["app"].get("depends_on", {}),
                    "Backend startup must not depend on Redis")
        else:
            component = "backend" if name == "app" else name
            match = re.fullmatch(re.escape(project + "-" + component) + r":([0-9a-f]{40})",
                                 service["image"])
            require(match, "Images must have environment-specific full commit-SHA tags")
            release_tags.add(match.group(1))
            ports = service["ports"]
            internal, published = port_targets[name]
            require(len(ports) == 1 and ports[0]["host_ip"] == "127.0.0.1"
                    and int(ports[0]["target"]) == internal
                    and int(ports[0]["published"]) == published,
                    "Wrong or public application port: " + name)
    require(len(release_tags) == 1, "All app images must use the same release")

    mounts = services["app"]["volumes"]
    challenge = next((v for v in mounts if v["target"] == app["CHALLENGES_BASE_PATH"]), None)
    require(challenge and challenge["type"] == "bind"
            and challenge["source"] == challenge["target"]
            and not challenge.get("bind", {}).get("create_host_path", False),
            "Challenge storage needs an explicit, existing same-path bind mount")
    socket_mounts = [(name, mount) for name, service in services.items()
                     for mount in service.get("volumes", [])
                     if mount["target"] == "/var/run/docker.sock"]
    require(len(socket_mounts) == 1 and socket_mounts[0][0] == "app"
            and socket_mounts[0][1]["source"] == "/var/run/docker.sock",
            "Only the backend may mount the Docker socket")
    require(config["networks"]["challenges"]["name"] == project + "-challenges"
            and config["networks"]["challenges"]["external"],
            "Challenge network must be external and environment-specific")
    require(config["networks"]["application"]["name"] == project + "_application",
            "Application network must be project-scoped")
    require(config["networks"]["cache"]["name"] == project + "_cache"
            and config["networks"]["cache"]["internal"], "Redis network must be private and project-scoped")
    for name in ("pgdata", "backend_logs"):
        require(config["volumes"][name]["name"] == project + "_" + name,
                "Volume must be project-scoped: " + name)
    return origin.netloc


if __name__ == "__main__":
    try:
        with open(sys.argv[2], encoding="utf-8") as stream:
            validate(sys.argv[1], json.load(stream))
    except (ValueError, KeyError, IndexError, TypeError) as error:
        sys.exit("Invalid deployment configuration: " + str(error))
    print("Deployment configuration validated; no secret values printed.")
