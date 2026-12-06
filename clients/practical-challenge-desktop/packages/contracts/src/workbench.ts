import { z } from 'zod';
import { lspMethodAllowlistSchema, vmFsEntrySchema, vmPathSchema } from './vm-channel';

/**
 * Workbench Editor IPC & API Contracts (Capability `workbench`, WBK-001..011).
 *
 * All operations live strictly in the `workbench:*` namespace.
 * Closed feature set: no terminal, no extensions, no host navigation, restricted command palette.
 * States matrix: loading, empty, ready, recoverable_error, blocking_error, offline, read_only.
 */

export const WORKBENCH_IPC_CHANNELS = {
  /** Renderer -> Main: lists files in workspace directory. */
  filesList: 'workbench:files:list',
  /** Renderer -> Main: reads a text file from the workspace. */
  filesRead: 'workbench:files:read',
  /** Renderer -> Main: writes a text file into the workspace. */
  filesWrite: 'workbench:files:write',
  /** Renderer -> Main: renames a file or folder within workspace. */
  filesRename: 'workbench:files:rename',
  /** Renderer -> Main: deletes a file or folder within workspace. */
  filesDelete: 'workbench:files:delete',
  /** Renderer -> Main: gets stat info for a path. */
  filesStat: 'workbench:files:stat',

  /** Renderer -> Main: requests build, test, or run execution. */
  runStart: 'workbench:run:start',
  /** Renderer -> Main: cancels an in-flight run. */
  runCancel: 'workbench:run:cancel',
  /** Renderer -> Main: attaches to existing run stream. */
  runAttach: 'workbench:run:attach',
  /** Main -> Renderer: broadcast run state transition. */
  runChanged: 'workbench:run:changed',
  /** Main -> Renderer: stream chunk of stdout/stderr. */
  runOutput: 'workbench:run:output',

  /** Renderer -> Main: forwards allowed LSP request to guest JDT LS. */
  lspRequest: 'workbench:lsp:request',
  /** Renderer -> Main: forwards allowed LSP notification. */
  lspNotification: 'workbench:lsp:notification',
  /** Main -> Renderer: publishes diagnostics for open files. */
  lspDiagnostics: 'workbench:lsp:diagnostics',

  /** Renderer -> Main: telemetry capture for editor copy. */
  captureCopy: 'workbench:capture:copy',
  /** Renderer -> Main: telemetry capture for editor paste. */
  capturePaste: 'workbench:capture:paste',
  /** Renderer -> Main: telemetry capturer health notification. */
  captureHealth: 'workbench:capture:health',

  /** Renderer -> Main: query current workbench and guest status. */
  status: 'workbench:status',
  /** Main -> Renderer: notify of status / connection state changes. */
  statusChanged: 'workbench:status-changed',
} as const;

export type WorkbenchIpcChannel =
  (typeof WORKBENCH_IPC_CHANNELS)[keyof typeof WORKBENCH_IPC_CHANNELS];

// -------------------------------------------------------------------------------------------------
// Workbench States Matrix (WBK-005)
// -------------------------------------------------------------------------------------------------

export const WORKBENCH_STATES = [
  'loading',
  'empty',
  'ready',
  'recoverable_error',
  'blocking_error',
  'offline',
  'read_only',
] as const;

export type WorkbenchState = (typeof WORKBENCH_STATES)[number];
export const workbenchStateSchema = z.enum(WORKBENCH_STATES);

export const workbenchStatusViewSchema = z.object({
  state: workbenchStateSchema,
  message: z.string().optional(),
  activeFile: vmPathSchema.optional(),
  connected: z.boolean(),
  readOnly: z.boolean(),
  offlineSinceTs: z.string().optional(),
});
export type WorkbenchStatusView = z.infer<typeof workbenchStatusViewSchema>;

// -------------------------------------------------------------------------------------------------
// Command Palette Allowlist (WBK-003 Closed Feature Set)
// -------------------------------------------------------------------------------------------------

export const WORKBENCH_COMMAND_ALLOWLIST = [
  'workbench.action.files.save',
  'workbench.action.findInFiles',
  'workbench.action.showCommands',
  'workbench.action.formatDocument',
  'workbench.action.quickOpen',
  'tpi.run.build',
  'tpi.run.test',
  'tpi.session.submit',
] as const;

export type WorkbenchAllowedCommand = (typeof WORKBENCH_COMMAND_ALLOWLIST)[number];
export const workbenchAllowedCommandSchema = z.enum(WORKBENCH_COMMAND_ALLOWLIST);

// -------------------------------------------------------------------------------------------------
// Files API Schemas
// -------------------------------------------------------------------------------------------------

