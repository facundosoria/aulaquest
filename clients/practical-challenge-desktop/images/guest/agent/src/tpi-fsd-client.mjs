// Client for tpi-fsd long-running daemon.
// Spawns tpi-fsd via tpi-sandbox-exec (or node in tests/dev) and sends NDJSON commands over stdin/stdout.
// Restarts tpi-fsd if it crashes or terminates.
import { spawn } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import * as readline from 'node:readline';
import { fileURLToPath } from 'node:url';

const FSD_SCRIPT = fileURLToPath(new URL('./tpi-fsd.mjs', import.meta.url));
const SANDBOX_EXEC = '/usr/local/bin/tpi-sandbox-exec';
const STUDENT = { uid: 1000, gid: 1000 };
const REQUEST_TIMEOUT_MS = 30_000;

export function createFsdClient({
  workspace = '/workspace',
  spawnProcess = spawn,
  fsdScript = FSD_SCRIPT,
  sandboxExec = SANDBOX_EXEC,
  fsClient,
  // Test/dev only: running the daemon without the sandbox helper would execute it as the agent's user (root).
  allowUnsandboxed = false,
} = {}) {
  let child = null;
  let rl = null;
  const pending = new Map();
  let closed = false;

  function ensureProcess() {
    if (closed) throw new Error('fsd-client-closed');
    if (child && child.exitCode === null && !child.killed) {
      return child;
    }

    // Fail pending requests if any were waiting on old process
    for (const [id, req] of pending.entries()) {
      clearTimeout(req.timer);
      req.reject(new Error('fsd-process-crashed'));
      pending.delete(id);
    }

    let cmd;
    let args;

    // Check if sandboxExec exists. If fsClient provides existsSync or statSync, check it;
    // otherwise fallback to executing node directly (e.g. unit tests or local dev without sandbox helper).
    let hasSandbox = false;
    try {
      if (fsClient && typeof fsClient.existsSync === 'function') {
        hasSandbox = fsClient.existsSync(sandboxExec);
      }
    } catch {
      hasSandbox = false;
    }

    if (hasSandbox) {
      cmd = sandboxExec;
      args = [
        '--uid',
        String(STUDENT.uid),
        '--gid',
        String(STUDENT.gid),
        '--rw',
        workspace,
        '--ro',
        '/usr',
        '--ro',
        '/lib',
        '--ro',
        '/lib64',
        '--ro',
        '/bin',
        '--ro',
        '/opt',
        '--ro',
        '/etc',
        '--ro',
        '/proc',
        '--ro',
        '/dev',
        '--rw',
        '/dev/null',
        '--',
        '/usr/bin/node',
        fsdScript,
        workspace,
      ];
    } else if (allowUnsandboxed) {
      cmd = process.execPath;
      args = [fsdScript, workspace];
    } else {
      throw new Error('fsd-sandbox-unavailable');
    }

    child = spawnProcess(cmd, args, {
      cwd: workspace,
      stdio: ['pipe', 'pipe', 'pipe'],
    });

    if (child.stdout) {
      rl = readline.createInterface({
        input: child.stdout,
        terminal: false,
      });

      rl.on('line', (line) => {
        if (line.trim() === '') return;
        try {
          const res = JSON.parse(line);
          const req = pending.get(res.id);
          if (req) {
            clearTimeout(req.timer);
            pending.delete(res.id);
            req.resolve(res);
          }
        } catch {
          // Ignore malformed lines from stdout
        }
      });
    }

    child.on('error', () => {
      // Errors handled via exit/close or rejected requests
    });

    child.on('close', () => {
      for (const [id, req] of pending.entries()) {
        clearTimeout(req.timer);
        req.reject(new Error('fsd-process-exited'));
        pending.delete(id);
      }
      child = null;
      rl = null;
    });

    return child;
  }

  return {
    async send(op, payload = {}) {
      const proc = ensureProcess();
      const id = randomUUID();
      const req = { id, op, ...payload };

      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending.delete(id);
          reject(new Error('fsd-request-timeout'));
        }, REQUEST_TIMEOUT_MS);

        pending.set(id, { resolve, reject, timer });

        try {
          proc.stdin.write(`${JSON.stringify(req)}\n`);
        } catch (err) {
          clearTimeout(timer);
          pending.delete(id);
          reject(err);
        }
      });
    },

    close() {
      closed = true;
      if (child && child.exitCode === null && !child.killed) {
        child.kill('SIGTERM');
      }
      child = null;
    },

    get isRunning() {
      return child !== null && child.exitCode === null && !child.killed;
    },

    get process() {
      return child;
    },
  };
}
