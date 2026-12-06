import {
  MAX_VM_FRAME_BYTES,
  MAX_VM_FS_FILE_BYTES,
  MAX_VM_PORT_DATA_BYTES,
  MAX_VM_PORT_WINDOW_BYTES,
  MAX_VM_PORT_CONNECTIONS,
  VM_CHANNEL_VERSION,
  VM_STREAMS,
  type VmStream,
} from '@tpi/contracts';

export {
  MAX_VM_FRAME_BYTES,
  MAX_VM_FS_FILE_BYTES,
  MAX_VM_PORT_DATA_BYTES,
  MAX_VM_PORT_WINDOW_BYTES,
  MAX_VM_PORT_CONNECTIONS,
  VM_CHANNEL_VERSION,
  VM_STREAMS,
  type VmStream,
};

/** Default max number of active in-flight requests per stream or globally. */
export const DEFAULT_MAX_IN_FLIGHT = 64;

/** Default high water mark for backpressure buffer in bytes (2 MiB, bounded to 4x MAX_VM_FRAME_BYTES). */
export const DEFAULT_MAX_BUFFERED_BYTES = 4 * MAX_VM_FRAME_BYTES; // 2 MiB

/** Default rate limit: max frames per sliding window. */
export const DEFAULT_RATE_LIMIT_FRAMES = 1000;

/** Default rate limit window in milliseconds. */
export const DEFAULT_RATE_LIMIT_WINDOW_MS = 1000;

/** Default request timeout in milliseconds. */
export const DEFAULT_REQUEST_TIMEOUT_MS = 30_000;
