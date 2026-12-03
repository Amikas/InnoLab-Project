#!/usr/bin/env python3
"""Host-only lifecycle for the ctf-test Compose project."""

import argparse
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
import fcntl
import hmac
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import threading


ROOT = Path("/opt/ctf-test")
HOST = "inno1-bif3-p1-w25.cs.technikum-wien.at"
PROJECT = "ctf-test"
NETWORK = "ctf-test-challenges"
SHA = re.compile(r"[0-9a-f]{40}")
SESSION_ID = re.compile(r"[0-9a-f]{32}")
CHALLENGE = re.compile(r"ctf-test-[0-9a-f]{8}")
LIFETIME = timedelta(hours=1)
DOCKER_ENV = {key: os.environ[key] for key in ("PATH", "HOME") if key in os.environ}


class Busy(RuntimeError):
    pass


def utcnow():
    return datetime.now(timezone.utc)


def run(*args, **kwargs):
    subprocess.run(args, check=True, timeout=300, env=DOCKER_ENV, **kwargs)


def output(*args):
    return subprocess.check_output(args, text=True, timeout=30, env=DOCKER_ENV).strip()


def write_atomic(path, text):
    draft = path.with_suffix(".next")
    draft.write_text(text, encoding="utf-8")
    draft.replace(path)


@contextmanager
def locked(wait=False):
    with (ROOT / "session.lock").open("a") as stream:
        try:
            flags = fcntl.LOCK_EX if wait else fcntl.LOCK_EX | fcntl.LOCK_NB
            fcntl.flock(stream, flags)
        except BlockingIOError as error:
            raise Busy("Staging operation already running") from error
        yield


def saved_session():
    path = ROOT / "session.json"
    if not path.exists():
        return None
    session = json.loads(path.read_text())
    if not SESSION_ID.fullmatch(session["id"]) or not SHA.fullmatch(session["release"]):
        raise ValueError("Invalid persisted staging session")
    return session


def save_session(session):
    write_atomic(ROOT / "session.json", json.dumps(session))


def status():
    session = saved_session()
    if session is None:
        return {"state": "error" if (ROOT / "session-error").exists() else "stopped"}
    return {key: session[key] for key in ("state", "expiresAt", "release") if key in session}


def compose(session):
    release = ROOT / "releases" / session["release"]
    return ("docker", "compose", "--project-name", PROJECT, "--env-file", str(ROOT / "deploy.env"),
            "--env-file", str(ROOT / ("session-" + session["id"] + ".env")),
            "-f", str(release / "compose.yml"), "-f", str(release / "compose.session.yml"))


def verify_network():
    owner = output("docker", "network", "inspect", NETWORK,
                   "--format", '{{index .Labels "ctf.environment"}}')
    if owner != "test":
        raise ValueError("Staging challenge network is not owned by test")


def remove_challenge_instances():
    verify_network()
    # Require both the backend's ownership label and the staging-only instance name.
    names = output("docker", "ps", "-a", "--filter", f"label=ctf.challenge.network={NETWORK}",
                   "--format", "{{.Names}}").splitlines()
    for name in names:
        if CHALLENGE.fullmatch(name):
            run("docker", "rm", "-f", name)


def remove_volume(session, suffix):
    name = f"ctf-test-session-{session['id']}-{suffix}"
    names = output("docker", "volume", "ls", "--filter", f"label=ctf.staging.session={session['id']}",
                   "--format", "{{.Name}}").splitlines()
    if name in names:
        run("docker", "volume", "rm", name)
    elif name in output("docker", "volume", "ls", "--format", "{{.Name}}").splitlines():
        raise ValueError("Refusing to remove a staging volume without its session label")


def finish(session=None):
    current = saved_session()
    if current is None or (session is not None and current["id"] != session["id"]):
        return
    current["state"] = "stopping"
    save_session(current)
    # Preserve the env file until teardown succeeds so a retry uses the same Compose config.
    run(*compose(current), "down", "--timeout", "20")
    remove_challenge_instances()
    for suffix in ("db", "files"):
        remove_volume(current, suffix)
    (ROOT / "session.json").unlink()
    (ROOT / ("session-" + current["id"] + ".env")).unlink(missing_ok=True)


def check_routes():
    for path in ("/api/health", "/terminal/health", "/en/login"):
        run("curl", "--noproxy", "*", "--fail", "--silent", "--show-error", "--max-time", "10",
            "-H", f"Host: {HOST}:57777", "http://127.0.0.1:57777" + path, stdout=subprocess.DEVNULL)


