# Script repositories and discovery

The dashboard and LinuxUtils are separate repositories. Install the reviewed LinuxUtils checkout beside this repository, or configure its root in a private properties file. No installer is downloaded or run automatically.

For each registered entrypoint, lookup uses:

1. `dashboard.scripts.<entrypoint>` when configured. Relative overrides resolve against the base below; an invalid override fails closed and never falls back.
2. `dashboard.scripts.linux-utils-root`, if configured.
3. `../linux-utils`, `../LinuxUtils`, `../linux-utils/LinuxUtils`, `linux-utils`, `LinuxUtils`, and `linux-utils/LinuxUtils`, relative to `dashboard.scripts.base-dir`.

The base defaults to the application's working directory (`user.dir`). The local installer accepts `--linux-utils-root ../LinuxUtils`, resolves it once and stores the stable root privately; this works even when the service working directory differs from the checkout. Advanced service deployments may set a stable base or explicit root in private properties. The lookup never walks directories or scans the disk. Only fixed registered filenames are tried. Symbolic links in an entrypoint or its parents, unreadable/nonregular files, and files over 2 MiB are rejected. Repository contents must be trusted by the administrator; discovery does not certify third-party code.

Open **Actions → category → ⓘ Script location** to see every attempted path, the selected path, its source, and the override property. Missing entries remain visible with a reason. Configuration and selection are established at application startup; restart after changing properties or installing a missing script. A plan still hashes its selected script, and execution revalidates the hash and allowed input folders.

The AI entrypoints live in `LinuxUtils/scripts/ai/local-agent/`:

| Property suffix | Entrypoint |
| --- | --- |
| `ai-manager` | `manage-agent.sh` |
| `ai-installer` | `install-agent.sh` |
| `ai-restrict` | `restrict-agent.sh` |
| `ai-operations` | `agent-operations.py` |
| `ai-monitor` | `agent-monitor.py` |
| `webui-manager` | `webui-api.py` |

The GUI exposes native model, service, context, memory, cache, workspace verification, and WebUI adapters. Initial installation requires its native terminal wizard. Restricted-workspace creation can use explicit authenticated, command-bound plans as described below; the dashboard never grants project WRITE access implicitly. KV precision is saved while services are stopped; **Apply saved KV cache** runs the native guarded container upgrade and leaves services stopped. Resume AI when ready.

Keep actual host paths, private deployment configuration, allowed folders, credentials, runtime model selections, and local configuration outside both repositories. Portable WebUI Compose source belongs to LinuxUtils; its private `.env` and data stay outside Git. `scripts.properties.example` documents portable placeholders; it is not a host configuration. Configuring `dashboard.adapters.ai-explicit-approval=true` is appropriate only for the reviewed manager with its command-bound `--approve` interface.

Photo archiving has separate **Preview photo archive copies** (read only) and **Copy photos into date archive** (mutation) actions. Both require explicit source/archive folders within configured allowed roots. The copy action retains originals and uses the reviewed native non-overwriting, SHA256-verified copy implementation. Both actions cap native source/archive inspection at 10,000 filesystem entries before hashing or copying. Preview never auto-applies. Run the separate preview and inspect its report before approving copies.

**Workspace** has distinct read-only/writable and direct/RAM start actions. The RAM capacity defaults to 2 GiB and is bounded to 1–64 GiB in the GUI. A plan includes the exact project, access and storage grant; execution calls only `--approve WORKSPACE open PROJECT [--write] [--ram GiB]`. Native scanners and Docker boundary checks still run. Mismatched existing resources are refused; no replacement/removal is implied. These actions start containers without opening a host desktop editor. **Connect restricted editor** supplies the correctly quoted local terminal command. **Finish and sync RAM workspace** is the explicit approved write-back action; nothing syncs automatically after an AI task. Native conflict checks and recovery copies remain active. Discarding RAM edits continues to require the native interactive DISCARD confirmation.

Approved workspace starts use four explicit read-only/writable and direct/RAM
choices. Each requires a reviewed original project path; RAM defaults to 2 GiB.
The GUI passes a command-bound WORKSPACE approval to the existing native checks,
starts verified containers headlessly and never removes a mismatched workspace.
Connect the separate restricted editor explicitly afterward. Finish-and-sync
requires the expected original project path again and refuses a changed project
before stopping or writing. No automatic task-completion synchronization occurs.


## Action layout and form values

The optional fixed entrypoint `action-catalog` resolves to
`scripts/dashboard-actions.json` in LinuxUtils. It owns display groups, sections,
order and suggested values. The same per-script override mechanism applies through
`dashboard.scripts.action-catalog`. It never supplies commands or permissions; a
missing/invalid file falls back to the adapter's existing display categories.

Forms expand inside the chosen action. Read-only Run obtains and immediately
executes a fresh server plan after one click; CSRF, roles, input validation, plan
ownership/expiry and script revalidation still apply. Mutations show the plan and
require Confirm & run. Runtime settings prefill AI parameters where reported.
The context command discovers the actual model limit rather than submitting an
assumed maximum; unrecognized models require the native verified-limit workflow.

Last executed, validated non-secret inputs are saved in browser local storage
under the signed-in username and this origin. Paths can be included. The info
control explains storage and provides Forget saved values; Reset to defaults
restores reported runtime/default values for one action. Stored values are bounded
and never become shell command strings or server configuration. Suggestions remain
editable hints; server/native bounds are authoritative.
