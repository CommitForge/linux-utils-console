#!/usr/bin/env python3
"""Read-only publication guardrail. Reports categories and locations, never matched values.

Scans tracked and unignored candidate files by default; --history also reads reachable Git blobs
and author identities. It cannot certify that source or history is safe to publish.
"""
import argparse
import fnmatch
import json
import os
from pathlib import Path
import re
import subprocess
import sys

RULES = {
    'fixed-user-or-install-path': re.compile(rb'/(?:home|Users|media|mnt|opt)/[A-Za-z0-9._-]+(?:/[^\s\x00\'"<>`]+)?'),
    'private-key': re.compile(rb'-----BEGIN (?:RSA |EC |DSA |OPENSSH )?PRIVATE KEY-----'),
    'provider-token': re.compile(rb'\b(?:AKIA[A-Z0-9]{16}|gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,}|glpat-[A-Za-z0-9_-]{20,}|sk-[A-Za-z0-9_-]{32,})\b'),
    'specific-hardware-model': re.compile(rb'\b(?:(?:RTX|RX)\s*\d{4}(?:\s*Ti)?|Ryzen\s+[3579]\s+\d{4}[A-Za-z]*)\b', re.I),
    'credential-value': re.compile(rb'''(?i)(?:api[_-]?key|password|access[_-]?token|client[_-]?secret|webui[_-]?secret[_-]?key)\s*[:=]\s*["']([A-Za-z0-9_+/=-]{24,})["']'''),
    'embedded-url-credential': re.compile(rb'https?://[^\s/:@]{2,}:[^\s/@]{2,}@', re.I),
}
PRIVATE_FILES = ('.env', '.env.local', 'application-local.*', 'scripts-local.*', '*.p12', '*.pfx', '*.jks', '*.key', '*.dump', 'runtime.json')
SAFE_AUTHOR_DOMAINS = ('@example.invalid', '@example.com')
SAFE_AUTHOR_NAMES = {'Example Maintainer', 'Project Maintainer', 'Maintainer', 'Linux Utils Contributors', 'Contributors'}
MAX_BYTES = 20 * 1024 * 1024


def git(repo, *args, data=None):
    return subprocess.check_output(['git', '-C', str(repo), *args], input=data, stderr=subprocess.PIPE)


def categories(name, data, denied=()):
    found = set()
    basename = Path(name).name
    if any(fnmatch.fnmatch(basename, pattern) for pattern in PRIVATE_FILES):
        found.add('private-runtime-or-key-file')
    for category, pattern in RULES.items():
        if pattern.search(data):
            found.add(category)
    lowered = data.lower()
    if any(term.lower().encode() in lowered for term in denied):
        found.add('private-denylist-term')
    return sorted(found)


def scan(repo, history=False, denied=()):
    findings = []
    for name in git(repo, 'ls-files', '--cached', '--others', '--exclude-standard', '-z').decode().split('\0'):
        if not name:
            continue
        path = repo / name
        if path.is_symlink():
            findings.append({'location': name, 'category': 'review-symlink-target'})
            for category in categories(name, os.readlink(path).encode(), denied):
                findings.append({'location': name, 'category': category})
            continue
        if not path.exists():
            continue  # staged deletions are not publication content
        if path.stat().st_size > MAX_BYTES:
            findings.append({'location': name, 'category': 'oversize-unreviewed-file'})
            continue
        for category in categories(name, path.read_bytes(), denied):
            findings.append({'location': name, 'category': category})
    if history:
        objects = git(repo, 'rev-list', '--objects', '--all').decode().splitlines()
        for row in objects:
            oid, _, name = row.partition(' ')
            kind = git(repo, 'cat-file', '-t', oid).strip()
            if kind != b'blob':
                continue
            size = int(git(repo, 'cat-file', '-s', oid))
            if size > MAX_BYTES:
                findings.append({'location': f'blob:{oid[:12]}:{name}', 'category': 'oversize-unreviewed-file'})
                continue
            data = git(repo, 'cat-file', 'blob', oid)
            for category in categories(name, data, denied):
                findings.append({'location': f'blob:{oid[:12]}:{name}', 'category': category})
        for line in git(repo, 'log', '--all', '--format=%H%x00%an%x00%ae%x00%cn%x00%ce').decode().splitlines():
            oid, author_name, author, committer_name, committer = line.split('\0')
            if any(not email.endswith(SAFE_AUTHOR_DOMAINS) for email in (author, committer)) or any(name not in SAFE_AUTHOR_NAMES for name in (author_name, committer_name)):
                findings.append({'location': f'commit:{oid[:12]}', 'category': 'review-author-identity'})
    return findings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--history', action='store_true')
    parser.add_argument('--denylist', type=Path, help='Private JSON array of additional terms; keep outside Git')
    args = parser.parse_args()
    denied = json.loads(args.denylist.read_text()) if args.denylist else []
    if not isinstance(denied, list) or not all(isinstance(s, str) and len(s) >= 3 for s in denied):
        parser.error('Denylist must be a JSON string array with terms at least three characters long')
    results = scan(args.repo.resolve(), args.history, denied)
    print(json.dumps({'findings': results, 'count': len(results), 'scope': 'tracked files and reachable history' if args.history else 'tracked and unignored candidate files',
                      'limit': 'Pattern guardrail only; review content, history, author identities, artifacts and private configuration before publication.'}, indent=2))
    return 1 if results else 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, ValueError, subprocess.SubprocessError):
        print('Publication scan failed; no matched content or command output is displayed.', file=sys.stderr)
        sys.exit(2)