def start(release=None):
    if not (ROOT / "on-demand-ready").is_file():
        raise ValueError("Staging baseline and cutover have not been provisioned")
    if release is None and saved_session() is not None:
        return
    if release is None:
        release = (ROOT / "current-release").read_text().strip()
    if not SHA.fullmatch(release):
        raise ValueError("Invalid staging release")
    release_dir = ROOT / "releases" / release
    for name in ("compose.yml", "compose.session.yml"):
        if not (release_dir / name).is_file():
            raise ValueError("Staging release is not available for on-demand use")
    baseline = ROOT / "baseline"
    for name in ("db.dump", "challenges.tar"):
        if not (baseline / name).is_file():
            raise ValueError("Curated staging snapshot is missing")
    for image in ("backend", "frontend", "terminal"):
        run("docker", "image", "inspect", f"ctf-test-{image}:{release}", stdout=subprocess.DEVNULL)
    verify_network()
    if saved_session() is None and output(
        "docker", "ps", "-aq", "--filter", f"label=com.docker.compose.project={PROJECT}"
    ):
        raise ValueError("Existing staging stack must be backed up and stopped before cutover")
    finish()

    session = {"id": secrets.token_hex(16), "state": "starting", "release": release}
    file = ROOT / ("session-" + session["id"] + ".env")
    file.write_text(
        f"STAGING_SESSION_ID={session['id']}\nRELEASE_SHA={release}\n"
        f"JWT_SECRET={secrets.token_hex(32)}\nCTF_RESTART_POLICY=no\n"
    )
    save_session(session)
    try:
        command = compose(session)
        run(*command, "up", "-d", "--no-build", "--wait", "--wait-timeout", "60", "db")
        with (baseline / "db.dump").open("rb") as dump:
            run(*command, "exec", "-T", "db", "pg_restore", "-U", "ctfuser", "-d", "ctf",
                "--no-owner", "--no-acl", "--exit-on-error", stdin=dump)
        # A stopped app creates the working files volume without exposing the backend during restore.
        run(*command, "create", "--no-build", "app")
        volume = f"ctf-test-session-{session['id']}-files"
        with (baseline / "challenges.tar").open("rb") as archive:
            run("docker", "run", "--rm", "-i", "--network", "none",
                "--mount", f"type=volume,source={volume},target=/snapshot",
                "postgres:16", "tar", "-xf", "-", "-C", "/snapshot", stdin=archive)
        run(*command, "up", "-d", "--no-build", "--wait", "--wait-timeout", "240")
        check_routes()
        session.update(state="running", expiresAt=(utcnow() + LIFETIME).isoformat())
        save_session(session)
        write_atomic(ROOT / "current-release", release + "\n")
        (ROOT / "session-error").unlink(missing_ok=True)
    except Exception:
        (ROOT / "session-error").touch()
        finish(session)
        raise


def expire():
    session = saved_session()
    if session is None:
        return
    if session["state"] != "running" or utcnow() >= datetime.fromisoformat(session["expiresAt"]):
        finish(session)


def recover():
    expire()
    session = saved_session()
    if session is not None:
        try:
            run(*compose(session), "up", "-d", "--no-build", "--wait", "--wait-timeout", "240")
            check_routes()
        except Exception:
            (ROOT / "session-error").touch()
            finish(session)
            raise
        expire()


def report(operation):
    try:
        operation()
    except Exception as error:
        (ROOT / "session-error").touch()
        print(f"Staging operation failed: {type(error).__name__}", file=sys.stderr, flush=True)
        raise


def tick():
    # One host service owns the clock; it only reads disk while staging is idle.
    while True:
        try:
            with locked():
                expire()
        except Busy:
            pass
        except Exception as error:
            print(f"Staging expiry retry pending: {type(error).__name__}", file=sys.stderr, flush=True)
        threading.Event().wait(5)


class Control(BaseHTTPRequestHandler):
    def setup(self):
        self.request.settimeout(3)
        super().setup()

    def handle_request(self):
        if self.headers.get("Content-Length", "0") != "0":
            self.reply(400, {})
            return
        if not hmac.compare_digest(self.headers.get("Authorization", "").encode(), self.server.authorization):
            self.reply(403, {})
            return
        if self.command == "GET" and self.path == "/status":
            self.reply(200, status())
            return
        operation = {"/start": start, "/finish": finish}.get(self.path)
        if self.command != "POST" or operation is None:
            self.reply(404, {})
            return
        lock = locked()
        try:
            lock.__enter__()
        except Busy:
            self.reply(409, status())
            return

        current = status()
        if self.path == "/start" and current["state"] in ("stopped", "error"):
            current = {"state": "starting"}
        elif self.path == "/finish" and current["state"] == "running":
            current = {**current, "state": "stopping"}

        def execute():
            try:
                report(operation)
            except Exception:
                pass  # report() records the failure without logging credentials or subprocess arguments.
            finally:
                lock.__exit__(None, None, None)
        threading.Thread(target=execute, daemon=True).start()
        self.reply(202, current)

    def do_GET(self):
        self.handle_request()

    def do_POST(self):
        self.handle_request()

    def log_message(self, _format, *_args):
        pass

    def reply(self, code, payload):
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        data = json.dumps(payload).encode()
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def serve():
    token = os.environ.get("APP_STAGING_CONTROL_TOKEN", "")
    if not re.fullmatch(r"[a-fA-F0-9]{64}", token):
        raise ValueError("Missing staging control token")
    # Docker does not restart staging by itself. Recover only an unexpired session.
    with locked():
        recover()
    with HTTPServer(("127.0.0.1", 18777), Control) as server:
        server.authorization = ("Bearer " + token).encode()
        threading.Thread(target=tick, daemon=True).start()
        server.serve_forever()


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_subparsers(dest="action", required=True)
    launch = mode.add_parser("deploy")
    launch.add_argument("release")
    mode.add_parser("serve")
    args = parser.parse_args()
    if args.action == "serve":
        serve()
    else:
        with locked(wait=True):
            report(lambda: start(args.release))
