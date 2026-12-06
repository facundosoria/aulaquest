import { describe, expect, it } from 'vitest';
import {
  MAX_COMMAND_LENGTH,
  MAX_EXEC_ID_LENGTH,
  MAX_EXEC_LINE_BYTES,
  MAX_EXEC_OUTPUT_DATA_BYTES,
  MAX_PTY_CHUNK_BYTES,
  createLineSplitter,
  parseJsonLine,
  serializeJsonLine,
  signBridgeFrame,
  utf8ByteLength,
  validateCommand,
  validateCwd,
  validateEnvelope,
  validateExecCancel,
  validateExecDone,
  validateExecFrame,
  validateExecOutput,
  validateExecRequest,
  validateJobRequest,
  validatePtyCommand,
  validatePtyOutput,
  validateRunId,
  verifyBridgeFrame,
} from './index';

describe('Guest Protocol: Limits and UTF-8 Lengths', () => {
  it('correctly calculates UTF-8 byte length for ASCII and unicode strings', () => {
    expect(utf8ByteLength('hello')).toBe(5);
    expect(utf8ByteLength('áéíóú')).toBe(10);
    expect(utf8ByteLength('🚀')).toBe(4);
    expect(utf8ByteLength('漢字')).toBe(6);
  });

  it('rejects commands exceeding MAX_COMMAND_LENGTH (16 KiB)', () => {
    const valid = 'a'.repeat(MAX_COMMAND_LENGTH);
    expect(validateCommand(valid).ok).toBe(true);

    const oversized = 'a'.repeat(MAX_COMMAND_LENGTH + 1);
    const res = validateCommand(oversized);
    expect(res.ok).toBe(false);
    if (!res.ok) expect(res.error).toContain('exceeds maximum allowed length');
  });

  it('rejects empty or whitespace-only commands', () => {
    expect(validateCommand('').ok).toBe(false);
    expect(validateCommand('   ').ok).toBe(false);
    expect(validateCommand(null).ok).toBe(false);
  });

  it('rejects cwd with path traversal, absolute path, null bytes, backslashes, or overlength', () => {
    expect(validateCwd('.').ok).toBe(true);
    expect(validateCwd('src').ok).toBe(true);
    expect(validateCwd('src/main/java').ok).toBe(true);

    // Absolute
    expect(validateCwd('/etc/passwd').ok).toBe(false);
    // Backslash
    expect(validateCwd('src\\app').ok).toBe(false);
    // Null byte
    expect(validateCwd('src/\0/app').ok).toBe(false);
    // Control chars
    expect(validateCwd('src/\x1b/app').ok).toBe(false);
    // Traversal ..
    expect(validateCwd('../app').ok).toBe(false);
    expect(validateCwd('src/../../etc').ok).toBe(false);
    // Empty segment
    expect(validateCwd('src//app').ok).toBe(false);
    // Overlength
    expect(validateCwd('a/'.repeat(520)).ok).toBe(false);
  });

  it('validates runId bounds and characters', () => {
    expect(validateRunId('run-12345').ok).toBe(true);
    expect(validateRunId('').ok).toBe(false);
    expect(validateRunId('r'.repeat(129)).ok).toBe(false);
    expect(validateRunId('run\n1').ok).toBe(false);
  });
});

describe('Guest Protocol: PTY Frames Validation', () => {
  it('validates compliant pty-command frame', () => {
    const valid = {
      t: 'pty-command',
      command: 'mvn test -B',
      cwd: '.',
      startedAt: '2026-10-16T02:00:01.000Z',
    };
    const res = validatePtyCommand(valid);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.command).toBe('mvn test -B');
      expect(res.value.cwd).toBe('.');
      expect(res.value.startedAt).toBe('2026-10-16T02:00:01.000Z');
    }
  });

  it('rejects pty-command with invalid timestamp, traversal cwd, or missing command', () => {
    expect(
      validatePtyCommand({
        t: 'pty-command',
        command: 'mvn test',
        cwd: '.',
        startedAt: 'not-a-date',
      }).ok,
    ).toBe(false);

    expect(
      validatePtyCommand({
        t: 'pty-command',
        command: 'mvn test',
        cwd: '../workspace',
        startedAt: '2026-10-16T02:00:01.000Z',
      }).ok,
    ).toBe(false);

    expect(
      validatePtyCommand({
        t: 'pty-command',
        command: '',
        cwd: '.',
        startedAt: '2026-10-16T02:00:01.000Z',
      }).ok,
    ).toBe(false);
  });

  it('validates compliant pty-output frame', () => {
    const valid = {
      t: 'pty-output',
      commandEventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a301',
      chunk: '[INFO] Running utn.frc.tpi.AppTest\n',
      truncated: false,
      final: true,
    };
    const res = validatePtyOutput(valid);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.commandEventId).toBe('d9428888-122b-4a3b-8b5a-55b1e3f6a301');
      expect(res.value.final).toBe(true);
      expect(res.value.truncated).toBe(false);
    }
  });

  it('rejects pty-output with invalid UUID, oversized chunk, or wrong types', () => {
    expect(
      validatePtyOutput({
        t: 'pty-output',
        commandEventId: 'not-a-uuid',
        chunk: 'data',
        truncated: false,
      }).ok,
    ).toBe(false);

    const oversizedChunk = 'x'.repeat(MAX_PTY_CHUNK_BYTES + 1);
    expect(
      validatePtyOutput({
        t: 'pty-output',
        commandEventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a301',
        chunk: oversizedChunk,
        truncated: false,
      }).ok,
    ).toBe(false);

    expect(
      validatePtyOutput({
        t: 'pty-output',
        commandEventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a301',
        chunk: 'data',
        truncated: 'not-a-bool',
      }).ok,
    ).toBe(false);
  });
});

