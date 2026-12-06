#!/usr/bin/env node
// Builds (or reuses) the IDE image, starts a throwaway session and asserts the hardening
// requirements with `docker inspect` / `docker exec` and real HTTP requests.
//
// Usage: node scripts/verify-ide.mjs [--no-build] [--image tpi-ide:dev] [--keep]
//
// Result statuses:
//   PASS  requirement verified
//   FAIL  requirement violated (exit code 1)
//   GAP   known limitation of code-server itself (does not change the exit code). The Origin/Host
//         rows are GAPs HERE because this standalone launcher has no editor gateway; the app
//         publishes the editor through `images/editor-gateway`, which closes them (tests:
//         apps/desktop/src/main/adapters/editor-gateway.test.ts and ide-egress.integration.test.ts).
//
// DEV TOOL ONLY: this runs the IDE on a regular bridge network with free internet access and no
// egress control. It is NOT the production path; the app puts the IDE on an --internal network
// (see `npm run demo:ide-egress`).

import http from 'node:http';
import net from 'node:net';
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DEFAULT_IMAGE, docker, findFreeLoopbackPort, startIde, stopIde, waitForHttp } from './run-ide.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const contextDir = path.resolve(here, '..');
const repositoryRoot = path.resolve(contextDir, '..', '..');

const args = new Set(process.argv.slice(2));
const imageArgIdx = process.argv.indexOf('--image');
const image = imageArgIdx > 0 ? process.argv[imageArgIdx + 1] : DEFAULT_IMAGE;
const results = [];

function record(req, name, status, detail = '') {
  results.push({ req, name, status, detail });
}

function check(req, name, fn) {
  try {
    const out = fn();
    const ok = typeof out === 'object' ? out.ok : Boolean(out);
    record(req, name, ok ? 'PASS' : 'FAIL', typeof out === 'object' ? out.detail ?? '' : '');
  } catch (err) {
    record(req, name, 'FAIL', err.message.split('\n')[0]);
  }
}

const exec = (c, cmd, user = '1000:1000') =>
  docker(['exec', '-u', user, c, '/bin/sh', '-c', cmd], { allowFail: true });

function request({ port, method = 'GET', urlPath = '/', headers = {}, body }) {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port, method, path: urlPath, headers, timeout: 5000 }, (res) => {
      res.resume();
      resolve({ status: res.statusCode, headers: res.headers });
    });
    req.on('upgrade', (res, socket) => {
      socket.destroy();
      resolve({ status: res.statusCode, headers: res.headers });
    });
    req.on('timeout', () => req.destroy(new Error('request timeout')));
    req.on('error', reject);
    if (body) req.write(body);
    req.end();
  });
}

async function login(port, password) {
  const body = new URLSearchParams({ password }).toString();
  const res = await request({
    port, method: 'POST', urlPath: '/login',
    headers: { 'content-type': 'application/x-www-form-urlencoded', 'content-length': Buffer.byteLength(body) },
    body,
  });
  const cookie = (res.headers['set-cookie'] ?? []).map((c) => c.split(';')[0]).find((c) => c.startsWith('code-server-session='));
  return { status: res.status, cookie };
}

const wsHeaders = (extra) => ({
  connection: 'Upgrade',
  upgrade: 'websocket',
  'sec-websocket-version': '13',
  'sec-websocket-key': 'dGhlIHNhbXBsZSBub25jZQ==',
  ...extra,
});

function printTable() {
  const w = { req: 8, name: 62, status: 6 };
  const line = (r, n, s, d) => `${r.padEnd(w.req)} ${n.padEnd(w.name)} ${s.padEnd(w.status)} ${d}`;
  console.log('\n' + line('REQ', 'CHECK', 'RESULT', 'DETAIL'));
  console.log('-'.repeat(120));
  for (const r of results) console.log(line(r.req, r.name, r.status, r.detail));
  const count = (s) => results.filter((r) => r.status === s).length;
  console.log('-'.repeat(120));
  console.log(`PASS ${count('PASS')}   FAIL ${count('FAIL')}   GAP ${count('GAP')}\n`);
}

