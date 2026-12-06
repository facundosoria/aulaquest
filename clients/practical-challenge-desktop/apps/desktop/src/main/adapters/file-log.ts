import { appendFileSync, mkdirSync } from 'node:fs';
import { appendFile, mkdir, readFile, rename, rm, stat } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { formatLogLine, type LogRecord, type LogSink, type Schedule } from '@tpi/core';

/** Rotation bound of the log directory (design 8.7): 5 files of at most 5 MB. */
export const DEFAULT_MAX_FILE_BYTES = 5 * 1024 * 1024;
export const DEFAULT_MAX_FILES = 5;
/** Records waiting for the disk never take more than this much memory. */
export const DEFAULT_MAX_BUFFER_BYTES = 512 * 1024;
const FLUSH_DELAY_MS = 250;
const BASE_NAME = 'main';

/** The file operations the sink needs, so a test can slow, fail or fill the disk. */
export interface LogFs {
  mkdir(dir: string): Promise<void>;
  append(file: string, data: string): Promise<void>;
  /** Used once, when the app quits and there is no time for an asynchronous write. */
  appendSync?(file: string, data: string): void;
  /** Size in bytes; `undefined` when the file does not exist. */
  size(file: string): Promise<number | undefined>;
  /** Replaces the destination if it exists. */
  rename(from: string, to: string): Promise<void>;
  remove(file: string): Promise<void>;
  read(file: string): Promise<string>;
}

export function createNodeLogFs(): LogFs {
  return {
    mkdir: async (dir) => {
      await mkdir(dir, { recursive: true });
    },
    append: (file, data) => appendFile(file, data, { encoding: 'utf8', mode: 0o600 }),
    appendSync: (file, data) => {
      mkdirSync(dirname(file), { recursive: true });
      appendFileSync(file, data, { encoding: 'utf8', mode: 0o600 });
    },
    size: async (file) => {
      try {
        return (await stat(file)).size;
      } catch {
        return undefined;
      }
    },
    rename: (from, to) => rename(from, to),
    remove: (file) => rm(file, { force: true }),
    read: (file) => readFile(file, 'utf8'),
  };
}

export interface FileLogOptions {
  /** `userData/logs`. */
  readonly dir: string;
  readonly fs: LogFs;
  readonly schedule: Schedule;
  readonly maxFileBytes?: number;
  readonly maxFiles?: number;
  readonly maxBufferBytes?: number;
}

export interface FileLogStatus {
  /** Records thrown away (buffer full, or the disk refused them) and not yet reported in the log. */
  readonly dropped: number;
  /** Appends the disk refused (disk full, permission, a locked file). */
  readonly failedWrites: number;
  readonly bufferedBytes: number;
}

export interface FileLogSink extends LogSink {
  /** Writes what is buffered. Never rejects. */
  flush(): Promise<void>;
  /** Last-chance write while the app quits. Never throws. */
  flushSync(): void;
  /** The last `count` lines (oldest first) across the rotated files. Never rejects. */
  readTail(count: number): Promise<readonly string[]>;
  status(): FileLogStatus;
  close(): Promise<void>;
}

interface Segment {
  readonly text: string;
  readonly lines: number;
  /** The current file is full: rotate before writing this segment. */
  readonly rotateFirst: boolean;
}

/**
 * JSON lines under `userData/logs/main.log`, rotated by size into `main.1.log` ... (newest first).
 *
 * - `write` never touches the disk: it queues the line and schedules one flush, so the main thread
 *   never waits on I/O.
 * - Memory is bounded: when the queue is full the oldest records are dropped and the next flush says
 *   how many.
 * - The directory is bounded: `maxFiles` x `maxFileBytes`, also when a rotation fails (the current
 *   file is then removed rather than allowed to grow).
 * - A full or failing disk never throws: that batch is dropped and the next flush tries again.
 */
