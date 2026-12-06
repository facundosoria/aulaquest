import { describe, expect, it, vi } from 'vitest';
import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import {
  FileChangeType,
  FileSystemProviderErrorCode,
  FileType,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/files/common/files';
import { TpiFileSystemProvider, resolveWorkspaceRelativePath } from './tpi-file-system-provider';
import type { WorkbenchTransport } from '../workbench-transport';
import type { EditorCaptureFrame } from '../../editor/clipboard-capture';

function createMockTransport(initialFiles: Record<string, string> = {}): {
  transport: WorkbenchTransport;
  store: Map<string, string>;
  captures: unknown[];
} {
  const store = new Map<string, string>(Object.entries(initialFiles));
  const captures: unknown[] = [];

  const transport: WorkbenchTransport = {
    listFiles: vi.fn().mockImplementation(() => Promise.resolve(Array.from(store.keys()))),
    readFile: vi.fn().mockImplementation((path: string) => {
      const content = store.get(path);
      if (content === undefined) {
        return Promise.reject(new Error(`ENOENT: ${path}`));
      }
      return Promise.resolve(content);
    }),
    writeFile: vi.fn().mockImplementation((path: string, content: string) => {
      store.set(path, content);
      return Promise.resolve();
    }),
    renameFile: vi.fn().mockImplementation((oldPath: string, newPath: string) => {
      const content = store.get(oldPath);
      if (content === undefined) {
        return Promise.reject(new Error(`ENOENT: ${oldPath}`));
      }
      store.delete(oldPath);
      store.set(newPath, content);
      return Promise.resolve();
    }),
    deleteFile: vi.fn().mockImplementation((path: string) => {
      if (!store.has(path)) {
        return Promise.reject(new Error(`ENOENT: ${path}`));
      }
      store.delete(path);
      return Promise.resolve();
    }),
    run: vi.fn().mockResolvedValue({}),
    lsp: vi.fn().mockResolvedValue(null),
    capture: vi.fn().mockImplementation((event: unknown) => {
      captures.push(event);
      return Promise.resolve();
    }),
    onRun: vi.fn().mockReturnValue(() => {}),
    onOutput: vi.fn().mockReturnValue(() => {}),
    state: vi.fn().mockResolvedValue({ state: 'ready' }),
    onState: vi.fn().mockReturnValue(() => {}),
  };

  return { transport, store, captures };
}

describe('resolveWorkspaceRelativePath security', () => {
  it('resolves valid files within /workspace', () => {
    expect(resolveWorkspaceRelativePath('/workspace/src/Main.java')).toBe('src/Main.java');
    expect(resolveWorkspaceRelativePath('/workspace/pom.xml')).toBe('pom.xml');
    expect(resolveWorkspaceRelativePath('/workspace')).toBe('');
    expect(resolveWorkspaceRelativePath('/workspace/')).toBe('');
  });

  it('handles URI instances with vscode-vfs and file schemes', () => {
    const uri1 = URI.parse('vscode-vfs://authority/workspace/src/Main.java');
    expect(resolveWorkspaceRelativePath(uri1)).toBe('src/Main.java');

    const uri2 = URI.parse('file:///workspace/src/Util.java');
    expect(resolveWorkspaceRelativePath(uri2)).toBe('src/Util.java');
  });

  it('rejects path traversal attempting to escape /workspace', () => {
    expect(() => resolveWorkspaceRelativePath('/workspace/../etc/passwd')).toThrow();
    expect(() => resolveWorkspaceRelativePath('/workspace/../../shadow')).toThrow();
    expect(() => resolveWorkspaceRelativePath('/workspace/src/../../..')).toThrow();
  });

  it('resolves safe relative dots within /workspace', () => {
    expect(resolveWorkspaceRelativePath('/workspace/src/./sub/../Main.java')).toBe('src/Main.java');
  });

  it('rejects host paths outside /workspace', () => {
    expect(() => resolveWorkspaceRelativePath('/etc/passwd')).toThrow();
    expect(() => resolveWorkspaceRelativePath('/home/user/code')).toThrow();
    expect(() => resolveWorkspaceRelativePath('/root')).toThrow();
    expect(() => resolveWorkspaceRelativePath('C:/Users/app')).toThrow();
  });
});

describe('TpiFileSystemProvider', () => {
  it('polls the guest file list while watched and stops after disposal', async () => {
    vi.useFakeTimers();
    try {
      const { transport, store } = createMockTransport({ 'src/Main.java': 'class Main {}' });
      const provider = new TpiFileSystemProvider(transport);
      const listener = vi.fn();
      provider.onDidChangeFile(listener);

      const watcher = provider.watch(provider.toUri(''), { recursive: true, excludes: [] });
      await vi.waitFor(() => {
        expect(transport.listFiles).toHaveBeenCalledOnce();
      });
      store.set('src/Util.java', 'class Util {}');
      await vi.advanceTimersByTimeAsync(1000);

      expect(listener).toHaveBeenCalledWith([
        { type: FileChangeType.ADDED, resource: provider.toUri('src/Util.java') },
      ]);
      watcher.dispose();
      store.set('src/Other.java', 'class Other {}');
      await vi.advanceTimersByTimeAsync(1000);
      expect(listener).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('reads directory contents via readdir', async () => {
    const { transport } = createMockTransport({
      'src/Main.java': 'class Main {}',
      'src/Util.java': 'class Util {}',
      'pom.xml': '<project></project>',
    });

    const provider = new TpiFileSystemProvider(transport);
    const rootUri = provider.toUri('');

    const rootEntries = await provider.readdir(rootUri);
    expect(rootEntries).toEqual(
      expect.arrayContaining([
        ['src', FileType.Directory],
        ['pom.xml', FileType.File],
      ]),
    );

    const srcEntries = await provider.readdir(provider.toUri('src'));
    expect(srcEntries).toEqual(
      expect.arrayContaining([
        ['Main.java', FileType.File],
        ['Util.java', FileType.File],
      ]),
    );
  });

  it('throws FileNotFound for non-existent directories in readdir', async () => {
    const { transport } = createMockTransport({ 'src/Main.java': 'class Main {}' });
    const provider = new TpiFileSystemProvider(transport);

    await expect(provider.readdir(provider.toUri('nonexistent'))).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.FileNotFound,
    });
  });

  it('throws FileNotADirectory when reading a file with readdir', async () => {
    const { transport } = createMockTransport({ 'src/Main.java': 'class Main {}' });
    const provider = new TpiFileSystemProvider(transport);

    await expect(provider.readdir(provider.toUri('src/Main.java'))).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.FileNotADirectory,
    });
  });

  it('provides stat for root, directories, and files', async () => {
    const { transport } = createMockTransport({
      'src/Main.java': 'class Main {}',
    });
    const provider = new TpiFileSystemProvider(transport);

    const rootStat = await provider.stat(provider.toUri(''));
    expect(rootStat.type).toBe(FileType.Directory);

    const dirStat = await provider.stat(provider.toUri('src'));
    expect(dirStat.type).toBe(FileType.Directory);

    const fileStat = await provider.stat(provider.toUri('src/Main.java'));
    expect(fileStat.type).toBe(FileType.File);

    await expect(provider.stat(provider.toUri('missing.txt'))).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.FileNotFound,
    });
  });

  it('reads file content via readFile', async () => {
    const content = 'public class Main { public static void main(String[] args) {} }';
    const { transport } = createMockTransport({
      'src/Main.java': content,
    });
    const provider = new TpiFileSystemProvider(transport);

    const bytes = await provider.readFile(provider.toUri('src/Main.java'));
    expect(new TextDecoder().decode(bytes)).toBe(content);
  });

  it('throws FileIsADirectory when reading directory in readFile', async () => {
    const { transport } = createMockTransport({ 'src/Main.java': 'content' });
    const provider = new TpiFileSystemProvider(transport);

    await expect(provider.readFile(provider.toUri(''))).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.FileIsADirectory,
    });
  });

  it('writes file content, updates transport, and fires change events', async () => {
    const { transport, store } = createMockTransport();
    const provider = new TpiFileSystemProvider(transport);

    const listener = vi.fn();
    provider.onDidChangeFile(listener);

    const targetUri = provider.toUri('src/App.java');
    const bytes = new TextEncoder().encode('class App {}');

    await provider.writeFile(targetUri, bytes, {
      create: true,
      overwrite: true,
      unlock: false,
      atomic: false,
    });

    expect(transport.writeFile).toHaveBeenCalledWith('src/App.java', 'class App {}');
    expect(store.get('src/App.java')).toBe('class App {}');
    expect(listener).toHaveBeenCalledWith([
      {
        type: FileChangeType.ADDED,
        resource: targetUri,
      },
    ]);

    // Update existing file
    await provider.writeFile(targetUri, new TextEncoder().encode('class AppUpdated {}'), {
      create: false,
      overwrite: true,
      unlock: false,
      atomic: false,
    });

    expect(store.get('src/App.java')).toBe('class AppUpdated {}');
    expect(listener).toHaveBeenLastCalledWith([
      {
        type: FileChangeType.UPDATED,
        resource: targetUri,
      },
    ]);
  });

  it('rejects every mutation after the read-only lock is engaged', async () => {
    let editable = true;
    const { transport } = createMockTransport({ 'src/Old.java': 'class Old {}' });
    const provider = new TpiFileSystemProvider(transport, { canModify: () => editable });
    editable = false;

    await expect(
      provider.writeFile(provider.toUri('src/Old.java'), new TextEncoder().encode('changed'), {
        create: false,
        overwrite: true,
        unlock: false,
        atomic: false,
      }),
    ).rejects.toMatchObject({ code: FileSystemProviderErrorCode.NoPermissions });
    await expect(
      provider.rename(provider.toUri('src/Old.java'), provider.toUri('src/New.java'), {
        overwrite: false,
      }),
    ).rejects.toMatchObject({ code: FileSystemProviderErrorCode.NoPermissions });
    await expect(
      provider.delete(provider.toUri('src/Old.java'), {
        recursive: false,
        useTrash: false,
        atomic: false,
      }),
    ).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.NoPermissions,
    });
    expect(() => provider.mkdir(provider.toUri('src/new'))).toThrow(
      expect.objectContaining({
        code: FileSystemProviderErrorCode.NoPermissions,
      }),
    );
  });

  it('renames files, updates transport, and fires delete/add events', async () => {
    const { transport, store } = createMockTransport({
      'src/Old.java': 'class Old {}',
    });
    const provider = new TpiFileSystemProvider(transport);

    const listener = vi.fn();
    provider.onDidChangeFile(listener);

    const fromUri = provider.toUri('src/Old.java');
    const toUri = provider.toUri('src/New.java');

    await provider.rename(fromUri, toUri, { overwrite: false });

    expect(transport.renameFile).toHaveBeenCalledWith('src/Old.java', 'src/New.java');
    expect(store.has('src/Old.java')).toBe(false);
    expect(store.get('src/New.java')).toBe('class Old {}');

    expect(listener).toHaveBeenCalledWith([
      { type: FileChangeType.DELETED, resource: fromUri },
      { type: FileChangeType.ADDED, resource: toUri },
    ]);
  });

  it('rejects rename if destination exists and overwrite is false', async () => {
    const { transport } = createMockTransport({
      'src/A.java': 'A',
      'src/B.java': 'B',
    });
    const provider = new TpiFileSystemProvider(transport);

    await expect(
      provider.rename(provider.toUri('src/A.java'), provider.toUri('src/B.java'), {
        overwrite: false,
      }),
    ).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.FileExists,
    });
  });

  it('deletes files, updates transport, and fires delete event', async () => {
    const { transport, store } = createMockTransport({
      'src/DeleteMe.java': 'content',
    });
    const provider = new TpiFileSystemProvider(transport);

    const listener = vi.fn();
    provider.onDidChangeFile(listener);

    const uri = provider.toUri('src/DeleteMe.java');
    await provider.delete(uri, { recursive: false, useTrash: false, atomic: false });

    expect(transport.deleteFile).toHaveBeenCalledWith('src/DeleteMe.java');
    expect(store.has('src/DeleteMe.java')).toBe(false);
    expect(listener).toHaveBeenCalledWith([
      {
        type: FileChangeType.DELETED,
        resource: uri,
      },
    ]);
  });

  it('refreshes workspace and emits refresh event', async () => {
    const { transport } = createMockTransport({
      'src/Main.java': 'class Main {}',
    });
    const provider = new TpiFileSystemProvider(transport);

    const listener = vi.fn();
    provider.onDidChangeFile(listener);

    const files = await provider.refresh();
    expect(files).toEqual(['src/Main.java']);
    expect(listener).toHaveBeenCalledWith([
      {
        type: FileChangeType.UPDATED,
        resource: provider.toUri(''),
      },
    ]);
  });

  it('captures copy and paste telemetry over transport', async () => {
    const { transport, captures } = createMockTransport({
      'src/Main.java': 'class Main {}',
    });
    const provider = new TpiFileSystemProvider(transport);

    const uri = provider.toUri('src/Main.java');

    await provider.captureCopy(uri, { line: 0, character: 0 }, { line: 0, character: 5 }, 'class');
    expect(captures).toHaveLength(1);
    const copyFrame = captures[0] as EditorCaptureFrame;
    expect(copyFrame.t).toBe('editor-copy');
    expect(copyFrame.file).toBe('src/Main.java');
    expect(copyFrame.text).toBe('class');

    await provider.capturePaste(
      uri,
      { startLine: 1, startColumn: 1, endLine: 1, endColumn: 6 },
      'pasted content',
      true,
      'pasted content',
    );
    expect(captures).toHaveLength(2);
    const pasteFrame = captures[1] as EditorCaptureFrame;
    expect(pasteFrame.t).toBe('editor-paste');
    expect(pasteFrame.file).toBe('src/Main.java');
    expect(pasteFrame.text).toBe('pasted content');
  });

  it('rejects operations outside /workspace', async () => {
    const { transport } = createMockTransport();
    const provider = new TpiFileSystemProvider(transport);

    const forbiddenUri = URI.file('/etc/passwd');

    await expect(provider.stat(forbiddenUri)).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.NoPermissions,
    });
    await expect(provider.readFile(forbiddenUri)).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.NoPermissions,
    });
    await expect(
      provider.writeFile(forbiddenUri, new Uint8Array(), {
        create: true,
        overwrite: true,
        unlock: false,
        atomic: false,
      }),
    ).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.NoPermissions,
    });
    await expect(
      provider.delete(forbiddenUri, { recursive: false, useTrash: false, atomic: false }),
    ).rejects.toMatchObject({
      code: FileSystemProviderErrorCode.NoPermissions,
    });
  });
});
