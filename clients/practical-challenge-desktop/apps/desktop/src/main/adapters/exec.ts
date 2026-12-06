import { execFile, spawn } from 'node:child_process';

export interface CommandResult {
  /** `null` when the process did not start or was killed. */
  readonly exitCode: number | null;
  readonly stdout: Buffer;
  readonly stderr: Buffer;
  /** Why the command did not complete normally, if it did not. */
  readonly failure?: 'not-found' | 'timeout' | 'aborted' | 'failed';
}

export interface RunOptions {
  readonly timeoutMs?: number;
  /** Extra environment for the child only (merged over this process's). Never logged. */
  readonly env?: Readonly<Record<string, string>>;
  /**
   * Aborting kills the child process. Used to stop a long `docker pull` when the run is
   * cancelled: without it, the pull would keep going until its own timeout.
   */
  readonly signal?: AbortSignal;
}

/** Runs an executable with an argument vector (never a shell string). Never rejects. */
export type CommandRunner = (
  file: string,
  args: readonly string[],
  options?: RunOptions,
) => Promise<CommandResult>;

const DEFAULT_TIMEOUT_MS = 15_000;

export const runCommand: CommandRunner = (file, args, options = {}) =>
  new Promise((resolve) => {
    execFile(
      file,
      [...args],
      {
        encoding: 'buffer',
        timeout: options.timeoutMs ?? DEFAULT_TIMEOUT_MS,
        windowsHide: true,
        maxBuffer: 4 * 1024 * 1024,
        ...(options.env === undefined ? {} : { env: { ...process.env, ...options.env } }),
        ...(options.signal === undefined ? {} : { signal: options.signal }),
      },
      (error, stdout, stderr) => {
        if (error === null) {
          resolve({ exitCode: 0, stdout, stderr });
          return;
        }
        const code: unknown = (error as { code?: unknown }).code;
        const killed = (error as { killed?: unknown }).killed === true;
        resolve({
          exitCode: typeof code === 'number' ? code : null,
          stdout,
          stderr,
          failure:
            code === 'ENOENT'
              ? 'not-found'
              : options.signal?.aborted === true
                ? 'aborted'
                : killed
                  ? 'timeout'
                  : 'failed',
        });
      },
    );
  });

export interface StreamHandlers {
  readonly onStdout: (chunk: Buffer) => void;
  readonly onStderr: (chunk: Buffer) => void;
}

export interface StreamResult {
  /** `null` when the process did not start or was stopped. */
  readonly exitCode: number | null;
  readonly failure?: 'not-found' | 'failed';
}

export interface StreamHandle {
  /** Terminates the process. A stopped stream settles without `failure`. */
  stop(): void;
  /** Settles when the process ends. Never rejects. */
  readonly done: Promise<StreamResult>;
}

/** Spawns an executable with an argument vector (never a shell) and streams its output. */
export type StreamRunner = (
  file: string,
  args: readonly string[],
  handlers: StreamHandlers,
) => StreamHandle;

export const streamCommand: StreamRunner = (file, args, handlers) => {
  let stopped = false;
  const child = spawn(file, [...args], { windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] });
  child.stdout.on('data', (chunk: Buffer) => {
    handlers.onStdout(chunk);
  });
  child.stderr.on('data', (chunk: Buffer) => {
    handlers.onStderr(chunk);
  });
  const done = new Promise<StreamResult>((resolve) => {
    child.once('error', (error: NodeJS.ErrnoException) => {
      resolve({ exitCode: null, failure: error.code === 'ENOENT' ? 'not-found' : 'failed' });
    });
    child.once('close', (code) => {
      if (stopped || code === 0) {
        resolve({ exitCode: code });
      } else {
        resolve({ exitCode: code, failure: 'failed' });
      }
    });
  });
  return {
    stop() {
      stopped = true;
      child.kill();
    },
    done,
  };
};

export interface InteractiveHandle {
  /** Writes to the child's stdin. Ignored once stdin was closed or the child is gone. */
  write(text: string): void;
  /** Closes the child's stdin. */
  endInput(): void;
  /** Terminates the process. A stopped process settles without `failure`. */
  stop(): void;
  /** Settles when the process ends. Never rejects. */
  readonly done: Promise<StreamResult>;
}

