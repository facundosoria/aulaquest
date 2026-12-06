import { validateVmPath, type VmFsEntry } from '@tpi/contracts';
import type { FakeFsStore } from './types';

export class FakeFs implements FakeFsStore {
  private files = new Map<string, string>();

  constructor(initialFiles: Record<string, string> = {}) {
    for (const [path, content] of Object.entries(initialFiles)) {
      this.write(path, content);
    }
  }

  list(dirPath: string): VmFsEntry[] {
    if (dirPath !== '.') {
      const validated = validateVmPath(dirPath);
      if (!validated.ok) return [];
    }

    const normalizedDir = dirPath === '.' ? '' : dirPath.endsWith('/') ? dirPath : `${dirPath}/`;
    const seenDirectEntries = new Map<string, VmFsEntry>();

    for (const [filePath, content] of this.files.entries()) {
      if (normalizedDir === '' || filePath.startsWith(normalizedDir)) {
        const sub = normalizedDir === '' ? filePath : filePath.slice(normalizedDir.length);
        const slashIdx = sub.indexOf('/');
        if (slashIdx === -1) {
          // Direct file
          seenDirectEntries.set(filePath, {
            name: sub,
            path: filePath,
            type: 'file',
            sizeBytes: Buffer.byteLength(content, 'utf8'),
          });
        } else {
          // Directory
          const dirName = sub.slice(0, slashIdx);
          const fullDirPath = normalizedDir === '' ? dirName : `${normalizedDir}${dirName}`;
          seenDirectEntries.set(fullDirPath, {
            name: dirName,
            path: fullDirPath,
            type: 'directory',
          });
        }
      }
    }

    return Array.from(seenDirectEntries.values()).sort((a, b) => a.path.localeCompare(b.path));
  }

  read(path: string): { content: string; sizeBytes: number } | undefined {
    const validated = validateVmPath(path);
    if (!validated.ok) return undefined;
    const content = this.files.get(path);
    if (content === undefined) return undefined;
    return {
      content,
      sizeBytes: Buffer.byteLength(content, 'utf8'),
    };
  }

  write(path: string, content: string): { ok: boolean; bytesWritten: number } {
    const validated = validateVmPath(path);
    if (!validated.ok) return { ok: false, bytesWritten: 0 };
    this.files.set(path, content);
    return {
      ok: true,
      bytesWritten: Buffer.byteLength(content, 'utf8'),
    };
  }

  rename(oldPath: string, newPath: string): boolean {
    const validOld = validateVmPath(oldPath);
    const validNew = validateVmPath(newPath);
    if (!validOld.ok || !validNew.ok) return false;

    // Check single file rename
    if (this.files.has(oldPath)) {
      const content = this.files.get(oldPath);
      if (content === undefined) return false;
      this.files.delete(oldPath);
      this.files.set(newPath, content);
      return true;
    }

    // Check directory rename
    const oldPrefix = oldPath.endsWith('/') ? oldPath : `${oldPath}/`;
    const newPrefix = newPath.endsWith('/') ? newPath : `${newPath}/`;
    let found = false;

    const entriesToRename: [string, string][] = [];
    for (const [filePath, content] of this.files.entries()) {
      if (filePath.startsWith(oldPrefix)) {
        entriesToRename.push([filePath, content]);
      }
    }

    for (const [oldFilePath, content] of entriesToRename) {
      found = true;
      const sub = oldFilePath.slice(oldPrefix.length);
      this.files.delete(oldFilePath);
      this.files.set(`${newPrefix}${sub}`, content);
    }

    return found;
  }

  delete(path: string, recursive = false): boolean {
    const validated = validateVmPath(path);
    if (!validated.ok) return false;

    if (this.files.has(path)) {
      this.files.delete(path);
      return true;
    }

    if (recursive) {
      const prefix = path.endsWith('/') ? path : `${path}/`;
      let deletedAny = false;
      for (const filePath of Array.from(this.files.keys())) {
        if (filePath.startsWith(prefix)) {
          this.files.delete(filePath);
          deletedAny = true;
        }
      }
      return deletedAny;
    }

    return false;
  }

  stat(path: string): VmFsEntry | undefined {
    const validated = validateVmPath(path);
    if (!validated.ok) return undefined;

    const content = this.files.get(path);
    if (content !== undefined) {
      const name = path.includes('/') ? (path.split('/').pop() ?? path) : path;
      return {
        name,
        path,
        type: 'file',
        sizeBytes: Buffer.byteLength(content, 'utf8'),
      };
    }

    // Check if directory
    const prefix = path.endsWith('/') ? path : `${path}/`;
    for (const filePath of this.files.keys()) {
      if (filePath.startsWith(prefix)) {
        const name = path.includes('/') ? (path.split('/').pop() ?? path) : path;
        return {
          name,
          path,
          type: 'directory',
        };
      }
    }

    return undefined;
  }
}
