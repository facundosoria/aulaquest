import { randomUUID } from 'node:crypto';
import * as fsp from 'node:fs/promises';
import { parseTerminalLine } from '../../protocol/src/terminal-grammar.ts';
import { createMavenRunner } from './maven-runner.mjs';
import { createNodeRunner } from './node-runner.mjs';

export const CHUNK_SIZE = 16 * 1024;
export const CANCEL_SIGKILL_DELAY_MS = 5000;

/**
 * Creates the dispatcher for runner terminal execution ('exec' and 'cancel' frames).
 *
 * `toolchainResolver(family)` returns the mounted toolchain of a family; `defaultFamily()` is the
 * family a `tpi-run` without `--toolchain` uses (the only one of the stack, Maven if composite).
 * `declaredPorts()` lists the ports the host allowed for servers (C1 `allow`).
 */
export function createExecDispatcher({
  workspace,
  send,
  spawnSandboxed,
  toolchainResolver,
  fsImpl = fsp,
  fsClient,
  activeChecker = () => false,
  onStateChange = () => {},
  evidence = undefined,
  defaultFamily = () => 'maven',
  declaredPorts = () => [],
}) {
  let activeExec = null; // { execId, child, homeDir, runCgroupPath, timer, killTimer }

  // Extensible registry for commands
  const handlers = new Map();

  function registerHandler(command, handler) {
    handlers.set(command, handler);
  }

  // ls, tree, cat, git: stubbed for T7/T8
  const notImplementedHandler = async ({ execId }) => {
    send({
      s: 'runner',
      t: 'exec-output',
      execId,
      stream: 'stderr',
      data: 'comando-no-implementado\n',
    });
    send({
      s: 'runner',
      t: 'exec-done',
      execId,
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: false,
      reason: 'no-implementado',
    });
  };

  registerHandler('ls', notImplementedHandler);
  registerHandler('tree', notImplementedHandler);
  registerHandler('cat', notImplementedHandler);
  registerHandler('git', notImplementedHandler);

  // One strategy per toolchain family (C2): Maven keeps its behavior, Node is C5.
  const runners = {
    maven: createMavenRunner({
      workspace,
      send,
      sendOutputChunks,
      spawnSandboxed,
      toolchainResolver,
      fsImpl,
      fsClient,
      releaseExec,
      onStateChange,
    }),
    node: createNodeRunner({
      workspace,
      sendOutputChunks,
      spawnSandboxed,
      toolchainResolver,
      fsImpl,
      releaseExec,
      onStateChange,
      declaredPorts,
      send,
    }),
  };

  function isBusy() {
    return activeExec !== null || activeChecker();
  }

  function sendOutputChunks(execId, stream, dataBufferOrStr, outputSink = undefined) {
    const raw = Buffer.isBuffer(dataBufferOrStr)
      ? dataBufferOrStr
      : Buffer.from(dataBufferOrStr, 'utf8');
    let offset = 0;
    while (offset < raw.length) {
      const slice = raw.subarray(offset, offset + CHUNK_SIZE);
      send({
        s: 'runner',
        t: 'exec-output',
        execId,
        stream,
        data: slice.toString('utf8'),
      });
      void outputSink?.write(slice);
      offset += CHUNK_SIZE;
    }
  }

  async function handleExec(frame) {
    const execId = frame?.execId ?? randomUUID();
    const emitRejected = async (command, reason) => {
      const commandEventId = await evidence?.emitPtyCommand(command);
      const outputSink = evidence?.createOutputSink(commandEventId);
      await outputSink?.write(`${reason}\n`);
      await outputSink?.finish();
    };

    // Check busy (single execution across exec and run)
    if (isBusy()) {
      await emitRejected(typeof frame?.line === 'string' ? frame.line : '', 'ocupado');
      send({
        s: 'runner',
        t: 'exec-output',
        execId,
        stream: 'stderr',
        data: 'ocupado\n',
      });
      send({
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

    // Parse authoritative terminal grammar
    const line = typeof frame?.line === 'string' ? frame.line : '';
    const parsed = parseTerminalLine(line);

    if (!parsed.ok) {
      await emitRejected(parsed.canonical, parsed.code);
      send({
        s: 'runner',
        t: 'exec-output',
        execId,
        stream: 'stderr',
        data: `${parsed.code}\n`,
      });
      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: parsed.code,
      });
      return;
    }

    const execRecord = {
      execId,
      child: null,
      homeDir: null,
      runCgroupPath: null,
      timer: null,
      killTimer: null,
      cancelled: false,
    };
    activeExec = execRecord;
    onStateChange();
    const commandEventId = Promise.resolve(evidence?.emitPtyCommand(parsed.canonical)).catch(
      () => undefined,
    );
    execRecord.outputSink = evidence?.createOutputSink(commandEventId);

    const { command } = parsed;

    // Check custom registry first (e.g. ls, tree, cat, git)
    if (handlers.has(command)) {
      try {
        await handlers.get(command)({ execId, parsed, outputSink: execRecord.outputSink });
      } finally {
        if (activeExec === execRecord) {
          activeExec = null;
          onStateChange();
        }
        await execRecord.outputSink?.finish();
      }
      return;
    }

    if (command === 'tpi-run' || command === 'mvn' || command === 'npm') {
      return executeTpiRun({
        execId,
        parsed,
        execRecord,
        frameToolchain: frame?.toolchain,
        frameLimits: frame?.limits,
      });
    }

    activeExec = null;
    onStateChange();
    await execRecord.outputSink?.write('comando-no-permitido\n');
    await execRecord.outputSink?.finish();
    // Any other command not handled (e.g. help/clear/history if forwarded to guest)
    send({
      s: 'runner',
      t: 'exec-output',
      execId,
      stream: 'stderr',
      data: 'comando-no-permitido\n',
    });
    send({
      s: 'runner',
      t: 'exec-done',
      execId,
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: false,
      reason: 'comando-no-permitido',
    });
  }

  /** Strategy choice (C2): the frame's toolchain, else the grammar's, else the stack default. */
  async function executeTpiRun({ execId, parsed, execRecord, frameToolchain, frameLimits }) {
    const requested = parsed.args['toolchain'];
    if (frameToolchain !== undefined && requested !== undefined && frameToolchain !== requested) {
      return rejectExec(execId, execRecord, 'argumento-invalido');
    }
    const family = frameToolchain ?? requested ?? defaultFamily();
    const runner = runners[family];
    if (runner === undefined) return rejectExec(execId, execRecord, 'argumento-invalido');
    if (parsed.subcommand === 'install' && family !== 'node') {
      return rejectExec(execId, execRecord, 'argumento-invalido');
    }
    return runner.run({ execId, parsed, execRecord, limits: frameLimits });
  }

  async function rejectExec(execId, execRecord, reason) {
    releaseExec(execRecord);
    await execRecord.outputSink?.write(`${reason}\n`);
    await execRecord.outputSink?.finish();
    send({
      s: 'runner',
      t: 'exec-output',
      execId,
      stream: 'stderr',
      data: `${reason}\n`,
    });
    send({
      s: 'runner',
      t: 'exec-done',
      execId,
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: false,
      reason,
    });
  }

  function releaseExec(execRecord) {
    if (activeExec === execRecord) {
      activeExec = null;
      onStateChange();
    }
  }

  /** Session end: kills the whole process group of the running command (servers included). */
  function killActive() {
    const record = activeExec;
    if (!record?.child) return;
    record.cancelled = true;
    const { child } = record;
    if (child.pid !== undefined) {
      try {
        process.kill(-child.pid, 'SIGKILL');
        return;
      } catch {
        // The group is already gone; fall back to the direct child below.
      }
    }
    try {
      child.kill('SIGKILL');
    } catch {
      // Ignore
    }
  }

  function handleCancel(frame) {
    if (!activeExec || frame.execId !== activeExec.execId) {
      return;
    }

    const { child } = activeExec;
    activeExec.cancelled = true;
    if (child && child.pid !== undefined) {
      try {
        process.kill(-child.pid, 'SIGINT');
      } catch {
        try {
          child.kill('SIGINT');
        } catch {
          // Ignore
        }
      }

      if (!activeExec.killTimer) {
        activeExec.killTimer = setTimeout(() => {
          if (activeExec && activeExec.child === child) {
            try {
              process.kill(-child.pid, 'SIGKILL');
            } catch {
              try {
                child.kill('SIGKILL');
              } catch {
                // Ignore
              }
            }
          }
        }, CANCEL_SIGKILL_DELAY_MS);
      }
    }
  }

  return {
    isBusy,
    getActiveExecId() {
      return activeExec?.execId ?? null;
    },
    handleExec,
    handleCancel,
    killActive,
    registerHandler,
    sendOutputChunks,
    send,
  };
}