describe('Guest Protocol: JobRequest Validation', () => {
  it('validates valid JobRequest', () => {
    const res = validateJobRequest({
      runId: 'run-test-1',
      kind: 'TEST',
      command: 'mvn test -B',
      cwd: 'app',
      alias: 'maven',
    });
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.runId).toBe('run-test-1');
      expect(res.value.kind).toBe('TEST');
      expect(res.value.command).toBe('mvn test -B');
      expect(res.value.cwd).toBe('app');
    }
  });

  it('rejects JobRequest with unknown kind or traversal cwd', () => {
    expect(
      validateJobRequest({
        runId: 'r1',
        kind: 'EXPLOIT',
      }).ok,
    ).toBe(false);

    expect(
      validateJobRequest({
        runId: 'r1',
        kind: 'BUILD',
        cwd: '/root',
      }).ok,
    ).toBe(false);
  });
});

describe('Guest Protocol: HMAC Signing and Sequence Verification', () => {
  const secret = 'test-secret-key-at-least-16-bytes';

  it('signs and verifies bridge frame monotonically', () => {
    const frame = { t: 'ready' as const };
    const signed0 = signBridgeFrame(secret, 0, frame);
    expect(signed0.n).toBe(0);
    expect(signed0.mac).toMatch(/^[0-9a-f]{64}$/);

    const verified0 = verifyBridgeFrame(secret, signed0, 0);
    expect(verified0.ok).toBe(true);

    // Mismatched sequence
    const verifiedWrongSeq = verifyBridgeFrame(secret, signed0, 1);
    expect(verifiedWrongSeq.ok).toBe(false);
    if (!verifiedWrongSeq.ok) expect(verifiedWrongSeq.error).toContain('Sequence mismatch');

    // Tampered payload
    const tampered = { ...signed0, n: 1 };
    const verifiedTampered = verifyBridgeFrame(secret, tampered, 1);
    expect(verifiedTampered.ok).toBe(false);
    if (!verifiedTampered.ok) expect(verifiedTampered.error).toContain('verification failed');
  });

  it('fails verification on wrong secret or bad MAC format', () => {
    const signed = signBridgeFrame(secret, 5, { t: 'ready' as const });
    expect(verifyBridgeFrame('wrong-secret-16-chars-long', signed, 5).ok).toBe(false);
    expect(verifyBridgeFrame(secret, { ...signed, mac: 'invalid' }, 5).ok).toBe(false);
  });
});

describe('Guest Protocol: LineSplitter & Envelope Validation', () => {
  it('splits lines correctly and calls onOverflow when line exceeds MAX_VM_FRAME_BYTES', () => {
    const lines: string[] = [];
    let overflows = 0;
    const splitter = createLineSplitter(
      (line) => lines.push(line),
      () => {
        overflows += 1;
      },
      100, // custom low limit for test
    );

    splitter.push('line1\nline2\n');
    expect(lines).toEqual(['line1', 'line2']);

    // Push oversized line
    splitter.push('x'.repeat(150) + '\n');
    expect(overflows).toBe(1);
    expect(lines.length).toBe(2);

    // Normal line recovers
    splitter.push('line3\n');
    expect(lines).toEqual(['line1', 'line2', 'line3']);
  });

  it('serializes and parses JSON lines safely', () => {
    const obj = { v: 1, s: 'runner', t: 'hello' };
    const ser = serializeJsonLine(obj);
    expect(ser.ok).toBe(true);
    if (ser.ok) {
      expect(ser.value.endsWith('\n')).toBe(true);
      const parsed = parseJsonLine<typeof obj>(ser.value.trim());
      expect(parsed.ok).toBe(true);
      if (parsed.ok) expect(parsed.value.t).toBe('hello');
    }

    expect(parseJsonLine('{ bad json').ok).toBe(false);
  });

  it('validates channel envelope and rejects unknown stream', () => {
    expect(validateEnvelope({ v: 1, s: 'runner', t: 'test' }).ok).toBe(true);
    expect(validateEnvelope({ v: 1, s: 'invalid-stream', t: 'test' }).ok).toBe(false);
    expect(validateEnvelope({ v: 2, s: 'runner', t: 'test' }).ok).toBe(false);
    expect(
      validateEnvelope({ v: 1, s: 'port', id: 'p', t: 'open', dir: 'to-host', target: 'egress' })
        .ok,
    ).toBe(true);
    expect(
      validateEnvelope({ v: 1, s: 'port', id: 'p', t: 'open', dir: 'to-host', target: 'shell' }).ok,
    ).toBe(false);
  });
});

