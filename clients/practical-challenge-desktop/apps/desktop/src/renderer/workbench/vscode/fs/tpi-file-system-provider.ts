import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import {
  FileChangeType,
  FileSystemProviderCapabilities,
  FileSystemProviderError,
  FileSystemProviderErrorCode,
  FileType,
  type IFileChange,
  type IFileDeleteOptions,
  type IFileOverwriteOptions,
  type IFileSystemProviderWithFileReadWriteCapability,
  type IFileWriteOptions,
  type IStat,
  type IWatchOptions,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/files/common/files';
import { Emitter, type Event } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import type { WorkbenchTransport } from '../workbench-transport';
import {
  buildCopyFrame,
  buildPasteFrame,
  type ZeroBasedPosition,
  type EditorSelectionRange,
} from '../../editor/clipboard-capture';

export const WORKSPACE_ROOT = '/workspace';
export const DEFAULT_SCHEME = 'vscode-vfs';

export interface TpiFileSystemProviderOptions {
  readonly scheme?: string;
  readonly rootPath?: string;
  /** Gate all guest mutations when the assessment has been submitted or expired. */
  readonly canModify?: () => boolean;
  /** Callback fired whenever a file is written/saved. */
  readonly onDirty?: () => void;
}

/**
 * Validates and resolves a URI or string path strictly within /workspace.
 * Rejects path traversal (e.g. .., ../), host paths (C:, /etc, file://),
 * and any path not rooted at /workspace.
 * Returns the normalized path relative to /workspace (without leading slash).
 */
export function resolveWorkspaceRelativePath(
  resource: URI | string,
  rootPath = WORKSPACE_ROOT,
): string {
  let pathStr: string;
  if (typeof resource === 'string') {
    pathStr = resource;
  } else {
    pathStr = resource.path;
  }

  // Normalize backslashes to slashes
  pathStr = pathStr.replace(/\\/g, '/');

  // Strip trailing slashes unless it's root
  if (pathStr.length > 1 && pathStr.endsWith('/')) {
    pathStr = pathStr.replace(/\/+$/, '');
  }

  // Ensure root-relative format
  if (!pathStr.startsWith('/')) {
    pathStr = '/' + pathStr;
  }

  // Segment resolution to detect path traversal and out-of-root
  const segments = pathStr.split('/');
  const resolvedSegments: string[] = [];

  for (const seg of segments) {
    if (seg === '' || seg === '.') {
      continue;
    }
    if (seg === '..') {
      if (resolvedSegments.length === 0) {
        throw FileSystemProviderError.create(
          `Access outside workspace root rejected: ${pathStr}`,
          FileSystemProviderErrorCode.NoPermissions,
        );
      }
      resolvedSegments.pop();
    } else {
      resolvedSegments.push(seg);
    }
  }

  const normalizedPath = '/' + resolvedSegments.join('/');
  const normalizedRoot = rootPath.replace(/\\/g, '/').replace(/\/+$/, '');

  if (normalizedPath !== normalizedRoot && !normalizedPath.startsWith(normalizedRoot + '/')) {
    throw FileSystemProviderError.create(
      `Access outside workspace root (${normalizedRoot}) rejected: ${pathStr}`,
      FileSystemProviderErrorCode.NoPermissions,
    );
  }

  if (normalizedPath === normalizedRoot) {
    return '';
  }

  // Return relative path from root
  return normalizedPath.slice(normalizedRoot.length + 1);
}

/**
 * VS Code FileSystemProvider rooted strictly at /workspace over WorkbenchTransport.
 */
export class TpiFileSystemProvider implements IFileSystemProviderWithFileReadWriteCapability {
  readonly capabilities: FileSystemProviderCapabilities =
    FileSystemProviderCapabilities.FileReadWrite | FileSystemProviderCapabilities.PathCaseSensitive;

  private readonly _onDidChangeCapabilities = new Emitter<void>();
  readonly onDidChangeCapabilities: Event<void> = this._onDidChangeCapabilities.event;

  private readonly _onDidChangeFile = new Emitter<readonly IFileChange[]>();
  readonly onDidChangeFile: Event<readonly IFileChange[]> = this._onDidChangeFile.event;

  readonly scheme: string;
  readonly rootPath: string;
  private readonly canModify: () => boolean;
  private readonly onDirtyCallback: (() => void) | undefined;

  constructor(
    private readonly transport: WorkbenchTransport,
    options?: TpiFileSystemProviderOptions,
  ) {
    this.scheme = options?.scheme ?? DEFAULT_SCHEME;
    this.rootPath = options?.rootPath ?? WORKSPACE_ROOT;
    this.canModify = options?.canModify ?? (() => true);
    this.onDirtyCallback = options?.onDirty;
  }

  private assertCanModify(): void {
    if (!this.canModify()) {
      throw FileSystemProviderError.create(
        'Workspace is read-only after submission.',
        FileSystemProviderErrorCode.NoPermissions,
      );
    }
  }

  watch(resource: URI, _opts: IWatchOptions): IDisposable {
    // The guest has no filesystem notification channel. Polling the single controlled
    // transport keeps the provider compatible with VS Code's watcher contract without
    // exposing a host path or opening another channel.
    let disposed = false;
    let previous = new Set<string>();
    let initialized = false;
    const watchedPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    const recursive = _opts.recursive;
    const isWatched = (file: string): boolean =>
      watchedPath === '' ||
      file === watchedPath ||
      (recursive && file.startsWith(`${watchedPath}/`));

    const poll = async (): Promise<void> => {
      if (disposed) return;
      try {
        const current = new Set(await this.transport.listFiles());
        if (!initialized) {
          previous = current;
          initialized = true;
          return;
        }
        const changes: IFileChange[] = [];
        for (const file of current) {
          if (isWatched(file) && !previous.has(file)) {
            changes.push({ type: FileChangeType.ADDED, resource: this.toUri(file) });
          }
        }
        for (const file of previous) {
          if (isWatched(file) && !current.has(file)) {
            changes.push({ type: FileChangeType.DELETED, resource: this.toUri(file) });
          }
        }
        previous = current;
        if (changes.length > 0) this.notifyFileChanged(changes);
      } catch {
        // A transient guest restart is surfaced by the existing workbench state UI.
      }
    };

    void poll();
    const timer = setInterval(() => void poll(), 1000);
    return {
      dispose: () => {
        disposed = true;
        clearInterval(timer);
      },
    };
  }

  /**
   * Fires change events to notify VS Code / Monaco explorer of file updates.
   */
  notifyFileChanged(changes: readonly IFileChange[]): void {
    this._onDidChangeFile.fire(changes);
  }

  /**
   * Refreshes the workspace file tree by querying listFiles and emitting file changes.
   */
  async refresh(): Promise<readonly string[]> {
    const files = await this.transport.listFiles();
    const changes: IFileChange[] = [
      {
        type: FileChangeType.UPDATED,
        resource: this.toUri(''),
      },
    ];
    this.notifyFileChanged(changes);
    return files;
  }

  toUri(relativePath: string): URI {
    const cleanRel = relativePath.replace(/^\/+/, '');
    const fullPath = cleanRel.length > 0 ? `${this.rootPath}/${cleanRel}` : this.rootPath;
    return URI.from({
      scheme: this.scheme,
      path: fullPath,
    });
  }

  async stat(resource: URI): Promise<IStat> {
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    const files = await this.transport.listFiles();

    // If root
    if (relPath === '') {
      return {
        type: FileType.Directory,
        ctime: 0,
        mtime: Date.now(),
        size: 0,
      };
    }

    // Check if it's an exact file match
    if (files.includes(relPath)) {
      return {
        type: FileType.File,
        ctime: 0,
        mtime: Date.now(),
        size: 0,
      };
    }

    // Check if it's a directory
    const prefix = relPath + '/';
    const isDir = files.some((f) => f.startsWith(prefix));
    if (isDir) {
      return {
        type: FileType.Directory,
        ctime: 0,
        mtime: Date.now(),
        size: 0,
      };
    }

    throw FileSystemProviderError.create(
      `File not found: ${relPath}`,
      FileSystemProviderErrorCode.FileNotFound,
    );
  }

  async readdir(resource: URI): Promise<[string, FileType][]> {
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    const files = await this.transport.listFiles();

    const prefix = relPath === '' ? '' : relPath + '/';
    const entries = new Map<string, FileType>();

    for (const file of files) {
      if (!file.startsWith(prefix)) {
        continue;
      }
      const remainder = file.slice(prefix.length);
      if (!remainder) continue;

      const slashIndex = remainder.indexOf('/');
      if (slashIndex === -1) {
        // Direct child file
        entries.set(remainder, FileType.File);
      } else {
        // Child directory
        const dirName = remainder.slice(0, slashIndex);
        entries.set(dirName, FileType.Directory);
      }
    }

    if (entries.size === 0 && relPath !== '') {
      // Check if it was a file or if it truly does not exist
      if (files.includes(relPath)) {
        throw FileSystemProviderError.create(
          `Not a directory: ${relPath}`,
          FileSystemProviderErrorCode.FileNotADirectory,
        );
      }
      throw FileSystemProviderError.create(
        `Directory not found: ${relPath}`,
        FileSystemProviderErrorCode.FileNotFound,
      );
    }

    return Array.from(entries.entries());
  }

  async readFile(resource: URI): Promise<Uint8Array> {
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    if (relPath === '') {
      throw FileSystemProviderError.create(
        `Cannot read directory as file: /workspace`,
        FileSystemProviderErrorCode.FileIsADirectory,
      );
    }

    try {
      const content = await this.transport.readFile(relPath);
      return new TextEncoder().encode(content);
    } catch (err) {
      throw FileSystemProviderError.create(
        `Failed to read file ${relPath}: ${String(err)}`,
        FileSystemProviderErrorCode.FileNotFound,
      );
    }
  }

  async writeFile(
    resource: URI,
    content: Uint8Array,
    // The provider contract requires these options even though the guest owns policy.
    // eslint-disable-next-line @typescript-eslint/no-unused-vars
    _opts: IFileWriteOptions,
  ): Promise<void> {
    this.assertCanModify();
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    if (relPath === '') {
      throw FileSystemProviderError.create(
        `Cannot write to root workspace directory`,
        FileSystemProviderErrorCode.FileIsADirectory,
      );
    }

    const text = new TextDecoder().decode(content);
    const filesBefore = await this.transport.listFiles().catch(() => [] as readonly string[]);
    const existed = filesBefore.includes(relPath);

    await this.transport.writeFile(relPath, text);
    this.onDirtyCallback?.();

    this.notifyFileChanged([
      {
        type: existed ? FileChangeType.UPDATED : FileChangeType.ADDED,
        resource,
      },
    ]);
  }

  async rename(from: URI, to: URI, opts: IFileOverwriteOptions): Promise<void> {
    this.assertCanModify();
    const oldRel = resolveWorkspaceRelativePath(from, this.rootPath);
    const newRel = resolveWorkspaceRelativePath(to, this.rootPath);

    if (oldRel === '' || newRel === '') {
      throw FileSystemProviderError.create(
        `Cannot rename root workspace directory`,
        FileSystemProviderErrorCode.NoPermissions,
      );
    }

    const files = await this.transport.listFiles();
    if (!opts.overwrite && files.includes(newRel)) {
      throw FileSystemProviderError.create(
        `Target file already exists: ${newRel}`,
        FileSystemProviderErrorCode.FileExists,
      );
    }

    await this.transport.renameFile(oldRel, newRel);

    this.notifyFileChanged([
      { type: FileChangeType.DELETED, resource: from },
      { type: FileChangeType.ADDED, resource: to },
    ]);
  }

  async delete(
    resource: URI,
    // The provider contract requires these options even though the guest owns policy.
    // eslint-disable-next-line @typescript-eslint/no-unused-vars
    _opts: IFileDeleteOptions,
  ): Promise<void> {
    this.assertCanModify();
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    if (relPath === '') {
      throw FileSystemProviderError.create(
        `Cannot delete root workspace directory`,
        FileSystemProviderErrorCode.NoPermissions,
      );
    }

    await this.transport.deleteFile(relPath);

    this.notifyFileChanged([
      {
        type: FileChangeType.DELETED,
        resource,
      },
    ]);
  }

  mkdir(_resource: URI): Promise<void> {
    this.assertCanModify();
    // In our backend virtual filesystem, directories are implicitly represented by file paths.
    // Making a directory succeeds as a no-op until files are created inside it.
    return Promise.resolve(_resource).then(() => undefined);
  }

  // Telemetry copy/paste capture helpers connected to transport
  async captureCopy(
    resource: URI,
    start: ZeroBasedPosition,
    end: ZeroBasedPosition,
    selectedText: string,
  ): Promise<void> {
    if (selectedText.length === 0) return;
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    const frame = buildCopyFrame(relPath, start, end, selectedText);
    try {
      await this.transport.capture(frame);
    } catch {
      // Best-effort
    }
  }

  async capturePaste(
    resource: URI,
    range: EditorSelectionRange,
    clipboardText: string,
    applied: boolean,
    appliedText?: string,
  ): Promise<void> {
    const relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    const frame = buildPasteFrame(relPath, range, clipboardText, applied, appliedText);
    try {
      await this.transport.capture(frame);
    } catch {
      // Best-effort
    }
  }
}
