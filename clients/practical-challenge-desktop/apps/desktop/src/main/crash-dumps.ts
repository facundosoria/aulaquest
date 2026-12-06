import { readdir, rm, stat } from 'node:fs/promises';
import { join } from 'node:path';

/**
 * Local crash dumps only (DSK-025, design 8.7): Electron's `crashReporter` writes minidumps to
 * `app.getPath('crashDumps')`; nothing is ever uploaded (there is no collection endpoint) and the
 * diagnostics bundle never includes a dump (a minidump is process memory).
 */

export const CRASH_DUMP_RETENTION_MS = 30 * 24 * 60 * 60 * 1000;

export interface CrashReporterOptions {
  readonly uploadToServer: false;
  readonly submitURL: '';
  readonly compress: true;
}

/** `uploadToServer: false` and no URL: dumps stay on this computer. */
export function crashReporterOptions(): CrashReporterOptions {
  return { uploadToServer: false, submitURL: '', compress: true };
}

/** Starts Electron's crash reporter locally. Returns false (and never throws) if it cannot. */
export function startLocalCrashReporter(reporter: {
  start(options: CrashReporterOptions): void;
}): boolean {
  try {
    reporter.start(crashReporterOptions());
    return true;
  } catch {
    return false;
  }
}

export interface CrashDumpFile {
  readonly path: string;
  readonly mtimeMs: number;
  readonly size: number;
}

export interface CrashDumpFs {
  /** Every file under the crash dumps folder, subfolders included. */
  list(): Promise<readonly CrashDumpFile[]>;
  remove(path: string): Promise<void>;
}

/** The real folder: Crashpad keeps its dumps one or two levels down (`reports`, `completed`...). */
export function createNodeCrashDumpFs(dir: string): CrashDumpFs {
  async function walk(current: string, depth: number): Promise<CrashDumpFile[]> {
    const found: CrashDumpFile[] = [];
    for (const entry of await readdir(current, { withFileTypes: true })) {
      const path = join(current, entry.name);
      if (entry.isDirectory()) {
        if (depth < 3) found.push(...(await walk(path, depth + 1).catch(() => [])));
      } else if (entry.isFile()) {
        const info = await stat(path).catch(() => undefined);
        if (info !== undefined) found.push({ path, mtimeMs: info.mtimeMs, size: info.size });
      }
    }
    return found;
  }
  return {
    list: () => walk(dir, 0),
    remove: (path) => rm(path, { force: true }),
  };
}

/** Deletes dumps older than 30 days. Best effort: returns how many it removed. */
export async function pruneCrashDumps(options: {
  readonly fs: CrashDumpFs;
  readonly now: () => number;
  readonly maxAgeMs?: number;
}): Promise<number> {
  const maxAge = options.maxAgeMs ?? CRASH_DUMP_RETENTION_MS;
  let removed = 0;
  let files: readonly CrashDumpFile[];
  try {
    files = await options.fs.list();
  } catch {
    return 0;
  }
  for (const file of files) {
    if (options.now() - file.mtimeMs <= maxAge) continue;
    try {
      await options.fs.remove(file.path);
      removed += 1;
    } catch {
      // A dump that cannot be removed now is tried again next start.
    }
  }
  return removed;
}
