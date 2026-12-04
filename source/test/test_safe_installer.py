#!/usr/bin/env python3
"""Offline destructive/rollback installer regression tests. No real Protégé needed."""
import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
NEW_NAME = 'protege-ontology-copilot-0.9.39.jar'
PREVIOUS = ['protege-ontology-copilot-0.8.10-neon.jar',
            'protege-ontology-copilot-0.8.5-ontogenia.jar']
REQUIRED = [
    'plugin.xml',
    'com/example/protege/copilot/OntologyCopilotView.class',
    'com/example/protege/copilot/analysis/NeonGptGenerator.class',
    'com/example/protege/copilot/analysis/OntogeniaGenerator.class',
]

class SafeInstallerTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix='copilot-install-test-')
        self.addCleanup(self.temporary.cleanup)
        self.root = pathlib.Path(self.temporary.name)
        self.src = self.root / 'source'
        self.src.mkdir()
        (self.src / 'target').mkdir()
        shutil.copy2(ROOT / 'install.sh', self.src / 'install.sh')
        self.app = self.root / 'Fake Protégé.app'
        self.plugins = self.app / 'Contents' / 'plugins'
        self.plugins.mkdir(parents=True)
        self.jar = self.src / 'target' / NEW_NAME
        self.create_fake_jar(self.jar)

    @staticmethod
    def create_fake_jar(path, *, missing=None, identity=True):
        # A valid *container* fixture, not a real compiled plugin!
        with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED) as z:
            for name in REQUIRED:
                if name != missing:
                    z.writestr(name, b'fixture bytes (installer structural test only)')
            z.writestr('META-INF/MANIFEST.MF',
                'Manifest-Version: 1.0\nBundle-SymbolicName: '
                + ('protege-ontology-copilot-integrated-090' if identity else 'foreign-bundle')
                + '\nBundle-Version: 0.9.39\n')

    def old_jars(self):
        originals = {}
        for index, name in enumerate(PREVIOUS):
            content = f'original-{index}'.encode()
            (self.plugins / name).write_bytes(content)
            originals[name] = content
        (self.plugins / 'unrelated-plugin.jar').write_bytes(b'keep this')
        return originals

    def run_install(self, *, path=None):
        env = dict(os.environ, PROTEGE_APP=str(self.app), COPILOT_SKIP_RDFLIB='1')
        if path is not None:
            env['PATH'] = str(path) + os.pathsep + env.get('PATH', '')
        return subprocess.run(['bash', str(self.src / 'install.sh')],
                              env=env, text=True, capture_output=True, timeout=30)

    def backups(self):
        return list((self.plugins.parent / 'protege-ontology-copilot-backups').glob('*'))

    def assert_clean_temp(self):
        self.assertFalse((self.plugins / '.protege-ontology-copilot-install.lock').exists())
        self.assertEqual([], list(self.plugins.glob('.protege-ontology-copilot-stage.*')))

    def test_existing_versions_are_preserved_in_backups(self):
        originals = self.old_jars()
        result = self.run_install()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(self.jar.read_bytes(), (self.plugins / NEW_NAME).read_bytes())
        self.assertEqual([], [p for p in self.plugins.glob('protege-ontology-copilot-*.jar')
                              if p.name != NEW_NAME])
        self.assertEqual(b'keep this', (self.plugins / 'unrelated-plugin.jar').read_bytes())
        backups = self.backups()
        self.assertEqual(1, len(backups))
        for name, contents in originals.items():
            self.assertEqual(contents, (backups[0] / name).read_bytes())
        self.assert_clean_temp()

    def test_fresh_install_without_previous_versions(self):
        result = self.run_install()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(self.jar.read_bytes(), (self.plugins / NEW_NAME).read_bytes())
        self.assert_clean_temp()

    def test_replacing_same_named_jar_still_saves_it(self):
        (self.plugins / NEW_NAME).write_bytes(b'old installed release')
        result = self.run_install()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(b'old installed release', (self.backups()[0] / NEW_NAME).read_bytes())
        self.assertEqual(self.jar.read_bytes(), (self.plugins / NEW_NAME).read_bytes())
        self.assert_clean_temp()

    def test_damaged_archive_is_rejected_before_changes(self):
        originals = self.old_jars()
        self.jar.write_bytes(b'not a jar')
        result = self.run_install()
        self.assertNotEqual(0, result.returncode)
        for name, content in originals.items():
            self.assertEqual(content, (self.plugins / name).read_bytes())
        self.assertFalse((self.plugins / NEW_NAME).exists())
        self.assert_clean_temp()

    def test_incomplete_or_foreign_archive_is_rejected(self):
        originals = self.old_jars()
        for missing, identity in [('plugin.xml', True), (None, False)]:
            self.create_fake_jar(self.jar, missing=missing, identity=identity)
            result = self.run_install()
            self.assertNotEqual(0, result.returncode)
            for name, content in originals.items():
                self.assertEqual(content, (self.plugins / name).read_bytes())
            self.assertFalse((self.plugins / NEW_NAME).exists())
            self.assert_clean_temp()

    def test_symlink_in_old_versions_is_rejected(self):
        victim = self.root / 'external-jar'
        victim.write_bytes(b'outside')
        (self.plugins / PREVIOUS[0]).symlink_to(victim)
        result = self.run_install()
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(b'outside', victim.read_bytes())
        self.assertTrue((self.plugins / PREVIOUS[0]).is_symlink())
        self.assertFalse((self.plugins / NEW_NAME).exists())
        self.assert_clean_temp()

    def test_existing_lock_prevents_install(self):
        originals = self.old_jars()
        lock = self.plugins / '.protege-ontology-copilot-install.lock'
        lock.mkdir()
        result = self.run_install()
        self.assertNotEqual(0, result.returncode)
        self.assertTrue(lock.exists())
        for name, content in originals.items():
            self.assertEqual(content, (self.plugins / name).read_bytes())

    def wrap_binary(self, binary, test_fragment):
        fake_path = self.root / 'bin'
        fake_path.mkdir(exist_ok=True)
        real = shutil.which(binary)
        script = fake_path / binary
        script.write_text('#!/bin/bash\n'
            + f'if [[ "$*" == *"{test_fragment}"* ]]; then exit 42; fi\n'
            + f'exec "{real}" "$@"\n')
        script.chmod(0o755)
        return fake_path

    def test_rename_failure_restores_originals(self):
        originals = self.old_jars()
        path = self.wrap_binary('mv', '.protege-ontology-copilot-stage.')
        result = self.run_install(path=path)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('Restoring previously installed', result.stderr)
        for name, content in originals.items():
            self.assertEqual(content, (self.plugins / name).read_bytes())
        self.assertFalse((self.plugins / NEW_NAME).exists())
        for name, content in originals.items():
            self.assertEqual(content, (self.backups()[0] / name).read_bytes())
        self.assert_clean_temp()

    def test_rename_failure_on_fresh_install_cleans_up(self):
        # An empty previous[] must also be safe on a rollback path. macOS's
        # system Bash 3.2 treats ${previous[@]} as unbound under set -u.
        path = self.wrap_binary('mv', '.protege-ontology-copilot-stage.')
        result = self.run_install(path=path)
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn('unbound variable', result.stderr)
        self.assertFalse((self.plugins / NEW_NAME).exists())
        self.assertEqual([], self.backups())
        self.assert_clean_temp()

    def test_backup_failure_makes_no_changes_to_old_versions(self):
        originals = self.old_jars()
        path = self.wrap_binary('cp', 'protege-ontology-copilot-backups/')
        result = self.run_install(path=path)
        self.assertNotEqual(0, result.returncode)
        for name, content in originals.items():
            self.assertEqual(content, (self.plugins / name).read_bytes())
        self.assertFalse((self.plugins / NEW_NAME).exists())
        self.assert_clean_temp()

    def test_alternate_java_plugins_location(self):
        self.plugins.rmdir()
        self.plugins = self.app / 'Contents' / 'Java' / 'plugins'
        self.plugins.mkdir(parents=True)
        result = self.run_install()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(self.jar.read_bytes(), (self.plugins / NEW_NAME).read_bytes())
        self.assert_clean_temp()

if __name__ == '__main__':
    unittest.main(verbosity=2)