async function main() {
  if (!args.has('--no-build')) {
    execFileSync(process.execPath, [path.join(repositoryRoot, 'agent', 'build.mjs')], {
      cwd: repositoryRoot,
      stdio: 'inherit',
    });
    console.log(`Building ${image} ...`);
    docker(['build', '-q', '-t', image, contextDir]);
  } else {
    docker(['image', 'inspect', image]);
  }
  const imageInfo = JSON.parse(docker(['image', 'inspect', image]).stdout)[0];

  const taken = await new Promise((resolve) => {
    const srv = net.createServer().listen({ host: '127.0.0.1', port: 0 }, () => resolve(srv));
  });
  const fallback = await findFreeLoopbackPort(taken.address().port);
  record('IDE-016', 'busy default port -> another free loopback port is chosen',
    fallback !== taken.address().port && fallback > 0 ? 'PASS' : 'FAIL', `busy=${taken.address().port} chosen=${fallback}`);
  taken.close();

  // port: 0 -> never the default, proves the "free port" fallback path works while the default may be taken.
  const session = await startIde({ image, port: 0 });
  console.log(`Session ${session.id} up at ${session.url}`);
  let exitCode = 0;
  try {
    const c = session.container;
    const info = JSON.parse(docker(['inspect', c]).stdout)[0];
    const hc = info.HostConfig;

    // --- Image / users -------------------------------------------------------------------
    check('IDE-001', 'image has a content-addressed id (digest reporting hook)', () => ({
      ok: /^sha256:[0-9a-f]{64}$/.test(imageInfo.Id), detail: imageInfo.Id.slice(0, 19),
    }));
    check('IDE-001', 'git and code-server installed', () => {
      const r = exec(c, 'git --version && code-server --version | head -n1');
      return { ok: r.status === 0, detail: r.stdout.replace(/\n/g, ' | ') };
    });
    check('IDE-003', 'shell user is non-root (uid 1000, student)', () => {
      const r = exec(c, 'id -u; id -un');
      const [uid, name] = r.stdout.split('\n');
      return { ok: uid === '1000' && name === 'student' && info.Config.User === '1000:1000', detail: `uid=${uid} user=${name}` };
    });
    check('IDE-003', 'tpiagent system user (uid 1001) exists, dir mode 0700', () => {
      const r = exec(c, 'id -u tpiagent; stat -c "%a %U" /var/lib/tpi-agent');
      return { ok: r.stdout === '1001\n700 tpiagent', detail: r.stdout.replace(/\n/g, ' | ') };
    });
    check('IDE-001', 'bundled telemetry agent is readable but immutable to the student', () => {
      const r = exec(c, 'test -r /opt/tpi/agent/telemetry-agent.mjs && test ! -w /opt/tpi/agent/telemetry-agent.mjs && echo agent-ok');
      return { ok: r.status === 0 && r.stdout === 'agent-ok', detail: r.stdout || r.stderr };
    });
    check('IDE-001', 'bundled terminal capture extension is a read-only built-in extension the student cannot remove', () => {
      const r = exec(c, 'd=/opt/code-server/lib/vscode/extensions/tpi.telemetry-capture-1.0.0; test -f $d/package.json && test -f $d/extension.js && test ! -w $d && test ! -w $d/extension.js && test ! -e /home/student/.local/share/code-server/extensions/tpi.telemetry-capture-1.0.0 && echo extension-ok');
      return { ok: r.status === 0 && r.stdout === 'extension-ok', detail: r.stdout || r.stderr };
    });
    check('IDE-003', 'agent private dir is a tmpfs, mode 700, owner tpiagent, nosuid,nodev (like RUN-001)', () => {
      const r = exec(c, 'stat -c "%a %U:%G" /var/lib/tpi-agent; grep " /var/lib/tpi-agent " /proc/self/mountinfo');
      const [perm = '', mount = ''] = r.stdout.split('\n');
      const opts = (mount.split(' ')[5] ?? '').split(',');
      return {
        ok: perm === '700 tpiagent:tpiagent' && opts.includes('nosuid') && opts.includes('nodev') && /- tmpfs /.test(mount),
        detail: `${perm} options=${opts.join(',')}`,
      };
    });
    // Runs as 1001:1000, the identity the agent really has (TELEMETRY_AGENT_USER), not 1001:1001.
    check('IDE-003', 'tpiagent (1001:1000) can create and remove a dir under /var/lib/tpi-agent (read-only rootfs)', () => {
      const r = exec(c, 'd=$(mktemp -d /var/lib/tpi-agent/push-XXXXXX) && test -d "$d" && rm -rf "$d" && echo agent-dir-ok', '1001:1000');
      return { ok: r.status === 0 && r.stdout === 'agent-dir-ok', detail: r.stdout || r.stderr };
    });
    check('IDE-003', 'student cannot read /var/lib/tpi-agent', () => {
      const r = exec(c, 'ls /var/lib/tpi-agent 2>&1; cat /var/lib/tpi-agent/x 2>&1', '1000:1000');
      return { ok: /Permission denied/.test(r.stdout + r.stderr), detail: (r.stdout || r.stderr).split('\n')[0] };
    });
    check('IDE-003', 'no setuid/setgid files in the image', () => {
      const r = exec(c, 'find / -xdev -type f \\( -perm -4000 -o -perm -2000 \\) 2>/dev/null | head -n 5');
      return { ok: r.status === 0 && r.stdout === '', detail: r.stdout || 'none found' };
    });
    check('IDE-003', 'sudo and docker binaries absent', () => {
      const r = exec(c, 'command -v sudo docker');
      return { ok: r.stdout === '', detail: r.stdout || 'not found' };
    });

    check('IDE-014', 'Runner client (tpi-run) and mvn shim are present and runnable by the student', () => {
      const r = exec(c, 'command -v tpi-run; command -v mvn; tpi-run --help >/dev/null && echo help-ok');
      return { ok: r.status === 0 && /tpi-run/.test(r.stdout) && /mvn/.test(r.stdout) && /help-ok/.test(r.stdout), detail: r.stdout.replace(/\n/g, ' | ') };
    });
    check('IDE-014', 'no real Maven or JDK in the IDE image: java, javac and jar are shims over the Maven toolchain', () => {
      const r = exec(c, 'for t in java javac jar; do grep -c "tpi-run maven -- $t" /usr/local/bin/$t; done; command -v mvn');
      return { ok: r.stdout.split('\n').slice(0, 3).join(',') === '1,1,1' && !/\/(usr\/lib\/jvm|opt\/(jdk|java))/.test(r.stdout), detail: r.stdout.replace(/\n/g, ' | ') };
    });
    check('RUN-001', 'bridge socket dir is a tmpfs owned by tpiagent, group student, nosuid,nodev', () => {
      const r = exec(c, 'stat -c "%a %U:%G" /run/tpi; grep " /run/tpi " /proc/self/mountinfo');
      const [perm = '', mount = ''] = r.stdout.split('\n');
      const opts = (mount.split(' ')[5] ?? '').split(',');
      return {
        ok: perm === '750 tpiagent:student' && opts.includes('nosuid') && opts.includes('nodev') && /tmpfs/.test(mount),
        detail: `${perm} options=${opts.join(',')}`,
      };
    });
    check('RUN-001', 'student cannot create files in the bridge socket dir (only tpiagent makes the socket)', () => {
      const r = exec(c, 'touch /run/tpi/x 2>&1');
      return { ok: /Permission denied/.test(r.stdout + r.stderr), detail: (r.stdout || r.stderr).split('\n')[0] };
    });

    // --- Docker isolation ----------------------------------------------------------------
    check('IDE-002', 'no docker.sock inside the container', () => {
      const r = exec(c, 'test ! -e /var/run/docker.sock && test ! -e /run/docker.sock && echo absent');
      return { ok: r.stdout === 'absent' };
    });
    check('IDE-002', 'no docker.sock in mounts/binds', () => {
      const all = JSON.stringify([info.Mounts, hc.Binds]);
      return { ok: !/docker\.sock/.test(all) };
    });
    check('IDE-002', 'not privileged, not host network/pid/ipc', () => ({
      ok: hc.Privileged === false && hc.NetworkMode !== 'host' && hc.PidMode !== 'host' && hc.IpcMode !== 'host',
      detail: `privileged=${hc.Privileged} network=${hc.NetworkMode}`,
    }));
    check('IDE-002', 'CapDrop is ALL and CapAdd is empty', () => ({
      ok: (hc.CapDrop ?? []).includes('ALL') && !(hc.CapAdd ?? []).length,
      detail: `CapDrop=${JSON.stringify(hc.CapDrop)} CapAdd=${JSON.stringify(hc.CapAdd)}`,
    }));
    check('IDE-002', 'effective capabilities of PID 1 are empty (CapEff=0)', () => {
      const r = exec(c, 'grep CapEff /proc/1/status');
      return { ok: /CapEff:\s+0+$/.test(r.stdout), detail: r.stdout };
    });
    check('IDE-003', 'no-new-privileges is set', () => ({
      ok: (hc.SecurityOpt ?? []).includes('no-new-privileges'), detail: JSON.stringify(hc.SecurityOpt),
    }));
    check('IDE-017', 'root filesystem is read-only (inspect + write attempt)', () => {
      const r = exec(c, 'touch /usr/local/bin/pwn 2>&1');
      return { ok: hc.ReadonlyRootfs === true && /Read-only file system/.test(r.stdout + r.stderr), detail: `ReadonlyRootfs=${hc.ReadonlyRootfs}` };
    });

    // --- Resources, ports, labels --------------------------------------------------------
    check('IDE-016', 'CPU, memory and pids limits set', () => ({
      ok: hc.NanoCpus > 0 && hc.Memory > 0 && hc.PidsLimit > 0,
      detail: `cpus=${hc.NanoCpus / 1e9} mem=${(hc.Memory / 2 ** 20) | 0}MiB pids=${hc.PidsLimit}`,
    }));
    check('IDE-016', 'published port is bound to 127.0.0.1 only', () => {
      const b = info.NetworkSettings.Ports['8443/tcp'] ?? [];
      return { ok: b.length > 0 && b.every((x) => x.HostIp === '127.0.0.1'), detail: JSON.stringify(b) };
    });
    check('IDE-016', 'session label tpi.session present and matches', () => ({
      ok: info.Config.Labels['tpi.session'] === session.id, detail: `tpi.session=${info.Config.Labels['tpi.session']}`,
    }));
    // --- Workspace volume ----------------------------------------------------------------
    check('IDE-018', 'workspace mounted with nosuid,nodev (mountinfo)', () => {
      const r = exec(c, 'grep " /workspace " /proc/self/mountinfo');
      const opts = (r.stdout.split(' ')[5] ?? '').split(',');
      return { ok: opts.includes('nosuid') && opts.includes('nodev'), detail: `options=${opts.join(',')} fs=${r.stdout.split(' - ')[1]?.split(' ')[0]}` };
    });
    check('IDE-018', 'workspace volume is the only persistent mount, no host paths', () => {
      const ws = info.Mounts.find((m) => m.Destination === '/workspace');
      const others = info.Mounts.filter((m) => m.Destination !== '/workspace');
      return {
        ok: ws?.Type === 'volume' && others.every((m) => m.Type === 'tmpfs'),
        detail: info.Mounts.map((m) => `${m.Type}:${m.Destination}`).join(' '),
      };
    });
    check('IDE-018', 'student can write to workspace', () => {
      const r = exec(c, 'echo persisted > /workspace/verify.txt && cat /workspace/verify.txt');
      return { ok: r.stdout === 'persisted' };
    });

    // --- Auth and Origin -----------------------------------------------------------------
    const unauth = await request({ port: session.port, urlPath: '/' });
    record('IDE-016', 'unauthenticated request is redirected to login',
      /login/.test(String(unauth.headers.location)) && unauth.status === 302 ? 'PASS' : 'FAIL', `status=${unauth.status} location=${unauth.headers.location}`);
    const bad = await login(session.port, 'definitely-wrong');
    record('IDE-016', 'wrong secret does not yield a session cookie', bad.cookie ? 'FAIL' : 'PASS', `status=${bad.status}`);
    const good = await login(session.port, session.secret);
    record('IDE-016', 'per-session secret yields a session cookie', good.cookie ? 'PASS' : 'FAIL', `status=${good.status}`);
    check('IDE-015', 'plaintext secret is not in any process environment (student view)', () => {
      // `docker exec env` would show the container config env; what matters is what running processes (and so the student terminal) inherit.
      // Only code-server's own processes (what the student terminal inherits); the `docker exec` shell itself carries the container config env.
      const scan = (pattern) => exec(c, `for p in /proc/[0-9]*; do grep -qa -e '[n]ode' $p/cmdline 2>/dev/null && grep -laF ${pattern} $p/environ 2>/dev/null; done`);
      const leak = scan(`-e ${session.secret} -e TPI_IDE_SECRET`);
      const hash = scan('-e HASHED_PASSWORD=');
      return { ok: leak.stdout === '', detail: `leaking processes: ${leak.stdout || 'none'}; hash-only env present=${hash.stdout !== ''}` };
      return { ok: !r.stdout.includes(session.secret) && !/TPI_IDE_SECRET/.test(r.stdout), detail: `scanned process environments; HASHED_PASSWORD present=${/HASHED_PASSWORD=/.test(r.stdout)}` };
    });
    if (good.cookie) {
      const page = await new Promise((resolve, reject) => {
        http.get({ host: '127.0.0.1', port: session.port, path: '/?folder=/workspace', headers: { cookie: good.cookie } }, (res) => {
          let b = ''; res.on('data', (d) => (b += d)); res.on('end', () => resolve(b));
        }).on('error', reject);
      });
      const cfg = page.replace(/&quot;/g, '"');
      record('IDE-009', 'extension gallery disabled in the served workbench config',
        /"extensionsGallery":\{\}/.test(cfg) ? 'PASS' : 'FAIL', (cfg.match(/"extensionsGallery":[^,]{0,60}/) ?? ['not found'])[0]);
      // The assistant robot: the served page references the overlay by its hashed name and the file is served.
      const overlaySrc = /src="([^"]*\/out\/vs\/code\/browser\/tpi\/tpi-overlay\.[0-9a-f]{10}\.js)"/.exec(page);
      if (overlaySrc) {
        // The page references the script by a relative src: resolve it against the page URL, as a browser does.
        const overlayPath = new URL(overlaySrc[1], `http://127.0.0.1:${session.port}/`).pathname;
        const served = await request({ port: session.port, urlPath: overlayPath, headers: { cookie: good.cookie } });
        const type = String(served.headers['content-type'] ?? '');
        record('IDE-019', 'workbench serves the hashed assistant overlay',
          served.status === 200 && /javascript/.test(type) ? 'PASS' : 'FAIL', `${overlayPath} -> ${served.status} ${type}`);
      } else {
        record('IDE-019', 'workbench serves the hashed assistant overlay', 'FAIL', 'the served workbench page does not reference tpi/tpi-overlay.<hash>.js');
      }
    } else {
      record('IDE-009', 'extension gallery disabled in the served workbench config', 'FAIL', 'no session cookie');
      record('IDE-019', 'workbench serves the hashed assistant overlay', 'FAIL', 'no session cookie');
    }

    const cookie = good.cookie ?? '';
    const origin = `http://127.0.0.1:${session.port}`;
    const wsPath = '/?reconnectionToken=verify&reconnection=false&skipWebSocketFrames=false';
    const wsGood = await request({ port: session.port, urlPath: wsPath, headers: wsHeaders({ cookie, origin }) });
    record('IDE-016', 'WebSocket with matching loopback Origin is accepted', wsGood.status === 101 ? 'PASS' : 'FAIL', `status=${wsGood.status}`);
    const wsEvil = await request({ port: session.port, urlPath: wsPath, headers: wsHeaders({ cookie, origin: 'http://evil.example' }) });
    record('IDE-016', 'WebSocket with foreign Origin is rejected', wsEvil.status === 403 ? 'PASS' : 'FAIL', `status=${wsEvil.status}`);
    const wsEvilHost = await request({ port: session.port, urlPath: wsPath, headers: wsHeaders({ cookie, origin: 'http://evil.example', host: 'evil.example' }) });
    record('IDE-016', 'WebSocket with foreign Host+Origin pair is rejected',
      wsEvilHost.status === 403 ? 'PASS' : 'GAP', `status=${wsEvilHost.status} (code-server only compares Origin to Host, no allowlist; closed by the editor gateway: editor-gateway.test.ts, ide-egress.integration.test.ts)`);
    const httpEvil = await request({ port: session.port, urlPath: '/?folder=/workspace', headers: { cookie, origin: 'http://evil.example' } });
    record('IDE-016', 'authenticated HTTP request with foreign Origin is rejected',
      httpEvil.status === 403 ? 'PASS' : 'GAP', `status=${httpEvil.status} (code-server does not check Origin on plain HTTP; closed by the editor gateway: editor-gateway.test.ts, ide-egress.integration.test.ts)`);
    const httpEvilHost = await request({ port: session.port, urlPath: '/?folder=/workspace', headers: { cookie, host: 'evil.example' } });
    record('IDE-016', 'authenticated HTTP request with foreign Host is rejected',
      httpEvilHost.status === 403 ? 'PASS' : 'GAP', `status=${httpEvilHost.status} (no Host allowlist in code-server; closed by the editor gateway: editor-gateway.test.ts, ide-egress.integration.test.ts)`);

    // --- Restart: persistence and pristine system paths ----------------------------------
    docker(['restart', '-t', '2', c]);
    await waitForHttp(`${session.url}healthz`);
    check('IDE-018', 'workspace file survives a container restart', () => {
      const r = exec(c, 'cat /workspace/verify.txt');
      return { ok: r.stdout === 'persisted' };
    });
    check('IDE-017', 'home/tmp state is not carried over a restart (tmpfs)', () => {
      const r = exec(c, 'ls -A /tmp | wc -l');
      return { ok: Number(r.stdout) === 0, detail: `/tmp entries after restart: ${r.stdout}` };
    });
  } catch (err) {
    record('-', 'verification run', 'FAIL', err.message);
  } finally {
    printTable();
    exitCode = results.some((r) => r.status === 'FAIL') ? 1 : 0;
    if (args.has('--keep')) {
      console.log(`Session ${session.id} kept running at ${session.url}`);
    } else {
      stopIde(session.id);
      console.log(`Session ${session.id} removed.`);
    }
  }
  process.exit(exitCode);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
