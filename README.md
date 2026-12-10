# Linux Utils Console

**Development/concept version.** Provided AS IS, without warranty; use at your own risk.
See [the development disclaimer](DISCLAIMER.md), [GPLv3 license](LICENSE), and
[third-party notices](THIRD-PARTY-NOTICES.md).

Project/repository name: **`linux-utils-console`**. Companion scripts: **`linux-utils`**.
Start with [checkout and first run](docs/QUICKSTART.md).

A Java 21+ / Spring Boot and React dashboard for Linux system monitoring and
reviewed LinuxUtils actions. The Java application and shell/Python utilities live
in separate repositories. Neither repository needs machine-local configuration
or credentials committed to Git.

The monitor shares CPU, available RAM, swap, filesystem capacity, GPU/VRAM,
temperatures, fans, power, network and disk I/O readings between System, AI and
Gaming views. Sources are detected at runtime; unsupported observations remain
unavailable. The AI panel reads the running model, request throughput, resource
limits and configured/loaded/occupied context separately. Request speeds retain
their actual completion time; an old request is not a live token counter.

Current values are the default. Charts grow from observations in the current
tab. Retained history, statistics, cumulative byte transfers and explanations
are requested explicitly. Cumulative graphs use measured counter increments;
missing intervals and resets stay missing. See [telemetry scope and sources](docs/SYSTEM-METRICS.md).

Actions reuse native scripts through typed forms, expiring previews and bounded
jobs. Discovery reports where each script was found and every location tried.
Initial AI installation keeps its native interactive consent. Restricted workspace
creation supports explicit read-only/write and direct/RAM plans; finish-and-sync
requires the matching source project. Privileged or unsupported interfaces stay
visibly unavailable.

## Download version 0.1

The [v0.1 release](https://github.com/CommitForge/linux-utils-console/releases/tag/v0.1)
provides a prebuilt executable JAR and a Linux package with the local launcher,
licenses and installation instructions. Java 21+ and Python 3 are required;
Node/npm/Maven are only needed when building source. See [binary installation](docs/BINARY-INSTALL.md).
This is an experimental development release, with no production-server assurance.

## Build

A JDK 21+, Node.js 22.12+ (or a supported newer LTS), npm, Python 3 and Git are required.
The optional local service requires Linux with a systemd user session. Docker and
working GPU drivers are needed only for the corresponding native AI/WebUI actions.
The Maven wrapper verifies its downloaded Maven distribution with a pinned hash.

```sh
cd ui
npm ci
npm test
npm run build:server
cd ..
./mvnw package
```

The executable is `dashboard-app/target/dashboard-app-0.1.0.jar`.
Reviewed React assets are included in Maven packaging. Rebuild them after changing
frontend source. Backend tests run during `package`; do not skip them for a release.

## Install both repositories

Clone the dashboard and the reviewed LinuxUtils repositories from their published
locations into sibling folders named `linux-utils-console` and `linux-utils`.
No utility is downloaded or run automatically by the dashboard.

```text
workspace/
  linux-utils-console/
  linux-utils/
    scripts/ai/local-agent/
```

The application tries fixed relative locations, an optional configured LinuxUtils
root and exact per-script overrides. See [script discovery](docs/SCRIPT-DISCOVERY.md)
for the complete order and [properties example](docs/scripts.properties.example)
for deployment settings. **Actions → category → ⓘ Script location** shows the
selected script, lookup paths and override property. Missing scripts stay visible.
The dashboard never recursively searches the disk for executables.

Run the native AI installer from a local terminal when needed:

```sh
bash ../linux-utils/scripts/ai/local-agent/install-agent.sh
bash ../linux-utils/scripts/ai/local-agent/restrict-agent.sh configure
```

Review LinuxUtils' own installation prerequisites and backend options first.
Native setup, project access consent and restriction verification remain
responsibilities of the native tools; configuring a script does not sandbox it.

## Local desktop deployment

Run as your ordinary desktop user, without sudo. The launcher installs a systemd
user service, binds to `127.0.0.1:8095`, and creates a random admin password in a
private runtime directory outside this repository. A systemd user session is
required. It enables the service for future user sessions without enabling
lingering or exposing a network listener.

The `--linux-utils-root` option resolves the companion checkout once and saves
its absolute location only in private runtime settings, including the canonical
WebUI Compose path. Use `--allowed-root` for each permitted action folder. Without
folder grants, monitoring works and filesystem actions remain unavailable. For
advanced settings, copy the properties example outside both checkouts; configure
folder grants either there or with launcher options. Keep actual paths and
credentials in that private location.

```sh
python3 scripts/local-console.py install --jar dashboard-app/target/dashboard-app-0.1.0.jar --linux-utils-root ../linux-utils
# Optional: add --properties /path/to/private.properties for reviewed settings.
# Optional: add --allowed-root /path/to/work-files to permit file actions.
python3 scripts/local-console.py credentials
python3 scripts/local-console.py status
```

Use `--java /path/to/java` or `--port 8096` when needed. Install again to update;
credentials and settings are retained. The updater refuses replacement while
jobs are active. The service has a 768 MiB memory cap and runs with this user's
permissions; it is not a sandbox for plugins or scripts.

```sh
python3 scripts/local-console.py stop
python3 scripts/local-console.py start
```

Open the printed localhost URL and sign in as `admin`. The installed private
`application-local.properties` stays outside Git. Restart the user service after
changing script configuration. Script path properties are startup configuration,
never browser-supplied commands.

Actions require ADMIN or OPERATOR, fresh CSRF evidence and a single-use two-minute
plan. Read-only Run creates and executes its plan in one click; mutations show a
preview and require Confirm & run. Jobs have time/output/concurrency limits, owner-scoped
history and cancellation. Output may include supplied paths and file contents;
copy diagnostics only when intended. Job history covers this running process.

The AI manager's optional `--approve TOKEN` adapter requires
`dashboard.adapters.ai-explicit-approval=true` and a compatible reviewed native
manager. Native ownership, resource and recovery guards remain authoritative.
WebUI management reuses an explicitly configured Compose deployment; it does not
bundle or expose a Docker daemon.

## Publication and limits

Run the [publication checks](docs/PUBLICATION.md) before publishing source or
history. Keep private configuration, reports, model state and credentials outside
both repositories. This source guardrail does not certify third-party utilities,
Git history, Docker images or a server deployment.

Keep the preview on localhost until the deployment security review is complete.
See [security boundaries](docs/SECURITY.md), the accurate
[requirements checklist](docs/REQUIREMENTS.md), and the
[removed implementation recovery list](docs/REMOVED.md). Missing telemetry,
unsupported actions and unfinished framework work are explicitly recorded.
