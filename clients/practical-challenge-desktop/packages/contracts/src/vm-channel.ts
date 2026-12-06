import { z } from 'zod';
import { err, ok, type Result } from './result';

/**
 * Host <-> Guest Channel Protocol Specification (Stage 0).
 *
 * Multiplexed single bidirectional channel (vsock / virtio-serial) carrying newline-delimited JSON.
 * Limits:
 * - Protocol version: 1
 * - Max frame bytes: 512 KiB (524,288 bytes)
 * - Max file size over FS stream: 5 MiB (5,242,880 bytes)
 * - Closed stream allowlist: 'control' | 'runner' | 'lsp' | 'fs' | 'git' | 'sys' | 'port'
 * - Fail-closed: unknown stream or invalid frame terminates channel.
 */

export const VM_CHANNEL_VERSION = 1;
export const MAX_VM_FRAME_BYTES = 512 * 1024; // 512 KiB
export const MAX_VM_FS_FILE_BYTES = 5 * 1024 * 1024; // 5 MiB

export const VM_STREAMS = ['control', 'runner', 'lsp', 'fs', 'git', 'sys', 'port'] as const;
export const MAX_VM_PORT_DATA_BYTES = 256 * 1024;
export const MAX_VM_PORT_WINDOW_BYTES = 1024 * 1024;
export const MAX_VM_PORT_CONNECTIONS = 32;
export type VmStream = (typeof VM_STREAMS)[number];

export const vmStreamSchema = z.enum(VM_STREAMS);

/** Envelope for all VM channel frames. */
export interface VmEnvelope {
  readonly v: 1;
  readonly s: VmStream;
  readonly id?: string | undefined;
  readonly t: string;
  readonly [key: string]: unknown;
}

const portId = z.string().min(1).max(128);
const portNumber = z.number().int().min(1024).max(65535);
const portBase = z.object({ v: z.literal(1), s: z.literal('port'), id: portId });
const portData = z
  .string()
  .regex(/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/)
  .refine(
    (value) =>
      value.length > 0 &&
      (value.length / 4) * 3 - (value.endsWith('==') ? 2 : value.endsWith('=') ? 1 : 0) <=
        MAX_VM_PORT_DATA_BYTES,
  );
export const vmPortFrameSchema = z.union([
  portBase.extend({ t: z.literal('allow'), ports: z.array(portNumber).max(8) }).strict(),
  portBase.extend({ t: z.literal('open'), dir: z.literal('to-guest'), port: portNumber }).strict(),
  portBase
    .extend({ t: z.literal('open'), dir: z.literal('to-host'), target: z.literal('egress') })
    .strict(),
  portBase.extend({ t: z.literal('open-ack'), ok: z.literal(true) }).strict(),
  portBase
    .extend({
      t: z.literal('open-ack'),
      ok: z.literal(false),
      reason: z.enum(['not-allowed', 'refused', 'limit', 'unavailable']),
    })
    .strict(),
  portBase.extend({ t: z.literal('data'), b64: portData }).strict(),
  portBase
    .extend({ t: z.literal('ack'), bytes: z.number().int().min(1).max(MAX_VM_PORT_WINDOW_BYTES) })
    .strict(),
  portBase
    .extend({ t: z.literal('close'), reason: z.enum(['eof', 'error', 'limit']).optional() })
    .strict(),
]);
export type VmPortFrame = z.infer<typeof vmPortFrameSchema>;

export const vmEnvelopeSchema = z
  .object({
    v: z.literal(1),
    s: vmStreamSchema,
    id: z.string().min(1).max(128).optional(),
    t: z.string().min(1).max(64),
  })
  .loose()
  .superRefine((value, ctx) => {
    if (value.s === 'port' && !vmPortFrameSchema.safeParse(value).success) {
      ctx.addIssue({ code: 'custom', message: 'Invalid port frame' });
    }
  });

