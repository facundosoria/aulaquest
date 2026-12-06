/** Un nodo del árbol de archivos del proyecto starter y del workbench. */
export interface TreeNode {
  /** El último tramo de la ruta. */
  readonly name: string;
  /** La ruta completa (de un archivo es la que viaja en el template). */
  readonly path: string;
  readonly isFile: boolean;
  readonly children: readonly TreeNode[];
}

interface MutableNode {
  name: string;
  path: string;
  isFile: boolean;
  children: MutableNode[];
}

// -------------------------------------------------------------------------------------------------
// Error and String Constants
// -------------------------------------------------------------------------------------------------

export type FileTreeValidationErrorCode =
  | 'EMPTY'
  | 'ABSOLUTE_PATH'
  | 'PATH_TRAVERSAL'
  | 'INVALID_CHARACTERS'
  | 'RESERVED_NAME'
  | 'SEGMENT_TOO_LONG'
  | 'PATH_TOO_LONG'
  | 'TRAILING_DOT_OR_SPACE'
  | 'SYMLINK_TRAVERSAL';

export class FileTreeValidationError extends Error {
  constructor(
    message: string,
    readonly code: FileTreeValidationErrorCode,
  ) {
    super(message);
    this.name = 'FileTreeValidationError';
  }
}

/** Spanish strings for the file tree and contextual actions (recorded for i18n report). */
export const FILE_TREE_STRINGS = {
  newFile: 'Nuevo archivo',
  newFolder: 'Nueva carpeta',
  rename: 'Renombrar',
  delete: 'Eliminar',
  inputPlaceholder: 'Nombre...',
  emptyTree: 'No hay archivos para mostrar.',
  invalidName: 'El nombre contiene caracteres no permitidos o no es válido.',
  invalidPath: 'La ruta no es válida o intenta salir del proyecto.',
  alreadyExists: 'Ya existe un archivo o carpeta con ese nombre.',
  pathNotFound: 'No se encontró la ruta especificada.',
} as const;

// -------------------------------------------------------------------------------------------------
// Strict Path & Name Validation
// -------------------------------------------------------------------------------------------------

const WINDOWS_RESERVED_NAMES = /^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\..*)?$/i;
const FORBIDDEN_FILE_NAME_CHARS = /[<>:"/\\|?*]/;
const MAX_PATH_LENGTH = 1024;
const MAX_NAME_LENGTH = 255;

/**
 * Validates a single segment name (file or directory name).
 * Rejects empty names, forbidden characters, reserved device names, and traversal tokens.
 */
export function validateFileName(name: string): string {
  if (typeof name !== 'string' || name.trim().length === 0) {
    throw new FileTreeValidationError('El nombre no puede estar vacío.', 'EMPTY');
  }
  if (name.length > MAX_NAME_LENGTH) {
    throw new FileTreeValidationError(
      `El nombre no puede superar ${MAX_NAME_LENGTH} caracteres.`,
      'SEGMENT_TOO_LONG',
    );
  }
  if (name === '.' || name === '..') {
    throw new FileTreeValidationError(
      'El nombre no puede ser un token de navegación (. o ..).',
      'PATH_TRAVERSAL',
    );
  }
  for (let i = 0; i < name.length; i += 1) {
    const code = name.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      throw new FileTreeValidationError(
        'El nombre contiene caracteres de control o bytes nulos.',
        'INVALID_CHARACTERS',
      );
    }
  }
  if (FORBIDDEN_FILE_NAME_CHARS.test(name)) {
    throw new FileTreeValidationError(
      'El nombre contiene caracteres no permitidos (<>:"/\\|?* o de control).',
      'INVALID_CHARACTERS',
    );
  }
  if (name.endsWith(' ') || name.endsWith('.')) {
    throw new FileTreeValidationError(
      'El nombre no puede terminar con un espacio ni con un punto.',
      'TRAILING_DOT_OR_SPACE',
    );
  }
  if (WINDOWS_RESERVED_NAMES.test(name)) {
    throw new FileTreeValidationError(
      `El nombre "${name}" está reservado por el sistema.`,
      'RESERVED_NAME',
    );
  }
  return name.trim();
}

