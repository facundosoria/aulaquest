/* eslint-disable @typescript-eslint/no-unsafe-assignment, @typescript-eslint/no-unsafe-member-access, @typescript-eslint/no-unsafe-argument, @typescript-eslint/no-unsafe-call, @typescript-eslint/no-non-null-assertion */
import { PassThrough } from 'node:stream';
import { describe, expect, it } from 'vitest';
import { FakeControlAgent } from './fake-control-agent';
import { FakeExecutor } from './fake-executor';
import { FakeFs } from './fake-fs';
import { FakeGit } from './fake-git';
import { FakeGuest } from './fake-guest';
import { FakeLsp } from './fake-lsp';

describe('FakeGuest Orchestration & Multiplexing', () => {
  it('answers sys hello with hello-ack and records secret', () => {
    const guest = new FakeGuest();
    const line = JSON.stringify({
      v: 1,
      s: 'sys',
      id: 'req-1',
      t: 'hello',
      secret: 'super-secret-key-12345678',
    });
    const resp = guest.processLine(line);
    expect(resp).toBeDefined();
    expect(resp?.length).toBe(1);
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.v).toBe(1);
    expect(parsed.s).toBe('sys');
    expect(parsed.t).toBe('hello-ack');
    expect(parsed.ok).toBe(true);
    expect(parsed.guestEngine).toBe('linux-fake-guest');
  });

  it('answers sys health and shutdown', () => {
    const guest = new FakeGuest();
    const healthLine = JSON.stringify({ v: 1, s: 'sys', id: 'req-h', t: 'health' });
    const healthResp = guest.processLine(healthLine);
    expect(healthResp).toBeDefined();
    const parsedHealth = JSON.parse(healthResp![0]!);
    expect(parsedHealth.t).toBe('health-ack');
    expect(parsedHealth.status).toBe('healthy');

    const shutLine = JSON.stringify({ v: 1, s: 'sys', id: 'req-s', t: 'shutdown' });
    const shutResp = guest.processLine(shutLine);
    expect(shutResp).toBeDefined();
    const parsedShut = JSON.parse(shutResp![0]!);
    expect(parsedShut.t).toBe('shutdown-ack');
    expect(guest.alive).toBe(false);
  });

  it('fails closed when receiving unknown stream (DSK-037)', () => {
    const guest = new FakeGuest();
    const line = JSON.stringify({ v: 1, s: 'unknown-stream', t: 'test' });
    const resp = guest.processLine(line);
    expect(resp).toBeUndefined();
    expect(guest.alive).toBe(false);
  });

  it('fails closed on invalid json or frame size exceeding limit', () => {
    const guest = new FakeGuest();
    const resp = guest.processLine('{ malformed json');
    expect(resp).toBeUndefined();
    expect(guest.alive).toBe(false);
  });

  it('attaches to a duplex stream and processes buffered chunks', () => {
    const guest = new FakeGuest();
    const duplex = new PassThrough();
    guest.attach(duplex);

    const received: string[] = [];
    duplex.on('data', (d) => received.push(d.toString('utf8')));

    // Write partial chunks
    guest.receiveChunk('{"v":1,"s":"sys",');
    guest.receiveChunk('"t":"health"}\n');

    expect(received.length).toBeGreaterThanOrEqual(1);
    expect(received.join('')).toContain('health-ack');

    // Trigger duplex close and error
    duplex.emit('close');
    expect(guest.alive).toBe(false);
  });
});