// -------------------------------------------------------------------------------------------------
// System Stream ('sys')
// -------------------------------------------------------------------------------------------------

export const vmSysHelloSchema = z.object({
  t: z.literal('hello'),
  secret: z.string().min(16),
  engine: z.string().max(64).optional(),
  version: z.string().max(64).optional(),
});

export const vmSysHelloAckSchema = z.object({
  t: z.literal('hello-ack'),
  ok: z.boolean(),
  version: z.literal(1),
  guestEngine: z.string().max(64).optional(),
});

export const vmSysHealthSchema = z.object({
  t: z.literal('health'),
});

export const vmSysHealthAckSchema = z.object({
  t: z.literal('health-ack'),
  status: z.enum(['healthy', 'degraded']),
  uptimeMs: z.number().nonnegative(),
  memoryUsageBytes: z.number().nonnegative().optional(),
});

export const vmSysShutdownSchema = z.object({
  t: z.literal('shutdown'),
  reason: z.string().max(128).optional(),
});

export const vmSysShutdownAckSchema = z.object({
  t: z.literal('shutdown-ack'),
  ok: z.boolean(),
});

export type VmSysFrame =
  | z.infer<typeof vmSysHelloSchema>
  | z.infer<typeof vmSysHelloAckSchema>
  | z.infer<typeof vmSysHealthSchema>
  | z.infer<typeof vmSysHealthAckSchema>
  | z.infer<typeof vmSysShutdownSchema>
  | z.infer<typeof vmSysShutdownAckSchema>;

// -------------------------------------------------------------------------------------------------
// Filesystem Stream ('fs') - Strict path traversal prevention
// -------------------------------------------------------------------------------------------------

/**
 * Validates canonical workspace-relative paths:
 * - Must not be empty
 * - Must not start with '/'
 * - Must not contain null bytes
 * - Must not contain backslashes (forward slashes only)
 * - Must not contain '..' segments
 * - Max length 1024
 */
export const vmPathSchema = z
  .string()
  .min(1)
  .max(1024)
  .refine(
    (p) => {
      if (p.startsWith('/') || p.includes('\\') || p.includes('\0')) return false;
      for (let i = 0; i < p.length; i += 1) {
        const code = p.charCodeAt(i);
        if (code <= 0x1f || code === 0x7f) return false;
      }
      const parts = p.split('/');
      return !parts.includes('..') && !parts.includes('');
    },
    { message: 'Path cannot contain parent traversal (..) or empty segments' },
  );

export function validateVmPath(input: string): Result<string, string> {
  if (typeof input !== 'string' || input.length === 0) {
    return err('Path must be a non-empty string.');
  }
  if (input.length > 1024) {
    return err('Path length exceeds 1024 characters.');
  }
  if (input.startsWith('/') || input.includes('\\') || input.includes('\0')) {
    return err(
      'Path must be relative and cannot contain control characters, backslashes, or null characters.',
    );
  }
  for (let i = 0; i < input.length; i += 1) {
    const code = input.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f)
      return err(
        'Path must be relative and cannot contain control characters, backslashes, or null characters.',
      );
  }
  const parts = input.split('/');
  for (const part of parts) {
    if (part === '..' || part === '') {
      return err('Path cannot contain ".." or empty segments.');
    }
  }
  return ok(input);
}

export const vmFsEntryTypeSchema = z.enum(['file', 'directory', 'symlink']);
export type VmFsEntryType = z.infer<typeof vmFsEntryTypeSchema>;

export const vmFsEntrySchema = z.object({
  name: z.string().min(1).max(255),
  path: vmPathSchema,
  type: vmFsEntryTypeSchema,
  sizeBytes: z.number().nonnegative().optional(),
  mtimeMs: z.number().nonnegative().optional(),
});
export type VmFsEntry = z.infer<typeof vmFsEntrySchema>;

export const vmFsListSchema = z.object({
  t: z.literal('list'),
  path: vmPathSchema.default('.'),
});

