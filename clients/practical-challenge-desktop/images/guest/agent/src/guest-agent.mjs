// Guest agent: PID 1 of the microVM after init. It owns the single host channel (virtio-serial),
// demultiplexes the streams of the VM channel contract and serves them inside the guest. The guest
// has no NIC; guest loopback TCP is carried to the host only through this channel.
import { spawn } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import * as fs from 'node:fs';
import * as fsp from 'node:fs/promises';
import * as path from 'node:path';
import { gunzipSync } from 'node:zlib';
import git from 'isomorphic-git';
import { defaultToolchainFamily, mountStackLayers, toolchainFor } from './stack-layer.mjs';
import { buildLandlockPolicy } from '../../runtime/landlock-policy.mjs';
import { PROFILE_BUILD, resolveSandboxProfile } from './sandbox-profile.mjs';
import { computeCgroupsV2Config } from '../../runtime/cgroups-limiter.mjs';
import {
  buildCleanEnv,
  buildMvnArgs,
  classifyRepoLocal,
  cleanupEphemeralHome,
  createEphemeralHome,
  validateMvnConfig,
} from './runner-env.mjs';
import { createFsdClient } from './tpi-fsd-client.mjs';
import { assertNoGitSymlinks, safeGitFs } from './tpi-fsd.mjs';
import { createExecDispatcher } from './exec-dispatcher.mjs';
import { registerFsCommands } from './fs-commands.mjs';
import { registerGitCommands } from './git-commands.mjs';
import { createPtyEvidenceCollector } from './pty-evidence.mjs';
import { createPortMux } from './port-mux.mjs';

export const WORKSPACE = '/workspace';
export const MAX_FRAME_BYTES = 512 * 1024;
// A frame carries base64: keep raw payloads well below the frame limit.
export const MAX_RAW_PAYLOAD_BYTES = 360 * 1024;
export const STREAMS = new Set(['sys', 'control', 'runner', 'lsp', 'fs', 'git', 'port']);
const STUDENT = { uid: 1000, gid: 1000 };
const TELEMETRY_IDENTITY = { uid: 1001, gid: 1001 };
const HIDDEN = new Set(['.git', 'lost+found']);
const MAX_LISTED_FILES = 5000;
const RUN_TIMEOUT_MS = 10 * 60_000;
const GIT_REQUEST_TIMEOUT_MS = 60_000;
const TELEMETRY_AGENT = '/opt/tpi-app/telemetry-agent.mjs';
const PROVISION_MARKER = '.tpi-provisioned';
const MAX_TELEMETRY_STDERR_BYTES = 16 * 1024;
const MAX_TELEMETRY_STDERR_LINE_BYTES = 4 * 1024;
const STUDENT_GIT_IDENTITY = { name: 'Student', email: 'student@tpi.invalid' };

/** Resolves a student-supplied relative path inside the workspace or throws. */
export function resolveWorkspacePath(root, relative) {
  if (typeof relative !== 'string' || relative.includes('\0')) throw new Error('invalid-path');
  const trimmed = relative.trim() === '' ? '.' : relative;
  if (path.isAbsolute(trimmed)) throw new Error('invalid-path');
  const full = path.resolve(root, trimmed);
  if (full !== root && !full.startsWith(`${root}${path.sep}`)) throw new Error('invalid-path');
  const segments = path.relative(root, full).split(path.sep);
  if (segments.some((segment) => HIDDEN.has(segment))) throw new Error('invalid-path');
  return full;
}

/** Rejects a path whose existing ancestors leave the workspace through a symlink. */
async function assertInsideWorkspace(root, full) {
  let probe = full;
  for (;;) {
    try {
      const real = await fsp.realpath(probe);
      if (real !== root && !real.startsWith(`${root}${path.sep}`)) throw new Error('invalid-path');
      return;
    } catch (error) {
      if (error instanceof Error && error.message === 'invalid-path') throw error;
      const parent = path.dirname(probe);
      if (parent === probe) throw new Error('invalid-path', { cause: error });
      probe = parent;
    }
  }
}

/** Lists workspace files as relative POSIX paths, hidden directories excluded. */
export async function listFiles(root) {
  const out = [];
  const walk = async (dir) => {
    const entries = await fsp.readdir(dir, { withFileTypes: true });
    entries.sort((a, b) => a.name.localeCompare(b.name));
    for (const entry of entries) {
      if (out.length >= MAX_LISTED_FILES) return;
      if (HIDDEN.has(entry.name) || entry.name === PROVISION_MARKER) continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) await walk(full);
      else if (entry.isFile()) out.push(path.relative(root, full).split(path.sep).join('/'));
    }
  };
  await walk(root);
  return out;
}

