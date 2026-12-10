"""Synthetic trusted plugin installation checks; no service or external code execution."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from unittest.mock import patch
spec=importlib.util.spec_from_file_location('launcher',Path(__file__).with_name('local-console.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class PluginLaunchTests(unittest.TestCase):
 def setUp(self):
  self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
  self.state=Path(self.temp.name);p=patch.object(m,'STATE',self.state);p.start();self.addCleanup(p.stop)
 def jar(self):
  folder=self.state/'plugins';folder.mkdir(mode=0o700);jar=folder/'example.jar'
  with zipfile.ZipFile(jar,'w') as archive:archive.writestr('marker.txt','synthetic')
  jar.chmod(0o600)
  return folder,jar
 def test_no_plugins_means_explicit_empty_loader_path(self):
  options=m.plugin_options();self.assertIn('-Dloader.path=',options)
  self.assertEqual((self.state/'loader-empty.properties').stat().st_mode&0o777,0o600)
 def test_hash_pin_requires_review_after_jar_change(self):
  folder,jar=self.jar();m.save(self.state/'plugins.json',m.install_plugins(folder))
  self.assertIn('-Dloader.path='+str(jar),m.plugin_options())
  jar.write_bytes(b'changed')
  with self.assertRaisesRegex(ValueError,'changed'):m.plugin_options()
 def test_links_and_shared_writable_plugins_are_refused(self):
  folder,jar=self.jar();jar.chmod(0o666)
  with self.assertRaises(ValueError):m.install_plugins(folder)
  jar.chmod(0o600);link=folder/'link.jar';link.symlink_to(jar)
  with self.assertRaises(ValueError):m.install_plugins(folder)
 def test_loader_config_cannot_be_injected(self):
  m.plugin_options();(self.state/'loader-empty.properties').write_text('loader.path=untrusted')
  with self.assertRaisesRegex(ValueError,'stay empty'):m.plugin_options()
 def test_extra_unreviewed_jars_do_not_enter_pinned_classpath(self):
  folder,jar=self.jar();m.save(self.state/'plugins.json',m.install_plugins(folder));(folder/'extra.jar').write_bytes(b'extra')
  self.assertNotIn('extra.jar',','.join(m.plugin_options()))
 def test_loader_metacharacters_are_not_paths(self):
  folder=self.state/'plugin,extra';folder.mkdir()
  with self.assertRaises(ValueError):m.install_plugins(folder)
if __name__=='__main__':unittest.main()