/**
 * Canonicalizes a workspace-relative path:
 * - Replaces backslashes with forward slashes
 * - Strips leading/trailing slashes and whitespace
 * - Rejects absolute paths (/..., C:\..., \\..., ~...)
 * - Rejects parent traversal (..) and symlink/system device traversal (/dev, /proc, /sys, /etc)
 * - Rejects control characters and null bytes
 * - Enforces length and segment constraints
 */
export function canonicalizeRelativePath(rawPath: string): string {
  if (typeof rawPath !== 'string' || rawPath.trim().length === 0) {
    throw new FileTreeValidationError('La ruta no puede estar vacía.', 'EMPTY');
  }
  if (rawPath.length > MAX_PATH_LENGTH) {
    throw new FileTreeValidationError(
      `La ruta supera el límite de ${MAX_PATH_LENGTH} caracteres.`,
      'PATH_TOO_LONG',
    );
  }

  // Reject control characters and null bytes
  for (let i = 0; i < rawPath.length; i += 1) {
    const code = rawPath.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      throw new FileTreeValidationError(
        'La ruta contiene caracteres de control o bytes nulos.',
        'INVALID_CHARACTERS',
      );
    }
  }

  const trimmed = rawPath.trim();

  // Reject absolute paths and system prefixes
  if (
    trimmed.startsWith('/') ||
    trimmed.startsWith('\\') ||
    trimmed.startsWith('//') ||
    trimmed.startsWith('\\\\') ||
    /^[a-zA-Z]:/.test(trimmed) ||
    trimmed.startsWith('~')
  ) {
    throw new FileTreeValidationError(
      'La ruta debe ser relativa al proyecto y no absoluta.',
      'ABSOLUTE_PATH',
    );
  }

  // Reject URL-encoded traversal attempts
  if (/%2e%2e/i.test(trimmed) || /%2f/i.test(trimmed) || /%5c/i.test(trimmed)) {
    throw new FileTreeValidationError(
      'La ruta contiene secuencias de escape no permitidas.',
      'PATH_TRAVERSAL',
    );
  }

  const normalized = trimmed.replaceAll('\\', '/');

  // Reject system root traversal and device targets
  const lower = normalized.toLowerCase();
  if (
    lower.startsWith('dev/') ||
    lower.startsWith('proc/') ||
    lower.startsWith('sys/') ||
    lower.startsWith('etc/') ||
    lower === 'dev' ||
    lower === 'proc' ||
    lower === 'sys' ||
    lower === 'etc'
  ) {
    throw new FileTreeValidationError(
      'Se prohíbe el acceso a rutas del sistema o dispositivos.',
      'SYMLINK_TRAVERSAL',
    );
  }

  const rawSegments = normalized.split('/');
  const cleanSegments: string[] = [];

  for (const seg of rawSegments) {
    if (seg === '' || seg === '.') {
      continue;
    }
    if (seg === '..' || seg.includes('..')) {
      throw new FileTreeValidationError(
        'La ruta no puede contener segmentos de navegación superior (..).',
        'PATH_TRAVERSAL',
      );
    }
    const validName = validateFileName(seg);
    cleanSegments.push(validName);
  }

  if (cleanSegments.length === 0) {
    throw new FileTreeValidationError('La ruta no contiene ningún segmento válido.', 'EMPTY');
  }

  const canonical = cleanSegments.join('/');
  if (canonical.length > MAX_PATH_LENGTH) {
    throw new FileTreeValidationError(
      `La ruta canónica supera ${MAX_PATH_LENGTH} caracteres.`,
      'PATH_TOO_LONG',
    );
  }

  return canonical;
}

/**
 * Validates that an input path is strictly in canonical relative form.
 * Does not silently alter or strip backslashes, leading/trailing slashes, or redundant dots.
 */
