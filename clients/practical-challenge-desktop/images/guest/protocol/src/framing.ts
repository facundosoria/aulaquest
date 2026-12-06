import { err, ok, type Result } from '@tpi/contracts';
import { MAX_VM_FRAME_BYTES } from './limits';

export interface LineSplitter {
  /** Feeds incoming text chunk. Emits complete lines without newline. */
  push(text: string): void;
}

/** Calculates exact UTF-8 byte count. */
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

/**
 * Creates a bounded line splitter that buffers incomplete lines up to maxBytes.
 * If a line exceeds maxBytes, it is discarded immediately and onOverflow is called.
 */
export function createLineSplitter(
  onLine: (line: string) => void,
  onOverflow: () => void = () => undefined,
  maxBytes: number = MAX_VM_FRAME_BYTES,
): LineSplitter {
  let pending = '';
  let overflowing = false;

  return {
    push(text: string): void {
      let rest = text;
      for (;;) {
        const newline = rest.indexOf('\n');
        if (newline === -1) {
          if (!overflowing) {
            pending += rest;
            if (utf8ByteLength(pending) > maxBytes) {
              pending = '';
              overflowing = true;
              onOverflow();
            }
          }
          return;
        }

        const head = rest.slice(0, newline);
        rest = rest.slice(newline + 1);

        if (overflowing) {
          overflowing = false;
        } else {
          const line = pending + head;
          pending = '';
          if (utf8ByteLength(line) > maxBytes) {
            onOverflow();
          } else if (line.trim() !== '') {
            onLine(line);
          }
        }
      }
    },
  };
}

/** Serializes a value to newline-delimited JSON with bounded size enforcement. */
export function serializeJsonLine(
  value: unknown,
  maxBytes: number = MAX_VM_FRAME_BYTES,
): Result<string, string> {
  try {
    const json = JSON.stringify(value);
    const bytes = utf8ByteLength(json);
    if (bytes > maxBytes) {
      return err(`Serialized frame (${bytes} bytes) exceeds limit of ${maxBytes} bytes`);
    }
    return ok(`${json}\n`);
  } catch (e) {
    return err(`Serialization failure: ${e instanceof Error ? e.message : String(e)}`);
  }
}

/** Parses a JSON line with size and syntax validation. */
export function parseJsonLine<T = unknown>(
  line: string,
  maxBytes: number = MAX_VM_FRAME_BYTES,
): Result<T, string> {
  const bytes = utf8ByteLength(line);
  if (bytes > maxBytes) {
    return err(`Line size (${bytes} bytes) exceeds limit of ${maxBytes} bytes`);
  }
  try {
    const parsed = JSON.parse(line) as unknown;
    return ok(parsed as T);
  } catch {
    return err('Malformed JSON line');
  }
}
