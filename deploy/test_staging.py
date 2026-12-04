from datetime import datetime, timedelta, timezone
from http.client import HTTPConnection
from http.server import HTTPServer
import json
import os
from pathlib import Path
import subprocess
import tempfile
import threading
import unittest
from unittest.mock import patch
from uuid import uuid4

import staging
from test_config import ROOT


class StagingTest(unittest.TestCase):
    def setUp(self):
        fixture = tempfile.TemporaryDirectory()
        self.addCleanup(fixture.cleanup)
        self.directory = Path(fixture.name)
        root = patch.object(staging, "ROOT", self.directory)
        root.start()
        self.addCleanup(root.stop)

    def session(self, **overrides):
        expires = (datetime.now(timezone.utc) + timedelta(minutes=45)).isoformat()
        return {"id": uuid4().hex, "release": "a" * 40, "state": "running",
                "expiresAt": expires, **overrides}

    def test_expiry_after_restart_does_not_restart_expired_session(self):
        session = self.session(expiresAt="2000-01-01T00:00:00+00:00")
        staging.save_session(session)
        with patch.object(staging, "finish", side_effect=lambda _: (self.directory / "session.json").unlink()) as finish, \
                patch.object(staging, "run") as run:
            staging.recover()
            finish.assert_called_once_with(session)
            run.assert_not_called()

    def test_unexpired_session_recovers_without_extending_deadline(self):
        session = self.session()
        staging.save_session(session)
        with patch.object(staging, "run"), patch.object(staging, "check_routes"):
            staging.recover()
        self.assertEqual(staging.saved_session(), session)

    def test_stale_cleanup_leaves_current_session_alone(self):
        staging.save_session(self.session())
        with patch.object(staging, "run") as run:
            staging.finish(self.session())
            run.assert_not_called()

    def test_cleanup_only_removes_owned_staging_instances_and_session_volumes(self):
        session = self.session()
        staging.save_session(session)
        volumes = [f"ctf-test-session-{session['id']}-{suffix}" for suffix in ("db", "files")]
        with patch.object(staging, "run") as run, patch.object(staging, "output", side_effect=[
            "test", "ctf-live-01234567\nctf-test-01234567\nctf-test-app-1", *volumes,
        ]):
            staging.finish(session)
        commands = [call.args for call in run.call_args_list]
        self.assertEqual(commands[0][-3:], ("down", "--timeout", "20"))
        self.assertNotIn("--volumes", commands[0])
        self.assertEqual(commands[1], ("docker", "rm", "-f", "ctf-test-01234567"))
        self.assertEqual(commands[2:], [("docker", "volume", "rm", volume) for volume in volumes])
        self.assertIsNone(staging.saved_session())

    def test_manual_start_keeps_running_session(self):
        (self.directory / "on-demand-ready").touch()
        session = self.session()
        staging.save_session(session)
        with patch.object(staging, "run") as run:
            staging.start()
            run.assert_not_called()
        self.assertEqual(staging.saved_session(), session)

    def test_controller_requires_token_and_rejects_overlapping_mutations(self):
        with HTTPServer(("127.0.0.1", 0), staging.Control) as server:
            server.authorization = b"Bearer test-token"
            thread = threading.Thread(target=server.serve_forever)
            thread.start()
            try:
                def request(method, path, headers):
                    connection = HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                    try:
                        connection.request(method, path, headers=headers)
                        response = connection.getresponse()
                        return response.status, json.loads(response.read())
                    finally:
                        connection.close()
                self.assertEqual(request("POST", "/start", {}), (403, {}))
                headers = {"Authorization": "Bearer test-token"}
                self.assertEqual(request("GET", "/status", headers), (200, {"state": "stopped"}))
                with staging.locked():
                    self.assertEqual(request("POST", "/start", headers), (409, {"state": "stopped"}))
            finally:
                server.shutdown()
                thread.join()

    def test_failed_release_does_not_replace_manual_restart_candidate(self):
        (self.directory / "on-demand-ready").touch()
        release = "b" * 40
        directory = self.directory / "releases" / release
        directory.mkdir(parents=True)
        (directory / "compose.yml").touch()
        (directory / "compose.session.yml").touch()
        baseline = self.directory / "baseline"
        baseline.mkdir()
        (baseline / "db.dump").touch()
        (baseline / "challenges.tar").touch()
        last_good = self.directory / "current-release"
        last_good.write_text("a" * 40 + "\n")
        with patch.object(staging, "run"), patch.object(staging, "output", side_effect=["test", "", "test", "", "", "", "", ""]), \
                patch.object(staging, "check_routes", side_effect=RuntimeError("unhealthy")):
            with self.assertRaisesRegex(RuntimeError, "unhealthy"):
                staging.start(release)
        self.assertEqual(last_good.read_text().strip(), "a" * 40)
        self.assertEqual(staging.status(), {"state": "error"})

    def test_compose_uses_disposable_volumes_instead_of_legacy_mount(self):
        identity = uuid4().hex
        env = dict(os.environ, STAGING_SESSION_ID=identity, RELEASE_SHA="a" * 40, CTF_RESTART_POLICY="no")
        command = ["docker", "compose", "--project-name", "ctf-test", "--env-file", str(ROOT / "test.env.example"),
                   "-f", str(ROOT / "compose.yml"), "-f", str(ROOT / "compose.session.yml")]
        config = json.loads(subprocess.check_output(command + ["config", "--format", "json"], env=env))
        app = config["services"]["app"]
        mounts = [mount for mount in app["volumes"] if mount["target"] == "/opt/ctf-test/challenges"]
        self.assertEqual([(mount["type"], mount["source"]) for mount in mounts], [("volume", "session_challenges")])
        self.assertEqual(config["volumes"]["pgdata"]["name"], f"ctf-test-session-{identity}-db")
        self.assertTrue(all(service["restart"] == "no" for service in config["services"].values()))