export function validateRelativePath(path: string): string {
  if (typeof path !== 'string' || path.length === 0) {
    throw new FileTreeValidationError('La ruta no puede estar vacía.', 'EMPTY');
  }
  if (path.includes('\\')) {
    throw new FileTreeValidationError(
      'La ruta canónica solo permite barras diagonales (/), sin barras invertidas.',
      'INVALID_CHARACTERS',
    );
  }
  if (path.startsWith('/') || path.endsWith('/')) {
    throw new FileTreeValidationError(
      'La ruta canónica no debe iniciar ni terminar con barra diagonal.',
      'ABSOLUTE_PATH',
    );
  }
  if (path.includes('//')) {
    throw new FileTreeValidationError(
      'La ruta no puede contener barras diagonales consecutivas.',
      'EMPTY',
    );
  }
  const segments = path.split('/');
  for (const seg of segments) {
    if (seg === '.') {
      throw new FileTreeValidationError(
        'La ruta canónica no debe contener segmentos redundantes (".").',
        'PATH_TRAVERSAL',
      );
    }
  }
  const canonical = canonicalizeRelativePath(path);
  if (canonical !== path) {
    throw new FileTreeValidationError(
      'La ruta no se encuentra en su forma canónica estricta.',
      'PATH_TRAVERSAL',
    );
  }
  return path;
}

/** Returns true if a path is safe and conforms to canonical relative constraints. */
export function isPathSafe(path: string): boolean {
  try {
    canonicalizeRelativePath(path);
    return true;
  } catch {
    return false;
  }
}

// -------------------------------------------------------------------------------------------------
// Pure Tree & Paths CRUD Operations
// -------------------------------------------------------------------------------------------------

/** Carpetas primero y después archivos, cada grupo por nombre. */
function sortNodes(nodes: MutableNode[]): MutableNode[] {
  nodes.sort((a, b) =>
    a.isFile === b.isFile ? (a.name < b.name ? -1 : a.name > b.name ? 1 : 0) : a.isFile ? 1 : -1,
  );
  for (const node of nodes) {
    sortNodes(node.children);
  }
  return nodes;
}

/** Helper to sort a list of canonical paths deterministically. */
function sortPaths(paths: readonly string[]): string[] {
  return [...new Set(paths)].sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
}

/**
 * Arma el árbol de carpetas y archivos a partir de las rutas del proyecto (con `/`). Pura: el
 * renderer solo la dibuja. Una ruta repetida cuenta una sola vez.
 */
export function buildFileTree(paths: readonly string[]): readonly TreeNode[] {
  const roots: MutableNode[] = [];
  for (const path of paths) {
    const segments = path.split('/').filter((segment) => segment !== '');
    let level = roots;
    segments.forEach((name, index) => {
      const isFile = index === segments.length - 1;
      const nodePath = segments.slice(0, index + 1).join('/');
      let node = level.find((candidate) => candidate.name === name && candidate.isFile === isFile);
      if (node === undefined) {
        node = { name, path: nodePath, isFile, children: [] };
        level.push(node);
      }
      level = node.children;
    });
  }
  return sortNodes(roots);
}

/** Finds a TreeNode by its full path within a tree hierarchy. */
export function findTreeNode(nodes: readonly TreeNode[], targetPath: string): TreeNode | undefined {
  for (const node of nodes) {
    if (node.path === targetPath) return node;
    if (!node.isFile && node.children.length > 0) {
      const found = findTreeNode(node.children, targetPath);
      if (found !== undefined) return found;
    }
  }
  return undefined;
}

/** Adds a new file to a paths list after strict canonical validation. */
export function createFile(paths: readonly string[], newPath: string): string[] {
  const canonical = canonicalizeRelativePath(newPath);

  if (paths.includes(canonical)) {
    throw new Error(`El archivo ya existe: ${canonical}`);
  }
  if (paths.some((p) => p.startsWith(`${canonical}/`))) {
    throw new Error(`Ya existe una carpeta en la ruta de destino: ${canonical}`);
  }

  // Verify that intermediate segments are not existing files
  const segments = canonical.split('/');
  for (let i = 1; i < segments.length; i += 1) {
    const ancestor = segments.slice(0, i).join('/');
    if (paths.includes(ancestor)) {
      throw new Error(`Existe un archivo intermedio que bloquea la ruta: ${ancestor}`);
    }
  }

  return sortPaths([...paths, canonical]);
}

/** Adds a new folder marker to the paths list after strict canonical validation. */
export function createFolder(paths: readonly string[], folderPath: string): string[] {
  const canonical = canonicalizeRelativePath(folderPath);

  if (paths.includes(canonical)) {
    throw new Error(`Ya existe un archivo en la ruta de la carpeta: ${canonical}`);
  }
  if (paths.some((p) => p === canonical || p.startsWith(`${canonical}/`))) {
    throw new Error(`La carpeta ya existe: ${canonical}`);
  }

  // We can track the folder or an empty folder placeholder
  return sortPaths([...paths, `${canonical}/.gitkeep`]);
}

