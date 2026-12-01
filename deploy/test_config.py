import copy
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from check_config import validate

ROOT = Path(__file__).resolve().parent
SHA = "a" * 40


def resolved(target, build=False):
    text = (ROOT / (target + ".env.example")).read_text()
    for key in ("POSTGRES_PASSWORD", "JWT_SECRET", "CTF_SSH_PASSWORD"):
        text = "\n".join(
            key + "=" + target + "-" + key.lower() + "-" + "a" * 64
            if line.startswith(key + "=") else line for line in text.splitlines()
        )
    # Prevent the developer's exported variables from overriding the fixture.
    env = os.environ.copy()
    for line in text.splitlines():
        if "=" in line and not line.startswith("#"):
            env.pop(line.split("=", 1)[0], None)
    env["RELEASE_SHA"] = SHA
    with tempfile.NamedTemporaryFile(mode="w", suffix=".env") as stream:
        stream.write(text)
        stream.flush()
        command = ["docker", "compose", "--project-name", "ctf-" + target,
                   "--env-file", stream.name, "-f", str(ROOT / "compose.yml")]
        if build:
            command += ["-f", str(ROOT / "compose.build.yml")]
        output = subprocess.check_output(command + ["config", "--format", "json"], env=env)
    return json.loads(output)


class DeploymentConfigTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.configs = {target: resolved(target) for target in ("live", "test")}

    def test_both_environments_validate_and_are_isolated(self):
        for target, config in self.configs.items():
            validate(target, config)
        live, test = (self.configs[target] for target in ("live", "test"))
        for name in ("pgdata", "backend_logs"):
            self.assertNotEqual(live["volumes"][name]["name"], test["volumes"][name]["name"])
        self.assertNotEqual(live["networks"]["challenges"]["name"],
                            test["networks"]["challenges"]["name"])
        self.assertNotEqual(live["networks"]["cache"]["name"],
                            test["networks"]["cache"]["name"])

    def test_public_urls_are_supplied_at_build_time(self):
        for target in ("live", "test"):
            config = resolved(target, build=True)
            validate(target, config)
            args = config["services"]["frontend"]["build"]["args"]
            self.assertEqual(args["NEXT_PUBLIC_API_URL"], "")
            self.assertEqual(args["NEXT_PUBLIC_TERMINAL_URL"],
                             config["services"]["app"]["environment"]["TERMINAL_WS_URL"])

    def test_rejects_public_app_ports(self):
        config = copy.deepcopy(self.configs["test"])
        config["services"]["app"]["ports"][0]["host_ip"] = "0.0.0.0"
        with self.assertRaisesRegex(ValueError, "public application port"):
            validate("test", config)

    def test_rejects_published_redis(self):
        config = copy.deepcopy(self.configs["test"])
        config["services"]["redis"]["ports"] = [{"target": 6379, "published": "6379"}]
        with self.assertRaisesRegex(ValueError, "Redis must not publish ports"):
            validate("test", config)

    def test_rejects_shared_cookie_network_and_storage(self):
        for key, value in (("APP_AUTH_COOKIE_NAME", "auth_token"),
                           ("CTF_DOCKER_NETWORK_NAME", "ctf-live-challenges"),
                           ("CHALLENGES_BASE_PATH", "/opt/ctf-live/challenges")):
            config = copy.deepcopy(self.configs["test"])
            config["services"]["app"]["environment"][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                validate("test", config)

    def test_rejects_placeholder_secrets_and_mismatched_ssh_password(self):
        for value in ("replace-with-test-jwt-secret-at-least-32-bytes", "short"):
            config = copy.deepcopy(self.configs["test"])
            config["services"]["app"]["environment"]["JWT_SECRET"] = value
            with self.assertRaisesRegex(ValueError, "real.*secret"):
                validate("test", config)
        config = copy.deepcopy(self.configs["test"])
        config["services"]["terminal"]["environment"]["CTF_SSH_PASSWORD"] = "b" * 64
        with self.assertRaisesRegex(ValueError, "SSH passwords"):
            validate("test", config)

    def test_rejects_unpinned_images(self):
        config = copy.deepcopy(self.configs["test"])
        config["services"]["frontend"]["image"] = "ctf-test-frontend:latest"
        with self.assertRaisesRegex(ValueError, "commit-SHA"):
            validate("test", config)

    def test_script_rejects_invalid_inputs_without_deploying(self):
        for args in ([], ["other", SHA], ["test", "not-a-sha"]):
            result = subprocess.run(["bash", str(ROOT / "deploy.sh"), *args],
                                    text=True, capture_output=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("Usage:", result.stderr)


if __name__ == "__main__":
    unittest.main()
