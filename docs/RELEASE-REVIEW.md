# Development source release review

Project: **Linux Utils Console**, repository/folder `linux-utils-console`.
Companion: **LinuxUtils**, separate sibling checkout. This is a source-only
experimental development release, not public-server deployment approval.
Reviewed companion public snapshot: `36879f4be5180b1e2e7ce60af34c0aa6499349d3`.

## Review outcome

A coordinator review and a separate local-model review covered publication
privacy, setup documentation, authentication, script discovery, configured path
boundaries and updater transport. Proposed findings were checked independently:

* A claimed prefix-sibling escape was incorrect: Java `Path.startsWith(Path)`
  compares path components. A specific regression test confirms sibling rejection.
* Updater credentials now bypass HTTP proxies; redirects outside the configured
  local origin are rejected. This does not authenticate a hostile local listener.
* GPLv3, the development disclaimer and third-party notices are now included.
* Sibling checkout paths are resolved once by `--linux-utils-root` and stored only
  in private runtime configuration; source templates contain no machine paths.

The local-model review was a bounded source review, not independent test execution
or a penetration test. The coordinator ran the real regression/build checks.

## Verification

* 187 Java tests: authentication/roles/CSRF, command plans and ownership, path
  boundaries, plugins, observations, GPU metadata and bounded execution.
* 36 frontend tests and a production React build.
* 20 Python launcher/publication tests, including private path persistence,
  untracked-file scanning, redirect rejection and proxy bypass.
* Companion LinuxUtils baseline: 258 tests and separately verified WebUI source
  relocation. AI containers and task history were retained during relocation.
* Working candidates and isolated publication histories are scanned for common
  private paths, credentials, hardware identifiers, artifacts and author identities.

The release workflow verifies separate clean sibling clones and a local packaged
login/catalog smoke check. No real utility mutation is needed for that check.
These checks are evidence, not proof that every secret or vulnerability is absent.

## Publication boundary

Publish only the separately prepared, reviewed `public-ready` histories. Private
main branches and recovery history remain separate. No credentials, local
properties, diagnostic bundles, private plugins, models, real machine screenshots
or runtime state belong in this release. No GitHub remote, push or upload has
been performed. Follow [PUBLICATION.md](PUBLICATION.md) before the later publish.

## Known limits

Keep it on localhost. Public-server/TLS/proxy hardening is not completed. Native
scripts/plugins are trusted code with the account's permissions, not sandboxed
by Java. Initial AI installation and some privileged actions remain terminal-only.
Unavailable metrics remain unavailable; no fabricated FPS or live token counters.
Job history is process-local; durable job records, universal update/rollback and
all hardware/driver combinations are not delivered. See REQUIREMENTS.md.
