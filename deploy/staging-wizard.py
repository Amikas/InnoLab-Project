#!/usr/bin/env python3
"""Open the on-demand staging site through a private SSH SOCKS tunnel."""

import argparse
import os
import shlex
import shutil
import socket
import subprocess
import sys
import time


SSH_TARGET = "student@inno1-bif3-p1-w25.cs.technikum-wien.at"
SSH_HOST = SSH_TARGET.split("@", 1)[1]
SOCKS_HOST = "127.0.0.1"
SOCKS_PORT = 1080
SOCKS_ADDRESS = "127.0.0.1:1080"
STAGING_URL = "http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777"
CONFIG_NAME = "ctf-staging-wizard"
TUNNEL_TIMEOUT = 60
FIREFOX_USER_JS = (
    'user_pref("network.proxy.type", 1);\n'
    'user_pref("network.proxy.socks", "127.0.0.1");\n'
    'user_pref("network.proxy.socks_port", 1080);\n'
    'user_pref("network.proxy.socks_version", 5);\n'
    'user_pref("network.proxy.socks_remote_dns", true);\n'
    'user_pref("network.proxy.no_proxies_on", "localhost,127.0.0.1");\n'
)


class WizardError(Exception):
    """An expected failure with a message suitable for the user."""


class Browser:
    def __init__(self, family, path):
        self.family = family
        self.path = path

    @property
    def name(self):
        return "Firefox" if self.family == "firefox" else "Chrome"


def config_root():
    """Return the per-platform directory for wizard-owned browser profiles."""
    if sys.platform == "win32":
        base = os.environ.get("APPDATA") or os.path.expanduser("~")
    elif sys.platform == "darwin":
        base = os.path.join(os.path.expanduser("~"), "Library", "Application Support")
    else:
        base = os.environ.get("XDG_CONFIG_HOME") or os.path.join(
            os.path.expanduser("~"), ".config"
        )
    return os.path.join(base, CONFIG_NAME)


def browser_paths(family):
    """Find one browser family on PATH and in its standard install locations."""
    if family == "firefox":
        names = ("firefox", "firefox-esr")
        mac_path = "/Applications/Firefox.app/Contents/MacOS/firefox"
        windows_paths = (
            ("PROGRAMFILES", "Mozilla Firefox", "firefox.exe"),
            ("PROGRAMFILES(X86)", "Mozilla Firefox", "firefox.exe"),
        )
    else:
        names = ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser")
        mac_path = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
        windows_paths = (
            ("PROGRAMFILES", "Google", "Chrome", "Application", "chrome.exe"),
            ("PROGRAMFILES(X86)", "Google", "Chrome", "Application", "chrome.exe"),
        )

    paths = []
    for name in names:
        found = shutil.which(name)
        if found:
            paths.append(found)

    if sys.platform == "darwin" and os.path.exists(mac_path):
        paths.append(mac_path)

    if sys.platform == "win32":
        for parts in windows_paths:
            base = os.environ.get(parts[0])
            if base:
                path = os.path.join(base, *parts[1:])
                if os.path.exists(path):
                    paths.append(path)

    return paths


def detect_browsers():
    """Return supported browsers, preserving detection order and removing duplicates."""
    browsers = []
    seen = set()
    for family in ("firefox", "chrome"):
        for path in browser_paths(family):
            key = os.path.normcase(os.path.realpath(path))
            if key not in seen:
                seen.add(key)
                browsers.append(Browser(family, path))
    return browsers


def ask(question, default):
    """Ask one plain-text question, showing the default in brackets."""
    try:
        answer = input("{} [{}]: ".format(question, default)).strip()
    except EOFError:
        raise WizardError("Input ended before the wizard could finish.")
    return answer or default


def choose_browser(browsers):
    if not browsers:
        raise WizardError(
            "No supported browser found. Only Firefox and Chrome (including Chromium) are supported."
        )

    print("Supported browsers found:")
    for number, browser in enumerate(browsers, 1):
        print("  {}) {} - {}".format(number, browser.name, browser.path))

    while True:
        answer = ask("Choose a browser", "1")
        if answer.isdigit() and 1 <= int(answer) <= len(browsers):
            return browsers[int(answer) - 1]
        print("Enter a number between 1 and {}.".format(len(browsers)))


def check_reachable():
    try:
        with socket.create_connection((SSH_HOST, 22), timeout=5):
            pass
    except OSError:
        raise WizardError("Cannot reach the FH server. Connect the FH VPN and run again.")


def check_ssh():
    ssh = shutil.which("ssh")
    if ssh:
        return ssh
    if sys.platform == "win32":
        raise WizardError(
            "ssh was not found on PATH. On Windows, install the OpenSSH client "
            "via Settings > Optional features."
        )
    raise WizardError("ssh was not found on PATH. Install an OpenSSH client and try again.")


def profile_path(browser, root):
    folder = "firefox-profile" if browser.family == "firefox" else "chrome-profile"
    return os.path.join(root, folder)


def profile_file(browser, profile):
    if browser.family == "firefox":
        return os.path.join(profile, "user.js")
    return None


def prepare_profile(browser, root):
    """Create the dedicated proxy profile. The user's real profile is never used."""
    profile = profile_path(browser, root)
    try:
        os.makedirs(profile, exist_ok=True)
        user_js = profile_file(browser, profile)
        if user_js:
            with open(user_js, "w", encoding="ascii", newline="\n") as stream:
                stream.write(FIREFOX_USER_JS)
    except OSError as error:
        raise WizardError(
            "Cannot create the browser profile at {}: {}".format(
                profile, error.strerror or error
            )
        )
    return profile