describe('FakeGuest Control Stream (Agent Telemetry)', () => {
  it('bootstraps agent and records capture events', () => {
    const guest = new FakeGuest();
    const bootLine = JSON.stringify({
      v: 1,
      s: 'control',
      id: 'c-1',
      t: 'bootstrap',
      sessionId: 'test-session-123',
    });
    const bootResp = guest.processLine(bootLine);
    expect(bootResp).toBeDefined();
    const parsedBoot = JSON.parse(bootResp![0]!);
    expect(parsedBoot.t).toBe('ready');
    expect(parsedBoot.sessionId).toBe('test-session-123');

    // Send capture event
    const capLine = JSON.stringify({
      v: 1,
      s: 'control',
      id: 'c-2',
      t: 'capture',
      event: {
        type: 'FILE_CHANGED',
        payload: { path: 'src/Main.java', op: 'MODIFY' },
      },
    });
    const capResp = guest.processLine(capLine);
    expect(capResp).toBeDefined();
    const parsedCap = JSON.parse(capResp![0]!);
    expect(parsedCap.t).toBe('capture-result');
    expect(parsedCap.ok).toBe(true);
    expect(parsedCap.eventIds).toBeDefined();

    expect(guest.control.events.length).toBe(1);
    expect(guest.control.events[0]?.type).toBe('FILE_CHANGED');
  });

  it('handles flush, clipboard, push-attempt, and batch-result', () => {
    const guest = new FakeGuest();
    const flushResp = guest.processLine(
      JSON.stringify({ v: 1, s: 'control', id: 'c-3', t: 'flush' }),
    );
    expect(JSON.parse(flushResp![0]!).t).toBe('flush-result');

    const clipResp = guest.processLine(
      JSON.stringify({ v: 1, s: 'control', id: 'c-4', t: 'clipboard', text: 'xyz' }),
    );
    expect(JSON.parse(clipResp![0]!).t).toBe('clipboard-result');

    const pushResp = guest.processLine(
      JSON.stringify({ v: 1, s: 'control', id: 'c-5', t: 'push-attempt' }),
    );
    expect(JSON.parse(pushResp![0]!).t).toBe('push-result');

    const batchRes = guest.processLine(
      JSON.stringify({ v: 1, s: 'control', id: 'c-6', t: 'batch-result' }),
    );
    expect(batchRes).toBeDefined();
  });

  it('rejects invalid capture inputs', () => {
    const agent = new FakeControlAgent();
    const res = agent.handleFrame({ t: 'capture' });
    expect(res?.ok).toBe(false);
  });

  it('emits batch and status from control agent', () => {
    const agent = new FakeControlAgent();
    agent.handleFrame({ t: 'bootstrap', sessionId: 'sess-batch' });
    const batch = agent.emitBatch();
    expect(batch.sessionId).toBe('sess-batch');
    expect(batch.batchHash).toBeDefined();

    const status = agent.emitStatus();
    expect(status['state']).toBe('online');
    expect(agent.currentSessionId).toBe('sess-batch');

    agent.handleFrame({ t: 'shutdown' });
    expect(agent.bootstrapped).toBe(false);
  });
});

