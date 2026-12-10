# Review before publication

The dashboard and LinuxUtils are separate repositories. Publish source only;
keep private deployments, credentials, runtime `.env` files, model/runtime state,
reports, diagnostic copies and generated release packages outside both checkouts.
The dashboard discovers the independently installed LinuxUtils scripts at runtime.
No private plugin or unrelated project belongs in the framework repository.

## Automated guardrail

Run from the dashboard checkout:

```sh
python3 scripts/test_publication_scan.py
python3 scripts/publication_scan.py
python3 scripts/publication_scan.py --history
```

The first scan checks tracked files and unignored publication candidates, including new files before staging. By default it scans the checkout containing the script; `--repo` selects another explicit checkout. The history scan also checks blobs
reachable through all local refs and commit author identities. It reports only
locations and categories, without quoting matched content. Exit status is 0 for
no findings, 1 for findings, and 2 when the scan could not complete.

An optional private JSON string array can list additional organization, project,
host or other identifying terms. Keep that file outside Git:

```sh
python3 scripts/publication_scan.py --history --denylist /path/to/private-terms.json
```

Review author names and email addresses, file names, URLs, screenshots, logs,
license notices, test fixtures and configuration independently. Recognized
patterns cover fixed user/install paths, private keys, common provider tokens,
embedded URL credentials, selected specific hardware names and private runtime
filenames. They cannot detect all secrets, personal data or identifying details;
a clean result is not publication certification. Files over 20 MiB are flagged
for separate review rather than silently skipped.

## History matters

Deleting a private file does not remove it from reachable Git history. Do not
rewrite or discard the development repository simply to prepare a public copy.
Preserve it privately for recovery. A separately reviewed parentless publication
branch can retain the finished source without exposing the old development
history. Use a neutral project author identity when personal author data is not
intended for publication.

Review the exact intended publication branch in an independent checkout. For
example, replacing the uppercase branch placeholder with the reviewed branch:

```sh
git clone --no-local --single-branch --no-tags --branch PUBLIC_BRANCH /path/to/development-checkout /path/to/publication-review
cd /path/to/publication-review
python3 scripts/publication_scan.py --history
```

Use `--no-local` for local source paths so Git transfers only the selected branch
instead of copying or hard-linking unrelated private objects.

The `--history` scan on the original development checkout intentionally includes
other local branches and tags. A clean publication branch does not sanitize those
private refs. Publish only the reviewed branch; do not push all branches, tags or
a mirror of the development repository. Review any future merge that would
reintroduce older history. No script here creates remotes or pushes code.

## Runtime disclosure

The GUI displays actual installed models, selected script paths, device IDs,
resource settings and operation output. Those are runtime facts rather than
public source defaults. Review screenshots and copied diagnostics before sharing.
A build or JAR may contain copied resources: rebuild from the reviewed checkout
and inspect artifacts independently when publishing binaries.

## Project identity and release scope

Public name/folder: **linux-utils-console** (Linux Utils Console).
Companion: **linux-utils**, a separate checkout with the native scripts. Follow
[QUICKSTART.md](QUICKSTART.md) for cloning, building, private setup and running.

Original dashboard code uses **GPL-3.0-only**, selected by its maintainer. Keep
`LICENSE`, `DISCLAIMER.md`, `THIRD-PARTY-NOTICES.md`, `licenses/`, original wrapper
headers and dependency notices. The development disclaimer does not replace
mandatory law or the GPL. Separately installed models/images have their own terms.

The first public release is source-only and explicitly experimental. Do not
upload the private development checkout, its `.git`, builds, recordings, runtime
state, real hardware identifiers, reports or credential files. A checked-in UI
bundle is generated only from reviewed public UI source. Binary releases require
a separate check of packaged resources, corresponding source and notices.

No remote or upload is created by the preparation workflow. In a separate
publication clone, verify `git rev-list --count HEAD` is `1` for the first
parentless snapshot, `git remote -v` has no private origin, author identities are
intentional, `git status --short` is empty, and the full history scan passes.
Keep private recovery history outside that clone. After a later explicit publish
instruction, create the intended empty GitHub repository and push only this
reviewed history; never `--all`, `--mirror` or private tags.
