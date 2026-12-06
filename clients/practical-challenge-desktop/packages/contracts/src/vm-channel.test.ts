import { describe, expect, it } from 'vitest';
import {
  GIT_ROUTES,
  LSP_METHOD_ALLOWLIST,
  MAX_VM_FRAME_BYTES,
  MAX_VM_FS_FILE_BYTES,
  VM_CHANNEL_VERSION,
  VM_STREAMS,
  gitRouteSchema,
  isVmEnvelope,
  lspMethodAllowlistSchema,
  parseVmFrame,
  serializeVmFrame,
  utf8ByteLength,
  validateVmPath,
  vmEnvelopeSchema,
  vmFsDeleteSchema,
  vmFsListResultSchema,
  vmFsListSchema,
  vmFsReadResultSchema,
  vmFsReadSchema,
  vmFsRenameSchema,
  vmFsStatResultSchema,
  vmFsStatSchema,
  vmFsWriteResultSchema,
  vmFsWriteSchema,
  vmGitRequestSchema,
  vmGitResponseSchema,
  vmLspMessageSchema,
  vmPathSchema,
  vmStreamSchema,
  vmSysHealthAckSchema,
  vmSysHealthSchema,
  vmSysHelloAckSchema,
  vmSysHelloSchema,
  vmSysShutdownAckSchema,
  vmSysShutdownSchema,
} from './vm-channel';

describe('vm-channel constants and basic types', () => {
  it('defines the protocol version as 1', () => {
    expect(VM_CHANNEL_VERSION).toBe(1);
  });

  it('defines the maximum frame size as 512 KiB', () => {
    expect(MAX_VM_FRAME_BYTES).toBe(524288);
  });

  it('defines the maximum filesystem file size as 5 MiB', () => {
    expect(MAX_VM_FS_FILE_BYTES).toBe(5242880);
  });

  it('has exactly the seven specified streams in the allowlist', () => {
    expect(VM_STREAMS).toEqual(['control', 'runner', 'lsp', 'fs', 'git', 'sys', 'port']);
    for (const stream of VM_STREAMS) {
      expect(vmStreamSchema.safeParse(stream).success).toBe(true);
    }
    expect(vmStreamSchema.safeParse('exec').success).toBe(false);
    expect(vmStreamSchema.safeParse('docker').success).toBe(false);
  });

  it('calculates utf8ByteLength correctly for ASCII and multi-byte unicode', () => {
    expect(utf8ByteLength('hello')).toBe(5);
    expect(utf8ByteLength('ñandú')).toBe(7); // ñ (2) + a (1) + n (1) + d (1) + ú (2) = 7
    expect(utf8ByteLength('🚀')).toBe(4); // emoji surrogate pair = 4 bytes
  });
});

describe('vmEnvelopeSchema and frame parsing/serialization', () => {
  it('validates a correct envelope', () => {
    const valid = { v: 1, s: 'sys', t: 'hello', secret: '1234567890123456' };
    expect(vmEnvelopeSchema.safeParse(valid).success).toBe(true);
    expect(isVmEnvelope(valid)).toBe(true);
  });

  it('rejects envelopes with invalid version or unknown stream', () => {
    expect(vmEnvelopeSchema.safeParse({ v: 2, s: 'sys', t: 'hello' }).success).toBe(false);
    expect(vmEnvelopeSchema.safeParse({ v: 1, s: 'unknown', t: 'hello' }).success).toBe(false);
    expect(vmEnvelopeSchema.safeParse({ v: 1, s: 'sys' }).success).toBe(false); // missing t
  });

  it('parses valid json frame string', () => {
    const line = JSON.stringify({ v: 1, s: 'fs', t: 'list', path: '.' });
    const res = parseVmFrame(line);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value.s).toBe('fs');
      expect(res.value.t).toBe('list');
    }
  });

  it('rejects malformed json', () => {
    const res = parseVmFrame('{ not valid json');
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.error).toContain('Invalid JSON');
    }
  });

  it('rejects frame exceeding MAX_VM_FRAME_BYTES', () => {
    const huge = JSON.stringify({
      v: 1,
      s: 'fs',
      t: 'write',
      path: 'huge.txt',
      contentBase64: 'a'.repeat(MAX_VM_FRAME_BYTES + 10),
    });
    const res = parseVmFrame(huge);
    expect(res.ok).toBe(false);
    if (!res.ok) {
      expect(res.error).toContain('Frame exceeds maximum allowed size');
    }
  });

  it('serializes frame with trailing newline and enforces length limit', () => {
    const frame = { v: 1 as const, s: 'sys' as const, t: 'health' };
    const res = serializeVmFrame(frame);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.value).toBe('{"v":1,"s":"sys","t":"health"}\n');
    }

    const hugeFrame = {
      v: 1 as const,
      s: 'fs' as const,
      t: 'write',
      path: 'test.txt',
      payload: 'x'.repeat(MAX_VM_FRAME_BYTES + 10),
    };
    const hugeRes = serializeVmFrame(hugeFrame);
    expect(hugeRes.ok).toBe(false);
  });
});