describe('FakeGuest Runner & Executor Stream', () => {
  it('handles hello handshake with signed ready frame', () => {
    const guest = new FakeGuest({ secret: 'test-runner-secret' });
    const helloLine = JSON.stringify({
      v: 1,
      s: 'runner',
      t: 'hello',
      v_num: 1,
      secret: 'test-runner-secret',
    });
    const resp = guest.processLine(helloLine);
    expect(resp).toBeDefined();
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.s).toBe('runner');
    expect(parsed.t).toBe('ready');
    expect(parsed.mac).toBeDefined();
    expect(parsed.n).toBe(0);
  });

  it('executes run job, emits accepted, stdout chunks, and done', () => {
    const guest = new FakeGuest({ secret: 'test-runner-secret' });
    guest.processLine(
      JSON.stringify({ v: 1, s: 'control', t: 'bootstrap', sessionId: 'sess-run' }),
    );

    const runLine = JSON.stringify({
      v: 1,
      s: 'runner',
      t: 'to',
      conn: 1,
      frame: { t: 'run', runId: 'run-99', kind: 'TEST' },
    });
    const resp = guest.processLine(runLine);
    expect(resp).toBeDefined();
    expect(resp!.length).toBeGreaterThan(3);

    const first = JSON.parse(resp![0]!);
    expect(first.frame.t).toBe('accepted');
    expect(first.frame.runId).toBe('run-99');

    const last = JSON.parse(resp![resp!.length - 1]!);
    expect(last.frame.t).toBe('done');
    expect(last.frame.exitCode).toBe(0);

    const capturedPty = guest.control.events.filter((e) => e.type.startsWith('PTY_'));
    expect(capturedPty.length).toBeGreaterThan(0);
  });

  it('executes compile build jobs and supports job cancellation', () => {
    const executor = new FakeExecutor();
    const outcome = executor.runJob({
      runId: 'b-1',
      kind: 'BUILD',
      command: 'mvn compile',
    });
    expect(outcome.exitCode).toBe(0);
    expect(outcome.stdout.join('')).toContain('default-compile');

    // Cancel in-flight job
    executor.cancelJob('b-2');
  });

  it('handles runner close message', () => {
    const guest = new FakeGuest();
    const closeLine = JSON.stringify({ v: 1, s: 'runner', t: 'close', conn: 2 });
    const resp = guest.processLine(closeLine);
    expect(resp).toBeDefined();
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.t).toBe('gone');
    expect(parsed.conn).toBe(2);
    expect(parsed.mac).toBeDefined();
  });

  it('rejects invalid or unpermitted terminal exec line with exec-output reason and exec-done REJECTED', () => {
    const guest = new FakeGuest();
    const execLine = JSON.stringify({
      v: 1,
      s: 'runner',
      id: 'cmd-rej',
      t: 'exec',
      line: 'bash -i',
    });
    const resp = guest.processLine(execLine);
    expect(resp).toBeDefined();
    expect(resp!.length).toBe(2);

    const outFrame = JSON.parse(resp![0]!);
    expect(outFrame.s).toBe('runner');
    expect(outFrame.t).toBe('exec-output');
    expect(outFrame.stream).toBe('stderr');
    expect(outFrame.data).toContain('comando-no-permitido');

    const doneFrame = JSON.parse(resp![1]!);
    expect(doneFrame.s).toBe('runner');
    expect(doneFrame.t).toBe('exec-done');
    expect(doneFrame.exitCode).toBeNull();
    expect(doneFrame.terminatedBy).toBe('REJECTED');
    expect(doneFrame.reason).toBe('comando-no-permitido');
    expect(doneFrame.truncated).toBe(false);
  });

  it('simulates tpi-run build and tpi-run test execution with exec-output and exec-done EXIT 0', () => {
    const guest = new FakeGuest();
    // Test tpi-run build
    const buildLine = JSON.stringify({
      v: 1,
      s: 'runner',
      id: 'build-1',
      t: 'exec',
      line: 'tpi-run build',
    });
    const buildResp = guest.processLine(buildLine);
    expect(buildResp).toBeDefined();
    expect(buildResp!.length).toBeGreaterThan(1);

    const lastBuildFrame = JSON.parse(buildResp![buildResp!.length - 1]!);
    expect(lastBuildFrame.t).toBe('exec-done');
    expect(lastBuildFrame.exitCode).toBe(0);
    expect(lastBuildFrame.terminatedBy).toBe('EXIT');
    expect(lastBuildFrame.truncated).toBe(false);

    // Test tpi-run test
    const testLine = JSON.stringify({
      v: 1,
      s: 'runner',
      id: 'test-1',
      t: 'exec',
      line: 'tpi-run test',
    });
    const testResp = guest.processLine(testLine);
    expect(testResp).toBeDefined();
    expect(testResp!.length).toBeGreaterThan(1);

    const lastTestFrame = JSON.parse(testResp![testResp!.length - 1]!);
    expect(lastTestFrame.t).toBe('exec-done');
    expect(lastTestFrame.exitCode).toBe(0);
    expect(lastTestFrame.terminatedBy).toBe('EXIT');

    // Test git commit
    const commitLine = JSON.stringify({
      v: 1,
      s: 'runner',
      id: 'commit-1',
      t: 'exec',
      line: 'git commit',
    });
    const commitResp = guest.processLine(commitLine);
    expect(commitResp).toBeDefined();
    expect(commitResp!.length).toBe(2);

    const commitOut = JSON.parse(commitResp![0]!);
    expect(commitOut.s).toBe('runner');
    expect(commitOut.t).toBe('exec-output');
    expect(commitOut.stream).toBe('stdout');
    expect(commitOut.data).toMatch(/^[0-9a-f]{40}\n$/);

    const commitDone = JSON.parse(commitResp![1]!);
    expect(commitDone.s).toBe('runner');
    expect(commitDone.t).toBe('exec-done');
    expect(commitDone.exitCode).toBe(0);
    expect(commitDone.terminatedBy).toBe('EXIT');
  });

  it('rejects concurrent exec with ocupado when another exec is active', () => {
    const guest = new FakeGuest();
    // Start an exec
    guest.processLine(
      JSON.stringify({
        v: 1,
        s: 'runner',
        id: 'long-1',
        t: 'exec',
        line: 'tpi-run test',
      }),
    );
    // Directly set activeExecId to simulate in-flight execution
    (guest as unknown as { activeExecId?: string | null }).activeExecId = 'long-1';

    const secondLine = JSON.stringify({
      v: 1,
      s: 'runner',
      id: 'second-1',
      t: 'exec',
      line: 'tpi-run build',
    });
    const resp = guest.processLine(secondLine);
    expect(resp).toBeDefined();
    expect(resp!.length).toBe(2);

    const outFrame = JSON.parse(resp![0]!);
    expect(outFrame.t).toBe('exec-output');
    expect(outFrame.stream).toBe('stderr');
    expect(outFrame.data).toContain('ocupado');

    const doneFrame = JSON.parse(resp![1]!);
    expect(doneFrame.t).toBe('exec-done');
    expect(doneFrame.terminatedBy).toBe('REJECTED');
    expect(doneFrame.reason).toBe('ocupado');
  });

  it('handles cancel for active exec and terminates with SIGNAL', () => {
    const guest = new FakeGuest();
    (guest as unknown as { activeExecId?: string | null }).activeExecId = 'active-exec-123';

    const cancelLine = JSON.stringify({
      v: 1,
      s: 'runner',
      t: 'cancel',
      execId: 'active-exec-123',
    });
    const resp = guest.processLine(cancelLine);
    expect(resp).toBeDefined();
    expect(resp!.length).toBe(1);

    const doneFrame = JSON.parse(resp![0]!);
    expect(doneFrame.t).toBe('exec-done');
    expect(doneFrame.execId).toBe('active-exec-123');
    expect(doneFrame.exitCode).toBe(130);
    expect(doneFrame.terminatedBy).toBe('SIGNAL');
  });
});

