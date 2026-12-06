/**
 * A real Git smart HTTP backend for the mock (`git http-backend`), so the app can clone and push the repository of a
 * simulated attempt. One bare repository per attempt, seeded from a fixture directory the first time it is asked for.
 * Development only: the device proof the real proxy demands is NOT verified here.
 */
import { execFileSync, spawn } from 'node:child_process';
import { cpSync, existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import type { IncomingMessage, ServerResponse } from 'node:http';

const BRANCH = 'main';
const IDENTITY = ['-c', 'user.name=Mock', '-c', 'user.email=mock@example.edu'];

export interface MockGitBackend {
  /** Answers one smart HTTP request (`info/refs`, `git-upload-pack`, `git-receive-pack`) for an attempt. */
  serve(
    req: IncomingMessage,
    res: ServerResponse,
    attemptId: string,
    operation: string,
    query: string,
  ): Promise<void>;
}

/** Creates the bare repository of an attempt from the fixture, with one commit on `main`. */
function seedRepository(root: string, attemptId: string, fixtureDir: string): void {
  const bare = join(root, `${attemptId}.git`);
  if (existsSync(bare)) return;
  const work = mkdtempSync(join(root, 'seed-'));
  cpSync(fixtureDir, work, { recursive: true });
  const git = (cwd: string, ...args: string[]): void => {
    execFileSync('git', [...IDENTITY, ...args], { cwd, stdio: 'ignore' });
  };
  git(work, 'init', '-q', '-b', BRANCH);
  git(work, 'add', '-A');
  git(work, 'commit', '-q', '-m', 'Initial commit of the attempt');
  git(root, 'init', '-q', '--bare', '-b', BRANCH, bare);
  git(bare, 'config', 'http.receivepack', 'true');
  git(bare, 'config', 'http.uploadpack', 'true');
  git(work, 'push', '-q', bare, BRANCH);
}

function readAll(req: IncomingMessage): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    req.on('data', (chunk: Buffer) => chunks.push(chunk));
    req.on('end', () => {
      resolve(Buffer.concat(chunks));
    });
    req.on('error', reject);
  });
}

/** Splits the CGI answer of `git http-backend` into status, headers and body. */
function parseCgi(
  output: Buffer,
): { status: number; headers: Record<string, string>; body: Buffer } | undefined {
  const split = output.indexOf('\r\n\r\n');
  if (split < 0) return undefined;
  const headers: Record<string, string> = {};
  let status = 200;
  for (const line of output.subarray(0, split).toString('utf8').split('\r\n')) {
    const colon = line.indexOf(':');
    if (colon < 0) continue;
    const name = line.slice(0, colon).trim();
    const value = line.slice(colon + 1).trim();
    if (name.toLowerCase() === 'status') status = Number.parseInt(value, 10);
    else headers[name] = value;
  }
  return { status, headers, body: output.subarray(split + 4) };
}

export function createMockGitBackend(fixtureDir: string): MockGitBackend {
  const root = mkdtempSync(join(tmpdir(), 'tpi-mock-git-'));
  return {
    async serve(req, res, attemptId, operation, query) {
      seedRepository(root, attemptId, fixtureDir);
      const body = await readAll(req);
      const encoding = req.headers['content-encoding'];
      const env: NodeJS.ProcessEnv = {
        ...process.env,
        GIT_PROJECT_ROOT: root,
        GIT_HTTP_EXPORT_ALL: '1',
        REQUEST_METHOD: req.method ?? 'GET',
        PATH_INFO: `/${attemptId}.git/${operation}`,
        QUERY_STRING: query.replace(/^\?/, ''),
        CONTENT_TYPE: req.headers['content-type'] ?? '',
        CONTENT_LENGTH: String(body.length),
        REMOTE_USER: 'student',
        REMOTE_ADDR: '127.0.0.1',
        ...(typeof encoding === 'string' ? { HTTP_CONTENT_ENCODING: encoding } : {}),
      };
      const child = spawn('git', ['http-backend'], { env, stdio: ['pipe', 'pipe', 'ignore'] });
      child.stdin.end(body);
      const chunks: Buffer[] = [];
      for await (const chunk of child.stdout as AsyncIterable<Buffer>) chunks.push(chunk);
      const answer = parseCgi(Buffer.concat(chunks));
      if (answer === undefined) {
        res.writeHead(502);
        res.end();
        return;
      }
      res.writeHead(answer.status, answer.headers);
      res.end(answer.body);
    },
  };
}
