#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import subprocess
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('publication_scan', Path(__file__).with_name('publication_scan.py'))
scanner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(scanner)


class PublicationScanTest(unittest.TestCase):
    def test_untracked_candidate_secret_is_checked(self):
        with tempfile.TemporaryDirectory() as directory:
            repo=Path(directory)
            subprocess.run(['git','init','-q',str(repo)],check=True)
            (repo/'candidate.properties').write_text('password="'+'synthetic' * 4+'"')
            results=scanner.scan(repo)
            self.assertTrue(any(f['category']=='credential-value' for f in results))

    def test_patterns_report_categories_without_echoing_values(self):
        samples = {
            'fixed-user-or-install-path': '/ho' + 'me/example/private-project',
            'private-key': '-----BEGIN ' + 'PRIVATE KEY-----',
            'provider-token': 'gl' + 'pat-' + 'a' * 24,
            'specific-hardware-model': 'R' + 'TX ' + '5090',
            'embedded-url-credential': 'https:' + '//person:private@service.invalid',
        }
        for expected, value in samples.items():
            self.assertIn(expected, scanner.categories('source.txt', value.encode()))
            self.assertNotIn(value, str(scanner.categories('source.txt', value.encode())))

    def test_common_paths_and_placeholders_are_not_personal_paths(self):
        source = b'/proc/meminfo /sys/class/drm /tmp /usr/bin/java /etc/os-release /path/to/private.properties ${HOME}/.local/state'
        self.assertEqual(scanner.categories('README.md', source), [])

    def test_runtime_files_and_optional_private_terms(self):
        self.assertIn('private-runtime-or-key-file', scanner.categories('state/runtime.json', b'{}'))
        self.assertIn('private-denylist-term', scanner.categories('source.txt', b'PRIVATE EXAMPLE', ['private example']))
        self.assertEqual(scanner.categories('.env.example', b'KEY=${VALUE}'), [])

    def test_history_keeps_deleted_findings_visible(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            def git(*args):
                subprocess.run(['git', '-C', directory, *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            git('init')
            git('config', 'user.name', 'Example Maintainer')
            git('config', 'user.email', 'maintainer@example.invalid')
            source = repo / 'old-config.txt'
            source.write_text('/ho' + 'me/example/private-project')
            git('add', '.')
            git('commit', '-m', 'Initial fixture')
            git('rm', 'old-config.txt')
            (repo / 'README.md').write_text('Generic documentation')
            git('add', '.')
            git('commit', '-m', 'Remove fixture')
            self.assertEqual(scanner.scan(repo), [])
            findings = scanner.scan(repo, history=True)
            self.assertEqual([item['category'] for item in findings], ['fixed-user-or-install-path'])
            self.assertTrue(findings[0]['location'].startswith('blob:'))

    def test_author_metadata_is_flagged_without_echoing_identity(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            def git(*args):
                subprocess.run(['git', '-C', directory, *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            git('init')
            git('config', 'user.name', 'Fixture Identity')
            git('config', 'user.email', 'fixture@host.invalid')
            (repo / 'README.md').write_text('Generic documentation')
            git('add', '.')
            git('commit', '-m', 'Fixture')
            findings = scanner.scan(repo, history=True)
            self.assertEqual(findings[0]['category'], 'review-author-identity')
            self.assertNotIn('Fixture Identity', str(findings))
            self.assertNotIn('fixture@host.invalid', str(findings))

    def test_dangling_symlinks_are_reviewed_without_reading_external_files(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            subprocess.run(['git', '-C', directory, 'init'], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            (repo / 'link').symlink_to('/ho' + 'me/example/missing-file')
            subprocess.run(['git', '-C', directory, 'add', '.'], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            findings = scanner.scan(repo)
            self.assertEqual({item['category'] for item in findings}, {'review-symlink-target', 'fixed-user-or-install-path'})


if __name__ == '__main__':
    unittest.main()