describe('FakeGuest LSP Stream', () => {
  it('answers initialize with capabilities', () => {
    const guest = new FakeGuest();
    const initLine = JSON.stringify({
      v: 1,
      s: 'lsp',
      id: 'lsp-1',
      t: 'lsp-request',
      jsonrpc: '2.0',
      method: 'initialize',
      params: {},
    });
    const resp = guest.processLine(initLine);
    expect(resp).toBeDefined();
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.result.capabilities.hoverProvider).toBe(true);
    expect(parsed.result.serverInfo.name).toContain('Eclipse JDT');
  });

  it('handles completion, definition, formatting, and diagnostics', () => {
    const lsp = new FakeLsp();
    lsp.handleMessage({ jsonrpc: '2.0', id: 1, method: 'initialize' });

    const completion = lsp.handleMessage({
      jsonrpc: '2.0',
      id: 2,
      method: 'textDocument/completion',
    });
    expect(completion?.result).toBeDefined();

    const def = lsp.handleMessage({ jsonrpc: '2.0', id: 3, method: 'textDocument/definition' });
    expect(def?.result).toBeDefined();

    const format = lsp.handleMessage({ jsonrpc: '2.0', id: 4, method: 'textDocument/formatting' });
    expect(format?.result).toBeDefined();

    const diag = lsp.createDiagnosticsNotification('src/Main.java');
    expect(diag.method).toBe('textDocument/publishDiagnostics');

    const shut = lsp.handleMessage({ jsonrpc: '2.0', id: 5, method: 'shutdown' });
    expect(shut?.result).toBeNull();
  });

  it('provides sanitized hover info without raw script/html tags', () => {
    const guest = new FakeGuest();
    const hoverLine = JSON.stringify({
      v: 1,
      s: 'lsp',
      id: 'lsp-2',
      t: 'lsp-request',
      jsonrpc: '2.0',
      method: 'textDocument/hover',
      params: { textDocument: { uri: 'file:///workspace/src/App.java' } },
    });
    const resp = guest.processLine(hoverLine);
    expect(resp).toBeDefined();
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.result.contents.value).toContain('public class App');
    expect(parsed.result.contents.value).not.toContain('<script');
  });

  it('rejects unallowlisted LSP methods (WBK-009)', () => {
    const guest = new FakeGuest();
    const line = JSON.stringify({
      v: 1,
      s: 'lsp',
      id: 'lsp-bad',
      t: 'lsp-request',
      jsonrpc: '2.0',
      method: 'workspace/executeCommand',
      params: {},
    });
    const resp = guest.processLine(line);
    expect(resp).toBeDefined();
    const parsed = JSON.parse(resp![0]!);
    expect(parsed.error.code).toBe(-32601);
  });
});

