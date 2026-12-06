import { describe, expect, it, vi } from 'vitest';
import {
  buildFileTree,
  canonicalizeRelativePath,
  createFile,
  createFileTreeView,
  createFolder,
  deletePath,
  FILE_TREE_STRINGS,
  FileTreeValidationError,
  findTreeNode,
  getContextMenuItemsForTarget,
  isPathSafe,
  openContextMenu,
  renamePath,
  validateFileName,
  validateRelativePath,
  type ContextMenuTarget,
} from './file-tree';

describe('buildFileTree (existing contracts)', () => {
  it('nests the files under their folders, folders first and everything sorted', () => {
    const tree = buildFileTree([
      'pom.xml',
      'src/main/java/app/Main.java',
      'src/main/java/app/Util.java',
      'src/test/java/AppTest.java',
      'README.md',
    ]);
    expect(tree).toEqual([
      {
        name: 'src',
        path: 'src',
        isFile: false,
        children: [
          {
            name: 'main',
            path: 'src/main',
            isFile: false,
            children: [
              {
                name: 'java',
                path: 'src/main/java',
                isFile: false,
                children: [
                  {
                    name: 'app',
                    path: 'src/main/java/app',
                    isFile: false,
                    children: [
                      {
                        name: 'Main.java',
                        path: 'src/main/java/app/Main.java',
                        isFile: true,
                        children: [],
                      },
                      {
                        name: 'Util.java',
                        path: 'src/main/java/app/Util.java',
                        isFile: true,
                        children: [],
                      },
                    ],
                  },
                ],
              },
            ],
          },
          {
            name: 'test',
            path: 'src/test',
            isFile: false,
            children: [
              {
                name: 'java',
                path: 'src/test/java',
                isFile: false,
                children: [
                  {
                    name: 'AppTest.java',
                    path: 'src/test/java/AppTest.java',
                    isFile: true,
                    children: [],
                  },
                ],
              },
            ],
          },
        ],
      },
      { name: 'README.md', path: 'README.md', isFile: true, children: [] },
      { name: 'pom.xml', path: 'pom.xml', isFile: true, children: [] },
    ]);
  });

  it('a project of one file is a single leaf', () => {
    expect(buildFileTree(['Main.java'])).toEqual([
      { name: 'Main.java', path: 'Main.java', isFile: true, children: [] },
    ]);
  });

  it('counts a repeated path once and ignores empty segments', () => {
    const tree = buildFileTree(['a//B.java', 'a/B.java']);
    expect(tree).toHaveLength(1);
    expect(tree[0]?.children).toEqual([
      { name: 'B.java', path: 'a/B.java', isFile: true, children: [] },
    ]);
  });

  it('keeps a file and a folder with the same name apart', () => {
    const tree = buildFileTree(['x', 'x/y.txt']);
    expect(tree.map((node) => [node.name, node.isFile])).toEqual([
      ['x', false],
      ['x', true],
    ]);
  });

  it('is empty for no paths', () => {
    expect(buildFileTree([])).toEqual([]);
  });
});

describe('validateFileName', () => {
  it('accepts valid filenames and directory names', () => {
    expect(validateFileName('Main.java')).toBe('Main.java');
    expect(validateFileName('src')).toBe('src');
    expect(validateFileName('my-app_v2.0.ts')).toBe('my-app_v2.0.ts');
    expect(validateFileName('español.txt')).toBe('español.txt');
  });

  it('rejects empty or whitespace-only names', () => {
    expect(() => validateFileName('')).toThrow(FileTreeValidationError);
    expect(() => validateFileName('   ')).toThrow(FileTreeValidationError);
  });

  it('rejects names exceeding 255 characters', () => {
    const longName = 'a'.repeat(256);
    expect(() => validateFileName(longName)).toThrow(FileTreeValidationError);
  });

  it('rejects traversal tokens (. and ..)', () => {
    expect(() => validateFileName('.')).toThrow(FileTreeValidationError);
    expect(() => validateFileName('..')).toThrow(FileTreeValidationError);
  });

  it('rejects forbidden characters in names', () => {
    const forbidden = ['<', '>', ':', '"', '/', '\\', '|', '?', '*'];
    for (const char of forbidden) {
      expect(() => validateFileName(`bad${char}name`)).toThrow(FileTreeValidationError);
    }
  });

  it('rejects trailing dots and trailing spaces', () => {
    expect(() => validateFileName('bad.')).toThrow(FileTreeValidationError);
    expect(() => validateFileName('bad ')).toThrow(FileTreeValidationError);
  });

  it('rejects Windows reserved device names', () => {
    const reserved = ['con', 'prn', 'aux', 'nul', 'com1', 'com9', 'lpt1', 'lpt9'];
    for (const name of reserved) {
      expect(() => validateFileName(name)).toThrow(FileTreeValidationError);
      expect(() => validateFileName(`${name}.txt`)).toThrow(FileTreeValidationError);
      expect(() => validateFileName(name.toUpperCase())).toThrow(FileTreeValidationError);
    }
  });
});