/**
 * Renames a file or directory in the paths list.
 * For directories, updates all descendant paths matching oldPath/.
 */
export function renamePath(paths: readonly string[], oldPath: string, newPath: string): string[] {
  const canonicalOld = canonicalizeRelativePath(oldPath);
  const canonicalNew = canonicalizeRelativePath(newPath);

  if (canonicalOld === canonicalNew) {
    return sortPaths(paths);
  }

  const isFile = paths.includes(canonicalOld);
  const isDir = paths.some((p) => p.startsWith(`${canonicalOld}/`));

  if (!isFile && !isDir) {
    throw new Error(`Ruta no encontrada: ${canonicalOld}`);
  }

  if (isFile) {
    if (paths.includes(canonicalNew)) {
      throw new Error(`La ruta de destino ya existe: ${canonicalNew}`);
    }
    if (paths.some((p) => p.startsWith(`${canonicalNew}/`))) {
      throw new Error(`Existe una carpeta en la ruta de destino: ${canonicalNew}`);
    }
    return sortPaths(paths.map((p) => (p === canonicalOld ? canonicalNew : p)));
  }

  // Renaming a directory
  if (paths.includes(canonicalNew)) {
    throw new Error(`Existe un archivo en la ruta de la carpeta de destino: ${canonicalNew}`);
  }
  if (paths.some((p) => p.startsWith(`${canonicalNew}/`))) {
    throw new Error(`La carpeta de destino ya existe: ${canonicalNew}`);
  }

  return sortPaths(
    paths.map((p) => {
      if (p === canonicalOld) return canonicalNew;
      if (p.startsWith(`${canonicalOld}/`)) {
        return `${canonicalNew}${p.slice(canonicalOld.length)}`;
      }
      return p;
    }),
  );
}

/**
 * Deletes a file or directory (and all its children) from the paths list.
 */
export function deletePath(paths: readonly string[], targetPath: string): string[] {
  const canonical = canonicalizeRelativePath(targetPath);
  const isFile = paths.includes(canonical);
  const isDir = paths.some((p) => p.startsWith(`${canonical}/`));

  if (!isFile && !isDir) {
    throw new Error(`Ruta no encontrada: ${canonical}`);
  }

  return sortPaths(paths.filter((p) => p !== canonical && !p.startsWith(`${canonical}/`)));
}

// -------------------------------------------------------------------------------------------------
// Contextual Menu Model & Rendering
// -------------------------------------------------------------------------------------------------

export type ContextMenuActionId = 'new-file' | 'new-folder' | 'rename' | 'delete';

export interface ContextMenuItem {
  readonly id: ContextMenuActionId;
  readonly label: string;
  readonly shortcut?: string;
  readonly danger?: boolean;
  readonly disabled?: boolean;
}

export interface ContextMenuTarget {
  readonly path: string | null;
  readonly isFile: boolean;
  readonly isDirectory: boolean;
  readonly isRoot: boolean;
}

/** Returns the available context menu items for a given file tree target. */
export function getContextMenuItemsForTarget(
  target: ContextMenuTarget,
  options?: { readOnly?: boolean | undefined },
): readonly ContextMenuItem[] {
  if (options?.readOnly) return [];

  if (target.isRoot) {
    return [
      { id: 'new-file', label: FILE_TREE_STRINGS.newFile },
      { id: 'new-folder', label: FILE_TREE_STRINGS.newFolder },
    ];
  }

  if (target.isDirectory) {
    return [
      { id: 'new-file', label: FILE_TREE_STRINGS.newFile },
      { id: 'new-folder', label: FILE_TREE_STRINGS.newFolder },
      { id: 'rename', label: FILE_TREE_STRINGS.rename, shortcut: 'F2' },
      { id: 'delete', label: FILE_TREE_STRINGS.delete, shortcut: 'Supr', danger: true },
    ];
  }

  return [
    { id: 'rename', label: FILE_TREE_STRINGS.rename, shortcut: 'F2' },
    { id: 'delete', label: FILE_TREE_STRINGS.delete, shortcut: 'Supr', danger: true },
  ];
}

