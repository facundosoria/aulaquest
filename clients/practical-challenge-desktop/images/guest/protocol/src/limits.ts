/**
 * Bounded payload and channel protocol limits for guest VM execution (E0 / E1).
 *
 * All frames and payloads are bounded to enforce fail-closed security.
 */

/** Protocol version for host <-> guest channel and runner stream. */
export const PROTOCOL_VERSION = 1;

/** Maximum allowed frame size on the host-guest channel (512 KiB). */
export const MAX_VM_FRAME_BYTES = 512 * 1024;

/** Maximum allowed payload size for a single PTY output chunk (128 KiB). */
export const MAX_PTY_CHUNK_BYTES = 128 * 1024;

/** Maximum allowed character length for an executed command line (16 KiB). */
export const MAX_COMMAND_LENGTH = 16_384;

/** Maximum allowed character length for a workspace-relative directory path. */
export const MAX_CWD_LENGTH = 1024;

/** Maximum allowed length for correlation and run identifiers. */
export const MAX_RUN_ID_LENGTH = 128;

/** Maximum allowed byte length for an exec command line (512 bytes). */
export const MAX_EXEC_LINE_BYTES = 512;

/** Maximum allowed data payload size for a single exec output frame (16 KiB). */
export const MAX_EXEC_OUTPUT_DATA_BYTES = 16 * 1024;

/** Maximum allowed length for an execId string. */
export const MAX_EXEC_ID_LENGTH = 128;

/** Secret length bounds for HMAC authentication. */
export const MIN_SECRET_LENGTH = 16;
export const MAX_SECRET_LENGTH = 256;

/** UUID v4 regex for correlation / event ids. */
export const UUID_REGEX =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/** Strict ISO 8601 UTC timestamp regex (e.g. 2026-10-16T02:00:01.000Z). */
export const ISO_8601_REGEX = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?Z$/;
