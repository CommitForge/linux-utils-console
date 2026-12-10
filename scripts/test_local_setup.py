"""Private configuration tests; no host services, credentials or scripts are run."""
import importlib.util
from pathlib import Path
from types import SimpleNamespace
import tempfile
import unittest
from unittest.mock import patch
spec=importlib.util.spec_from_file_location('setup_launcher',Path(__file__).with_name('local-console.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

class CheckoutSetupTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name);self.state=self.root/'state';self.state.mkdir(mode=0o700)
        patcher=patch.object(m,'STATE',self.state);patcher.start();self.addCleanup(patcher.stop)
    def args(self,**changes):
        values=dict(properties=None,linux_utils_root=None,allowed_root=None);values.update(changes)
        return SimpleNamespace(**values)
    def checkout(self):
        root=self.root/'Linux Utils';entry=root/'scripts/ai/local-agent/manage-agent.sh'
        entry.parent.mkdir(parents=True);entry.write_text('# synthetic fixture')
        return root
    def test_update_client_never_inherits_proxies(self):
        import urllib.request
        with patch.object(urllib.request, 'build_opener') as build:
            m.local_http_client(8095)
        proxy=next(h for h in build.call_args.args if isinstance(h,urllib.request.ProxyHandler))
        self.assertEqual(proxy.proxies,{})
    def test_update_client_refuses_external_and_different_port_redirects(self):
        import urllib.request
        client=m.local_http_client(8095)
        handler=next(h for h in client.handlers if isinstance(h,urllib.request.HTTPRedirectHandler))
        request=urllib.request.Request('http://127.0.0.1:8095/login',data=b'synthetic')
        for url in ['https://example.invalid/login','http://127.0.0.1:8096/','http://localhost:8095/','http:'+'//user:pass@127.0.0.1:8095/']:
            with self.assertRaises(ValueError):handler.redirect_request(request,None,302,'Found',{},url)
        self.assertEqual(handler.redirect_request(request,None,302,'Found',{},'http://127.0.0.1:8095/').full_url,'http://127.0.0.1:8095/')
    def test_checkout_is_persisted_independent_of_service_cwd(self):
        checkout=self.checkout()
        data=m.deployment_properties(self.args(linux_utils_root=str(checkout)))
        self.assertIn(b'dashboard.scripts.linux-utils-root=',data)
        self.assertIn(b'Linux\\ Utils/scripts/ai/webui/compose.yml',data)
        self.assertFalse((checkout/'application-local.properties').exists())
    def test_missing_checkout_and_whole_filesystem_grant_are_refused(self):
        with self.assertRaises((ValueError,FileNotFoundError)):m.deployment_properties(self.args(linux_utils_root=str(self.root/'missing')))
        with self.assertRaises(ValueError):m.deployment_properties(self.args(allowed_root=['/']))
    def test_existing_settings_are_preserved_on_explicit_checkout_change(self):
        existing=self.state/'application-local.properties';existing.write_text('dashboard.adapters.ai-explicit-approval=false\n');existing.chmod(0o600)
        data=m.deployment_properties(self.args(linux_utils_root=str(self.checkout())))
        self.assertTrue(data.startswith(existing.read_bytes()))
    def test_omitted_options_keep_existing_configuration(self):
        self.assertIsNone(m.deployment_properties(self.args()))
    def test_conflicting_folder_grants_fail_closed(self):
        props=self.root/'settings.properties';props.write_text('dashboard.operations.allowed-roots[0]=/path/to/example\n')
        with self.assertRaisesRegex(ValueError,'not both'):m.deployment_properties(self.args(properties=str(props),allowed_root=[str(self.root)]))

if __name__=='__main__':unittest.main()
