#!/usr/bin/env node
// Starts / stops a hardened IDE container session (code-server) on a free loopback port.
// Node ESM, no dependencies. Docker CLI must be on PATH.
//
// DEV TOOL ONLY, NOT THE PRODUCTION PATH: the container sits on a regular bridge network with free
// access to the internet, the LAN and the Docker host, and publishes the editor directly, without
// the Host/Origin checks of the editor gateway. The app does neither: it puts the IDE on an
// --internal network, publishes it through `images/editor-gateway` and lets only the backend out
// through an allowlist proxy (IDE-009, IDE-016; see `npm run demo:ide-egress`).
//
// Usage:
//   node scripts/run-ide.mjs [--image tpi-ide:dev] [--port 8443] [--cpus 2] [--memory 3072m]
//   node scripts/run-ide.mjs --stop [<session-id>]
//   node scripts/run-ide.mjs --list
//
// Every resource created for a session carries the label `tpi.session=<id>`; --stop removes
// only resources with that exact label value.

import { execFileSync, spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import net from 'node:net';
import http from 'node:http';
import { pathToFileURL } from 'node:url';

export const DEFAULT_IMAGE = 'tpi-ide:dev';
export const DEFAULT_PORT = 8443;
export const CONTAINER_PORT = 8443;
const SESSION_ID_RE = /^[0-9a-f]{8}$/;

export function docker(args, { env, input, allowFail = false } = {}) {
  const res = spawnSync('docker', args, {
    encoding: 'utf8',
    env: env ?? process.env,
    input,
    maxBuffer: 64 * 1024 * 1024,
  });
  if (res.error) throw res.error;
  if (res.status !== 0 && !allowFail) {
    throw new Error(`docker ${args.join(' ')} failed (${res.status}): ${(res.stderr || res.stdout).trim()}`);
  }
  return { status: res.status, stdout: res.stdout.trim(), stderr: res.stderr.trim() };
}

function canListen(port) {
  return new Promise((resolve) => {
    const srv = net.createServer();
    srv.once('error', () => resolve(false));
    srv.listen({ host: '127.0.0.1', port, exclusive: true }, () => srv.close(() => resolve(true)));
  });
}

/** Returns `preferred` if free on loopback, otherwise an OS-assigned free loopback port. */
export async function findFreeLoopbackPort(preferred = DEFAULT_PORT) {
  if (preferred && (await canListen(preferred))) return preferred;
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.once('error', reject);
    srv.listen({ host: '127.0.0.1', port: 0 }, () => {
      const { port } = srv.address();
      srv.close(() => resolve(port));
    });
  });
}

export function sessionNames(id) {
  return { container: `tpi-ide-${id}`, workspace: `tpi-ws-${id}`, backing: `tpi-ws-${id}-data` };
}

/**
 * The workspace volume must be mounted nosuid,nodev (IDE-018). Docker's `--mount type=volume` has
 * no such switch, and a local-driver `o=bind,nosuid,nodev` volume does NOT work: Docker only does the
 * initial bind mount and silently drops nosuid/nodev (verified on Docker Desktop 29.8: the mount
 * shows plain `rw,relatime`). A real filesystem mount does honour the flags, so we use overlayfs:
 *   1. `<ws>-data`: plain named volume holding the data (persistent, daemon-managed) with
 *      three subdirs: lower (empty), upper (the actual files), work (overlayfs scratch).
 *   2. `<ws>`: local-driver volume of type overlay with `nosuid,nodev` over those dirs.
 * The IDE (and later the Runner) mounts (2). Because lowerdir is empty, the overlay is a
 * passthrough to upper/: files persist across container restarts and are shared by every
 * container mounting the volume. Mounting (1) once at /workspace makes Docker copy the image's
 * /workspace ownership (student 1000:1000) into it, so the student can create the subdirs.
 */
function createWorkspaceVolume(id, image) {
  const { workspace, backing } = sessionNames(id);
  const labels = ['--label', `tpi.session=${id}`, '--label', 'tpi.component=workspace'];
  docker(['volume', 'create', ...labels, backing]);
  docker([
    'run', '--rm', '--read-only', '--cap-drop=ALL', '--security-opt', 'no-new-privileges',
    '--network', 'none', '--user', '1000:1000', '--entrypoint', '/bin/mkdir',
    '-v', `${backing}:/workspace`, image, '-p', '/workspace/lower', '/workspace/upper', '/workspace/work',
  ]);
  const mp = docker(['volume', 'inspect', '--format', '{{.Mountpoint}}', backing]).stdout;
  docker([
    'volume', 'create', '--driver', 'local', ...labels,
    '--opt', 'type=overlay', '--opt', 'device=overlay',
    '--opt', `o=nosuid,nodev,lowerdir=${mp}/lower,upperdir=${mp}/upper,workdir=${mp}/work`,
    workspace,
  ]);
  return workspace;
}