def browser_command(browser, profile):
    if browser.family == "firefox":
        return [browser.path, "-profile", profile, "-no-remote", STAGING_URL]
    return [
        browser.path,
        "--user-data-dir={}".format(profile),
        "--proxy-server=socks5://{}".format(SOCKS_ADDRESS),
        "--no-first-run",
        "--no-default-browser-check",
        STAGING_URL,
    ]


def probe_socks():
    """Return 'socks', 'other' or 'closed' for the local SOCKS port."""
    try:
        connection = socket.create_connection((SOCKS_HOST, SOCKS_PORT), timeout=1)
    except OSError:
        return "closed"

    try:
        connection.settimeout(1)
        connection.sendall(b"\x05\x01\x00")
        reply = connection.recv(2)
    except OSError:
        return "other"
    finally:
        connection.close()

    if reply[:1] == b"\x05":
        return "socks"
    return "other"


def stop_process(process):
    if process.poll() is not None:
        return
    try:
        process.terminate()
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        process.kill()
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            pass
    except OSError:
        pass


def ensure_tunnel(ssh):
    """Reuse a working SOCKS proxy or start ssh, then wait for the proxy to answer."""
    state = probe_socks()
    if state == "socks":
        print("Using the SOCKS proxy already listening on {}.".format(SOCKS_ADDRESS))
        return None
    if state == "other":
        raise WizardError("port 1080 is in use by something else")

    print("Starting the SSH tunnel. Enter your SSH password or key passphrase if asked.")
    try:
        process = subprocess.Popen([ssh, "-N", "-D", SOCKS_ADDRESS, SSH_TARGET])
    except OSError as error:
        raise WizardError(
            "Could not start ssh: {}".format(error.strerror or error)
        )

    try:
        deadline = time.monotonic() + TUNNEL_TIMEOUT
        while time.monotonic() < deadline:
            if process.poll() is not None:
                raise WizardError(
                    "The SSH command exited before the tunnel was ready. "
                    "Check your SSH login and try again."
                )
            if probe_socks() == "socks":
                return process
            time.sleep(0.5)
        raise WizardError(
            "Timed out waiting for the SSH tunnel on {}.".format(SOCKS_ADDRESS)
        )
    except BaseException:
        stop_process(process)
        raise


def launch_browser(browser, command):
    try:
        return subprocess.Popen(
            command, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
        )
    except OSError as error:
        raise WizardError(
            "Could not launch {}: {}".format(browser.name, error.strerror or error)
        )


def watch(browser_process, tunnel_process):
    """Wait until the tester presses Ctrl-C, the browser exits, or the tunnel dies."""
    while True:
        if browser_process is not None and browser_process.poll() is not None:
            print("Browser closed.")
            return
        if tunnel_process is not None and tunnel_process.poll() is not None:
            print("The SSH tunnel ended.")
            return
        time.sleep(0.5)


def format_command(command):
    if sys.platform == "win32":
        return subprocess.list2cmdline(command)
    return shlex.join(command)


def run():
    check_reachable()
    ssh = check_ssh()
    browser = choose_browser(detect_browsers())
    root = config_root()
    profile = prepare_profile(browser, root)
    command = browser_command(browser, profile)

    tunnel = ensure_tunnel(ssh)
    try:
        print("Opening {} at {}.".format(browser.name, STAGING_URL))
        browser_process = launch_browser(browser, command)
        if tunnel is not None:
            print(
                "Staging is open in {}. Keep this window open; "
                "press Ctrl-C to stop the tunnel.".format(browser.name)
            )
        else:
            print(
                "Staging is open in {}. Keep this window open; press Ctrl-C "
                "when you are done.".format(browser.name)
            )
        watch(browser_process, tunnel)
    finally:
        if tunnel is None:
            print("Leaving the existing SOCKS proxy running.")
        else:
            print("Stopping the SSH tunnel.")
            stop_process(tunnel)
    return 0


def dry_run():
    browsers = detect_browsers()
    if not browsers:
        raise WizardError(
            "No supported browser found. Only Firefox and Chrome (including Chromium) are supported."
        )

    browser = browsers[0]
    root = config_root()
    profile = profile_path(browser, root)
    ssh = shutil.which("ssh") or "ssh"

    print("Dry run: nothing will be created or launched.")
    print("")
    print("Detected browsers:")
    for number, found in enumerate(browsers, 1):
        print("  {}) {} - {}".format(number, found.name, found.path))
    print("")
    print("First detected browser: {} ({})".format(browser.name, browser.path))
    print("Profile directory: {}".format(profile))
    user_js = profile_file(browser, profile)
    if user_js:
        print("Profile file: {}".format(user_js))
        print("user.js contents:")
        for line in FIREFOX_USER_JS.splitlines():
            print("  " + line)
    print("")
    print("The profile directory would be created if missing.")
    print("Commands that would run:")
    print("  " + format_command([ssh, "-N", "-D", SOCKS_ADDRESS, SSH_TARGET]))
    print("  " + format_command(browser_command(browser, profile)))
    print("")
    print(
        "If a SOCKS proxy is already listening on {}, the ssh command "
        "would be skipped and the proxy left running.".format(SOCKS_ADDRESS)
    )
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Open the on-demand staging site through an SSH SOCKS tunnel."
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="show detected browsers, profile files and commands without running them",
    )
    args = parser.parse_args(argv)

    try:
        if args.dry_run:
            return dry_run()
        return run()
    except WizardError as error:
        print(str(error), file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("")
        return 0


if __name__ == "__main__":
    sys.exit(main())
