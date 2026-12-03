# Staging access wizard — design

## Intent

Testers currently need a hand-rolled SSH SOCKS tunnel plus a manually
configured browser profile to reach the on-demand staging site
(`http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777`). That setup is not
written down anywhere and is too fiddly for the Sprint 5 real-user sessions.
The wizard turns it into one guided run: ask, configure, open, done.

## Goals

- One self-contained file a tester can be handed; no downloads, no pip, no
  assets.
- Interactive: prompts for what it cannot detect, one question at a time,
  sensible defaults.
- Detects the tester's installed browser and configures *that* browser;
  Firefox and Chrome (Chromium included) only, per team decision.
- Launches the browser at the staging URL with the SOCKS5 proxy applied to
  that browser only. The tester's normal browsing profile is never modified.
- Reuses the generated proxy profile on later runs.
- Cleans up the tunnel on exit (Ctrl-C included).

## Non-goals

- Changing system-wide proxy settings.
- Edge, Brave, Safari or any browser beyond Firefox and Chrome.
- Server-side changes (Nginx, port 57777, tunnel itself stay as they are).
- Managing SSH credentials: the tester's own SSH login to the server is
  assumed; the wizard delegates to the system `ssh` and its normal
  key/password/agent handling.

## Constraints

- Runs on Linux, macOS and Windows 10+ (OpenSSH client ships with Windows).
- Python 3.8+, standard library only.
- FH VPN must be connected; the wizard checks reachability up front and says
  so plainly if it is not.

## Approaches considered

1. **Bash + browser recipes.** Leanest, but Windows has no bash. Rejected:
   "all kinds" of OS.
2. **Two scripts (bash + PowerShell).** Works everywhere, but every future
   change has to be made twice and the two drift. Rejected.
3. **Single Python 3 file, stdlib only.** One artifact, one source of truth,
   all three OSes, `subprocess` launches browsers and `ssh` uniformly.
   **Chosen.**

## How it works

- **Reachability check** first: can we reach the SSH host? If not, the message
  is "connect the FH VPN and run again", not a traceback.
- **Browser detection:** PATH lookup for `firefox`, `firefox-esr`,
  `chrome`/`google-chrome`/`chromium`, plus platform-standard install
  locations (Program Files, /Applications, /usr/bin…). A picker lists what was
  actually found; nothing found means an explanation and exit, not a crash.
- **Proxy setup, per engine:**
  - Firefox: a dedicated profile directory (under the platform config dir)
    with a `user.js` setting `network.proxy.type=1`, SOCKS host/port,
    `socks_version=5`, `socks_remote_dns=true`. Launched with `-profile <dir>`.
  - Chrome: `--user-data-dir=<dedicated dir>` plus
    `--proxy-server=socks5://127.0.0.1:1080`.
  - The tester's default profile is never touched.
- **Tunnel:** `ssh -N -D 127.0.0.1:1080 student@inno1-bif3-p1-w25.cs.technikum-wien.at`
  in the background; the wizard waits until the SOCKS port accepts
  connections before launching the browser.
- **Exit:** kills the tunnel on Ctrl-C and on normal exit; the generated
  browser profile stays for next time.
- **Docs:** a short "reach the test site" section in `docs/on-demand-staging.md`
  pointing at the wizard.

## Left to the builder

Prompt wording, exact detection order, and the profile directory layout
(`~/.config/ctf-staging-wizard` / `%APPDATA%\ctf-staging-wizard`).