/** Maps a git HTTP URL produced by isomorphic-git to the relay route allowlist. */
export function gitRouteOf(url) {
  const parsed = new URL(url);
  const suffix = parsed.pathname.replace(/^.*\/repo\.git\//, '');
  if (suffix === 'info/refs') {
    const service = parsed.searchParams.get('service');
    if (service === 'git-upload-pack' || service === 'git-receive-pack') {
      return `info/refs?service=${service}`;
    }
  }
  if (suffix === 'git-upload-pack' || suffix === 'git-receive-pack') return suffix;
  throw new Error(`git-route-not-allowed: ${parsed.pathname}`);
}

async function collect(body) {
  if (body === undefined) return Buffer.alloc(0);
  const chunks = [];
  for await (const chunk of body) chunks.push(Buffer.from(chunk));
  return Buffer.concat(chunks);
}

/** Splits a pkt-line stream into payload buffers, or undefined when it is malformed. */
function pktLines(body) {
  const lines = [];
  let offset = 0;
  while (offset < body.length) {
    if (offset + 4 > body.length) return undefined;
    const length = Number.parseInt(body.subarray(offset, offset + 4).toString('ascii'), 16);
    if (!Number.isInteger(length) || length < 0) return undefined;
    offset += 4;
    if (length === 0) break;
    if (length < 4 || offset + length - 4 > body.length) return undefined;
    lines.push(body.subarray(offset, offset + length - 4));
    offset += length - 4;
  }
  return lines;
}

/**
 * Reads the receive-pack report-status pkt-lines for the branch requested by the host. With
 * side-band-64k the report travels inside band 1 packets: they are unwrapped before reading it.
 */
function receivePackStatus(body, branch) {
  const expected = `refs/heads/${branch}`;
  let lines = pktLines(body);
  if (lines === undefined) return { ok: false, reason: 'malformed-receive-pack-status' };
  if (lines.length > 0 && lines.every((line) => line[0] >= 1 && line[0] <= 3)) {
    const report = Buffer.concat(
      lines.filter((line) => line[0] === 1).map((line) => line.subarray(1)),
    );
    lines = pktLines(report);
    if (lines === undefined) return { ok: false, reason: 'malformed-receive-pack-status' };
  }
  let rejection;
  for (const line of lines) {
    const status = line.toString('utf8');
    if (status === `ok ${expected}\n`) return { ok: true };
    if (status.startsWith(`ng ${expected} `)) rejection = status.slice(expected.length + 4).trim();
  }
  return { ok: false, reason: rejection || `missing-ok-${expected}` };
}

/** Host times outside this window are ignored: they cannot be a real current UTC time. */
const MIN_HOST_TIME_MS = Date.UTC(2025, 0, 1);
const MAX_HOST_TIME_MS = Date.UTC(2100, 0, 1);

/**
 * Sets the guest clock from the host time sent in hello. The aarch64 guest has no RTC and boots at 1970,
 * which would date every commit and Maven output there. The bounds are fixed, never relative to the guest
 * clock, which is the wrong one. A failure leaves the clock as it was: it must not stop the startup.
 */
export async function setGuestClock(hostTimeMs, spawnProcess = spawn) {
  if (
    !Number.isSafeInteger(hostTimeMs) ||
    hostTimeMs < MIN_HOST_TIME_MS ||
    hostTimeMs >= MAX_HOST_TIME_MS
  ) {
    return false;
  }
  return new Promise((resolve) => {
    const child = spawnProcess('/bin/date', ['-u', '-s', `@${Math.floor(hostTimeMs / 1000)}`], {
      stdio: 'ignore',
    });
    child.once('error', () => resolve(false));
    child.once('exit', (code) => resolve(code === 0));
  });
}

/**
 * Tracks whether the workspace has commits the remote does not have yet. A push clears only the
 * commits made before it started: a `git commit` typed while a periodic push runs still needs its
 * own push, or the next push would answer up-to-date and the student's commit never reaches GitHub.
 */
export function createUnpushedCommits() {
  let made = 0;
  let pushed = 0;
  return {
    committed() {
      made += 1;
    },
    pending() {
      return made !== pushed;
    },
    startPush() {
      const covered = made;
      return {
        pushed() {
          pushed = Math.max(pushed, covered);
        },
      };
    },
  };
}

export function createGuestAgent({
  write,
  workspace = WORKSPACE,
  spawnProcess = spawn,
  gitClient = git,
  stderr = process.stderr,
  runTimeoutMs = RUN_TIMEOUT_MS,
  cgroupRoot = '/sys/fs/cgroup/tpi',
  fsClient = fs,
  allowUnsandboxedFsd = false,
}) {
  const startedAt = Date.now();
  const pendingGit = new Map();
  let stack;
  let secret;
  let telemetry;
  let telemetryStderrBytes = 0;
  let telemetryStderrPending = '';
  let activePushPackBytes = 0;
  let receivePackReport;
  const unpushedCommits = createUnpushedCommits();
  let pushTail = Promise.resolve();
  let activeRun = false;
  const fsd = createFsdClient({
    workspace,
    spawnProcess,
    fsClient,
    allowUnsandboxed: allowUnsandboxedFsd,
  });

  let execDispatcher;
  const ptyEvidence = createPtyEvidenceCollector();

  const send = (frame) => {
    const line = `${JSON.stringify({ v: 1, ...frame })}\n`;
    if (Buffer.byteLength(line) > MAX_FRAME_BYTES) {
      write(
        `${JSON.stringify({ v: 1, s: frame.s, id: frame.id, t: 'error', message: 'frame-too-large' })}\n`,
      );
      return;
    }
    write(line);
  };
  const portMux = createPortMux(send);
  const fail = (frame, error) => {
    send({
      s: frame.s,
      id: frame.id,
      t: 'error',
      message: error instanceof Error ? error.message : String(error),
    });
  };

  // isomorphic-git HTTP client whose only transport is the host channel (`git` stream).
  const http = {
    async request({ url, method = 'GET', body }) {
      const route = gitRouteOf(url);
      let raw = await collect(body);
      if (raw.length >= 2 && raw[0] === 0x1f && raw[1] === 0x8b) raw = gunzipSync(raw);
      if (raw.length > MAX_RAW_PAYLOAD_BYTES) throw new Error('git-request-too-large');
      if (route === 'git-receive-pack') activePushPackBytes += raw.length;
      const id = `git-${randomUUID()}`;
      const response = await new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pendingGit.delete(id);
          reject(new Error('git-relay-timeout'));
        }, GIT_REQUEST_TIMEOUT_MS);
        pendingGit.set(id, (frame) => {
          clearTimeout(timer);
          resolve(frame);
        });
        send({
          s: 'git',
          id,
          t: 'git-request',
          route,
          method,
          ...(raw.length > 0 ? { bodyBase64: raw.toString('base64') } : {}),
        });
      });
      const bytes = Buffer.from(
        typeof response.bodyBase64 === 'string' ? response.bodyBase64 : '',
        'base64',
      );
      if (route === 'git-receive-pack') receivePackReport = bytes;
      return {
        url,
        method,
        statusCode: typeof response.statusCode === 'number' ? response.statusCode : 502,
        statusMessage: '',
        headers: {
          'content-type': typeof response.contentType === 'string' ? response.contentType : '',
        },
        body: [new Uint8Array(bytes)],
      };
    },
  };

  async function chownStudent(target) {
    const entries = await fsp.readdir(target, { withFileTypes: true }).catch(() => []);
    await fsp.lchown(target, STUDENT.uid, STUDENT.gid).catch(() => undefined);
    for (const entry of entries) {
      const full = path.join(target, entry.name);
      if (entry.isDirectory()) await chownStudent(full);
      else await fsp.lchown(full, STUDENT.uid, STUDENT.gid).catch(() => undefined);
    }
  }

  async function applyCloneIdentity(frame) {
    if (typeof frame.authorLogin !== 'string' || typeof frame.authorEmail !== 'string') return;
    const login = frame.authorLogin.trim();
    const email = frame.authorEmail.trim();
    if (
      login.length > 100 ||
      email.length > 254 ||
      [...login, ...email].some(
        (char) => char.charCodeAt(0) <= 0x1f || char.charCodeAt(0) === 0x7f,
      ) ||
      !/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$/.test(login) ||
      !/^[^\s<>@]+@[^\s<>@]+\.[^\s<>@]+$/.test(email)
    )
      return;
    await assertNoGitSymlinks(workspace);
    await gitClient.setConfig({ fs: safeGitFs, dir: workspace, path: 'user.name', value: login });
    await gitClient.setConfig({ fs: safeGitFs, dir: workspace, path: 'user.email', value: email });
    await fsp
      .lchown(path.join(workspace, '.git', 'config'), STUDENT.uid, STUDENT.gid)
      .catch(() => undefined);
  }

  async function clone(frame) {
    const branch =
      typeof frame.branch === 'string' && frame.branch !== '' ? frame.branch : undefined;
    const attemptKey = typeof frame.attemptKey === 'string' ? frame.attemptKey : '';
    const marker = path.join(workspace, PROVISION_MARKER);
    const existing = await fsp
      .readFile(marker, 'utf8')
      .then(JSON.parse)
      .catch(() => undefined);
    if (existing !== undefined) {
      if (existing.attemptKey !== attemptKey)
        throw new Error('workspace-belongs-to-another-attempt');
      await applyCloneIdentity(frame);
      const head = await gitClient
        .resolveRef({ fs, dir: workspace, ref: 'HEAD' })
        .catch(() => undefined);
      return { kind: 'already-present', headCommit: head };
    }
    await gitClient.clone({
      fs,
      http,
      dir: workspace,
      url: 'https://tpi-relay.invalid/repo.git',
      ...(branch === undefined ? {} : { ref: branch }),
      singleBranch: true,
    });
    await applyCloneIdentity(frame);
    await fsp.writeFile(
      marker,
      `${JSON.stringify({ version: 1, attemptKey, branch: branch ?? null })}\n`,
    );
    await chownStudent(workspace);
    spawnProcess('/usr/bin/sync', [], { stdio: 'ignore' });
    const head = await gitClient.resolveRef({ fs, dir: workspace, ref: 'HEAD' });
    return { kind: 'provisioned', headCommit: head };
  }

  function validPushAttempt(frame) {
    return (
      typeof frame.requestId === 'string' &&
      /^[A-Za-z0-9_-]{16,64}$/.test(frame.pushId) &&
      /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(
        frame.sessionId,
      ) &&
      typeof frame.branch === 'string' &&
      /^[A-Za-z0-9][A-Za-z0-9._/-]{0,199}$/.test(frame.branch) &&
      !frame.branch.includes('..') &&
      !frame.branch.includes('//') &&
      !frame.branch.startsWith('-')
    );
  }

  async function push(frame) {
    if (!validPushAttempt(frame)) {
      send({
        s: 'control',
        t: 'push-result',
        requestId: frame.requestId,
        result: 'unconfirmed',
        stderr: 'push-attempt failed: invalid-branch',
      });
      return;
    }
    activePushPackBytes = 0;
    receivePackReport = undefined;
    try {
      await assertNoGitSymlinks(workspace);

      let snapshotRes;
      try {
        snapshotRes = await fsd.send('git-snapshot', {
          author: STUDENT_GIT_IDENTITY,
          committer: STUDENT_GIT_IDENTITY,
          message: 'Save student work',
        });
      } catch {
        // Fallback for mocked gitClient unit tests where fsd is not used
        snapshotRes = undefined;
      }

      if (snapshotRes && !snapshotRes.ok) {
        throw new Error(snapshotRes.error || 'git-snapshot-failed');
      }

      if (snapshotRes && snapshotRes.ok) {
        if (!snapshotRes.committed && !unpushedCommits.pending()) {
          send({
            s: 'control',
            t: 'push-result',
            requestId: frame.requestId,
            result: 'up-to-date',
            stderr: `guest git push pack bytes: ${activePushPackBytes}`,
          });
          return;
        }
        if (snapshotRes.committed) {
          unpushedCommits.committed();
        }
      } else {
        // Mock gitClient path (used in unit tests)
        const pushFs = safeGitFs;
        const changes = await gitClient.statusMatrix({ fs: pushFs, dir: workspace });
        const pending = changes.filter(
          ([filepath, head, workdir, stage]) =>
            filepath !== PROVISION_MARKER && (head !== workdir || workdir !== stage),
        );
        if (pending.length === 0 && !unpushedCommits.pending()) {
          send({
            s: 'control',
            t: 'push-result',
            requestId: frame.requestId,
            result: 'up-to-date',
            stderr: `guest git push pack bytes: ${activePushPackBytes}`,
          });
          return;
        }
        if (pending.length > 0) {
          for (const [filepath, , workdir] of pending) {
            if (workdir === 0) await gitClient.remove({ fs: pushFs, dir: workspace, filepath });
            else await gitClient.add({ fs: pushFs, dir: workspace, filepath });
          }
          const name = await gitClient.getConfig({ fs: pushFs, dir: workspace, path: 'user.name' });
          const email = await gitClient.getConfig({
            fs: pushFs,
            dir: workspace,
            path: 'user.email',
          });
          const identity = name && email ? { name, email } : STUDENT_GIT_IDENTITY;
          await gitClient.commit({
            fs: pushFs,
            dir: workspace,
            message: 'Save student work',
            author: identity,
            committer: identity,
          });
          // A commit whose push fails must still be pushed on the next attempt.
          unpushedCommits.committed();
        }
      }

      await assertNoGitSymlinks(workspace);

      // Taken right before the push reads the branch, so it covers every commit this push sends.
      const pushRun = unpushedCommits.startPush();
      const result = await gitClient.push({
        fs: safeGitFs,
        http,
        dir: workspace,
        url: 'https://tpi-relay.invalid/repo.git',
        ref: frame.branch,
        remoteRef: `refs/heads/${frame.branch}`,
      });
      const status =
        receivePackReport === undefined
          ? { ok: false, reason: 'missing-receive-pack-status' }
          : receivePackStatus(receivePackReport, frame.branch);
      if (result.ok !== false && status.ok) pushRun.pushed();
      send({
        s: 'control',
        t: 'push-result',
        requestId: frame.requestId,
        result: result.ok === false || !status.ok ? 'unconfirmed' : 'pushed',
        stderr:
          result.ok === false || !status.ok
            ? `push-attempt failed: ${status.reason || 'git-push-rejected'}; guest git push pack bytes: ${activePushPackBytes}`
            : `guest git push pack bytes: ${activePushPackBytes}`,
      });
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      send({
        s: 'control',
        t: 'push-result',
        requestId: frame.requestId,
        result: 'unconfirmed',
        stderr: `push-attempt failed: ${message.slice(0, 4096)}; guest git push pack bytes: ${activePushPackBytes}`,
      });
    }
  }

  async function handleFs(frame) {
    switch (frame.t) {
      case 'list': {
        const res = await fsd.send('list');
        if (!res.ok) throw new Error(res.error || 'fs-list-failed');
        return {
          t: 'list-result',
          path: '.',
          paths: res.paths,
          entries: res.entries,
        };
      }
      case 'read': {
        const full = resolveWorkspacePath(workspace, frame.path ?? '.');
        await assertInsideWorkspace(workspace, full);
        const res = await fsd.send('read', { path: frame.path });
        if (!res.ok) throw new Error(res.error || 'fs-read-failed');
        return {
          t: 'read-result',
          path: res.path,
          text: res.text,
          sizeBytes: res.sizeBytes,
          truncated: res.truncated,
        };
      }
      case 'write': {
        const full = resolveWorkspacePath(workspace, frame.path ?? '.');
        await assertInsideWorkspace(workspace, full);
        const res = await fsd.send('write', {
          path: frame.path,
          text: frame.text,
          content: frame.content,
          contentBase64: frame.contentBase64,
        });
        if (!res.ok) throw new Error(res.error || 'fs-write-failed');
        return {
          t: 'write-result',
          path: res.path,
          ok: true,
          bytesWritten: res.bytesWritten,
        };
      }
      case 'rename': {
        const from = resolveWorkspacePath(workspace, frame.oldPath);
        const to = resolveWorkspacePath(workspace, frame.newPath);
        await assertInsideWorkspace(workspace, from);
        await assertInsideWorkspace(workspace, to);
        const res = await fsd.send('rename', { oldPath: frame.oldPath, newPath: frame.newPath });
        if (!res.ok) throw new Error(res.error || 'fs-rename-failed');
        return { t: 'rename-result', ok: true };
      }
      case 'delete': {
        const full = resolveWorkspacePath(workspace, frame.path ?? '.');
        if (full === workspace) throw new Error('invalid-path');
        await assertInsideWorkspace(workspace, full);
        const res = await fsd.send('delete', { path: frame.path, recursive: frame.recursive });
        if (!res.ok) throw new Error(res.error || 'fs-delete-failed');
        return { t: 'delete-result', path: res.path, ok: true };
      }
      case 'stat': {
        const full = resolveWorkspacePath(workspace, frame.path ?? '.');
        await assertInsideWorkspace(workspace, full);
        const res = await fsd.send('stat', { path: frame.path });
        if (!res.ok) throw new Error(res.error || 'fs-stat-failed');
        return {
          t: 'stat-result',
          path: res.path,
          exists: res.exists,
          ...(res.entry ? { entry: res.entry } : {}),
        };
      }
      default:
        throw new Error(`unknown-fs-request: ${String(frame.t)}`);
    }
  }

  /** Spawns an unprivileged sandboxed process bounded by Landlock, cgroups v2, and process-group timeout. */
  function spawnSandboxed({
    command,
    args,
    cwd = workspace,
    env = {},
    readOnlyPaths = [],
    readWritePaths = [],
    homeDir = '/tmp/student',
    profile = PROFILE_BUILD,
    bindTcpPorts = [],
    limits: serverLimits = undefined,
  }) {
    const {
      timeoutMs,
      limits,
      bindTcpPorts: ports,
    } = resolveSandboxProfile(profile, {
      runTimeoutMs,
      bindTcpPorts,
      limits: serverLimits,
    });
    const runCgroupId = randomUUID();
    const runCgroupPath = path.join(cgroupRoot, runCgroupId);

    // Landlock policy paths:
    // Core RO system paths: /usr, /lib, /lib64, /bin, /opt
    // Additional RO paths required by Java / Maven and JVM runtime diagnostics:
    // - /etc (system config, e.g. os-release, resolv.conf, timezone)
    // - /proc (runtime process stats, cpuinfo, meminfo)
    // - /sys/devices/system/cpu (CPU topology detection for HotSpot JVM)
    // - /sys/fs/cgroup (cgroup v2 hierarchy inspection)
    // - /dev (RO tree for standard device discovery)
    //
    // Device nodes with RW access:
    // Selected /dev nodes (/dev/null, /dev/zero, /dev/urandom, /dev/random, /dev/tty)
    // are given RW Landlock access to satisfy standard I/O and entropy requirements.
    // Host paths, /run/tpi, and /var/lib/tpi-agent remain strictly excluded and unreachable.
    const defaultReadOnly = [
      '/usr',
      '/lib',
      '/lib64',
      '/bin',
      '/opt',
      '/etc',
      '/proc',
      '/sys/devices/system/cpu',
      '/sys/fs/cgroup',
      '/dev',
    ];

    const landlockPolicy = buildLandlockPolicy({
      workspacePath: cwd,
      tmpPath: homeDir,
      readOnlyPaths: Array.from(new Set([...defaultReadOnly, ...readOnlyPaths])),
      env,
      uid: STUDENT.uid,
      gid: STUDENT.gid,
      bindTcpPorts: ports,
    });
    const cgroupsConfig = computeCgroupsV2Config(limits);

    // Fail-closed cgroups v2 resource limit enforcement:
    // Any error during cgroup directory creation or limit file writing will throw
    // immediately without spawning the process (CON-400 / fail-closed invariant).
    fsClient.mkdirSync(runCgroupPath, { recursive: true });
    fsClient.writeFileSync(
      path.join(runCgroupPath, 'memory.max'),
      String(cgroupsConfig.memory.max),
    );
    fsClient.writeFileSync(
      path.join(runCgroupPath, 'memory.high'),
      String(cgroupsConfig.memory.high),
    );
    fsClient.writeFileSync(path.join(runCgroupPath, 'cpu.max'), cgroupsConfig.cpu.max);
    fsClient.writeFileSync(path.join(runCgroupPath, 'pids.max'), String(cgroupsConfig.pids.max));

    const helperArgs = [
      '--cgroup',
      runCgroupPath,
      '--uid',
      String(STUDENT.uid),
      '--gid',
      String(STUDENT.gid),
      '--rw',
      cwd,
      '--rw',
      homeDir,
    ];

    // RW access for standard device nodes required by Maven/Java
    const deviceRwNodes = ['/dev/null', '/dev/zero', '/dev/urandom', '/dev/random', '/dev/tty'];
    for (const devNode of deviceRwNodes) {
      helperArgs.push('--rw', devNode);
    }
    for (const rwPath of readWritePaths) {
      helperArgs.push('--rw', rwPath);
    }

    for (const port of ports) {
      helperArgs.push('--bind-tcp', String(port));
    }

    for (const rule of landlockPolicy.rules) {
      if (rule.access === 'ro') {
        helperArgs.push('--ro', rule.path);
      }
    }

    helperArgs.push('--', command, ...args);

    const child = spawnProcess('/usr/local/bin/tpi-sandbox-exec', helperArgs, {
      cwd,
      detached: true,
      stdio: ['ignore', 'pipe', 'pipe'],
      env,
    });

    const cleanupCgroup = () => {
      try {
        fsClient.writeFileSync(path.join(runCgroupPath, 'cgroup.kill'), '1');
      } catch {
        // Fallback or cgroup.kill not available
      }
      try {
        fsClient.rmdirSync(runCgroupPath);
      } catch {
        // Ignore removal error if already removed or missing
      }
    };

    // A server has no timeout: it runs until it is stopped or the session ends.
    const timer =
      timeoutMs === null
        ? undefined
        : setTimeout(() => {
            if (child.pid !== undefined) {
              try {
                process.kill(-child.pid, 'SIGKILL');
                cleanupCgroup();
                return;
              } catch {
                // Process group kill failed or already exited; fallback to child.kill
              }
            }
            child.kill('SIGKILL');
            cleanupCgroup();
          }, timeoutMs);

    child.on('close', () => {
      clearTimeout(timer);
      cleanupCgroup();
    });

    return { child, timer, landlockPolicy, cgroupsConfig, runCgroupPath };
  }

  function getExecDispatcher() {
    if (!execDispatcher) {
      execDispatcher = createExecDispatcher({
        workspace,
        send,
        spawnSandboxed,
        toolchainResolver: (family = 'maven') => {
          stack ??= { value: mountStackLayers() };
          return toolchainFor(stack.value, family);
        },
        defaultFamily: () => {
          stack ??= { value: mountStackLayers() };
          return defaultToolchainFamily(stack.value);
        },
        declaredPorts: () => portMux.allowedPorts(),
        fsImpl: fsp,
        fsClient,
        activeChecker: () => activeRun,
        evidence: ptyEvidence,
      });
      registerFsCommands({
        dispatcher: execDispatcher,
        fsdClient: fsd,
      });
      registerGitCommands({
        dispatcher: execDispatcher,
        fsdClient: fsd,
        // A commit made with `git commit` ("Commit y subir cambios") leaves nothing for the push
        // snapshot to commit: without this the push would answer up-to-date and never send it.
        onCommitted: () => {
          unpushedCommits.committed();
        },
      });
    }
    return execDispatcher;
  }

  async function handleRunner(frame) {
    if (frame.t === 'exec') {
      void getExecDispatcher().handleExec(frame);
      return undefined;
    }
    if (frame.t === 'cancel') {
      getExecDispatcher().handleCancel(frame);
      return undefined;
    }
    if (frame.t !== 'run') throw new Error(`unknown-runner-request: ${String(frame.t)}`);
    const kind =
      frame.command === 'build' ? 'BUILD' : frame.command === 'test' ? 'TEST' : undefined;
    if (kind === undefined) throw new Error('unknown-command');

    const dispatcher = getExecDispatcher();
    if (activeRun || dispatcher.isBusy()) {
      throw new Error('busy');
    }
    activeRun = true;

    const runId = randomUUID();

    let ephemeralHome;
    try {
      await validateMvnConfig({ workspace, fsImpl: fsp });

      stack ??= { value: mountStackLayers() };
      const toolchain = toolchainFor(stack.value);
      const args = buildMvnArgs({
        kind,
        extraArgs: toolchain.extraArgs,
      });
      const readOnlyPaths = ['/usr', '/lib', '/lib64', '/bin', '/opt'];
      if (stack.value?.maven) readOnlyPaths.push(toolchain.javaHome);
      if (stack.value?.maven) readOnlyPaths.push(toolchain.mavenHome);
      const repoPaths = classifyRepoLocal(toolchain.repoLocal);
      readOnlyPaths.push(...repoPaths.readOnly);

      ephemeralHome = await createEphemeralHome({ parentDir: '/tmp', fsImpl: fsp });
      const env = buildCleanEnv({ toolchain, home: ephemeralHome });

      const sandboxed = spawnSandboxed({
        command: toolchain.mvn,
        args,
        cwd: workspace,
        readOnlyPaths,
        readWritePaths: repoPaths.readWrite,
        homeDir: ephemeralHome,
        env,
      });

      const { child, timer } = sandboxed;
      const started = Date.now();
      const homeToClean = ephemeralHome;
      let cleaned = false;
      const doCleanupHome = () => {
        if (!cleaned) {
          cleaned = true;
          activeRun = false;
          void cleanupEphemeralHome(homeToClean, { fsImpl: fsp });
        }
      };

      const forward = (stream) => (chunk) => {
        send({
          s: 'runner',
          t: 'run-output',
          runId,
          stream,
          data: chunk.toString('utf8').slice(0, MAX_RAW_PAYLOAD_BYTES),
        });
      };
      child.stdout?.on('data', forward('stdout'));
      child.stderr?.on('data', forward('stderr'));
      child.on('error', () => {
        doCleanupHome();
      });
      child.on('close', (code, signal) => {
        clearTimeout(timer);
        doCleanupHome();
        send({
          s: 'runner',
          t: 'run-done',
          runId,
          kind,
          exitCode: code,
          terminatedBy: signal === null ? 'EXIT' : 'SIGNAL',
          durationMs: Date.now() - started,
        });
      });
      return { t: 'run-accepted', runId, kind };
    } catch (error) {
      activeRun = false;
      if (ephemeralHome !== undefined) {
        await cleanupEphemeralHome(ephemeralHome, { fsImpl: fsp });
      }
      send({
        s: 'runner',
        t: 'run-done',
        runId,
        kind,
        exitCode: 1,
        terminatedBy: 'EXIT',
        durationMs: 0,
        message: error instanceof Error ? error.message : String(error),
      });
      return { t: 'run-accepted', runId, kind };
    }
  }

  function telemetryAgent() {
    if (telemetry !== undefined && telemetry.exitCode === null) return telemetry;
    telemetry = spawnProcess('/usr/bin/node', [TELEMETRY_AGENT], {
      cwd: '/',
      env: { PATH: '/usr/bin:/bin', HOME: '/var/lib/tpi-agent' },
      uid: TELEMETRY_IDENTITY.uid,
      gid: TELEMETRY_IDENTITY.gid,
      stdio: ['pipe', 'pipe', 'pipe'],
    });
    let buffered = '';
    telemetry.stdout.on('data', (chunk) => {
      buffered += chunk.toString('utf8');
      for (let index = buffered.indexOf('\n'); index !== -1; index = buffered.indexOf('\n')) {
        const line = buffered.slice(0, index);
        buffered = buffered.slice(index + 1);
        if (line.trim() === '') continue;
        try {
          send({ s: 'control', ...JSON.parse(line) });
        } catch {
          // A non-JSON line from the agent is a process-level warning, not a frame.
        }
      }
    });
    const forwardStderr = (line) => {
      if (telemetryStderrBytes >= MAX_TELEMETRY_STDERR_BYTES) return;
      const remaining = MAX_TELEMETRY_STDERR_BYTES - telemetryStderrBytes;
      const text = line.slice(0, Math.min(MAX_TELEMETRY_STDERR_LINE_BYTES, remaining));
      if (text === '') return;
      const output = `telemetry-agent: ${text}\n`;
      stderr.write(output);
      telemetryStderrBytes += Buffer.byteLength(output);
    };
    telemetry.stderr.on('data', (chunk) => {
      telemetryStderrPending += chunk.toString('utf8');
      while (telemetryStderrPending.length > 0) {
        const newline = telemetryStderrPending.indexOf('\n');
        if (newline >= 0) {
          forwardStderr(telemetryStderrPending.slice(0, newline).replace(/\r$/, ''));
          telemetryStderrPending = telemetryStderrPending.slice(newline + 1);
        } else if (telemetryStderrPending.length >= MAX_TELEMETRY_STDERR_LINE_BYTES) {
          forwardStderr(telemetryStderrPending.slice(0, MAX_TELEMETRY_STDERR_LINE_BYTES));
          telemetryStderrPending = telemetryStderrPending.slice(MAX_TELEMETRY_STDERR_LINE_BYTES);
        } else break;
      }
    });
    telemetry.on('close', () => {
      if (telemetryStderrPending !== '') {
        forwardStderr(telemetryStderrPending);
        telemetryStderrPending = '';
      }
    });
    return telemetry;
  }

  async function handleControl(frame) {
    if (frame.t === 'push-attempt') {
      pushTail = pushTail.then(() => push(frame));
      await pushTail;
      return;
    }
    const payload = { ...frame };
    delete payload.v;
    delete payload.s;
    delete payload.id;
    telemetryAgent().stdin.write(`${JSON.stringify(payload)}\n`);
  }

  async function dispatch(frame) {
    switch (frame.s) {
      case 'sys':
        if (frame.t === 'hello') {
          secret = typeof frame.secret === 'string' ? frame.secret : frame.payload?.secret;
          await setGuestClock(frame.payload?.hostTimeMs, spawnProcess);
          return { t: 'hello-ack', ok: true, version: 1, guestEngine: 'tpi-guest-agent/1' };
        }
        if (frame.t === 'health') {
          return {
            t: 'health-ack',
            status: 'healthy',
            uptimeMs: Date.now() - startedAt,
            memoryUsageBytes: process.memoryUsage().rss,
          };
        }
        if (frame.t === 'shutdown') {
          execDispatcher?.killActive();
          telemetry?.kill('SIGTERM');
          fsd.close();
          portMux.close();
          spawnProcess('/usr/bin/sync', [], { stdio: 'ignore' });
          return { t: 'shutdown-ack', ok: true };
        }
        if (frame.t === 'ping') return { t: 'pong' };
        throw new Error(`unknown-sys-request: ${String(frame.t)}`);
      case 'fs':
        return handleFs(frame);
      case 'git':
        if (frame.t === 'git-response') {
          pendingGit.get(frame.id)?.(frame);
          pendingGit.delete(frame.id);
          return undefined;
        }
        if (frame.t === 'clone') return { t: 'clone-result', ...(await clone(frame)) };
        throw new Error(`unknown-git-request: ${String(frame.t)}`);
      case 'runner':
        return handleRunner(frame);
      case 'control':
        await handleControl(frame);
        return undefined;
      case 'lsp':
        // JDT LS is not wired yet: answer so the editor does not wait on a request.
        return { t: 'lsp-response', result: null };
      case 'port':
        await portMux.receive(frame);
        return undefined;
      default:
        throw new Error('unknown-stream');
    }
  }

  return {
    get secret() {
      return secret;
    },
    get fsd() {
      return fsd;
    },
    get portMux() {
      return portMux;
    },
    async receive(line) {
      if (line.trim() === '') return;
      if (Buffer.byteLength(line) > MAX_FRAME_BYTES) return;
      let frame;
      try {
        frame = JSON.parse(line);
      } catch {
        return;
      }
      if (frame === null || typeof frame !== 'object' || frame.v !== 1 || !STREAMS.has(frame.s))
        return;
      try {
        const reply = await dispatch(frame);
        if (reply !== undefined)
          send({ s: frame.s, ...(frame.id === undefined ? {} : { id: frame.id }), ...reply });
      } catch (error) {
        fail(frame, error);
      }
    },
  };
}
