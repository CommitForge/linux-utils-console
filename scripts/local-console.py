#!/usr/bin/env python3
"""Install the reviewed dashboard as a loopback-only service for the current user."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import stat
import subprocess
import sys

SERVICE = 'linux-utils-console.service'
STATE = Path(os.environ.get('XDG_STATE_HOME', Path.home() / '.local/state')) / 'linux-utils-console'
UNIT = Path(os.environ.get('XDG_CONFIG_HOME', Path.home() / '.config')) / 'systemd/user' / SERVICE


def checked_private(path, directory=False):
    info = path.lstat()
    if not directory and path.name == 'runtime.json' and info.st_size > 16384:
        raise ValueError('Runtime configuration is too large')
    if stat.S_ISLNK(info.st_mode) or info.st_uid != os.getuid():
        raise ValueError('Runtime files must belong to this user and must not be links')
    wanted = 0o700 if directory else 0o600
    if stat.S_IMODE(info.st_mode) != wanted or (directory and not stat.S_ISDIR(info.st_mode)) or (not directory and not stat.S_ISREG(info.st_mode)):
        raise ValueError('Runtime directory must be mode 0700 and runtime files mode 0600')


def private_state():
    if not STATE.is_absolute():
        raise ValueError('XDG state path must be absolute')
    for path in (STATE, *STATE.parents):
        if path.is_symlink():
            raise ValueError('Runtime state path must not contain links')
    STATE.mkdir(parents=True, mode=0o700, exist_ok=True)
    checked_private(STATE, True)


def save(path, data):
    temporary = path.with_name(path.name + '.new')
    fd = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    try:
        with os.fdopen(fd, 'wb') as output:
            output.write(data)
            output.flush()
            os.fsync(output.fileno())
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def configuration():
    checked_private(STATE / 'runtime.json')
    value = json.loads((STATE / 'runtime.json').read_text())
    if not isinstance(value, dict) or set(value) != {'user', 'password', 'port', 'java'} or value['user'] != 'admin' or not isinstance(value['password'], str) or not 12 <= len(value['password']) <= 72:
        raise ValueError('Invalid private runtime configuration')
    if type(value['port']) is not int or not 1024 <= value['port'] <= 65535 or not Path(value['java']).is_absolute():
        raise ValueError('Invalid listener or Java path')
    return value


def systemctl(*args, check=True):
    return subprocess.run(['systemctl', '--user', *args], check=check)


def unit_argument(value):
    if any(ord(c) < 32 for c in value):
        raise ValueError('Control characters are not permitted in service paths')
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"').replace('%', '%%') + '"'


def plugin_options():
    """Only explicitly installed, hash-pinned flat JARs enter the trusted classpath."""
    metadata=STATE/'plugins.json'
    jars=[]
    if metadata.exists():
        checked_private(metadata)
        if metadata.stat().st_size>16384:raise ValueError('Plugin configuration exceeds bound')
        value=json.loads(metadata.read_text())
        if not isinstance(value,dict) or set(value)!={'directory','jars'} or not isinstance(value['jars'],dict) or len(value['jars'])>32:
            raise ValueError('Invalid private plugin configuration')
        directory=Path(value['directory'])
        validate_plugin_directory(directory)
        for name,digest in value['jars'].items():
            import re
            if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9_.-]{0,100}\.jar',name):raise ValueError('Invalid plugin name')
            jar=directory/name
            validate_plugin_jar(jar)
            if hashlib.sha256(jar.read_bytes()).hexdigest()!=digest:raise ValueError('Plugin changed; reinstall after review')
            jars.append(str(jar))
    empty=STATE/'loader-empty.properties'
    if not empty.exists():save(empty,b'')
    checked_private(empty)
    if empty.read_bytes():raise ValueError('Loader configuration must stay empty')
    return ['-Dloader.home='+str(STATE),'-Dloader.config.location='+empty.as_uri(),'-Dloader.path='+','.join(jars)]


def validate_plugin_directory(directory):
    if not directory.is_absolute() or any(c in str(directory) for c in ',!\n\r*?[]'):
        raise ValueError('Choose an absolute plain plugin directory without loader metacharacters')
    for path in (directory,*directory.parents):
        if path.is_symlink():raise ValueError('Plugin path must not contain links')
    info=directory.stat()
    if not directory.is_dir() or info.st_uid!=os.getuid() or info.st_mode&0o022:
        raise ValueError('Plugin directory must be owned by this user and not writable by others')


def validate_plugin_jar(jar):
    info=jar.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_nlink!=1 or info.st_uid!=os.getuid() or info.st_mode&0o022 or not 1<=info.st_size<=64*1024*1024:
        raise ValueError('Plugin JAR must be a bounded, owned regular file not writable by others')


def install_plugins(directory):
    directory=Path(directory).absolute()
    validate_plugin_directory(directory)
    jars={}
    import re,zipfile
    for jar in sorted(directory.iterdir()):
        if jar.suffix!='.jar':continue
        if len(jars)>=32 or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9_.-]{0,100}\.jar',jar.name):raise ValueError('Plugin directory exceeds bounds')
        validate_plugin_jar(jar)
        with zipfile.ZipFile(jar) as archive:
            if len(archive.namelist())>10000:raise ValueError('Plugin archive exceeds bound')
        jars[jar.name]=hashlib.sha256(jar.read_bytes()).hexdigest()
    return (json.dumps({'directory':str(directory),'jars':jars})+'\n').encode()



def local_http_client(port):
    """Never proxy credentials or follow an administrative redirect off loopback."""
    import urllib.request, urllib.parse, http.cookiejar
    class LocalRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, request, response, code, message, headers, new_url):
            target = urllib.parse.urlsplit(new_url)
            if target.scheme != 'http' or target.hostname != '127.0.0.1' or target.port != port or target.username or target.password:
                raise ValueError('Administrative redirect outside the configured local origin refused')
            return super().redirect_request(request, response, code, message, headers, new_url)
    return urllib.request.build_opener(urllib.request.ProxyHandler({}), LocalRedirect(),
                                      urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def prepare_update(config):
    """Drain the running executor before replacing a version that supports actions."""
    import zipfile
    app=STATE/'app.jar'
    if not app.exists() or subprocess.run(['systemctl','--user','is-active','--quiet',SERVICE]).returncode:
        return
    with zipfile.ZipFile(app) as archive:
        if 'BOOT-INF/classes/io/linuxutils/dashboard/app/operations/OperationJobs.class' not in archive.namelist():
            return
    import urllib.request,urllib.parse,http.cookiejar,re,html
    client=local_http_client(config['port'])
    base=f'http://127.0.0.1:{config["port"]}'
    try:
        with client.open(base+'/login',timeout=5) as response:page=response.read(32768).decode()
        match=re.search(r'name="_csrf" value="([^"]+)"',page)
        if not match:raise ValueError('Login evidence unavailable')
        body=urllib.parse.urlencode({'username':config['user'],'password':config['password'],'_csrf':html.unescape(match.group(1))}).encode()
        client.open(base+'/login',body,timeout=5).close()
        with client.open(base+'/api/session/csrf',timeout=5) as response:csrf=json.load(response)
        request=urllib.request.Request(base+'/api/operations/drain',data=b'{}',headers={'Content-Type':'application/json',csrf['headerName']:csrf['token']})
        with client.open(request,timeout=5) as response:
            if json.load(response).get('ready') is not True:raise ValueError('Executor not ready')
    except Exception:
        raise ValueError('Deployment refused: finish active action jobs and ensure the dashboard is reachable; no release was replaced') from None


def deployment_properties(args):
    """Resolve explicit checkout grants once; save them only in private runtime state."""
    data = None
    if args.properties:
        source = Path(args.properties).resolve(strict=True)
        if not source.is_file() or source.stat().st_size > 65536:
            raise ValueError('Properties must be a regular file no larger than 64 KiB')
        data = source.read_bytes()
    root = getattr(args, 'linux_utils_root', None)
    allowed = getattr(args, 'allowed_root', None)
    if root is None and not allowed:
        return data
    existing = STATE / 'application-local.properties'
    if data is None and existing.exists():
        checked_private(existing)
        data = existing.read_bytes()
    additions = []
    def value(path):
        if any(ord(c) < 32 for c in str(path)):
            raise ValueError('Control characters are not permitted in configured paths')
        return json.dumps(str(path), ensure_ascii=True)[1:-1].replace(' ', r'\ ')
    if root is not None:
        checkout = Path(root).resolve(strict=True)
        if not checkout.is_dir() or not (checkout/'scripts/ai/local-agent/manage-agent.sh').is_file():
            raise ValueError('Choose a LinuxUtils checkout containing scripts/ai/local-agent/manage-agent.sh')
        additions += ['dashboard.scripts.linux-utils-root=' + value(checkout),
                      'dashboard.webui.compose-file=' + value(checkout/'scripts/ai/webui/compose.yml')]
    if allowed:
        # Do not silently retain broader indexed grants from the supplied properties.
        text = (data or b'').decode('utf-8')
        import re
        if re.search(r'(?m)^\s*dashboard\.operations\.allowed-roots', text):
            raise ValueError('Configure allowed roots in the properties OR with --allowed-root, not both')
        for index, folder in enumerate(allowed):
            path = Path(folder).resolve(strict=True)
            if not path.is_dir() or path == Path('/'):
                raise ValueError('Allowed roots must be existing directories narrower than the whole filesystem')
            additions.append(f'dashboard.operations.allowed-roots[{index}]=' + value(path))
    result = (data or b'') + ('\n' + '\n'.join(additions) + '\n').encode()
    if len(result) > 65536:raise ValueError('Private configuration exceeds 64 KiB')
    return result


def install(args):
    artifact = Path(args.jar).resolve(strict=True)
    if not artifact.is_file():
        raise ValueError('A built Spring Boot JAR is required')
    java = shutil.which(args.java or 'java')
    if not java:
        raise ValueError('Java 21 or later is required; use --java PATH')
    probe = subprocess.run([java, '-version'], capture_output=True, text=True, check=True)
    import re
    match = re.search(r'version "(\d+)', probe.stderr + probe.stdout)
    if not match or int(match.group(1)) < 21:
        raise ValueError('Java 21 or later is required')
    config = configuration() if (STATE / 'runtime.json').exists() else {'user': 'admin', 'password': secrets.token_urlsafe(24), 'port': 8095, 'java': java}
    config['java'] = java
    if args.port is not None:
        if not 1024 <= args.port <= 65535:
            raise ValueError('Choose an unprivileged port from 1024 to 65535')
        config['port'] = args.port
    plugin_data = install_plugins(args.plugins_dir) if args.plugins_dir else b'' if args.no_plugins else None
    properties_data = deployment_properties(args)
    # Verify a runnable Spring archive before replacing a local release.
    import zipfile
    with zipfile.ZipFile(artifact) as archive:
        if 'BOOT-INF/classes/static/index.html' not in archive.namelist():
            raise ValueError('JAR does not contain the packaged dashboard')
    for name in ['app.jar', 'local-console.py', 'runtime.json']:
        path = STATE / name
        if path.exists() or path.is_symlink():
            checked_private(path)
    if UNIT.is_symlink() or (UNIT.exists() and not UNIT.read_text().startswith('# Managed by Linux Utils Console local launcher')):
        raise ValueError('Refusing to overwrite an unrelated service unit')
    if (STATE/'runtime.json').exists():prepare_update(configuration())
    if properties_data is not None:
        save(STATE / 'application-local.properties', properties_data)
    if plugin_data is not None:
        if plugin_data:save(STATE/'plugins.json',plugin_data)
        else:(STATE/'plugins.json').unlink(missing_ok=True)
    save(STATE / 'app.jar', artifact.read_bytes())
    save(STATE / 'local-console.py', Path(__file__).read_bytes())
    save(STATE / 'runtime.json', (json.dumps(config, indent=2) + '\n').encode())
    UNIT.parent.mkdir(parents=True, exist_ok=True)
    text = f'''# Managed by Linux Utils Console local launcher
[Unit]
Description=Linux Utils Console (local preview)
After=network.target

[Service]
ExecStart={unit_argument(sys.executable)} {unit_argument(str(STATE / 'local-console.py'))} run
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
MemoryMax=768M
TasksMax=256
Nice=5

[Install]
WantedBy=default.target
'''
    save(UNIT, text.encode())
    systemctl('daemon-reload')
    systemctl('enable', SERVICE)
    systemctl('restart', SERVICE)
    print(f'Local dashboard: http://127.0.0.1:{config["port"]}/')
    print(f'Login: admin. Retrieve the private password with: {sys.executable} {STATE / "local-console.py"} credentials')
    print('Deployment SHA-256:', hashlib.sha256(artifact.read_bytes()).hexdigest())


def main():
    if os.getuid() == 0:
        raise ValueError('Run as your ordinary desktop user, without sudo')
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    deployment = commands.add_parser('install', help='Install/update and start the local user service; retain the login')
    deployment.add_argument('--jar', required=True)
    deployment.add_argument('--java')
    deployment.add_argument('--port', type=int)
    plugins=deployment.add_mutually_exclusive_group()
    plugins.add_argument('--plugins-dir',help='Explicit trusted plugin directory; existing JAR hashes are pinned')
    plugins.add_argument('--no-plugins',action='store_true',help='Disable previously installed external plugins')
    deployment.add_argument('--properties', help='Copy a private Spring properties file for per-script paths and adapters')
    deployment.add_argument('--linux-utils-root', help='Trusted LinuxUtils checkout; resolve once and save privately, including its WebUI Compose path')
    deployment.add_argument('--allowed-root', action='append', help='Explicit permitted action folder; repeat for multiple folders, omit for monitor-only use')
    for command in ['run', 'start', 'stop', 'status', 'credentials']:
        commands.add_parser(command)
    args = parser.parse_args()
    private_state()
    if args.command == 'install':
        install(args)
    elif args.command == 'run':
        config = configuration()
        checked_private(STATE / 'app.jar')
        if (STATE/'application-local.properties').exists(): checked_private(STATE/'application-local.properties')
        env = {k: v for k, v in os.environ.items() if not k.startswith(('DASHBOARD_', 'SPRING_', 'LOGGING_', 'LOADER_')) and k not in {'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS'}}
        env.update(DASHBOARD_BUILD_ID=hashlib.sha256((STATE/'app.jar').read_bytes()).hexdigest()[:12], SPRING_CONFIG_LOCATION='classpath:/application.yml,optional:'+ (STATE/'application-local.properties').as_uri(), LOGGING_LEVEL_ROOT='INFO', DASHBOARD_USER=config['user'], DASHBOARD_PASSWORD=config['password'], DASHBOARD_PORT=str(config['port']),
                   DASHBOARD_BIND_ADDRESS='127.0.0.1', DASHBOARD_HTTPS='false', DASHBOARD_CONFIG_FILE=str(STATE / 'settings/config-revisions.tsv'))
        os.execve(config['java'], [config['java'], '-Xms64m', '-Xmx384m', *plugin_options(), '-jar', str(STATE / 'app.jar'), '--server.address=127.0.0.1', '--server.port='+str(config['port']), '--dashboard.config.file='+str(STATE/'settings/config-revisions.tsv')], env)
    elif args.command == 'credentials':
        config = configuration()
        print('Username:', config['user'])
        print('Password:', config['password'])
    else:
        result = systemctl(args.command, SERVICE, check=False)
        raise SystemExit(result.returncode)


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f'Local deployment failed: {error}', file=sys.stderr)
        raise SystemExit(1)