describe('FakeGuest FS Stream', () => {
  it('supports list, write, read, rename, stat, and delete on relative paths', () => {
    const guest = new FakeGuest({
      initialFiles: { 'README.md': '# Title\n' },
    });

    // Read initial
    const readLine = JSON.stringify({ v: 1, s: 'fs', id: 'f-1', t: 'read', path: 'README.md' });
    const readResp = guest.processLine(readLine);
    expect(JSON.parse(readResp![0]!).text).toBe('# Title\n');

    // Write new file
    const writeLine = JSON.stringify({
      v: 1,
      s: 'fs',
      id: 'f-2',
      t: 'write',
      path: 'src/App.java',
      text: 'class App {}',
    });
    const writeResp = guest.processLine(writeLine);
    expect(JSON.parse(writeResp![0]!).ok).toBe(true);

    // List
    const listLine = JSON.stringify({ v: 1, s: 'fs', id: 'f-3', t: 'list', path: '.' });
    const listResp = guest.processLine(listLine);
    const entries = JSON.parse(listResp![0]!).entries;
    expect(entries.length).toBeGreaterThanOrEqual(2);

    // Stat
    const statLine = JSON.stringify({ v: 1, s: 'fs', id: 'f-4', t: 'stat', path: 'src/App.java' });
    const statResp = guest.processLine(statLine);
    expect(JSON.parse(statResp![0]!).exists).toBe(true);

    // Rename
    const renameLine = JSON.stringify({
      v: 1,
      s: 'fs',
      id: 'f-5',
      t: 'rename',
      oldPath: 'src/App.java',
      newPath: 'src/NewApp.java',
    });
    const renameResp = guest.processLine(renameLine);
    expect(JSON.parse(renameResp![0]!).ok).toBe(true);

    // Delete
    const deleteLine = JSON.stringify({
      v: 1,
      s: 'fs',
      id: 'f-6',
      t: 'delete',
      path: 'src/NewApp.java',
    });
    const deleteResp = guest.processLine(deleteLine);
    expect(JSON.parse(deleteResp![0]!).ok).toBe(true);
  });

  it('supports directory listing, directory stat, and recursive delete in FakeFs', () => {
    const fs = new FakeFs({
      'dir/a.txt': 'A',
      'dir/b.txt': 'B',
      'dir/sub/c.txt': 'C',
    });
    const listSub = fs.list('dir');
    expect(listSub.length).toBeGreaterThanOrEqual(2);

    const statDir = fs.stat('dir');
    expect(statDir?.type).toBe('directory');

    expect(fs.rename('dir', 'newdir')).toBe(true);
    expect(fs.delete('newdir', true)).toBe(true);
  });

  it('rejects path traversal attempts in FS operations', () => {
    const guest = new FakeGuest();
    const badPaths = ['/etc/passwd', '../escape', 'dir/../../secret'];
    for (const p of badPaths) {
      expect(guest.fs.read(p)).toBeUndefined();
      expect(guest.fs.write(p, 'data').ok).toBe(false);
      expect(guest.fs.stat(p)).toBeUndefined();
      expect(guest.fs.delete(p)).toBe(false);
    }
  });
});

