# Linux Utils Console 0.1 — binary installation

Development/concept release, GPL-3.0-only, provided AS IS with no warranty.
See LICENSE, DISCLAIMER.md and THIRD-PARTY-NOTICES.md included with the package.
Version 0.1 uses Maven artifact version 0.1.0; the GitHub tag is `v0.1`.

## Requirements

Linux, JDK/Java 21+, Python 3 and a systemd user session for the managed service.
No Maven, Node.js or npm is needed to run the prebuilt package. Native AI/WebUI
functions additionally need the reviewed companion scripts and their prerequisites;
starting this monitor does not install Docker, AI models or GPU drivers.

## Download and verify

Download the Linux package and SHA256SUMS from the same GitHub release. Compare
the published checksums before extracting. Checksums detect corruption; this first
release does not provide a separate cryptographic publisher signature.

```sh
sha256sum --check --ignore-missing SHA256SUMS
tar -xzf linux-utils-console-0.1-linux.tar.gz
cd linux-utils-console-0.1
java -version
python3 --version
```

Keep the companion `linux-utils` checkout alongside the extracted directory:

```text
workspace/
  linux-utils/
  linux-utils-console-0.1/
```

```sh
# From workspace/, if the companion is not installed yet:
git clone https://github.com/CommitForge/linux-utils.git linux-utils
# From the extracted linux-utils-console-0.1/ directory:
python3 local-console.py install --jar linux-utils-console-0.1.jar --linux-utils-root ../linux-utils
python3 local-console.py credentials
python3 local-console.py status
```

Open http://127.0.0.1:8095/ and sign in as `admin` with the generated password.
There is no default/shared password. Installation enables a systemd USER service;
run as your ordinary user, without sudo. It never enables user lingering or binds
the managed service to an external address. Allow a few seconds for startup.

The launcher saves private configuration outside the extracted package, under
`${HOME}/.local/state/linux-utils-console` (or XDG_STATE_HOME). It resolves the
companion path once, so the service does not depend on the terminal's directory.
Use `--allowed-root /path/to/work-files` for each narrow folder you explicitly
permit actions to access. Without folder grants, monitoring works and filesystem
operations remain unavailable. Read the script-location information in Actions.

Optional: `--port 8096`, `--java /path/to/java`, or
`--properties /path/to/private.properties`. The properties example is included;
copy/edit it outside the package. Folder grants belong in that file OR in launcher
options, not both. See the included security and discovery documentation.

## Update, stop and start

To update, finish active jobs, then run `install` with the new package's JAR.
Credentials/settings are retained when their options are omitted. Back up your
private state independently. There is no automatic rollback or migration guarantee.

```sh
python3 local-console.py stop
python3 local-console.py start
```

Keep the extracted package available for the management commands; the installed
service retains its own launcher/JAR copy. Do not copy runtime state, credentials,
real logs or diagnostic bundles into Git or a shared package.

## Standalone JAR and source

The separate JAR asset is for existing installations or advanced deployments.
For the managed desktop setup, prefer the Linux package containing the launcher.
This release does not provide a root/system-wide installer, public-server setup,
Windows/macOS installer, bundled JVM or container image.

The matching source archive and tag contain the frontend, backend, launcher,
locked dependencies and build instructions. THIRD-PARTY-INVENTORY.txt identifies
bundled Java dependencies, notices and corresponding source locations. Separately
installed LinuxUtils, models, voices and Docker images keep their own licenses.
