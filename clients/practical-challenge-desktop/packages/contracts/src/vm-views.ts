import { z } from 'zod';

/**
 * Content digest pattern in `sha256:<64 lowercase hex>` form.
 */
export const sha256DigestPattern = /^sha256:[0-9a-f]{64}$/;
export const sha256DigestSchema = z
  .string()
  .regex(sha256DigestPattern, 'invalid digest: expected sha256:<64 hex>');

/**
 * Versioned VM Views adapting Docker-specific views for `TPI_RUNTIME=vm`.
 *
 * Referenced in docs/auxiliar/PLAN-EJECUCION-MICROVM.md §2.2 item 4:
 * In VM runtime, views that previously exposed Docker daemon details (containers,
 * networks, docker.sock, code-server URL/port/secret) adapt to the microVM model.
 */

// -------------------------------------------------------------------------------------------------
// Data Removal Inventory (VM mode)
// -------------------------------------------------------------------------------------------------

export const vmWorkspaceDiskViewSchema = z.object({
  name: z.string(),
  keySuffix: z.string().min(1).max(16),
  sizeBytes: z.number().nonnegative().optional(),
  encrypted: z.boolean().default(false),
});
export type VmWorkspaceDiskView = z.infer<typeof vmWorkspaceDiskViewSchema>;

export const vmGuestImageViewSchema = z.object({
  ref: z.string(),
  digest: sha256DigestSchema,
  present: z.boolean(),
  sizeBytes: z.number().nonnegative().optional(),
});
export type VmGuestImageView = z.infer<typeof vmGuestImageViewSchema>;

export const vmDataRemovalInventoryViewSchema = z.object({
  sessionActive: z.boolean(),
  vmAvailable: z.boolean(),
  appData: z.array(z.string()),
  pendingEvidence: z.number().int().nonnegative(),
  workspaceDisks: z.array(vmWorkspaceDiskViewSchema),
  guestImages: z.array(vmGuestImageViewSchema),
  warning: z.string().nullable(),
  notes: z.array(z.string()),
});
export type VmDataRemovalInventoryView = z.infer<typeof vmDataRemovalInventoryViewSchema>;

// -------------------------------------------------------------------------------------------------
// System & Preflight Requirements Report (VM mode)
// -------------------------------------------------------------------------------------------------

export const vmHypervisorTypeSchema = z.enum(['kvm', 'whpx', 'hvf', 'vz', 'none']);
export type VmHypervisorType = z.infer<typeof vmHypervisorTypeSchema>;

export const vmSystemReportSchema = z.object({
  os: z.string(),
  vmEngine: z.string(),
  vmEngineVersion: z.string(),
  hypervisorAvailable: z.boolean(),
  hypervisorType: vmHypervisorTypeSchema,
  totalRamBytes: z.number().nonnegative().optional(),
  freeDiskBytes: z.number().nonnegative().optional(),
});
export type VmSystemReport = z.infer<typeof vmSystemReportSchema>;

export const vmRequirementCheckStatusSchema = z.enum(['pass', 'fail', 'skipped']);
export type VmRequirementCheckStatus = z.infer<typeof vmRequirementCheckStatusSchema>;

export const vmRequirementCheckSchema = z.object({
  id: z.string(),
  title: z.string(),
  status: vmRequirementCheckStatusSchema,
  remedy: z.string().optional(),
  technicalDetail: z.string().optional(),
});
export type VmRequirementCheck = z.infer<typeof vmRequirementCheckSchema>;

export const vmRequirementsReportViewSchema = z.object({
  checks: z.array(vmRequirementCheckSchema),
  passed: z.boolean(),
  system: vmSystemReportSchema,
});
export type VmRequirementsReportView = z.infer<typeof vmRequirementsReportViewSchema>;

// -------------------------------------------------------------------------------------------------
// IDE / Workbench Handle (VM mode) - No code-server url, port or secret!
// -------------------------------------------------------------------------------------------------

export const vmIdeHandleSchema = z.object({
  sessionId: z.string(),
  vmId: z.string(),
  runtime: z.literal('vm'),
  guestState: z.enum(['starting', 'ready', 'running', 'stopped']),
  channelReady: z.boolean(),
});
export type VmIdeHandle = z.infer<typeof vmIdeHandleSchema>;

// -------------------------------------------------------------------------------------------------
// Diagnostics (VM mode)
// -------------------------------------------------------------------------------------------------

export const vmDiagnosticsViewSchema = z.object({
  vmEngine: z.string(),
  vmEngineVersion: z.string(),
  guestImageDigest: sha256DigestSchema,
  guestUptimeMs: z.number().nonnegative(),
  channelHealth: z.enum(['healthy', 'degraded']),
  launcherLogs: z.array(z.string()),
  guestLogs: z.array(z.string()),
});
export type VmDiagnosticsView = z.infer<typeof vmDiagnosticsViewSchema>;

// -------------------------------------------------------------------------------------------------
// Environment Report in VM Mode (DSK-041, CON-101)
// -------------------------------------------------------------------------------------------------

export const vmEnvironmentReportPayloadSchema = z.object({
  appVersion: z.string(),
  os: z.string(),
  dockerVersion: z.string(), // Carries the VM engine version (e.g. 'qemu-9.0.0') per DSK-041 wire compatibility
  ideImageDigest: sha256DigestSchema, // Carries the guest rootfs image digest
  toolchainImageDigests: z.array(sha256DigestSchema), // From the session stack
  stackHash: z.string().regex(/^(?:sha256:)?[0-9a-f]{64}$/, 'expected 64-hex SHA-256 hash'), // SHA-256 of JCS of stack
});
export type VmEnvironmentReportPayload = z.infer<typeof vmEnvironmentReportPayloadSchema>;