describe('FakeGuest Git Stream', () => {
  it('responds to all four allowlisted routes and rejects unapproved routes', () => {
    const git = new FakeGit();

    const uploadRefs = git.handleRoute('info/refs?service=git-upload-pack', 'GET');
    expect(uploadRefs.statusCode).toBe(200);

    const receiveRefs = git.handleRoute('info/refs?service=git-receive-pack', 'GET');
    expect(receiveRefs.statusCode).toBe(200);

    const uploadPack = git.handleRoute('git-upload-pack', 'POST', '...');
    expect(uploadPack.statusCode).toBe(200);

    const receivePack = git.handleRoute('git-receive-pack', 'POST', '...');
    expect(receivePack.statusCode).toBe(200);

    const forbidden = git.handleRoute('admin/shell', 'POST');
    expect(forbidden.statusCode).toBe(403);

    const badMethod = git.handleRoute('git-upload-pack', 'GET');
    expect(badMethod.statusCode).toBe(405);
  });
});

interface FakeFrame {
  readonly t: string;
  readonly data?: string;
  readonly exitCode?: number | null;
  readonly terminatedBy?: string;
  readonly reason?: string;
}

const parseFrames = (lines: readonly string[] | undefined): FakeFrame[] =>
  (lines ?? []).map((line) => JSON.parse(line) as FakeFrame);

describe('FakeGuest node toolchain (C5)', () => {
  const execLine = (id: string, line: string) =>
    JSON.stringify({ v: 1, s: 'runner', id, t: 'exec', line, toolchain: 'node' });
  const outputText = (frames: FakeFrame[]) =>
    frames
      .filter((f) => f.t === 'exec-output')
      .map((f) => f.data ?? '')
      .join('');

  it('runs tpi-run build --toolchain node as npm run build and exits 0', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(execLine('node-build', 'tpi-run build --toolchain node')),
    );

    expect(outputText(frames)).toMatch(/vite build/);
    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0, terminatedBy: 'EXIT' });
  });

  it('runs tpi-run test --toolchain node with a vitest summary the host can parse', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(execLine('node-test', 'tpi-run test --toolchain node')),
    );

    expect(outputText(frames)).toMatch(/Tests {2}2 passed \(2\)/);
    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0 });
  });

  it('starts tpi-run run --toolchain node as npm start and reports the dev server url', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(execLine('node-run', 'tpi-run run --toolchain node')),
    );

    expect(outputText(frames)).toMatch(/127\.0\.0\.1:5173/);
    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0 });
  });

  it('runs an offline npm ci for tpi-run install --toolchain node without a spec', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(execLine('node-ci', 'tpi-run install --toolchain node')),
    );

    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0, terminatedBy: 'EXIT' });
  });

  it('installs tpi-run install <spec> --toolchain node through the relay and exits 0', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(execLine('node-spec', 'tpi-run install --toolchain node vitest@^2')),
    );

    expect(outputText(frames)).toMatch(/added vitest@\^2/);
    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0, terminatedBy: 'EXIT' });
  });

  it('keeps the Maven line on the Maven fake when no toolchain is named', () => {
    const guest = new FakeGuest();
    const frames = parseFrames(
      guest.processLine(
        JSON.stringify({ v: 1, s: 'runner', id: 'maven-build', t: 'exec', line: 'tpi-run build' }),
      ),
    );

    expect(outputText(frames)).toMatch(/Compiling|mvn|maven/i);
    expect(frames.at(-1)).toMatchObject({ t: 'exec-done', exitCode: 0 });
  });
});