describe('path traversal prevention (vmPathSchema & validateVmPath)', () => {
  it('accepts safe relative workspace paths', () => {
    const valid = [
      'src/Main.java',
      'README.md',
      'pom.xml',
      '.github/config',
      'src/ñandú.java',
      'nested/dir/file.txt',
    ];
    for (const p of valid) {
      expect(vmPathSchema.safeParse(p).success).toBe(true);
      expect(validateVmPath(p).ok).toBe(true);
    }
  });

  it('rejects dangerous paths (absolute, parent traversal, backslash, null byte)', () => {
    const invalid = [
      '/etc/passwd',
      '../outside',
      'src/../../escape',
      'C:\\Windows\\system32',
      'file\0.txt',
      '',
      '/root',
      'dir//emptySegment',
    ];
    for (const p of invalid) {
      expect(vmPathSchema.safeParse(p).success).toBe(false);
      expect(validateVmPath(p).ok).toBe(false);
    }
  });
});

describe('sys stream schemas', () => {
  it('validates hello and hello-ack', () => {
    const hello = { t: 'hello', secret: '1234567890123456', engine: 'qemu' };
    expect(vmSysHelloSchema.safeParse(hello).success).toBe(true);

    const helloAck = { t: 'hello-ack', ok: true, version: 1, guestEngine: 'linux-mvm' };
    expect(vmSysHelloAckSchema.safeParse(helloAck).success).toBe(true);
  });

  it('validates health and health-ack', () => {
    expect(vmSysHealthSchema.safeParse({ t: 'health' }).success).toBe(true);
    expect(
      vmSysHealthAckSchema.safeParse({
        t: 'health-ack',
        status: 'healthy',
        uptimeMs: 12000,
        memoryUsageBytes: 1048576,
      }).success,
    ).toBe(true);
  });

  it('validates shutdown and shutdown-ack', () => {
    expect(vmSysShutdownSchema.safeParse({ t: 'shutdown', reason: 'clean close' }).success).toBe(
      true,
    );
    expect(vmSysShutdownAckSchema.safeParse({ t: 'shutdown-ack', ok: true }).success).toBe(true);
  });
});