export interface ContextMenuOptions {
  readonly target: ContextMenuTarget;
  readonly x: number;
  readonly y: number;
  readonly onAction: (
    actionId: ContextMenuActionId,
    target: ContextMenuTarget,
  ) => void | Promise<void>;
  readonly onClose?: () => void;
  readonly readOnly?: boolean;
}

export interface ContextMenuInstance {
  readonly element: HTMLElement;
  readonly items: readonly ContextMenuItem[];
  close: () => void;
  destroy: () => void;
}

/**
 * Creates and mounts an accessible contextual menu at (x, y) coordinates.
 */
export function openContextMenu(options: ContextMenuOptions): ContextMenuInstance | null {
  if (typeof document === 'undefined') return null;

  const items = getContextMenuItemsForTarget(
    options.target,
    options.readOnly !== undefined ? { readOnly: options.readOnly } : undefined,
  );
  if (items.length === 0) return null;

  const menu = document.createElement('div');
  menu.className = 'file-tree__context-menu';
  menu.setAttribute('role', 'menu');
  menu.setAttribute('aria-label', 'Acciones de archivo');
  menu.tabIndex = -1;

  // Inline styling using UI kit design tokens
  menu.style.position = 'fixed';
  menu.style.left = `${Math.max(8, options.x)}px`;
  menu.style.top = `${Math.max(8, options.y)}px`;
  menu.style.zIndex = '1000';
  menu.style.minWidth = '160px';
  menu.style.background = 'var(--surface, #1e1e1e)';
  menu.style.color = 'var(--text, #d4d4d4)';
  menu.style.border = '1px solid var(--border, #3c3c3c)';
  menu.style.borderRadius = '6px';
  menu.style.padding = '4px 0';
  menu.style.boxShadow = '0 4px 12px rgba(0, 0, 0, 0.25)';

  let closed = false;
  const itemButtons: HTMLButtonElement[] = [];

  const close = (): void => {
    if (closed) return;
    closed = true;
    document.removeEventListener('pointerdown', onDocPointerDown, true);
    document.removeEventListener('keydown', onDocKeyDown, true);
    menu.remove();
    options.onClose?.();
  };

  const onDocPointerDown = (ev: PointerEvent): void => {
    if (!menu.contains(ev.target as Node)) {
      close();
    }
  };

  const onDocKeyDown = (ev: KeyboardEvent): void => {
    if (ev.key === 'Escape') {
      ev.preventDefault();
      close();
    } else if (ev.key === 'ArrowDown') {
      ev.preventDefault();
      const idx = itemButtons.findIndex((b) => b === document.activeElement);
      const next = (idx + 1) % itemButtons.length;
      itemButtons[next]?.focus();
    } else if (ev.key === 'ArrowUp') {
      ev.preventDefault();
      const idx = itemButtons.findIndex((b) => b === document.activeElement);
      const prev = (idx - 1 + itemButtons.length) % itemButtons.length;
      itemButtons[prev]?.focus();
    }
  };

  for (const item of items) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = `file-tree__context-item${item.danger ? ' file-tree__context-item--danger' : ''}`;
    btn.setAttribute('role', 'menuitem');
    btn.style.display = 'flex';
    btn.style.justifyContent = 'space-between';
    btn.style.alignItems = 'center';
    btn.style.width = '100%';
    btn.style.padding = '6px 12px';
    btn.style.border = '0';
    btn.style.background = 'transparent';
    btn.style.color = item.danger ? 'var(--danger, #f44336)' : 'inherit';
    btn.style.font = 'inherit';
    btn.style.fontSize = '12px';
    btn.style.cursor = 'pointer';
    btn.style.textAlign = 'left';

    const labelSpan = document.createElement('span');
    labelSpan.textContent = item.label;
    btn.append(labelSpan);

    if (item.shortcut) {
      const scSpan = document.createElement('span');
      scSpan.style.opacity = '0.6';
      scSpan.style.fontSize = '11px';
      scSpan.style.marginLeft = '12px';
      scSpan.textContent = item.shortcut;
      btn.append(scSpan);
    }

    btn.addEventListener('click', () => {
      close();
      void options.onAction(item.id, options.target);
    });

    itemButtons.push(btn);
    menu.append(btn);
  }

  document.body.append(menu);
  document.addEventListener('pointerdown', onDocPointerDown, true);
  document.addEventListener('keydown', onDocKeyDown, true);

  // Focus first item
  setTimeout(() => {
    itemButtons[0]?.focus();
  }, 0);

  return {
    element: menu,
    items,
    close,
    destroy: close,
  };
}