export const vmFsListResultSchema = z.object({
  t: z.literal('list-result'),
  path: vmPathSchema,
  entries: z.array(vmFsEntrySchema),
});

export const vmFsReadSchema = z.object({
  t: z.literal('read'),
  path: vmPathSchema,
  offsetBytes: z.number().nonnegative().optional(),
  maxBytes: z.number().positive().max(MAX_VM_FS_FILE_BYTES).optional(),
});

export const vmFsReadResultSchema = z.object({
  t: z.literal('read-result'),
  path: vmPathSchema,
  contentBase64: z.string().optional(),
  text: z.string().optional(),
  sizeBytes: z.number().nonnegative(),
  truncated: z.boolean().default(false),
});

export const vmFsWriteSchema = z
  .object({
    t: z.literal('write'),
    path: vmPathSchema,
    contentBase64: z.string().optional(),
    text: z.string().optional(),
    createParents: z.boolean().default(true),
  })
  .refine((data) => data.contentBase64 !== undefined || data.text !== undefined, {
    message: 'Either contentBase64 or text must be provided for write',
  });

export const vmFsWriteResultSchema = z.object({
  t: z.literal('write-result'),
  path: vmPathSchema,
  ok: z.boolean(),
  bytesWritten: z.number().nonnegative().optional(),
  error: z.string().optional(),
});

export const vmFsRenameSchema = z.object({
  t: z.literal('rename'),
  oldPath: vmPathSchema,
  newPath: vmPathSchema,
  overwrite: z.boolean().default(false),
});

export const vmFsRenameResultSchema = z.object({
  t: z.literal('rename-result'),
  ok: z.boolean(),
  error: z.string().optional(),
});

export const vmFsDeleteSchema = z.object({
  t: z.literal('delete'),
  path: vmPathSchema,
  recursive: z.boolean().default(false),
});

export const vmFsDeleteResultSchema = z.object({
  t: z.literal('delete-result'),
  path: vmPathSchema,
  ok: z.boolean(),
  error: z.string().optional(),
});

export const vmFsStatSchema = z.object({
  t: z.literal('stat'),
  path: vmPathSchema,
});

export const vmFsStatResultSchema = z.object({
  t: z.literal('stat-result'),
  path: vmPathSchema,
  exists: z.boolean(),
  entry: vmFsEntrySchema.optional(),
});

export type VmFsFrame =
  | z.infer<typeof vmFsListSchema>
  | z.infer<typeof vmFsListResultSchema>
  | z.infer<typeof vmFsReadSchema>
  | z.infer<typeof vmFsReadResultSchema>
  | z.infer<typeof vmFsWriteSchema>
  | z.infer<typeof vmFsWriteResultSchema>
  | z.infer<typeof vmFsRenameSchema>
  | z.infer<typeof vmFsRenameResultSchema>
  | z.infer<typeof vmFsDeleteSchema>
  | z.infer<typeof vmFsDeleteResultSchema>
  | z.infer<typeof vmFsStatSchema>
  | z.infer<typeof vmFsStatResultSchema>;

// -------------------------------------------------------------------------------------------------
// Language Server Protocol Stream ('lsp') - Method allowlist
// -------------------------------------------------------------------------------------------------

export const LSP_METHOD_ALLOWLIST = [
  'initialize',
  'initialized',
  'shutdown',
  'exit',
  'textDocument/didOpen',
  'textDocument/didChange',
  'textDocument/didClose',
  'textDocument/completion',
  'textDocument/hover',
  'textDocument/definition',
  'textDocument/formatting',
  'textDocument/rename',
  'textDocument/publishDiagnostics',
] as const;

export type LspAllowlistedMethod = (typeof LSP_METHOD_ALLOWLIST)[number];
export const lspMethodAllowlistSchema = z.enum(LSP_METHOD_ALLOWLIST);