export const workbenchFileListRequestSchema = z.object({
  path: vmPathSchema.default('.'),
});

export const workbenchFileListResponseSchema = z.object({
  entries: z.array(vmFsEntrySchema),
});

export const workbenchFileReadRequestSchema = z.object({
  path: vmPathSchema,
});

export const workbenchFileReadResponseSchema = z.object({
  content: z.string(),
  sizeBytes: z.number().nonnegative(),
});

export const workbenchFileWriteRequestSchema = z.object({
  path: vmPathSchema,
  content: z.string(),
});

export const workbenchFileWriteResponseSchema = z.object({
  ok: z.boolean(),
  bytesWritten: z.number().nonnegative(),
  error: z.string().optional(),
});

export const workbenchFileRenameRequestSchema = z.object({
  oldPath: vmPathSchema,
  newPath: vmPathSchema,
});

export const workbenchFileDeleteRequestSchema = z.object({
  path: vmPathSchema,
  recursive: z.boolean().default(false),
});

// -------------------------------------------------------------------------------------------------
// Runs & Execution Schemas
// -------------------------------------------------------------------------------------------------

export const workbenchRunStartRequestSchema = z.object({
  kind: z.enum(['BUILD', 'TEST', 'RUN']),
  alias: z.string().default('maven'),
  command: z.string().max(1024).optional(),
});

export const workbenchRunStartResponseSchema = z.object({
  runId: z.string(),
  accepted: z.boolean(),
  message: z.string().optional(),
});

export const workbenchRunCancelRequestSchema = z.object({
  runId: z.string(),
});

export const workbenchRunOutputEventSchema = z.object({
  runId: z.string(),
  stream: z.enum(['stdout', 'stderr']),
  data: z.string(),
});

// -------------------------------------------------------------------------------------------------
// Language Server Protocol & Diagnostics Schemas
// -------------------------------------------------------------------------------------------------

export const workbenchDiagnosticSeveritySchema = z.enum(['error', 'warning', 'info', 'hint']);
export type WorkbenchDiagnosticSeverity = z.infer<typeof workbenchDiagnosticSeveritySchema>;

export const workbenchRangeSchema = z.object({
  startLine: z.number().int().positive(),
  startColumn: z.number().int().positive(),
  endLine: z.number().int().positive(),
  endColumn: z.number().int().positive(),
});
export type WorkbenchRange = z.infer<typeof workbenchRangeSchema>;

export const workbenchDiagnosticSchema = z.object({
  range: workbenchRangeSchema,
  message: z.string(),
  severity: workbenchDiagnosticSeveritySchema,
  code: z.union([z.string(), z.number()]).optional(),
  source: z.string().optional(),
});
export type WorkbenchDiagnostic = z.infer<typeof workbenchDiagnosticSchema>;

export const workbenchLspDiagnosticsEventSchema = z.object({
  path: vmPathSchema,
  diagnostics: z.array(workbenchDiagnosticSchema),
});

export const workbenchLspRequestSchema = z.object({
  method: lspMethodAllowlistSchema,
  params: z.unknown().optional(),
});

export const workbenchLspResponseSchema = z.object({
  result: z.unknown().optional(),
  error: z
    .object({
      code: z.number(),
      message: z.string(),
      data: z.unknown().optional(),
    })
    .optional(),
});

// -------------------------------------------------------------------------------------------------
// Monaco Telemetry Capture Parity Schemas (WBK-004)
// -------------------------------------------------------------------------------------------------

export const workbenchCaptureCopyRequestSchema = z.object({
  file: vmPathSchema,
  range: workbenchRangeSchema,
  text: z.string(),
  truncated: z.boolean(),
  characters: z.number().int().nonnegative(),
  lines: z.number().int().positive(),
});
export type WorkbenchCaptureCopyRequest = z.infer<typeof workbenchCaptureCopyRequestSchema>;

export const workbenchCapturePasteRequestSchema = z.object({
  file: vmPathSchema,
  range: workbenchRangeSchema,
  text: z.string(),
  applied: z.boolean(),
  originalBytes: z.number().int().nonnegative(),
});
export type WorkbenchCapturePasteRequest = z.infer<typeof workbenchCapturePasteRequestSchema>;

export const workbenchCaptureHealthRequestSchema = z.object({
  component: z.string().min(1).max(64),
  status: z.enum(['interrupted', 'resumed']),
  reason: z.string().max(128).optional(),
});
export type WorkbenchCaptureHealthRequest = z.infer<typeof workbenchCaptureHealthRequestSchema>;