export interface BinaryInteractiveHandle {
  write(chunk: Uint8Array): boolean;
  onDrain(callback: () => void): void;
  endInput(): void;
  stop(): void;
  readonly done: Promise<StreamResult>;
}
export type BinaryInteractiveRunner = (
  file: string,
  args: readonly string[],
  handlers: {
    readonly onStdout: (chunk: Buffer) => void;
    readonly onStderr: (chunk: Buffer) => void;
  },
) => BinaryInteractiveHandle;

/** Like `StreamRunner`, but with a writable stdin (`docker exec -i`). */
export type InteractiveRunner = (
  file: string,
  args: readonly string[],
  handlers: StreamHandlers,
) => InteractiveHandle;

export const interactiveCommand: InteractiveRunner = (file, args, handlers) => {
  let stopped = false;
  const child = spawn(file, [...args], { windowsHide: true, stdio: ['pipe', 'pipe', 'pipe'] });
  child.stdout.on('data', (chunk: Buffer) => {
    handlers.onStdout(chunk);
  });
  child.stderr.on('data', (chunk: Buffer) => {
    handlers.onStderr(chunk);
  });
  // The child may exit while we still write: a broken pipe must not crash the app.
  child.stdin.on('error', () => undefined);
  const done = new Promise<StreamResult>((resolve) => {
    child.once('error', (error: NodeJS.ErrnoException) => {
      resolve({ exitCode: null, failure: error.code === 'ENOENT' ? 'not-found' : 'failed' });
    });
    child.once('close', (code) => {
      if (stopped || code === 0) {
        resolve({ exitCode: code });
      } else {
        resolve({ exitCode: code, failure: 'failed' });
      }
    });
  });
  return {
    write(text) {
      if (!child.stdin.destroyed && child.stdin.writable) child.stdin.write(text);
    },
    endInput() {
      if (!child.stdin.destroyed) child.stdin.end();
    },
    stop() {
      stopped = true;
      child.kill();
    },
    done,
  };
};

export const binaryInteractiveCommand: BinaryInteractiveRunner = (file, args, handlers) => {
  let stopped = false;
  const child = spawn(file, [...args], { windowsHide: true, stdio: ['pipe', 'pipe', 'pipe'] });
  child.stdout.on('data', handlers.onStdout);
  child.stderr.on('data', handlers.onStderr);
  child.stdin.on('error', () => undefined);
  const done = new Promise<StreamResult>((resolve) => {
    child.once('error', (error: NodeJS.ErrnoException) => {
      resolve({ exitCode: null, failure: error.code === 'ENOENT' ? 'not-found' : 'failed' });
    });
    child.once('close', (code) => {
      resolve(stopped || code === 0 ? { exitCode: code } : { exitCode: code, failure: 'failed' });
    });
  });
  return {
    write: (chunk) =>
      !child.stdin.destroyed && child.stdin.writable && child.stdin.write(Buffer.from(chunk)),
    onDrain: (callback) => {
      child.stdin.on('drain', callback);
    },
    endInput: () => {
      if (!child.stdin.destroyed) child.stdin.end();
    },
    stop: () => {
      stopped = true;
      child.kill();
    },
    done,
  };
};

/**
 * Decodes process output. `wsl.exe` writes UTF-16LE (every other byte is NUL), most other tools
 * write UTF-8. A BOM, when present, is dropped.
 */
export function decodeOutput(buffer: Buffer): string {
  const utf16 = buffer.includes(0);
  const text = buffer.toString(utf16 ? 'utf16le' : 'utf8');
  return text.charCodeAt(0) === 0xfeff ? text.slice(1) : text;
}

/** Collapses whitespace and truncates so raw tool output fits in one UI line. */
export function summarize(text: string, max = 300): string {
  const flat = text.replace(/\s+/g, ' ').trim();
  return flat.length > max ? `${flat.slice(0, max)}...` : flat;
}
