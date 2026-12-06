import { randomUUID } from 'node:crypto';
import { mkdir, open, rename, rm } from 'node:fs/promises';
import { dirname } from 'node:path';

/** What the writer needs from the outside, so a test can fail a rename and skip the waiting. */
export interface AtomicWriteDeps {
  rename(from: string, to: string): Promise<void>;
  sleep(ms: number): Promise<void>;
}

const MAX_ATTEMPTS = 8;
const FIRST_BACKOFF_MS = 10;

/**
 * Windows reports EPERM, EBUSY or EACCES when another handle (an antivirus scan, the search indexer,
 * a reader) has the destination open for a moment. Waiting a little fixes it; anything else does not.
 */
export function isTransientRenameError(error: unknown): boolean {
  if (typeof error !== 'object' || error === null) return false;
  const code = (error as { code?: unknown }).code;
  return code === 'EPERM' || code === 'EBUSY' || code === 'EACCES';
}

const defaultDeps: AtomicWriteDeps = {
  rename: (from, to) => rename(from, to),
  sleep: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
};

/** The tail of the writes queued per file: writers of one file never overlap inside this process. */
const queues = new Map<string, Promise<unknown>>();

async function writeOnce(file: string, content: string, deps: AtomicWriteDeps): Promise<void> {
  await mkdir(dirname(file), { recursive: true });
  // A unique name per write; exclusive creation never truncates another writer's file.
  const temporary = `${file}.${randomUUID()}.tmp`;
  const handle = await open(temporary, 'wx', 0o600);
  try {
    try {
      await handle.writeFile(content, 'utf8');
      // Flush the contents before publishing them. Directory-entry durability after a power loss is
      // not guaranteed.
      await handle.sync();
    } finally {
      await handle.close();
    }
    let delay = FIRST_BACKOFF_MS;
    for (let attempt = 1; ; attempt += 1) {
      try {
        await deps.rename(temporary, file);
        return;
      } catch (error) {
        if (!isTransientRenameError(error) || attempt >= MAX_ATTEMPTS) throw error;
        await deps.sleep(delay);
        delay *= 2;
      }
    }
  } finally {
    // Only this invocation's exclusively created file is eligible for cleanup.
    await rm(temporary, { force: true });
  }
}

/**
 * Replaces `file` so a reader sees the old content or the new one, never half of it. Writes to the
 * same file are queued one after the other, and a rename refused for a moment (Windows sharing
 * errors) is retried with a bounded backoff (about 1.3 s in total) before the write rejects.
 */
export function writeFileAtomic(
  file: string,
  content: string,
  deps: AtomicWriteDeps = defaultDeps,
): Promise<void> {
  const previous = queues.get(file) ?? Promise.resolve();
  const run = previous.then(
    () => writeOnce(file, content, deps),
    () => writeOnce(file, content, deps),
  );
  const tail = run.catch(() => undefined);
  queues.set(file, tail);
  void tail.then(() => {
    if (queues.get(file) === tail) queues.delete(file);
  });
  return run;
}
