import { describe, expect, it } from 'vitest';
import {
  WORKBENCH_COMMAND_ALLOWLIST,
  WORKBENCH_IPC_CHANNELS,
  WORKBENCH_STATES,
  workbenchAllowedCommandSchema,
  workbenchCaptureCopyRequestSchema,
  workbenchCaptureHealthRequestSchema,
  workbenchCapturePasteRequestSchema,
  workbenchDiagnosticSchema,
  workbenchFileListRequestSchema,
  workbenchFileListResponseSchema,
  workbenchFileReadRequestSchema,
  workbenchFileReadResponseSchema,
  workbenchFileWriteRequestSchema,
  workbenchFileWriteResponseSchema,
  workbenchLspDiagnosticsEventSchema,
  workbenchLspRequestSchema,
  workbenchLspResponseSchema,
  workbenchRunCancelRequestSchema,
  workbenchRunOutputEventSchema,
  workbenchRunStartRequestSchema,
  workbenchRunStartResponseSchema,
  workbenchStateSchema,
  workbenchStatusViewSchema,
} from './workbench';

describe('workbench IPC channels and namespace', () => {
  it('prefixes all channels with workbench: namespace', () => {
    for (const channel of Object.values(WORKBENCH_IPC_CHANNELS)) {
      expect(channel.startsWith('workbench:')).toBe(true);
    }
  });

  it('contains expected channels for files, runs, lsp, capture, and status', () => {
    expect(WORKBENCH_IPC_CHANNELS.filesList).toBe('workbench:files:list');
    expect(WORKBENCH_IPC_CHANNELS.runStart).toBe('workbench:run:start');
    expect(WORKBENCH_IPC_CHANNELS.lspRequest).toBe('workbench:lsp:request');
    expect(WORKBENCH_IPC_CHANNELS.captureCopy).toBe('workbench:capture:copy');
    expect(WORKBENCH_IPC_CHANNELS.capturePaste).toBe('workbench:capture:paste');
    expect(WORKBENCH_IPC_CHANNELS.status).toBe('workbench:status');
  });
});

describe('workbench states matrix (WBK-005)', () => {
  it('covers all required states: loading, empty, ready, recoverable_error, blocking_error, offline, read_only', () => {
    const expected = [
      'loading',
      'empty',
      'ready',
      'recoverable_error',
      'blocking_error',
      'offline',
      'read_only',
    ];
    expect(WORKBENCH_STATES).toEqual(expected);
    for (const state of expected) {
      expect(workbenchStateSchema.safeParse(state).success).toBe(true);
    }
    expect(workbenchStateSchema.safeParse('unknown_state').success).toBe(false);
  });

  it('validates status view with connected and readOnly flags', () => {
    const valid = {
      state: 'ready',
      connected: true,
      readOnly: false,
      activeFile: 'src/Main.java',
    };
    expect(workbenchStatusViewSchema.safeParse(valid).success).toBe(true);
  });
});

describe('closed feature set command palette (WBK-003)', () => {
  it('allows only the fixed command set', () => {
    for (const cmd of WORKBENCH_COMMAND_ALLOWLIST) {
      expect(workbenchAllowedCommandSchema.safeParse(cmd).success).toBe(true);
    }
    expect(workbenchAllowedCommandSchema.safeParse('workbench.action.openTerminal').success).toBe(
      false,
    );
    expect(workbenchAllowedCommandSchema.safeParse('workbench.view.extensions').success).toBe(
      false,
    );
  });
});

describe('files API schemas', () => {
  it('validates list and read request/response', () => {
    expect(workbenchFileListRequestSchema.safeParse({ path: 'src' }).success).toBe(true);
    expect(
      workbenchFileListResponseSchema.safeParse({
        entries: [{ name: 'App.java', path: 'src/App.java', type: 'file' }],
      }).success,
    ).toBe(true);

    expect(workbenchFileReadRequestSchema.safeParse({ path: 'src/App.java' }).success).toBe(true);
    expect(
      workbenchFileReadResponseSchema.safeParse({
        content: 'public class App {}',
        sizeBytes: 19,
      }).success,
    ).toBe(true);
  });

  it('validates write request and response', () => {
    expect(
      workbenchFileWriteRequestSchema.safeParse({
        path: 'src/App.java',
        content: 'code',
      }).success,
    ).toBe(true);

    expect(
      workbenchFileWriteResponseSchema.safeParse({
        ok: true,
        bytesWritten: 4,
      }).success,
    ).toBe(true);
  });
});

describe('runs & execution schemas', () => {
  it('validates run start request and output event', () => {
    expect(
      workbenchRunStartRequestSchema.safeParse({
        kind: 'TEST',
        command: 'mvn test -B',
      }).success,
    ).toBe(true);

    expect(
      workbenchRunStartResponseSchema.safeParse({
        runId: 'run-123',
        accepted: true,
      }).success,
    ).toBe(true);

    expect(workbenchRunCancelRequestSchema.safeParse({ runId: 'run-123' }).success).toBe(true);

    expect(
      workbenchRunOutputEventSchema.safeParse({
        runId: 'run-123',
        stream: 'stdout',
        data: '[INFO] Running tests...\n',
      }).success,
    ).toBe(true);
  });
});

describe('Monaco telemetry capture parity (WBK-004)', () => {
  it('validates copy capture request identical to extension format', () => {
    const copy = {
      file: 'src/App.java',
      range: { startLine: 10, startColumn: 1, endLine: 12, endColumn: 5 },
      text: 'selected text',
      truncated: false,
      characters: 13,
      lines: 3,
    };
    expect(workbenchCaptureCopyRequestSchema.safeParse(copy).success).toBe(true);
  });

  it('validates paste capture request with applied confirmation', () => {
    const paste = {
      file: 'src/App.java',
      range: { startLine: 10, startColumn: 1, endLine: 10, endColumn: 15 },
      text: 'pasted text',
      applied: true,
      originalBytes: 11,
    };
    expect(workbenchCapturePasteRequestSchema.safeParse(paste).success).toBe(true);
  });

  it('validates capture health request', () => {
    expect(
      workbenchCaptureHealthRequestSchema.safeParse({
        component: 'clipboard',
        status: 'interrupted',
        reason: 'clipboard-read-unavailable',
      }).success,
    ).toBe(true);

    expect(
      workbenchCaptureHealthRequestSchema.safeParse({
        component: 'clipboard',
        status: 'resumed',
      }).success,
    ).toBe(true);
  });
});

describe('LSP diagnostics and allowlisted requests', () => {
  it('validates diagnostics event shape', () => {
    const diagEvent = {
      path: 'src/App.java',
      diagnostics: [
        {
          range: { startLine: 1, startColumn: 1, endLine: 1, endColumn: 10 },
          message: 'Syntax error on token',
          severity: 'error' as const,
          code: '16777218',
        },
      ],
    };
    expect(workbenchLspDiagnosticsEventSchema.safeParse(diagEvent).success).toBe(true);
    expect(workbenchDiagnosticSchema.safeParse(diagEvent.diagnostics[0]).success).toBe(true);
  });

  it('validates workbench LSP request and response', () => {
    expect(
      workbenchLspRequestSchema.safeParse({
        method: 'textDocument/completion',
        params: { position: { line: 5, character: 2 } },
      }).success,
    ).toBe(true);

    expect(
      workbenchLspResponseSchema.safeParse({
        result: { isIncomplete: false, items: [] },
      }).success,
    ).toBe(true);
  });
});