export function createFileLogSink(options: FileLogOptions): FileLogSink {
  const { dir, fs, schedule } = options;
  const maxFileBytes = options.maxFileBytes ?? DEFAULT_MAX_FILE_BYTES;
  const maxFiles = Math.max(1, options.maxFiles ?? DEFAULT_MAX_FILES);
  const maxBufferBytes = options.maxBufferBytes ?? DEFAULT_MAX_BUFFER_BYTES;

  const path = (index: number): string =>
    join(dir, index === 0 ? `${BASE_NAME}.log` : `${BASE_NAME}.${index}.log`);

  let buffer: string[] = [];
  let bufferedBytes = 0;
  let dropped = 0;
  let failedWrites = 0;
  let size = 0;
  let ready = false;
  let flushing: Promise<void> | undefined;
  let cancelTimer: (() => void) | undefined;

  function takeBuffer(): string[] {
    const lines = buffer;
    buffer = [];
    bufferedBytes = 0;
    return lines;
  }

  async function ensureReady(): Promise<boolean> {
    if (ready) return true;
    try {
      await fs.mkdir(dir);
      size = (await fs.size(path(0))) ?? 0;
      ready = true;
    } catch {
      ready = false;
    }
    return ready;
  }

  async function renameIfExists(from: string, to: string): Promise<void> {
    if ((await fs.size(from)) === undefined) return;
    await fs.rename(from, to);
  }

  /** Shifts `main.log` to `main.1.log` and so on; the oldest file goes. */
  async function rotate(): Promise<boolean> {
    try {
      await fs.remove(path(maxFiles - 1));
      for (let index = maxFiles - 2; index >= 0; index -= 1) {
        await renameIfExists(path(index), path(index + 1));
      }
      size = 0;
      return true;
    } catch {
      // A locked file: drop the current one instead of letting it grow past the bound.
      try {
        await fs.remove(path(0));
        size = 0;
        return true;
      } catch {
        return false;
      }
    }
  }

  function plan(lines: readonly string[]): Segment[] {
    const segments: Segment[] = [];
    let text = '';
    let count = 0;
    let used = size;
    let rotateFirst = false;
    for (const line of lines) {
      const bytes = Buffer.byteLength(line);
      if (used + bytes > maxFileBytes && used > 0) {
        if (count > 0) segments.push({ text, lines: count, rotateFirst });
        text = '';
        count = 0;
        used = 0;
        rotateFirst = true;
      }
      text += line;
      count += 1;
      used += bytes;
    }
    if (count > 0) segments.push({ text, lines: count, rotateFirst });
    return segments;
  }

  async function drain(): Promise<void> {
    while (buffer.length > 0) {
      if (!(await ensureReady())) return;
      const lines = takeBuffer();
      if (dropped > 0) {
        lines.unshift(
          formatLogLine({
            ts: new Date().toISOString(),
            level: 'warn',
            component: 'log',
            message: `${String(dropped)} log records were dropped (the disk was slow or unavailable)`,
          }),
        );
        dropped = 0;
      }
      const segments = plan(lines);
      for (const [position, segment] of segments.entries()) {
        const remaining = segments.slice(position).reduce((sum, s) => sum + s.lines, 0);
        if (segment.rotateFirst && !(await rotate())) {
          dropped += remaining;
          failedWrites += 1;
          ready = false;
          return;
        }
        try {
          await fs.append(path(0), segment.text);
          size += Buffer.byteLength(segment.text);
        } catch {
          // Disk full or refused: this batch is lost, the next flush starts from a fresh look.
          dropped += remaining;
          failedWrites += 1;
          ready = false;
          return;
        }
      }
    }
  }

  function flush(): Promise<void> {
    cancelTimer?.();
    cancelTimer = undefined;
    flushing ??= drain()
      .catch(() => undefined)
      .finally(() => {
        flushing = undefined;
      });
    return flushing;
  }

  return {
    write(record: LogRecord) {
      try {
        const line = formatLogLine(record);
        const bytes = Buffer.byteLength(line);
        if (bytes > maxBufferBytes) {
          dropped += 1;
          return;
        }
        buffer.push(line);
        bufferedBytes += bytes;
        while (bufferedBytes > maxBufferBytes) {
          const oldest = buffer.shift();
          if (oldest === undefined) break;
          bufferedBytes -= Buffer.byteLength(oldest);
          dropped += 1;
        }
        if (cancelTimer === undefined && flushing === undefined) {
          cancelTimer = schedule(() => {
            cancelTimer = undefined;
            void flush();
          }, FLUSH_DELAY_MS);
        }
      } catch {
        // A sink never throws.
      }
    },
    flush,
    flushSync() {
      cancelTimer?.();
      cancelTimer = undefined;
      const lines = takeBuffer();
      if (lines.length === 0 || fs.appendSync === undefined) return;
      try {
        fs.appendSync(path(0), lines.join(''));
      } catch {
        // Nothing more can be done while quitting.
      }
    },
    async readTail(count) {
      await flush();
      let collected: string[] = [];
      for (let index = 0; index < maxFiles && collected.length < count; index += 1) {
        let content: string;
        try {
          content = await fs.read(path(index));
        } catch {
          continue;
        }
        collected = [...content.split('\n').filter((line) => line !== ''), ...collected];
      }
      return collected.slice(-count);
    },
    status: () => ({ dropped, failedWrites, bufferedBytes }),
    async close() {
      await flush();
    },
  };
}
