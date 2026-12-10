# Checkout and first run

Project: **Linux Utils Console**. Suggested GitHub repository and folder:
`linux-utils-console`. Companion repository/folder: `linux-utils`.
Both are separate source repositories. Neither embeds private plugins, models,
accounts or machine-specific configuration.

## 1. Get both repositories

After the maintainer publishes them, replace `YOUR_GITHUB_OWNER` below. These are
intended repository names, not claims that public repositories already exist.

```sh
GITHUB_OWNER=YOUR_GITHUB_OWNER
mkdir -p workspace
cd workspace
git clone "https://github.com/${GITHUB_OWNER}/linux-utils.git" linux-utils
git clone "https://github.com/${GITHUB_OWNER}/linux-utils-console.git" linux-utils-console
cd linux-utils-console
```

Keep this sibling layout, or pass your trusted checkout using
`--linux-utils-root`. Do not clone private development history into a public repo.
No script, model or service is installed merely by cloning or starting the monitor.

## 2. Build from source

Use a JDK 21+, Node.js 22.12+ or a supported newer LTS, npm, Python 3 and Git.
Check `java -version`, `node --version`, `npm --version`, and `python3 --version`.
First builds need Internet access to public Maven/npm registries. No account,
private registry or paid API is required. Native utilities have their own
prerequisites; Docker/GPU drivers are optional until those features are used.

```sh
npm --prefix ui ci
npm --prefix ui test
npm --prefix ui run build:server
./mvnw package
python3 -m unittest discover -s scripts -p 'test_*.py'
python3 ../linux-utils/scripts/development/publication_check.py
```

The Maven wrapper verifies its Maven download using the committed SHA-256.
Keep `ui/package-lock.json`; the UI build copies its fresh assets into Spring's
static resources. The executable is
`dashboard-app/target/dashboard-app-0.1.0-SNAPSHOT.jar`.
Do not publish `node_modules`, Maven caches, build logs or local configuration.

## 3. Start the local dashboard

On Linux with a systemd user session, as your ordinary user, run:

```sh
python3 scripts/local-console.py install \
  --jar dashboard-app/target/dashboard-app-0.1.0-SNAPSHOT.jar \
  --linux-utils-root ../linux-utils
python3 scripts/local-console.py credentials
python3 scripts/local-console.py status
```

Open **http://127.0.0.1:8095/**. The username is `admin`; the generated password is
printed only by the explicit `credentials` command. There is no shared/default
password. Startup may take a few seconds. Logs: `journalctl --user -u
linux-utils-console.service -n 50 --no-pager` (review before sharing).

The launcher saves the resolved companion path and credentials under the private
XDG state directory, default `${HOME}/.local/state/linux-utils-console`. Nothing
machine-specific is written into either checkout. It installs and enables a
systemd **user** service; no root web process, sudo, system-wide service or user
lingering is enabled. Moving the companion checkout requires reinstalling with
its new path. Use `--port 8096` for a port conflict and `--java /path/to/java`
for an explicit JDK. Stop/start with `local-console.py stop` / `start`.

## 4. Enable only the actions you need

Metrics work without folder grants. For file/project actions, explicitly permit
an existing narrow directory with `--allowed-root /path/to/work-files`; repeat
for more folders. A checkout is trusted executable code, not an OS sandbox.
Never grant the whole filesystem or run the dashboard as root.

For advanced settings, copy `docs/scripts.properties.example` to a private file
outside both checkouts, edit it and supply `--properties /path/to/private.properties`
on installation. Folder grants belong either in that file or in `--allowed-root`
options, not both. Existing credentials and omitted configuration are retained
on updates. No jobs may be active when installing an update.

`--linux-utils-root` sets the canonical WebUI Compose source path automatically.
WebUI still requires its own setup, private `.env`, existing isolated inference
network and data directory: see `linux-utils/scripts/ai/webui/README.md`.
AI installation remains a separate reviewed terminal wizard; running the monitor
does not install AI or grant project write access. Unsupported metrics say why
instead of displaying invented values. Actions show the selected script and all
lookup locations. Read-only actions use one-click Run; changes require a preview
and confirmation. Privileged and unsupported actions remain terminal-only.

## 5. Updating and remote access

Review and pull both repositories, repeat the build/tests, then repeat install.
Keep private settings and data; back up them independently. Script interfaces
must remain compatible; use the companion revision named in the release notes.
There is no automatic upstream update, rollback or public-server deployment.

This is a development/concept release, provided AS IS. Keep it on localhost.
The local launcher is intentionally unsuitable for exposing a server directly;
HTTPS, role/account provisioning, proxy/network limits and deployment review are
separate work. Read [SECURITY.md](SECURITY.md), [REQUIREMENTS.md](REQUIREMENTS.md)
and [the disclaimer](../DISCLAIMER.md) before enabling real system changes.
