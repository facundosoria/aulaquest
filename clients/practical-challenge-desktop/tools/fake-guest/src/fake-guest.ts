/* eslint-disable @typescript-eslint/no-unused-vars, @typescript-eslint/no-unnecessary-condition, @typescript-eslint/no-unnecessary-type-assertion */
import { createHmac } from 'node:crypto';
import type { Duplex } from 'node:stream';
import {
  MAX_VM_FRAME_BYTES,
  VM_STREAMS,
  parseVmFrame,
  serializeVmFrame,
  type VmEnvelope,
  type VmStream,
} from '@tpi/contracts';

import { parseTerminalLine } from '@tpi/guest-protocol';

import { FakeControlAgent } from './fake-control-agent';
import { FakeExecutor, runFakeNodeJob } from './fake-executor';
import { FakeFs } from './fake-fs';
import { FakeGit } from './fake-git';
import { FakeLsp } from './fake-lsp';
import type { FakeGuestConfig } from './types';

export class FakeGuest {
  readonly control: FakeControlAgent;
  readonly executor: FakeExecutor;
  readonly lsp: FakeLsp;
  readonly fs: FakeFs;
  readonly git: FakeGit;

  private secret: string;
  private readonly cloneErrorStatus: number | undefined;
  private bridgeN: number = 0;
  private isAlive: boolean = true;
  private pendingBuffer: string = '';
  private stream?: Duplex;
  activeExecId: string | null = null;

  constructor(config: FakeGuestConfig = {}) {
    this.secret = config.secret ?? 'default-fake-guest-secret-123456';
    this.cloneErrorStatus = config.cloneErrorStatus;
    this.fs = new FakeFs(config.initialFiles ?? {});
    this.lsp = new FakeLsp();
    this.git = new FakeGit();

    this.control = new FakeControlAgent((frame) => {
      this.sendEnvelope('control', frame);
    });

    this.executor = new FakeExecutor((ptyFrame) => {
      // Forward PTY output into the control agent capture pipeline if bootstrapped
      if (this.control.bootstrapped) {
        if (ptyFrame.t === 'pty-command') {
          this.control.handleFrame({
            t: 'capture',
            event: {
              type: 'PTY_COMMAND',
              source: 'AGENT',
              payload: {
                command: ptyFrame['command'],
                cwd: ptyFrame['cwd'],
                startedAt: ptyFrame['startedAt'],
              },
            },
          });
        } else if (ptyFrame.t === 'pty-output') {
          this.control.handleFrame({
            t: 'capture',
            event: {
              type: 'PTY_OUTPUT',
              source: 'AGENT',
              payload: {
                commandEventId: ptyFrame['commandEventId'],
                chunk: ptyFrame['chunk'],
                truncated: ptyFrame['truncated'],
                final: ptyFrame['final'],
              },
            },
          });
        }
      }
    });
  }

  get alive(): boolean {
    return this.isAlive;
  }

  /** Attaches the fake guest to a live Duplex stream (vsock double, TCP socket, etc.). */
  attach(duplex: Duplex): void {
    this.stream = duplex;
    duplex.setEncoding?.('utf8');
    duplex.on('data', (chunk: string | Buffer) => {
      const text = typeof chunk === 'string' ? chunk : chunk.toString('utf8');
      this.receiveChunk(text);
    });
    duplex.on('close', () => {
      this.isAlive = false;
    });
    duplex.on('error', () => {
      this.isAlive = false;
    });
  }

  /** Feeds incoming stream text. */
  receiveChunk(text: string): string[] {
    this.pendingBuffer += text;
    const responses: string[] = [];

    for (;;) {
      const newlineIdx = this.pendingBuffer.indexOf('\n');
      if (newlineIdx === -1) break;
      const line = this.pendingBuffer.slice(0, newlineIdx);
      this.pendingBuffer = this.pendingBuffer.slice(newlineIdx + 1);

      if (line.trim() === '') continue;
      const res = this.processLine(line);
      if (res) {
        responses.push(...res);
      }
    }
    return responses;
  }