describe('Guest Protocol: Terminal Exec Frames Validation', () => {
  it('validates compliant exec request frame', () => {
    const valid = { t: 'exec', line: 'tpi-run test' };
    const res = validateExecRequest(valid);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.t).toBe('exec');
      expect(res.value.line).toBe('tpi-run test');
    }
  });
  it('preserves an optional UUID execution correlation id', () => {
    const execId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';
    expect(validateExecRequest({ t: 'exec', line: 'git commit', execId })).toEqual({
      ok: true,
      value: { t: 'exec', line: 'git commit', execId },
    });
    expect(validateExecRequest({ t: 'exec', line: 'git commit', execId: 'not-a-uuid' }).ok).toBe(
      false,
    );
  });
  it('accepts only declared exec toolchains', () => {
    expect(validateExecRequest({ t: 'exec', line: 'tpi-run build', toolchain: 'node' })).toEqual({
      ok: true,
      value: { t: 'exec', line: 'tpi-run build', toolchain: 'node' },
    });
    expect(validateExecRequest({ t: 'exec', line: 'tpi-run build', toolchain: 'python' }).ok).toBe(
      false,
    );
  });

  it('rejects exec request with empty line or line exceeding 512 bytes', () => {
    expect(validateExecRequest({ t: 'exec', line: '' }).ok).toBe(false);
    expect(validateExecRequest({ t: 'exec', line: '   ' }).ok).toBe(false);
    expect(validateExecRequest({ t: 'exec', line: 123 }).ok).toBe(false);
    expect(validateExecRequest({ t: 'other', line: 'ls' }).ok).toBe(false);

    const oversizedLine = 'a'.repeat(MAX_EXEC_LINE_BYTES + 1);
    const res = validateExecRequest({ t: 'exec', line: oversizedLine });
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.error).toContain('512 bytes');
    }

    // Multibyte utf-8 count
    const multiByteOversized = 'á'.repeat(257); // 514 bytes
    expect(validateExecRequest({ t: 'exec', line: multiByteOversized }).ok).toBe(false);
  });

  it('validates compliant cancel frame', () => {
    const valid = { t: 'cancel', execId: 'exec-1234-abcd' };
    const res = validateExecCancel(valid);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.t).toBe('cancel');
      expect(res.value.execId).toBe('exec-1234-abcd');
    }
  });

  it('rejects cancel frame with empty or invalid execId', () => {
    expect(validateExecCancel({ t: 'cancel', execId: '' }).ok).toBe(false);
    expect(validateExecCancel({ t: 'cancel', execId: null }).ok).toBe(false);
    expect(validateExecCancel({ t: 'cancel', execId: 'e'.repeat(MAX_EXEC_ID_LENGTH + 1) }).ok).toBe(
      false,
    );
    expect(validateExecCancel({ t: 'cancel', execId: 'exec\nid' }).ok).toBe(false);
    expect(validateExecCancel({ t: 'not-cancel', execId: 'exec-1' }).ok).toBe(false);
  });

  it('validates compliant exec-output frame', () => {
    const valid = {
      t: 'exec-output',
      execId: 'exec-1',
      stream: 'stdout',
      data: 'Hello, world!\n',
    };
    const res = validateExecOutput(valid);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.t).toBe('exec-output');
      expect(res.value.execId).toBe('exec-1');
      expect(res.value.stream).toBe('stdout');
      expect(res.value.data).toBe('Hello, world!\n');
    }
  });

  it('rejects exec-output with invalid stream, empty execId, or data exceeding 16 KiB', () => {
    expect(
      validateExecOutput({
        t: 'exec-output',
        execId: 'e1',
        stream: 'invalid-stream',
        data: 'foo',
      }).ok,
    ).toBe(false);

    expect(
      validateExecOutput({
        t: 'exec-output',
        execId: '',
        stream: 'stdout',
        data: 'foo',
      }).ok,
    ).toBe(false);

    const oversizedData = 'x'.repeat(MAX_EXEC_OUTPUT_DATA_BYTES + 1);
    const res = validateExecOutput({
      t: 'exec-output',
      execId: 'e1',
      stream: 'stderr',
      data: oversizedData,
    });
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.error).toContain('16384 bytes');
    }
  });

  it('validates compliant exec-done frame with various terminations', () => {
    const exitDone = {
      t: 'exec-done',
      execId: 'e1',
      exitCode: 0,
      terminatedBy: 'EXIT',
      truncated: false,
    };
    expect(validateExecDone(exitDone).ok).toBe(true);

    const rejectedDone = {
      t: 'exec-done',
      execId: 'e2',
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: false,
      reason: 'comando-no-permitido',
    };
    const rejRes = validateExecDone(rejectedDone);
    expect(rejRes.ok).toBe(true);
    if (rejRes.ok) {
      expect(rejRes.value.terminatedBy).toBe('REJECTED');
      expect(rejRes.value.reason).toBe('comando-no-permitido');
    }

    const timeoutDone = {
      t: 'exec-done',
      execId: 'e3',
      exitCode: null,
      terminatedBy: 'TIMEOUT',
      truncated: true,
    };
    expect(validateExecDone(timeoutDone).ok).toBe(true);

    const signalDone = {
      t: 'exec-done',
      execId: 'e4',
      exitCode: null,
      terminatedBy: 'SIGNAL',
      truncated: false,
    };
    expect(validateExecDone(signalDone).ok).toBe(true);
  });

  it('rejects exec-done with invalid termination, missing fields, or empty execId', () => {
    expect(
      validateExecDone({
        t: 'exec-done',
        execId: 'e1',
        exitCode: 0,
        terminatedBy: 'UNKNOWN',
        truncated: false,
      }).ok,
    ).toBe(false);

    expect(
      validateExecDone({
        t: 'exec-done',
        execId: '',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      }).ok,
    ).toBe(false);

    expect(
      validateExecDone({
        t: 'exec-done',
        execId: 'e1',
        exitCode: 'not-a-number',
        terminatedBy: 'EXIT',
        truncated: false,
      }).ok,
    ).toBe(false);

    expect(
      validateExecDone({
        t: 'exec-done',
        execId: 'e1',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: 'not-a-boolean',
      }).ok,
    ).toBe(false);
  });

  it('validates any exec frame via validateExecFrame', () => {
    expect(validateExecFrame({ t: 'exec', line: 'ls' }).ok).toBe(true);
    expect(validateExecFrame({ t: 'cancel', execId: 'c1' }).ok).toBe(true);
    expect(
      validateExecFrame({ t: 'exec-output', execId: 'c1', stream: 'stdout', data: 'hello' }).ok,
    ).toBe(true);
    expect(
      validateExecFrame({
        t: 'exec-done',
        execId: 'c1',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      }).ok,
    ).toBe(true);
    expect(validateExecFrame({ t: 'unknown' }).ok).toBe(false);
  });
});