// -------------------------------------------------------------------------------------------------
// File Tree Interactive Component View
// -------------------------------------------------------------------------------------------------

export interface FileTreeViewOptions {
  paths: readonly string[];
  selectedPath?: string;
  readOnly?: boolean;
  onSelectFile?: (path: string) => void;
  onCreateFile?: (newPath: string) => Promise<void> | void;
  onCreateFolder?: (newPath: string) => Promise<void> | void;
  onRename?: (oldPath: string, newPath: string) => Promise<void> | void;
  onDelete?: (path: string) => Promise<void> | void;
  onError?: (error: Error) => void;
}

export interface FileTreeViewInstance {
  readonly element: HTMLElement;
  setPaths(paths: readonly string[]): void;
  setSelectedPath(path: string | undefined): void;
  destroy(): void;
}

/**
 * Creates and mounts a fully accessible, interactive file tree component
 * with keyboard navigation, expansion toggles, and contextual menu.
 */
export function createFileTreeView(
  container: HTMLElement,
  options: FileTreeViewOptions,
): FileTreeViewInstance {
  let currentPaths = [...options.paths];
  let selected = options.selectedPath;
  const expandedDirs = new Set<string>();

  // Expand parent directories of selected path initially
  if (selected) {
    const parts = selected.split('/');
    for (let i = 1; i < parts.length; i += 1) {
      expandedDirs.add(parts.slice(0, i).join('/'));
    }
  }

  const rootNav = document.createElement('nav');
  rootNav.className = 'file-tree';
  rootNav.setAttribute('role', 'tree');
  rootNav.setAttribute('aria-label', 'Archivos del proyecto');

  // Handle right-click on the background of the tree
  rootNav.addEventListener('contextmenu', (ev) => {
    if (options.readOnly) return;
    const targetEl = ev.target as HTMLElement;
    if (targetEl === rootNav || targetEl.tagName === 'UL') {
      ev.preventDefault();
      openContextMenu({
        target: { path: null, isFile: false, isDirectory: false, isRoot: true },
        x: ev.clientX,
        y: ev.clientY,
        onAction: (id) => {
          handlePromptAction(id, '');
        },
      });
    }
  });

  function handlePromptAction(actionId: ContextMenuActionId, basePath: string): void {
    if (options.readOnly) return;
    if (actionId === 'new-file' || actionId === 'new-folder') {
      const promptName = prompt(
        actionId === 'new-file' ? 'Nombre del nuevo archivo:' : 'Nombre de la nueva carpeta:',
      );
      if (promptName === null) return;
      try {
        const validatedName = validateFileName(promptName);
        const fullPath = basePath ? `${basePath}/${validatedName}` : validatedName;
        if (actionId === 'new-file') {
          void options.onCreateFile?.(fullPath);
        } else {
          void options.onCreateFolder?.(fullPath);
        }
      } catch (err) {
        options.onError?.(err instanceof Error ? err : new Error(String(err)));
      }
    } else if (actionId === 'rename') {
      const parts = basePath.split('/');
      const currentName = parts[parts.length - 1] ?? '';
      const newName = prompt('Nuevo nombre:', currentName);
      if (newName === null || newName === currentName) return;
      try {
        const validatedName = validateFileName(newName);
        const parent = parts.slice(0, -1).join('/');
        const newPath = parent ? `${parent}/${validatedName}` : validatedName;
        void options.onRename?.(basePath, newPath);
      } catch (err) {
        options.onError?.(err instanceof Error ? err : new Error(String(err)));
      }
    } else {
      if (confirm(`¿Seguro que querés eliminar "${basePath}"?`)) {
        void options.onDelete?.(basePath);
      }
    }
  }

  function renderTreeList(nodes: readonly TreeNode[]): HTMLUListElement {
    const list = document.createElement('ul');
    list.setAttribute('role', 'group');

    for (const node of nodes) {
      const item = document.createElement('li');
      item.setAttribute('role', 'treeitem');

      if (node.isFile) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'file-tree__file';
        button.textContent = node.name;
        button.setAttribute('aria-current', String(node.path === selected));
        button.setAttribute('aria-selected', String(node.path === selected));

        button.addEventListener('click', () => {
          selected = node.path;
          options.onSelectFile?.(node.path);
          render();
        });

        button.addEventListener('contextmenu', (ev) => {
          if (options.readOnly) return;
          ev.preventDefault();
          ev.stopPropagation();
          openContextMenu({
            target: { path: node.path, isFile: true, isDirectory: false, isRoot: false },
            x: ev.clientX,
            y: ev.clientY,
            onAction: (id) => {
              handlePromptAction(id, node.path);
            },
          });
        });

        button.addEventListener('keydown', (ev) => {
          if (options.readOnly) return;
          if (ev.key === 'F2') {
            ev.preventDefault();
            handlePromptAction('rename', node.path);
          } else if (ev.key === 'Delete') {
            ev.preventDefault();
            handlePromptAction('delete', node.path);
          }
        });

        item.append(button);
      } else {
        const isExpanded = expandedDirs.has(node.path);
        item.setAttribute('aria-expanded', String(isExpanded));

        const dirHeader = document.createElement('div');
        dirHeader.className = 'file-tree__dir-header';
        dirHeader.style.display = 'flex';
        dirHeader.style.alignItems = 'center';
        dirHeader.style.cursor = 'pointer';

        const toggleBtn = document.createElement('button');
        toggleBtn.type = 'button';
        toggleBtn.className = 'file-tree__dir';
        toggleBtn.textContent = `${isExpanded ? '▾' : '▸'} ${node.name}/`;
        toggleBtn.style.border = '0';
        toggleBtn.style.background = 'transparent';
        toggleBtn.style.font = 'inherit';
        toggleBtn.style.cursor = 'pointer';

        toggleBtn.addEventListener('click', () => {
          if (expandedDirs.has(node.path)) {
            expandedDirs.delete(node.path);
          } else {
            expandedDirs.add(node.path);
          }
          render();
        });

        toggleBtn.addEventListener('contextmenu', (ev) => {
          if (options.readOnly) return;
          ev.preventDefault();
          ev.stopPropagation();
          openContextMenu({
            target: { path: node.path, isFile: false, isDirectory: true, isRoot: false },
            x: ev.clientX,
            y: ev.clientY,
            onAction: (id) => {
              handlePromptAction(id, node.path);
            },
          });
        });

        toggleBtn.addEventListener('keydown', (ev) => {
          if (options.readOnly) return;
          if (ev.key === 'F2') {
            ev.preventDefault();
            handlePromptAction('rename', node.path);
          } else if (ev.key === 'Delete') {
            ev.preventDefault();
            handlePromptAction('delete', node.path);
          }
        });

        dirHeader.append(toggleBtn);
        item.append(dirHeader);

        if (isExpanded && node.children.length > 0) {
          item.append(renderTreeList(node.children));
        }
      }

      list.append(item);
    }

    return list;
  }

  function render(): void {
    rootNav.replaceChildren();
    if (currentPaths.length === 0) {
      const emptyMsg = document.createElement('p');
      emptyMsg.className = 'file-tree__empty';
      emptyMsg.textContent = FILE_TREE_STRINGS.emptyTree;
      emptyMsg.style.padding = '8px';
      emptyMsg.style.color = 'var(--muted, #888)';
      rootNav.append(emptyMsg);
      return;
    }
    const tree = buildFileTree(currentPaths);
    rootNav.append(renderTreeList(tree));
  }

  container.append(rootNav);
  render();

  return {
    element: rootNav,
    setPaths(newPaths: readonly string[]): void {
      currentPaths = [...newPaths];
      render();
    },
    setSelectedPath(newSelected: string | undefined): void {
      selected = newSelected;
      if (selected) {
        const parts = selected.split('/');
        for (let i = 1; i < parts.length; i += 1) {
          expandedDirs.add(parts.slice(0, i).join('/'));
        }
      }
      render();
    },
    destroy(): void {
      rootNav.remove();
    },
  };
}
