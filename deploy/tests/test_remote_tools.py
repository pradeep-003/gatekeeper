import importlib.util
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('remote_smoke', ROOT / 'deploy/remote-smoke.py')
remote = importlib.util.module_from_spec(spec)
spec.loader.exec_module(remote)


class RemoteSmokeTests(unittest.TestCase):
    def test_only_loopback_origin_is_allowed(self):
        self.assertEqual(remote.origin('http://127.0.0.1:8088'), 'http://127.0.0.1:8088')
        for value in ('https://example.com', 'http://user@localhost:8088', 'http://127.0.0.1:8088/api'):
            with self.assertRaises(ValueError):
                remote.origin(value)

    def test_gateway_path_must_belong_to_an_active_get_route(self):
        routes = [{'active': True, 'allowedMethods': ['GET'], 'pathPattern': '/tenant/demo/**'}]
        self.assertTrue(remote.valid_path('/tenant/demo/items'))
        self.assertTrue(remote.owned_route(routes, '/tenant/demo/items'))
        for path in ('/tenant/demo/../private', '/tenant/demo/%2e', '/tenant/demo?token=x', '/tenant/demolition'):
            self.assertFalse(remote.valid_path(path) and remote.owned_route(routes, path))
        routes[0]['active'] = False
        self.assertFalse(remote.owned_route(routes, '/tenant/demo/items'))

    def test_redirects_are_not_followed(self):
        self.assertIsNone(remote.NoRedirects().redirect_request(None, None, 302, '', {}, 'http://example.com'))

    def test_environment_creation_is_private_and_never_overwrites(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'env'
            command = [sys.executable, str(ROOT / 'deploy/init-env.py'), str(path)]
            first = subprocess.run(command, capture_output=True, text=True, check=False)
            self.assertEqual(first.returncode, 0)
            content = path.read_text()
            values = dict(line.split('=', 1) for line in content.splitlines())
            secrets = [values[name] for name in ('GATEKEEPER_DB_PASSWORD', 'GATEKEEPER_DB_ROOT_PASSWORD',
                       'GATEKEEPER_JWT_SECRET', 'GATEKEEPER_PLATFORM_PASSWORD', 'GATEKEEPER_GATEWAY_PASSWORD')]
            self.assertEqual(len(set(secrets)), len(secrets))
            self.assertTrue(all(len(value) >= 32 and value not in first.stdout for value in secrets))
            if os.name != 'nt':
                self.assertEqual(path.stat().st_mode & 0o777, 0o600)
            self.assertNotEqual(subprocess.run(command, capture_output=True).returncode, 0)
            self.assertEqual(path.read_text(), content)


if __name__ == '__main__':
    unittest.main()