describe('validateExecRequest limits (session server profile)', () => {
  const base = { t: 'exec', line: 'tpi-run run --toolchain node', toolchain: 'node' };

  it('keeps the stack limits of the toolchain', () => {
    expect(
      validateExecRequest({ ...base, limits: { cpus: 1.5, memoryMb: 1024, pids: 256 } }),
    ).toEqual({
      ok: true,
      value: { ...base, limits: { cpus: 1.5, memoryMb: 1024, pids: 256 } },
    });
  });

  it('accepts a frame without limits and drops unknown limit fields', () => {
    expect(validateExecRequest(base)).toEqual({ ok: true, value: base });
    const res = validateExecRequest({
      ...base,
      limits: { cpus: 1, memoryMb: 512, pids: 64, x: 9 },
    });
    expect(res).toEqual({
      ok: true,
      value: { ...base, limits: { cpus: 1, memoryMb: 512, pids: 64 } },
    });
  });

  it.each([
    { cpus: 0, memoryMb: 512, pids: 64 },
    { cpus: -1, memoryMb: 512, pids: 64 },
    { cpus: 1, memoryMb: 0, pids: 64 },
    { cpus: 1, memoryMb: 512.5, pids: 64 },
    { cpus: 1, memoryMb: 512, pids: 0 },
    { cpus: 1, memoryMb: 512 },
    'not-an-object',
  ])('rejects invalid limits %j', (limits) => {
    expect(validateExecRequest({ ...base, limits }).ok).toBe(false);
  });
});