export const vmLspMessageSchema = z
  .object({
    jsonrpc: z.literal('2.0'),
    id: z.union([z.string(), z.number(), z.null()]).optional(),
    method: z.string().optional(),
    params: z.unknown().optional(),
    result: z.unknown().optional(),
    error: z
      .object({
        code: z.number(),
        message: z.string(),
        data: z.unknown().optional(),
      })
      .optional(),
  })
  .refine(
    (msg) =>
      msg.method === undefined || LSP_METHOD_ALLOWLIST.includes(msg.method as LspAllowlistedMethod),
    { message: 'LSP method is not in the approved allowlist (WBK-009)' },
  );

export type VmLspMessage = z.infer<typeof vmLspMessageSchema>;

// -------------------------------------------------------------------------------------------------
// Git Smart HTTP Pack Stream ('git') - 4 Allowlisted Routes
// -------------------------------------------------------------------------------------------------

export const GIT_ROUTES = [
  'info/refs?service=git-upload-pack',
  'info/refs?service=git-receive-pack',
  'git-upload-pack',
  'git-receive-pack',
] as const;

export type GitRoute = (typeof GIT_ROUTES)[number];
export const gitRouteSchema = z.enum(GIT_ROUTES);

export const vmGitRequestSchema = z.object({
  t: z.literal('git-request'),
  route: gitRouteSchema,
  method: z.enum(['GET', 'POST']),
  bodyBase64: z.string().optional(),
  contentType: z.string().optional(),
});

export const vmGitResponseSchema = z.object({
  t: z.literal('git-response'),
  statusCode: z.number().int().min(100).max(599),
  contentType: z.string().optional(),
  bodyBase64: z.string(),
});

export type VmGitFrame = z.infer<typeof vmGitRequestSchema> | z.infer<typeof vmGitResponseSchema>;

// -------------------------------------------------------------------------------------------------
// Validation and Frame Serialization Helpers
// -------------------------------------------------------------------------------------------------

/** Calculates UTF-8 byte length in pure ES standard without external globals. */
export function utf8ByteLength(str: string): number {
  let bytes = 0;
  for (let i = 0; i < str.length; i++) {
    const code = str.charCodeAt(i);
    if (code <= 0x7f) {
      bytes += 1;
    } else if (code <= 0x7ff) {
      bytes += 2;
    } else if (code >= 0xd800 && code <= 0xdbff) {
      bytes += 4;
      i++;
    } else {
      bytes += 3;
    }
  }
  return bytes;
}

/** Validates whether a value conforms to the base VmEnvelope. */
export function isVmEnvelope(value: unknown): value is VmEnvelope {
  return vmEnvelopeSchema.safeParse(value).success;
}

/** Parses a raw line or JSON string into a validated VmEnvelope, rejecting over-length frames. */
export function parseVmFrame(line: string): Result<VmEnvelope, string> {
  const byteLength = utf8ByteLength(line);
  if (byteLength > MAX_VM_FRAME_BYTES) {
    return err(
      `Frame exceeds maximum allowed size of ${MAX_VM_FRAME_BYTES} bytes (actual: ${byteLength})`,
    );
  }
  try {
    const parsed = JSON.parse(line) as unknown;
    const result = vmEnvelopeSchema.safeParse(parsed);
    if (!result.success) {
      return err(
        `Invalid VM frame structure: ${result.error.issues.map((i) => i.message).join(', ')}`,
      );
    }
    return ok(result.data as VmEnvelope);
  } catch {
    return err('Invalid JSON frame');
  }
}

/** Formats a frame for wire transmission with newline. */
export function serializeVmFrame(frame: VmEnvelope): Result<string, string> {
  const json = JSON.stringify(frame);
  const bytes = utf8ByteLength(json);
  if (bytes > MAX_VM_FRAME_BYTES) {
    return err(`Serialized frame exceeds ${MAX_VM_FRAME_BYTES} bytes`);
  }
  return ok(`${json}\n`);
}