  /** Directly processes one serialized frame line. */
  processLine(line: string): string[] | undefined {
    if (!this.isAlive) return undefined;

    const parsed = parseVmFrame(line);
    if (!parsed.ok) {
      // Invalid JSON or oversize frame: drop channel immediately (fail-closed, DSK-037)
      this.closeChannel();
      return undefined;
    }

    const envelope = parsed.value;

    // Unknown stream: close channel fail-closed
    if (!VM_STREAMS.includes(envelope.s)) {
      this.closeChannel();
      return undefined;
    }

    const responses: VmEnvelope[] = [];
    this.dispatchStream(envelope, responses);

    const serializedResponses: string[] = [];
    for (const resp of responses) {
      const ser = serializeVmFrame(resp);
      if (ser.ok) {
        serializedResponses.push(ser.value);
        this.stream?.write(ser.value);
      }
    }
    return serializedResponses;
  }

  private dispatchStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const stream = env.s;
    const id = env.id;

    switch (stream) {
      case 'sys':
        this.handleSysStream(env, out);
        break;
      case 'control':
        this.handleControlStream(env, out);
        break;
      case 'runner':
        this.handleRunnerStream(env, out);
        break;
      case 'lsp':
        this.handleLspStream(env, out);
        break;
      case 'fs':
        this.handleFsStream(env, out);
        break;
      case 'git':
        this.handleGitStream(env, out);
        break;
      default:
        this.closeChannel();
        break;
    }
  }

  private handleSysStream(env: VmEnvelope, out: VmEnvelope[]): void {
    if (env.t === 'hello') {
      if (typeof env['secret'] === 'string') {
        this.secret = env['secret'];
      }
      out.push({
        v: 1,
        s: 'sys',
        id: env.id,
        t: 'hello-ack',
        ok: true,
        version: 1,
        guestEngine: 'linux-fake-guest',
      });
    } else if (env.t === 'health') {
      out.push({
        v: 1,
        s: 'sys',
        id: env.id,
        t: 'health-ack',
        status: 'healthy',
        uptimeMs: 15000,
        memoryUsageBytes: 41943040,
      });
    } else if (env.t === 'shutdown') {
      out.push({
        v: 1,
        s: 'sys',
        id: env.id,
        t: 'shutdown-ack',
        ok: true,
      });
      this.closeChannel();
    }
  }

  private handleControlStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const res = this.control.handleFrame(env);
    if (res) {
      out.push({
        v: 1,
        s: 'control',
        id: env.id,
        ...res,
      } as VmEnvelope);
    }
  }

  private handleRunnerStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const t = env['t'];
    if (t === 'hello') {
      if (typeof env['secret'] === 'string') {
        this.secret = env['secret'];
      }
      this.bridgeN = 0;
      this.sendSignedBridgeFrame({ t: 'ready' }, out);
    } else if (t === 'to') {
      const conn = typeof env['conn'] === 'number' ? env['conn'] : 1;
      const frame = env['frame'] as Record<string, unknown> | undefined;
      const op = frame?.['t'];

      if (op === 'run') {
        const runId = typeof frame?.['runId'] === 'string' ? frame['runId'] : 'run-1';
        const kind = (frame?.['kind'] as 'BUILD' | 'RUN' | 'TEST') ?? 'TEST';
        const command = typeof frame?.['command'] === 'string' ? frame['command'] : undefined;

        // 1. accepted
        this.sendSignedBridgeFrame(
          {
            t: 'to',
            conn,
            frame: { t: 'accepted', runId, alias: 'maven', kind },
          },
          out,
        );

        // 2. execute job and emit output
        const outcome = this.executor.runJob({
          runId,
          kind,
          ...(command !== undefined ? { command } : {}),
        });
        for (const line of outcome.stdout) {
          this.sendSignedBridgeFrame(
            {
              t: 'to',
              conn,
              frame: { t: 'out', stream: 'stdout', data: line },
            },
            out,
          );
        }

        // 3. done
        this.sendSignedBridgeFrame(
          {
            t: 'to',
            conn,
            frame: {
              t: 'done',
              runId,
              exitCode: outcome.exitCode,
              terminatedBy: 'EXIT',
              durationMs: outcome.durationMs,
            },
          },
          out,
        );
      }
    } else if (t === 'close') {
      const conn = typeof env['conn'] === 'number' ? env['conn'] : 1;
      this.sendSignedBridgeFrame({ t: 'gone', conn }, out);
    } else if (t === 'exec') {
      const execId =
        typeof env.id === 'string' && env.id.length > 0 ? env.id : `exec-${Date.now()}`;
      const line = typeof env['line'] === 'string' ? env['line'] : '';

      // Check if an execution is already active
      if (this.activeExecId !== null) {
        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-output',
          execId,
          stream: 'stderr',
          data: 'ocupado\n',
        });
        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: null,
          terminatedBy: 'REJECTED',
          truncated: false,
          reason: 'ocupado',
        });
        return;
      }

      const parseResult = parseTerminalLine(line);
      if (!parseResult.ok) {
        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-output',
          execId,
          stream: 'stderr',
          data: `${parseResult.code}\n`,
        });
        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: null,
          terminatedBy: 'REJECTED',
          truncated: false,
          reason: parseResult.code,
        });
        return;
      }

      // Valid parsed line
      this.activeExecId = execId;
      try {
        const cmd = parseResult.command;
        const sub = parseResult.subcommand;

        if (cmd === 'git' && sub === 'commit') {
          const fakeOid = '0123456789abcdef0123456789abcdef01234567';
          out.push({
            v: 1,
            s: 'runner',
            t: 'exec-output',
            execId,
            stream: 'stdout',
            data: `${fakeOid}\n`,
          });
          out.push({
            v: 1,
            s: 'runner',
            t: 'exec-done',
            execId,
            exitCode: 0,
            terminatedBy: 'EXIT',
            truncated: false,
          });
          return;
        }

        if (cmd === 'tpi-run' && parseResult.args['toolchain'] === 'node') {
          const spec = parseResult.args['spec'];
          const outcome = runFakeNodeJob(sub, typeof spec === 'string' ? spec : undefined);
          for (const data of outcome.stdout) {
            out.push({ v: 1, s: 'runner', t: 'exec-output', execId, stream: 'stdout', data });
          }
          for (const data of outcome.stderr) {
            out.push({ v: 1, s: 'runner', t: 'exec-output', execId, stream: 'stderr', data });
          }
          out.push({
            v: 1,
            s: 'runner',
            t: 'exec-done',
            execId,
            exitCode: outcome.exitCode,
            terminatedBy: outcome.rejection === undefined ? 'EXIT' : 'REJECTED',
            truncated: false,
            ...(outcome.rejection === undefined ? {} : { reason: outcome.rejection }),
          });
          return;
        }

        let kind: 'BUILD' | 'TEST' = 'TEST';
        if (cmd === 'tpi-run' && sub === 'build') {
          kind = 'BUILD';
        }

        const outcome = this.executor.runJob({
          runId: execId,
          kind,
          command: parseResult.canonical,
        });

        for (const outLine of outcome.stdout) {
          out.push({
            v: 1,
            s: 'runner',
            t: 'exec-output',
            execId,
            stream: 'stdout',
            data: outLine,
          });
        }
        for (const errLine of outcome.stderr) {
          out.push({
            v: 1,
            s: 'runner',
            t: 'exec-output',
            execId,
            stream: 'stderr',
            data: errLine,
          });
        }

        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: outcome.exitCode,
          terminatedBy: 'EXIT',
          truncated: false,
        });
      } finally {
        this.activeExecId = null;
      }
    } else if (t === 'cancel') {
      const execId = typeof env['execId'] === 'string' ? env['execId'] : '';
      if (this.activeExecId === execId || this.activeExecId !== null) {
        this.executor.cancelJob(execId);
        this.activeExecId = null;
        out.push({
          v: 1,
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: 130,
          terminatedBy: 'SIGNAL',
          truncated: false,
        });
      }
    }
  }

  private handleLspStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const lspMsg = env as unknown as {
      jsonrpc: '2.0';
      id?: string | number | null;
      method?: string;
      params?: unknown;
    };
    const response = this.lsp.handleMessage(lspMsg);
    if (response) {
      out.push({
        v: 1,
        s: 'lsp',
        id: env.id,
        t: 'lsp-response',
        ...response,
      } as VmEnvelope);
    }
  }

  private handleFsStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const t = env['t'];
    const p = typeof env['path'] === 'string' ? env['path'] : '.';

    switch (t) {
      case 'list': {
        const entries = this.fs.list(p);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'list-result',
          path: p,
          entries,
        });
        break;
      }
      case 'read': {
        const file = this.fs.read(p);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'read-result',
          path: p,
          ...(file?.content !== undefined ? { text: file.content } : {}),
          sizeBytes: file?.sizeBytes ?? 0,
          truncated: false,
        });
        break;
      }
      case 'write': {
        const content =
          typeof env['text'] === 'string'
            ? env['text']
            : Buffer.from(
                typeof env['contentBase64'] === 'string' ? env['contentBase64'] : '',
                'base64',
              ).toString('utf8');
        const res = this.fs.write(p, content);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'write-result',
          path: p,
          ok: res.ok,
          bytesWritten: res.bytesWritten,
        });
        break;
      }
      case 'rename': {
        const oldP = typeof env['oldPath'] === 'string' ? env['oldPath'] : '';
        const newP = typeof env['newPath'] === 'string' ? env['newPath'] : '';
        const ok = this.fs.rename(oldP, newP);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'rename-result',
          ok,
        });
        break;
      }
      case 'delete': {
        const rec = env['recursive'] === true;
        const ok = this.fs.delete(p, rec);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'delete-result',
          path: p,
          ok,
        });
        break;
      }
      case 'stat': {
        const stat = this.fs.stat(p);
        out.push({
          v: 1,
          s: 'fs',
          id: env.id,
          t: 'stat-result',
          path: p,
          exists: stat !== undefined,
          ...(stat !== undefined ? { entry: stat } : {}),
        });
        break;
      }
    }
  }

  private handleGitStream(env: VmEnvelope, out: VmEnvelope[]): void {
    if (env['t'] === 'clone') {
      if (this.cloneErrorStatus !== undefined) {
        out.push({
          v: 1,
          s: 'git',
          id: env.id,
          t: 'error',
          message: `Git clone failed with HTTP ${this.cloneErrorStatus}.`,
        });
        return;
      }

      const attemptKey = typeof env['attemptKey'] === 'string' ? env['attemptKey'] : '';
      const marker = this.fs.read('.tpi-ready');
      if (marker !== undefined) {
        let recordedAttempt: unknown;
        try {
          const parsed = JSON.parse(marker.content) as { attemptKey?: unknown };
          recordedAttempt = parsed.attemptKey;
        } catch {
          recordedAttempt = undefined;
        }
        if (recordedAttempt !== attemptKey) {
          out.push({
            v: 1,
            s: 'git',
            id: env.id,
            t: 'error',
            message: 'workspace-belongs-to-another-attempt',
          });
          return;
        }
        out.push({
          v: 1,
          s: 'git',
          id: env.id,
          t: 'clone-result',
          kind: 'already-present',
          headCommit: '0123456789abcdef0123456789abcdef01234567',
        });
        return;
      }

      const branch = typeof env['branch'] === 'string' ? env['branch'] : null;
      this.fs.write('.tpi-ready', `${JSON.stringify({ version: 1, attemptKey, branch })}\n`);
      out.push({
        v: 1,
        s: 'git',
        id: env.id,
        t: 'clone-result',
        kind: 'provisioned',
        headCommit: '0123456789abcdef0123456789abcdef01234567',
      });
      return;
    }
    const route = typeof env['route'] === 'string' ? env['route'] : '';
    const method = (env['method'] as 'GET' | 'POST') ?? 'GET';
    const bodyBase64 = typeof env['bodyBase64'] === 'string' ? env['bodyBase64'] : undefined;

    const res = this.git.handleRoute(route, method, bodyBase64);
    out.push({
      v: 1,
      s: 'git',
      id: env.id,
      t: 'git-response',
      statusCode: res.statusCode,
      contentType: res.contentType,
      bodyBase64: res.bodyBase64,
    });
  }

  private sendSignedBridgeFrame(body: Record<string, unknown>, out: VmEnvelope[]): void {
    const n = this.bridgeN;
    this.bridgeN += 1;
    const bodyWithN = { ...body, n };
    const mac = createHmac('sha256', this.secret).update(JSON.stringify(bodyWithN)).digest('hex');

    out.push({
      v: 1,
      s: 'runner',
      t: 'bridge-frame',
      ...bodyWithN,
      mac,
    } as VmEnvelope);
  }

  private sendEnvelope(stream: VmStream, payload: Record<string, unknown>): void {
    const env: VmEnvelope = {
      v: 1,
      s: stream,
      ...payload,
      t: typeof payload['t'] === 'string' ? payload['t'] : 'msg',
    };
    const ser = serializeVmFrame(env);
    if (ser.ok) {
      this.stream?.write(ser.value);
    }
  }

  private closeChannel(): void {
    this.isAlive = false;
    this.stream?.end();
  }
}
