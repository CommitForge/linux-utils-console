# Host authentication checkpoint

The host uses server-side sessions and a local login page. API requests receive
401 when unauthenticated; browser navigation opens `/login`. CSRF protection
covers login, logout and state changes. Static assets keep the security headers.

Configure `DASHBOARD_USER` and exactly one of `DASHBOARD_PASSWORD` or
`DASHBOARD_PASSWORD_HASH`. Plaintext passwords require at least 12 characters and
at most 72 UTF-8 bytes. Hash configuration accepts bcrypt with cost 10 through 16.
No deployment credential has a built-in value or enters preference history.

Optional viewer and operator accounts use `DASHBOARD_VIEWER_USER` / password or
password-hash variables, and corresponding `DASHBOARD_OPERATOR_*` variables.
An optional account needs both a name and a credential. Names must be distinct.
Viewers/operators can read metrics; administration endpoints require ADMIN.
Operation routes require OPERATOR or ADMIN; deployment draining requires ADMIN.
Unknown API mutations are denied.

The default listener is loopback. `DASHBOARD_HTTPS=true` enables Secure session
cookies for a deployment with HTTPS. Cookies are HttpOnly and SameSite=Lax;
sessions expire after 30 minutes. TLS termination and any externally reachable
listener must be configured by the deployment operator.

Same-origin clients obtain `/api/session/csrf` before changing preferences.
Session/token DTOs redact their string representation so framework debug logging
does not print the token. Passwords and tokens are not stored in localStorage.

The preference HTTP API accepts only `appearance.theme` (system/light/dark) and
`appearance.density` (comfortable/compact). It requires the expected revision;
restore creates a new revision. Unknown fields and secret-value settings are
rejected. These preferences are stored metadata; the current monitoring UI does not yet apply them.
Script configuration and credentials stay outside that preference journal.
Configured script actions are a separate execution interface, described below.

## Verification and limits

Regression suites cover session/CSRF/role boundaries, command plans and job
ownership, script discovery, counter resets/gaps, AI metadata sanitization and
current-snapshot/history separation. Frontend/browser checks cover real context
field distinctions, explicit history loading, shared hardware modes, cumulative
counter deltas, device selection and desktop/mobile overflow. These checks do
not certify a deployment or replace a release review on its actual hardware.

The configuration journal requires one writer and a private OS account. Atomic
replacement is not a promise of power-loss durability; directory sync is best
effort. Java plugins run with the host's privileges. Do not install untrusted
provider JARs. The allowlist is checked before provider construction. Java plugins still need
a separate packaged-installation acceptance test, and no in-process isolation is
promised. Linux and AI collectors read measured evidence only; availability
depends on runtime permissions, drivers and native tools. Dedicated public-server
deployment and arbitrary untrusted plugin execution are not supported by this
checkpoint.
Keep this preview on localhost; this checkpoint is not a public-server security
certification.


## Trusted script adapters

Entrypoints are independently configured in private Spring properties. HTTP
requests select a registered operation and validated typed values; they cannot
supply an executable, command string, environment or working directory. Plans
expire after two minutes, belong to their requester, are single-use, and require
an explicit execution request with CSRF protection. Script content is checked
again before execution; changes require a new preview.

Jobs close stdin, remove inherited shell/Python hooks, cap output and runtime,
and support cancellation of the command tree. Two workers and a bounded queue
limit concurrency; state-changing jobs are serialized. Job output/history is
owner-scoped, bounded and held only in this process. It may contain private paths
and file contents, so diagnostic copies require a user click.

Allowed filesystem roots constrain path parameters. They are not an OS sandbox:
trusted scripts run with the dashboard user's permissions, including any Docker
access that user already has. Script dependencies, nested file access and
script-specific authorization remain the native implementation's responsibility.
Only configure reviewed scripts. No root web process or automatic sudo is used;
unadapted interactive/privileged operations remain unavailable.

The AI manager's optional command-specific `--approve` interface acknowledges
only the matching native confirmation. It does not bypass native resource,
ownership, digest, selected-model or recovery checks. Enable that adapter only
when the configured manager supports this interface. WebUI changes reuse the
configured Compose service; failed downloads or changed tags prevent activation.
The source relocation was verified on an existing local WebUI deployment with its image, secret and data preserved; that is not acceptance of upgrading to a different WebUI version.


## Publication boundary

Private properties, runtime `.env`/deployment data, model selections, credentials,
reports and diagnostics stay outside both source repositories. The dashboard
shows resolved script paths only to authenticated operators; those runtime paths
must not be copied into public screenshots, issues or committed documentation.
See [publication checks](PUBLICATION.md). They report categories and locations
without printing matched values, but cannot prove that source or history is
free of personal data. Review Git author identities as well as file contents.

## Local update transport

The managed updater talks only to its configured IPv4 loopback origin. It disables
HTTP proxies and rejects redirects to other hosts, schemes or ports before
following them. It drains only while the managed user service is active. This is
a trusted-local-account deployment: a hostile process able to impersonate that
local listener or control the account is outside its security boundary. The
loopback transport is not authenticated TLS or a defence against a compromised
host. Do not expose this launcher as a public remote administration service.
