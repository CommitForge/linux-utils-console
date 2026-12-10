# Dashboard requirements and delivery checklist

A parser, placeholder, API contract or disabled button alone does not count as a
working capability. This table distinguishes delivered code from remaining
acceptance and deployment work. Hardware-dependent readings remain unavailable
when their collector cannot obtain a real observation.

| Requirement | Current delivery | Remaining acceptance or limits |
|---|---|---|
| Java/Spring Boot, Maven, React; few dependencies | Runnable host, plain Java plugin API, isolated React client | Keep shared domain/API independent of the client |
| Reusable framework; public/private plugins | API contracts, explicit allowlist before provider construction, separate synthetic example | Standalone external JAR built and verified with empty/explicit allowlists; plugins remain trusted in-process code |
| Graphical current data; explanations/history optional | Grouped responsive panels, device selectors, info details, explicit retained-history load; one current-snapshot request | Installed localhost release verified on actual host at desktop/mobile sizes; additional hardware combinations remain open |
| Login, roles, server security | Sessions, login/CSRF, viewer/operator/admin, loopback user service | Public-server/TLS/proxy review; no root web service |
| CPU, RAM, swap, filesystem capacity | Linux counter/memory/capacity collectors; JVM observations separately named | Scope is UNKNOWN unless operator establishes namespace coverage; free RAM is not available RAM |
| GPU/VRAM, temperatures/fans/power; AMD/NVIDIA | DRM/hwmon and bounded NVIDIA query; generic runtime detection | Real acceptance on each supported driver/hardware combination; absent signals remain unavailable |
| Network and disk I/O | Per-device byte counters/rates, real elapsed time, reset/gap handling | No invented aggregate across virtual/physical or stacked devices |
| AI model/runtime/version/resources | Native read-only probe, installed/running model facts, GPU allocation and resource safeguards | Allocation is not utilization; unavailable runtime facts remain unknown |
| AI tokens/sec and request timing | Observed input/output timing and tokens/sec, actual request timestamps | No prompt/response capture; newest completed request is not a live token counter |
| Context visibility | Configured, loaded and occupied values remain distinct | Occupied requires live slot/cache evidence; request token totals alone do not establish it |
| Shared Gaming/AI monitor | Same system/GPU measurements in both views; viewing does not change services | No FPS without a real collector; dedicated benchmark comparison/session recording remains open |
| Cumulative graphs on demand | Explicit counter-delta graphs with coverage; gaps/resets excluded | Loaded bounded window only; arbitrary saved comparison windows remain open; never sum gauge percentages |
| System/AI configuration | Current resource facts plus native settings actions | Appearance preferences are stored metadata and not yet applied by the UI |
| Context/model/memory/CPU/cache and safeguards | Native tools reused through typed previews/jobs; configured target/stop/critical values visible | Settings requiring stopped services preserve that condition; finish active work before restart |
| Model/service install/start/stop/update | LinuxUtils/native manager actions, resource and command approval guards | Initial installation remains a terminal wizard; workspace creation has explicit authenticated plans; no implicit approval |
| Update checking for every component | Configured-tag and official latest-release checks for supported AI components; WebUI image checks | No universal component update activation; unknown latest remains unknown |
| LinuxUtils execution | Registered typed adapters, script discovery, previews, bounded jobs | Interactive/privileged functions remain terminal-only or disabled until a reviewed interface exists |
| AI deployment and WebUI lifecycle | Installer/restriction entrypoints discoverable; native manager/workspace and Compose lifecycle adapters | Native wizard required for initial setup; command-bound approved workspace creation supports read-only/write and RAM; real WebUI replacement requires deployment acceptance |
| Each script configurable | Independent private Spring properties; fixed relative repository lookup and visible lookup evidence | Administrator trusts selected checkout; properties take effect after restart |
| LinuxUtils coverage | File compare/rounds, photo candidate report, IP review/save, firmware check, CPU sampling; native script reuse | Photo organization supports separate preview/apply plans; privileged RAM mounting and firmware installation remain terminal-only |
| Job visibility/diagnostics | Bounded output, timeout/cancel, owner-scoped process history, explicit diagnostic copy, deployment drain | Output may contain selected paths/file contents; durable job history is not implemented |
| Code reuse / little duplication | Common executor and telemetry API; utilities live only in LinuxUtils | Do not reimplement script semantics in Java; extend registered interfaces instead |
| Publishable two-repository source | Generic paths/configuration; read-only publication scanner and fixtures; private state ignored | Review reachable history/author identities, artifacts and private denylist before publishing; scan is not certification |
| Local deployment / progress | User service, retained credentials/configuration, build identity, active-job upgrade refusal | Local package passed 187 Java tests and installed desktop/mobile browser checks; no public-server deployment claimed |

Execution uses fixed registered commands, validated parameters, expiring
single-use plans and authenticated bounded jobs. Browser callers cannot supply
commands, argv templates, environment, executable paths or working directories.
Native script authorization remains authoritative.

Read [script discovery](SCRIPT-DISCOVERY.md), [system metric semantics](SYSTEM-METRICS.md)
and [security limits](SECURITY.md) before deployment. No claim is made that every
original framework feature or public-server acceptance item is finished.

## Verified integration boundaries

The packaged host now loads explicitly selected external JARs through Boot
PropertiesLauncher. Providers declare a metadata identity before their constructor
runs; an empty allowlist does not construct providers. The standalone synthetic
example is built against the public API and verified in a disposable authenticated
host with both an empty and an explicit allowlist. It is not a live sensor.

AI request rates are collected from numeric runner timing pairs; configured,
loaded and observed cache context are separate. A model being resident does not
make its last request fresh. Completed-request timestamps stay visible. Missing
or unsupported telemetry stays unavailable, and no diagnostic stores prompts.

Software release checking is implemented for supported components. Automatic
activation of a new AI software image is still unavailable: the existing native
protection upgrade retains the installed image and must not be presented as a
software-version upgrade. Data migration/rollback and new image compatibility
require a separately tested path. The current wizard installs reviewed catalog
versions; upstream availability alone does not approve their activation.


## Action usability acceptance

The installed Actions flow uses seven shared LinuxUtils display groups, purpose
sections with at most nine actions, inline forms, runtime/default values and
browser-local last-executed inputs per user. Editable suggestions and typed bounds
come from the script catalog/runtime. Read-only actions run in one click through
a fresh server plan; mutations retain explicit confirmation. Desktop/mobile browser
acceptance exercises real read-only commands, confirms changes do not execute at
review time, and verifies remembered values after reload. GPU card labels and
device selectors include runtime-detected hardware model names.