describe('canonicalizeRelativePath', () => {
  it('canonicalizes standard relative paths', () => {
    expect(canonicalizeRelativePath('src/main/App.java')).toBe('src/main/App.java');
    expect(canonicalizeRelativePath('README.md')).toBe('README.md');
  });

  it('normalizes backslashes to forward slashes', () => {
    expect(canonicalizeRelativePath('src\\main\\App.java')).toBe('src/main/App.java');
    expect(canonicalizeRelativePath('nested\\folder\\file.txt')).toBe('nested/folder/file.txt');
  });

  it('removes redundant dots and empty segments', () => {
    expect(canonicalizeRelativePath('./src/./main/App.java')).toBe('src/main/App.java');
    expect(canonicalizeRelativePath('src//main///App.java')).toBe('src/main/App.java');
  });

  it('rejects absolute paths', () => {
    expect(() => canonicalizeRelativePath('/etc/passwd')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('\\Windows\\System32')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('C:\\test.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('d:/folder/test.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('//network/share')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('~/.bashrc')).toThrow(FileTreeValidationError);
  });

  it('rejects parent directory traversal (..)', () => {
    expect(() => canonicalizeRelativePath('../secret.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('src/../../secret.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('src/..')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('..')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('src/foo..bar')).toThrow(FileTreeValidationError);
  });

  it('rejects URL-encoded traversal attempts', () => {
    expect(() => canonicalizeRelativePath('%2e%2e/passwd')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('src/%2f/test')).toThrow(FileTreeValidationError);
  });

  it('rejects control characters and null bytes', () => {
    expect(() => canonicalizeRelativePath('file\0.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('file\n.txt')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('file\t.txt')).toThrow(FileTreeValidationError);
  });

  it('rejects system root and device traversal', () => {
    expect(() => canonicalizeRelativePath('dev/null')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('proc/version')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('sys/kernel')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('etc/hosts')).toThrow(FileTreeValidationError);
    expect(() => canonicalizeRelativePath('etc')).toThrow(FileTreeValidationError);
  });

  it('rejects total path length exceeding 1024 characters', () => {
    const longPath = `${'a/'.repeat(512)}file.txt`;
    expect(() => canonicalizeRelativePath(longPath)).toThrow(FileTreeValidationError);
  });
});

describe('validateRelativePath', () => {
  it('accepts strictly canonical paths', () => {
    expect(validateRelativePath('src/main/App.java')).toBe('src/main/App.java');
    expect(validateRelativePath('pom.xml')).toBe('pom.xml');
  });

  it('rejects paths with backslashes in strict mode', () => {
    expect(() => validateRelativePath('src\\main\\App.java')).toThrow(FileTreeValidationError);
  });

  it('rejects leading or trailing slashes', () => {
    expect(() => validateRelativePath('/src/App.java')).toThrow(FileTreeValidationError);
    expect(() => validateRelativePath('src/App.java/')).toThrow(FileTreeValidationError);
  });

  it('rejects double slashes or dot segments', () => {
    expect(() => validateRelativePath('src//App.java')).toThrow(FileTreeValidationError);
    expect(() => validateRelativePath('src/./App.java')).toThrow(FileTreeValidationError);
  });
});

describe('isPathSafe', () => {
  it('identifies safe vs unsafe paths correctly', () => {
    expect(isPathSafe('src/Main.java')).toBe(true);
    expect(isPathSafe('pom.xml')).toBe(true);
    expect(isPathSafe('../hack.txt')).toBe(false);
    expect(isPathSafe('/etc/passwd')).toBe(false);
    expect(isPathSafe('dev/null')).toBe(false);
    expect(isPathSafe('CON.java')).toBe(false);
  });
});

describe('Tree CRUD operations', () => {
  const initialPaths = [
    'README.md',
    'pom.xml',
    'src/main/java/App.java',
    'src/main/java/Util.java',
  ];

  describe('createFile', () => {
    it('adds a new file to the tree in sorted order', () => {
      const updated = createFile(initialPaths, 'src/main/java/Other.java');
      expect(updated).toEqual([
        'README.md',
        'pom.xml',
        'src/main/java/App.java',
        'src/main/java/Other.java',
        'src/main/java/Util.java',
      ]);
    });

    it('rejects creating an existing file', () => {
      expect(() => createFile(initialPaths, 'pom.xml')).toThrow('El archivo ya existe: pom.xml');
    });

    it('rejects creating a file where a directory exists', () => {
      expect(() => createFile(initialPaths, 'src/main')).toThrow(
        'Ya existe una carpeta en la ruta de destino: src/main',
      );
    });

    it('rejects creating a file when an ancestor is already a file', () => {
      expect(() => createFile(initialPaths, 'pom.xml/subfile.txt')).toThrow(
        'Existe un archivo intermedio que bloquea la ruta: pom.xml',
      );
    });

    it('rejects creating a file with an unsafe path', () => {
      expect(() => createFile(initialPaths, '../escape.java')).toThrow(FileTreeValidationError);
    });
  });

  describe('createFolder', () => {
    it('creates a new folder entry marker', () => {
      const updated = createFolder(initialPaths, 'src/test');
      expect(updated).toContain('src/test/.gitkeep');
    });

    it('rejects creating an existing folder', () => {
      expect(() => createFolder(initialPaths, 'src/main')).toThrow(
        'La carpeta ya existe: src/main',
      );
    });

    it('rejects creating a folder when a file exists at that path', () => {
      expect(() => createFolder(initialPaths, 'pom.xml')).toThrow(
        'Ya existe un archivo en la ruta de la carpeta: pom.xml',
      );
    });
  });

  describe('renamePath', () => {
    it('renames a single file', () => {
      const updated = renamePath(initialPaths, 'pom.xml', 'build.xml');
      expect(updated).toContain('build.xml');
      expect(updated).not.toContain('pom.xml');
    });

    it('renames a directory and all its nested files recursively', () => {
      const updated = renamePath(initialPaths, 'src/main', 'src/core');
      expect(updated).toEqual([
        'README.md',
        'pom.xml',
        'src/core/java/App.java',
        'src/core/java/Util.java',
      ]);
    });

    it('returns the same list if oldPath equals newPath', () => {
      const updated = renamePath(initialPaths, 'pom.xml', 'pom.xml');
      expect(updated).toEqual(initialPaths);
    });

    it('rejects renaming a non-existent path', () => {
      expect(() => renamePath(initialPaths, 'missing.txt', 'new.txt')).toThrow(
        'Ruta no encontrada: missing.txt',
      );
    });

    it('rejects renaming if target already exists', () => {
      expect(() => renamePath(initialPaths, 'pom.xml', 'README.md')).toThrow(
        'La ruta de destino ya existe: README.md',
      );
    });

    it('rejects renaming directory if target directory already exists', () => {
      const paths = ['src/main/A.java', 'src/core/B.java'];
      expect(() => renamePath(paths, 'src/main', 'src/core')).toThrow(
        'La carpeta de destino ya existe: src/core',
      );
    });
  });

  describe('deletePath', () => {
    it('deletes a single file', () => {
      const updated = deletePath(initialPaths, 'pom.xml');
      expect(updated).toEqual(['README.md', 'src/main/java/App.java', 'src/main/java/Util.java']);
    });

    it('deletes an entire directory and all nested files', () => {
      const updated = deletePath(initialPaths, 'src');
      expect(updated).toEqual(['README.md', 'pom.xml']);
    });

    it('rejects deleting a non-existent path', () => {
      expect(() => deletePath(initialPaths, 'nonexistent.txt')).toThrow(
        'Ruta no encontrada: nonexistent.txt',
      );
    });
  });

  describe('findTreeNode', () => {
    const tree = buildFileTree(initialPaths);

    it('finds existing leaf files', () => {
      const found = findTreeNode(tree, 'src/main/java/App.java');
      expect(found).toBeDefined();
      expect(found?.name).toBe('App.java');
      expect(found?.isFile).toBe(true);
    });

    it('finds existing directory nodes', () => {
      const found = findTreeNode(tree, 'src/main');
      expect(found).toBeDefined();
      expect(found?.name).toBe('main');
      expect(found?.isFile).toBe(false);
    });

    it('returns undefined for non-existent paths', () => {
      expect(findTreeNode(tree, 'src/unknown')).toBeUndefined();
    });
  });
});

describe('Contextual Menu', () => {
  it('returns New File and New Folder for tree root / empty space', () => {
    const target: ContextMenuTarget = {
      path: null,
      isFile: false,
      isDirectory: false,
      isRoot: true,
    };
    const items = getContextMenuItemsForTarget(target);
    expect(items.map((i) => i.id)).toEqual(['new-file', 'new-folder']);
    expect(items.map((i) => i.label)).toEqual([
      FILE_TREE_STRINGS.newFile,
      FILE_TREE_STRINGS.newFolder,
    ]);
  });

  it('returns New File, New Folder, Rename, Delete for directories', () => {
    const target: ContextMenuTarget = {
      path: 'src',
      isFile: false,
      isDirectory: true,
      isRoot: false,
    };
    const items = getContextMenuItemsForTarget(target);
    expect(items.map((i) => i.id)).toEqual(['new-file', 'new-folder', 'rename', 'delete']);
    expect(items.find((i) => i.id === 'delete')?.danger).toBe(true);
  });

  it('returns Rename and Delete for files', () => {
    const target: ContextMenuTarget = {
      path: 'src/Main.java',
      isFile: true,
      isDirectory: false,
      isRoot: false,
    };
    const items = getContextMenuItemsForTarget(target);
    expect(items.map((i) => i.id)).toEqual(['rename', 'delete']);
    expect(items.find((i) => i.id === 'delete')?.danger).toBe(true);
  });

  it('returns empty list in readOnly mode', () => {
    const target: ContextMenuTarget = {
      path: 'src/Main.java',
      isFile: true,
      isDirectory: false,
      isRoot: false,
    };
    const items = getContextMenuItemsForTarget(target, { readOnly: true });
    expect(items).toEqual([]);
  });

  it('openContextMenu returns null safely when document is not present', () => {
    const target: ContextMenuTarget = {
      path: null,
      isFile: false,
      isDirectory: false,
      isRoot: true,
    };
    const menu = openContextMenu({
      target,
      x: 100,
      y: 100,
      onAction: vi.fn(),
    });
    // In node environment without global document, gracefully returns null
    expect(menu).toBeNull();
  });
});

describe('Interactive File Tree Component in simulated DOM', () => {
  it('renders and manages tree state when DOM is provided', () => {
    // Minimal mock container for headless testing
    class MockElement {
      className = '';
      tagName = 'DIV';
      attributes = new Map<string, string>();
      children: MockElement[] = [];
      style: Record<string, string> = {};
      textContent = '';
      listeners = new Map<string, ((ev: unknown) => void)[]>();

      setAttribute(k: string, v: string) {
        this.attributes.set(k, v);
      }
      getAttribute(k: string) {
        return this.attributes.get(k);
      }
      addEventListener(event: string, handler: (ev: unknown) => void) {
        const list = this.listeners.get(event) ?? [];
        list.push(handler);
        this.listeners.set(event, list);
      }
      removeEventListener(event: string, handler: (ev: unknown) => void) {
        const list = this.listeners.get(event) ?? [];
        this.listeners.set(
          event,
          list.filter((h) => h !== handler),
        );
      }
      append(...items: (MockElement | string)[]) {
        for (const item of items) {
          if (typeof item === 'string') {
            this.textContent += item;
          } else {
            this.children.push(item);
          }
        }
      }
      replaceChildren(...items: (MockElement | string)[]) {
        this.children = [];
        this.textContent = '';
        this.append(...items);
      }
      remove() {
        this.children = [];
      }
    }

    // Set up global document shim for component verification
    const origDoc = globalThis.document;
    const fakeDoc = {
      createElement: (tag: string) => {
        const el = new MockElement();
        el.tagName = tag.toUpperCase();
        return el as unknown as HTMLElement;
      },
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      body: new MockElement() as unknown as HTMLElement,
    };

    // @ts-expect-error - simulating browser environment
    globalThis.document = fakeDoc;

    try {
      const container = new MockElement() as unknown as HTMLElement;
      const onSelect = vi.fn();
      const treeView = createFileTreeView(container, {
        paths: ['src/Main.java', 'README.md'],
        selectedPath: 'README.md',
        onSelectFile: onSelect,
      });

      expect(treeView.element).toBeDefined();
      expect(treeView.element.getAttribute('role')).toBe('tree');
      expect(treeView.element.getAttribute('aria-label')).toBe('Archivos del proyecto');

      // Update paths
      treeView.setPaths(['pom.xml']);
      treeView.setSelectedPath('pom.xml');

      // Destroy
      treeView.destroy();
    } finally {
      globalThis.document = origDoc;
    }
  });
});