describe('fs stream schemas', () => {
  it('validates list and list-result', () => {
    expect(vmFsListSchema.safeParse({ t: 'list', path: 'src' }).success).toBe(true);
    const listResult = {
      t: 'list-result',
      path: 'src',
      entries: [
        { name: 'Main.java', path: 'src/Main.java', type: 'file', sizeBytes: 120 },
        { name: 'utils', path: 'src/utils', type: 'directory' },
      ],
    };
    expect(vmFsListResultSchema.safeParse(listResult).success).toBe(true);
  });

  it('validates read and read-result', () => {
    expect(vmFsReadSchema.safeParse({ t: 'read', path: 'pom.xml' }).success).toBe(true);
    const readResult = {
      t: 'read-result',
      path: 'pom.xml',
      text: '<project></project>',
      sizeBytes: 19,
      truncated: false,
    };
    expect(vmFsReadResultSchema.safeParse(readResult).success).toBe(true);
  });

  it('validates write and write-result', () => {
    expect(
      vmFsWriteSchema.safeParse({ t: 'write', path: 'src/App.java', text: 'class App {}' }).success,
    ).toBe(true);
    expect(
      vmFsWriteSchema.safeParse({ t: 'write', path: 'src/App.java', contentBase64: 'Y2xhc3M=' })
        .success,
    ).toBe(true);
    // Needs at least text or contentBase64
    expect(vmFsWriteSchema.safeParse({ t: 'write', path: 'src/App.java' }).success).toBe(false);

    expect(
      vmFsWriteResultSchema.safeParse({ t: 'write-result', path: 'src/App.java', ok: true })
        .success,
    ).toBe(true);
  });

  it('validates rename, delete, and stat', () => {
    expect(
      vmFsRenameSchema.safeParse({ t: 'rename', oldPath: 'src/Old.java', newPath: 'src/New.java' })
        .success,
    ).toBe(true);
    expect(vmFsDeleteSchema.safeParse({ t: 'delete', path: 'src/Old.java' }).success).toBe(true);
    expect(vmFsStatSchema.safeParse({ t: 'stat', path: 'src/New.java' }).success).toBe(true);
    expect(
      vmFsStatResultSchema.safeParse({
        t: 'stat-result',
        path: 'src/New.java',
        exists: true,
        entry: { name: 'New.java', path: 'src/New.java', type: 'file' },
      }).success,
    ).toBe(true);
  });
});

describe('lsp stream schemas and allowlist (WBK-009)', () => {
  it('accepts allowlisted methods', () => {
    for (const method of LSP_METHOD_ALLOWLIST) {
      expect(lspMethodAllowlistSchema.safeParse(method).success).toBe(true);
      expect(
        vmLspMessageSchema.safeParse({
          jsonrpc: '2.0',
          id: 1,
          method,
          params: { textDocument: { uri: 'file:///src/Main.java' } },
        }).success,
      ).toBe(true);
    }
  });

  it('rejects unapproved LSP methods', () => {
    expect(lspMethodAllowlistSchema.safeParse('workspace/executeCommand').success).toBe(false);
    expect(
      vmLspMessageSchema.safeParse({
        jsonrpc: '2.0',
        id: 1,
        method: 'workspace/executeCommand',
      }).success,
    ).toBe(false);
    expect(
      vmLspMessageSchema.safeParse({
        jsonrpc: '2.0',
        id: 2,
        method: 'shell/exec',
      }).success,
    ).toBe(false);
  });

  it('accepts valid response and error messages', () => {
    expect(
      vmLspMessageSchema.safeParse({
        jsonrpc: '2.0',
        id: 1,
        result: { contents: ['Hover info'] },
      }).success,
    ).toBe(true);
    expect(
      vmLspMessageSchema.safeParse({
        jsonrpc: '2.0',
        id: 1,
        error: { code: -32601, message: 'Method not found' },
      }).success,
    ).toBe(true);
  });
});

describe('git stream schemas and route allowlist', () => {
  it('enforces the exact four allowlisted routes', () => {
    expect(GIT_ROUTES).toEqual([
      'info/refs?service=git-upload-pack',
      'info/refs?service=git-receive-pack',
      'git-upload-pack',
      'git-receive-pack',
    ]);
    for (const route of GIT_ROUTES) {
      expect(gitRouteSchema.safeParse(route).success).toBe(true);
    }
    expect(gitRouteSchema.safeParse('admin/config').success).toBe(false);
  });

  it('validates git request and response frames', () => {
    expect(
      vmGitRequestSchema.safeParse({
        t: 'git-request',
        route: 'info/refs?service=git-upload-pack',
        method: 'GET',
      }).success,
    ).toBe(true);

    expect(
      vmGitResponseSchema.safeParse({
        t: 'git-response',
        statusCode: 200,
        bodyBase64: 'MDAxZSMgc2VydmljZT1naXQtdXBsb2FkLXBhY2sKMDAwMA==',
      }).success,
    ).toBe(true);
  });
});