export function waitForHttp(url, { timeoutMs = 60_000, intervalMs = 500 } = {}) {
  const deadline = Date.now() + timeoutMs;
  return new Promise((resolve, reject) => {
    const attempt = () => {
      const req = http.get(url, (res) => {
        res.resume();
        if (res.statusCode && res.statusCode < 500) return resolve(res.statusCode);
        retry();
      });
      req.setTimeout(2000, () => req.destroy());
      req.on('error', retry);
    };
    const retry = () => {
      if (Date.now() > deadline) return reject(new Error(`timeout waiting for ${url}`));
      setTimeout(attempt, intervalMs);
    };
    attempt();
  });
}

export async function startIde({ image = DEFAULT_IMAGE, port, cpus = '2', memory = '3072m', wait = true } = {}) {
  const id = randomBytes(4).toString('hex');
  const secret = randomBytes(24).toString('base64url');
  const hostPort = await findFreeLoopbackPort(port ?? DEFAULT_PORT);
  const names = sessionNames(id);
  const workspace = createWorkspaceVolume(id, image);

  const args = [
    'run', '-d',
    '--name', names.container,
    '--label', `tpi.session=${id}`,
    '--label', 'tpi.component=ide',
    '--user', '1000:1000',
    '--read-only',
    '--tmpfs', '/tmp:rw,nosuid,nodev,size=256m,mode=1777',
    '--tmpfs', '/home/student:rw,nosuid,nodev,size=512m,uid=1000,gid=1000,mode=0700',
    // Home of the Runner bridge socket (tpiagent, traversable by the student group only).
    '--tmpfs', '/run/tpi:rw,nosuid,nodev,size=1m,uid=1001,gid=1000,mode=0750',
    // Private working area of the telemetry agent (git push snapshots); the rootfs is read-only.
    '--tmpfs', '/var/lib/tpi-agent:rw,nosuid,nodev,size=160m,uid=1001,gid=1001,mode=0700',
    '--cap-drop=ALL',
    '--security-opt', 'no-new-privileges',
    '--cpus', String(cpus),
    '--memory', String(memory),
    '--memory-swap', String(memory),
    // The guarantee of the app's IDE container (decision D5); the cap above is a safety net.
    '--memory-reservation', '768m',
    '--pids-limit', '512',
    '--mount', `type=volume,src=${workspace},dst=/workspace`,
    '-p', `127.0.0.1:${hostPort}:${CONTAINER_PORT}`,
    // No value: docker reads it from its own environment, so the secret never shows up in `ps`.
    '-e', 'TPI_IDE_SECRET',
    image,
  ];
  docker(args, { env: { ...process.env, TPI_IDE_SECRET: secret } });

  const url = `http://127.0.0.1:${hostPort}/`;
  if (wait) await waitForHttp(`${url}healthz`);
  return { id, port: hostPort, secret, url, ...names };
}

export function listSessions() {
  const out = docker(['ps', '-a', '--filter', 'label=tpi.session', '--format', '{{.Label "tpi.session"}}']).stdout;
  return [...new Set(out.split('\n').map((s) => s.trim()).filter(Boolean))];
}

/** Removes ONLY containers and volumes labelled `tpi.session=<id>`. */
export function stopIde(id) {
  if (!SESSION_ID_RE.test(id)) throw new Error(`invalid session id: ${id}`);
  const filter = `label=tpi.session=${id}`;
  const containers = docker(['ps', '-aq', '--filter', filter]).stdout.split('\n').filter(Boolean);
  if (containers.length) docker(['rm', '-f', ...containers]);
  // The bind-backed volume must go before its backing volume.
  const volumes = docker(['volume', 'ls', '-q', '--filter', filter]).stdout.split('\n').filter(Boolean)
    .sort((a, b) => Number(a.endsWith('-data')) - Number(b.endsWith('-data')));
  for (const v of volumes) docker(['volume', 'rm', '-f', v]);
  return { containers, volumes };
}

function parseArgs(argv) {
  const opts = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    const next = () => argv[++i];
    if (a === '--stop') {
      opts.stop = true;
      if (argv[i + 1] && !argv[i + 1].startsWith('--')) opts.id = next();
    } else if (a === '--list') opts.list = true;
    else if (a === '--image') opts.image = next();
    else if (a === '--port') opts.port = Number(next());
    else if (a === '--cpus') opts.cpus = next();
    else if (a === '--memory') opts.memory = next();
    else throw new Error(`unknown argument: ${a}`);
  }
  return opts;
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.list) {
    console.log(listSessions().join('\n') || '(no sessions)');
    return;
  }
  if (opts.stop) {
    let id = opts.id;
    if (!id) {
      const all = listSessions();
      if (all.length !== 1) throw new Error(`pass a session id; known sessions: ${all.join(', ') || '(none)'}`);
      id = all[0];
    }
    const res = stopIde(id);
    console.log(`Stopped session ${id}: removed containers [${res.containers.join(', ')}], volumes [${res.volumes.join(', ')}]`);
    return;
  }
  const s = await startIde(opts);
  console.log(`IDE session ${s.id} is running.`);
  console.log(`  URL:      ${s.url}`);
  console.log(`  Secret:   ${s.secret}   (enter it in the code-server login page)`);
  console.log(`  Stop:     node images/ide/scripts/run-ide.mjs --stop ${s.id}`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((err) => {
    console.error(err.message);
    process.exit(1);
  });
}

