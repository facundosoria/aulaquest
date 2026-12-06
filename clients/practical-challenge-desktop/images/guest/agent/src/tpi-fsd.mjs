// tpi-fsd: long-running filesystem daemon for student workspace operations.
// Operates unprivileged (as student uid 1000) under Landlock isolation.
// Serves NDJSON over stdin/stdout.
import * as fs from 'node:fs';
import * as fsp from 'node:fs/promises';
import * as path from 'node:path';
import * as readline from 'node:readline';
import git from 'isomorphic-git';

export const DEFAULT_WORKSPACE = '/workspace';
export const MAX_RAW_PAYLOAD_BYTES = 360 * 1024;
export const MAX_RESPONSE_BYTES = 512 * 1024;
export const MAX_ENTRIES = 2000;
export const CAT_MAX_BYTES = 256 * 1024;
const HIDDEN = new Set(['.git', 'lost+found']);
const PROVISION_MARKER = '.tpi-provisioned';
// Maven writes its build output here; git never tracks it, so building or testing
// does not show up as an uncommitted change and is never committed.
const BUILD_OUTPUT_DIR = 'target';
const MAX_LISTED_FILES = 5000;

/** Whether git considers this workspace path: everything but the provisioning marker and the build output. */
function isVersionedPath(filepath) {
  return (
    filepath !== PROVISION_MARKER &&
    filepath !== BUILD_OUTPUT_DIR &&
    !filepath.startsWith(`${BUILD_OUTPUT_DIR}/`)
  );
}

/**
 * Escapes control characters, ESC, and bidi characters (U+202A-202E, U+2066-2069)
 * as \xNN or \u{...}.
 */
export function escapeFileName(name) {
  let out = '';
  for (const ch of name) {
    const code = ch.codePointAt(0);
    // Control characters C0 (0x00-0x1F), DEL (0x7F)
    if (code <= 0x1f || code === 0x7f) {
      out += `\\x${code.toString(16).padStart(2, '0')}`;
    }
    // ESC (0x1B) is already covered in C0 (code <= 0x1f), but explicit
    else if (code >= 0x80 && code <= 0x9f) {
      // C1 control characters
      out += `\\x${code.toString(16).padStart(2, '0')}`;
    }
    // Bidi characters (U+202A–U+202E, U+2066–U+2069)
    else if ((code >= 0x202a && code <= 0x202e) || (code >= 0x2066 && code <= 0x2069)) {
      out += `\\u{${code.toString(16).toUpperCase()}}`;
    } else {
      out += ch;
    }
  }
  return out;
}

/** Resolves and verifies that a relative path stays within root without escaping or hidden dirs. */
export function resolveWorkspacePath(root, relative) {
  if (typeof relative !== 'string' || relative.includes('\0')) throw new Error('invalid-path');
  const trimmed = relative.trim() === '' ? '.' : relative;
  if (path.isAbsolute(trimmed)) throw new Error('invalid-path');
  const full = path.resolve(root, trimmed);
  if (full !== root && !full.startsWith(`${root}${path.sep}`)) throw new Error('invalid-path');
  const segments = path.relative(root, full).split(path.sep);
  if (segments.some((segment) => HIDDEN.has(segment))) throw new Error('invalid-path');
  return full;
}

/** Checks that none of the existing components in fullPath is a symbolic link. */
export async function assertNoSymlinkInPath(root, fullPath) {
  let probe = fullPath;
  const components = [];
  while (probe !== root && probe !== path.dirname(probe)) {
    components.push(probe);
    probe = path.dirname(probe);
  }
  // Check from ancestor down to leaf
  components.reverse();
  for (const component of components) {
    try {
      const st = await fsp.lstat(component);
      if (st.isSymbolicLink()) {
        throw new Error('invalid-path');
      }
    } catch (err) {
      if (err instanceof Error && err.message === 'invalid-path') throw err;
      if (err && typeof err === 'object' && 'code' in err && err.code === 'ENOENT') {
        // Ancestor or leaf does not exist yet; safe to proceed
        break;
      }
      throw err;
    }
  }
}

/** Flushes a file descriptor or directory path to disk. */
export async function fsyncTarget(target) {
  let fd;
  try {
    fd = await fsp.open(target, fs.constants.O_RDONLY);
    await fd.sync();
  } catch {
    // If opening or syncing fails (e.g. not supported or permission), ignore
  } finally {
    if (fd !== undefined) await fd.close().catch(() => undefined);
  }
}

/** Lists workspace files as relative POSIX paths, hidden directories excluded. */
export async function listFiles(root) {
  const out = [];
  const walk = async (dir) => {
    const entries = await fsp.readdir(dir, { withFileTypes: true });
    entries.sort((a, b) => a.name.localeCompare(b.name));
    for (const entry of entries) {
      if (out.length >= MAX_LISTED_FILES) return;
      if (HIDDEN.has(entry.name) || entry.name === PROVISION_MARKER) continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) await walk(full);
      else if (entry.isFile()) out.push(path.relative(root, full).split(path.sep).join('/'));
    }
  };
  await walk(root);
  return out;
}

/** Operations registry easy to extend for T7 and T0.4b */
async function configuredGitIdentity(root, fallback) {
  const name = await git.getConfig({ fs: safeGitFs, dir: root, path: 'user.name' });
  const email = await git.getConfig({ fs: safeGitFs, dir: root, path: 'user.email' });
  return name && email ? { name, email } : fallback;
}

export const OPERATIONS = {
  async list({ root }) {
    const paths = await listFiles(root);
    return {
      path: '.',
      paths,
      entries: paths.map((p) => ({ path: p, type: 'file' })),
    };
  },

  async read({ root, req }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    await assertNoSymlinkInPath(root, full);
    let fd;
    try {
      fd = await fsp.open(full, fs.constants.O_RDONLY | fs.constants.O_NOFOLLOW);
      const st = await fd.stat();
      if (st.isDirectory()) throw new Error('EISDIR');
      const bytes = await fd.readFile();
      const truncated = bytes.length > MAX_RAW_PAYLOAD_BYTES;
      return {
        path: req.path,
        text: bytes.subarray(0, MAX_RAW_PAYLOAD_BYTES).toString('utf8'),
        sizeBytes: bytes.length,
        truncated,
      };
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        'code' in err &&
        (err.code === 'ELOOP' || err.code === 'SYMLOOP')
      ) {
        throw new Error('invalid-path', { cause: err });
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }
  },

  async write({ root, req }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    const parent = path.dirname(full);
    await assertNoSymlinkInPath(root, parent);

    const text =
      typeof req.text === 'string'
        ? req.text
        : typeof req.content === 'string'
          ? req.content
          : Buffer.from(
              typeof req.contentBase64 === 'string' ? req.contentBase64 : '',
              'base64',
            ).toString('utf8');

    await fsp.mkdir(parent, { recursive: true });
    await assertNoSymlinkInPath(root, parent);

    let fd;
    try {
      const flags =
        fs.constants.O_WRONLY |
        fs.constants.O_CREAT |
        fs.constants.O_TRUNC |
        fs.constants.O_NOFOLLOW;
      fd = await fsp.open(full, flags, 0o666);
      await fd.writeFile(text);
      await fd.sync();
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        'code' in err &&
        (err.code === 'ELOOP' || err.code === 'SYMLOOP')
      ) {
        throw new Error('invalid-path', { cause: err });
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }

    await fsyncTarget(parent);
    return {
      path: req.path,
      bytesWritten: Buffer.byteLength(text),
    };
  },

  async rename({ root, req }) {
    const from = resolveWorkspacePath(root, req.oldPath);
    const to = resolveWorkspacePath(root, req.newPath);
    await assertNoSymlinkInPath(root, from);
    await assertNoSymlinkInPath(root, to);

    // Ensure source is not a symlink
    const fromStat = await fsp.lstat(from);
    if (fromStat.isSymbolicLink()) throw new Error('invalid-path');

    const toParent = path.dirname(to);
    await fsp.mkdir(toParent, { recursive: true });
    await assertNoSymlinkInPath(root, toParent);

    await fsp.rename(from, to);
    await fsyncTarget(path.dirname(from));
    await fsyncTarget(toParent);
    return {};
  },

  async delete({ root, req }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    if (full === root) throw new Error('invalid-path');
    await assertNoSymlinkInPath(root, full);

    const st = await fsp.lstat(full);
    if (st.isSymbolicLink()) {
      await fsp.unlink(full);
    } else if (st.isDirectory()) {
      if (req.recursive !== true) {
        await fsp.rmdir(full);
      } else {
        // Recursive delete without following symlinks
        await fsp.rm(full, { recursive: true, force: false });
      }
    } else {
      await fsp.unlink(full);
    }

    await fsyncTarget(path.dirname(full));
    return { path: req.path };
  },

  async stat({ root, req }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    await assertNoSymlinkInPath(root, full);
    let fd;
    try {
      fd = await fsp.open(full, fs.constants.O_RDONLY | fs.constants.O_NOFOLLOW);
      const st = await fd.stat();
      return {
        path: req.path,
        exists: true,
        entry: {
          type: st.isDirectory() ? 'directory' : 'file',
          sizeBytes: st.size,
        },
      };
    } catch (err) {
      if (err && typeof err === 'object' && 'code' in err) {
        if (err.code === 'ENOENT') {
          return { path: req.path, exists: false };
        }
        if (err.code === 'ELOOP' || err.code === 'SYMLOOP') {
          throw new Error('invalid-path', { cause: err });
        }
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }
  },

  async ls({ root, req = {} }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    await assertNoSymlinkInPath(root, full);

    let fd;
    try {
      fd = await fsp.open(full, fs.constants.O_RDONLY | fs.constants.O_NOFOLLOW);
      const st = await fd.stat();
      if (!st.isDirectory()) {
        throw new Error('ENOTDIR');
      }
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        'code' in err &&
        (err.code === 'ELOOP' || err.code === 'SYMLOOP')
      ) {
        throw new Error('invalid-path', { cause: err });
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }

    const dirents = await fsp.readdir(full, { withFileTypes: true });
    dirents.sort((a, b) => a.name.localeCompare(b.name));

    const entries = [];
    for (const d of dirents) {
      if (entries.length >= MAX_ENTRIES) break;
      if (HIDDEN.has(d.name) || d.name === PROVISION_MARKER) continue;
      entries.push({
        name: escapeFileName(d.name),
        type: d.isDirectory() ? 'directory' : 'file',
      });
    }

    return {
      path: req.path ?? '.',
      entries,
    };
  },

  async tree({ root, req = {} }) {
    const full = resolveWorkspacePath(root, req.path ?? '.');
    await assertNoSymlinkInPath(root, full);

    let fd;
    try {
      fd = await fsp.open(full, fs.constants.O_RDONLY | fs.constants.O_NOFOLLOW);
      const st = await fd.stat();
      if (!st.isDirectory()) {
        throw new Error('ENOTDIR');
      }
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        'code' in err &&
        (err.code === 'ELOOP' || err.code === 'SYMLOOP')
      ) {
        throw new Error('invalid-path', { cause: err });
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }

    const maxDepth =
      typeof req.depth === 'number' && req.depth >= 1 && req.depth <= 5 ? req.depth : 3;
    const nodes = [];

    const walk = async (currentDir, currentRel, currentDepth) => {
      if (currentDepth > maxDepth || nodes.length >= MAX_ENTRIES) return;
      const dirents = await fsp.readdir(currentDir, { withFileTypes: true });
      dirents.sort((a, b) => a.name.localeCompare(b.name));

      for (const d of dirents) {
        if (nodes.length >= MAX_ENTRIES) return;
        if (HIDDEN.has(d.name) || d.name === PROVISION_MARKER) continue;

        const childFull = path.join(currentDir, d.name);
        // Ensure no symlink in path to prevent symlink following in tree
        try {
          const st = await fsp.lstat(childFull);
          if (st.isSymbolicLink()) continue; // Do not follow or list symlinks
        } catch {
          continue;
        }

        const childRel = currentRel ? `${currentRel}/${d.name}` : d.name;
        const escapedName = escapeFileName(d.name);
        const escapedPath = childRel.split('/').map(escapeFileName).join('/');

        if (d.isDirectory()) {
          nodes.push({
            path: escapedPath,
            name: escapedName,
            type: 'directory',
            depth: currentDepth,
          });
          if (currentDepth < maxDepth) {
            await walk(childFull, childRel, currentDepth + 1);
          }
        } else {
          nodes.push({
            path: escapedPath,
            name: escapedName,
            type: 'file',
            depth: currentDepth,
          });
        }
      }
    };

    await walk(full, '', 1);

    return {
      path: req.path ?? '.',
      depth: maxDepth,
      nodes,
    };
  },

  async cat({ root, req = {} }) {
    if (!req.path || typeof req.path !== 'string') {
      throw new Error('invalid-path');
    }
    const full = resolveWorkspacePath(root, req.path);
    await assertNoSymlinkInPath(root, full);

    let fd;
    try {
      fd = await fsp.open(full, fs.constants.O_RDONLY | fs.constants.O_NOFOLLOW);
      const st = await fd.stat();
      if (!st.isFile()) {
        throw new Error('EISDIR');
      }

      // Read up to CAT_MAX_BYTES + 1 to detect truncation
      const readBuf = Buffer.alloc(CAT_MAX_BYTES + 1);
      const { bytesRead } = await fd.read(readBuf, 0, CAT_MAX_BYTES + 1, 0);
      const truncated = bytesRead > CAT_MAX_BYTES;
      const effectiveBuf = readBuf.subarray(0, Math.min(bytesRead, CAT_MAX_BYTES));

      // Check if valid UTF-8 and no NUL bytes (binary detection)
      if (effectiveBuf.includes(0x00)) {
        return {
          path: req.path,
          isBinary: true,
          truncated: false,
          text: 'archivo-binario',
        };
      }

      // Validate UTF-8 via TextDecoder fatal mode
      const decoder = new TextDecoder('utf-8', { fatal: true });
      let decodedText;
      try {
        decodedText = decoder.decode(effectiveBuf);
      } catch {
        return {
          path: req.path,
          isBinary: true,
          truncated: false,
          text: 'archivo-binario',
        };
      }

      return {
        path: req.path,
        isBinary: false,
        truncated,
        text: decodedText,
      };
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        'code' in err &&
        (err.code === 'ELOOP' || err.code === 'SYMLOOP')
      ) {
        throw new Error('invalid-path', { cause: err });
      }
      throw err;
    } finally {
      if (fd !== undefined) await fd.close().catch(() => undefined);
    }
  },

  async 'git-status'({ root }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        return { lines: [] };
      }
    } catch {
      return { lines: [] };
    }

    const matrix = await git.statusMatrix({
      fs: safeGitFs,
      dir: root,
      filter: isVersionedPath,
    });

    const lines = [];
    for (const [filepath, head, workdir, stage] of matrix) {
      const escaped = filepath.split('/').map(escapeFileName).join('/');
      if (head === 0 && workdir === 2 && stage === 0) {
        lines.push(`?? ${escaped}`);
      } else if (head === 0 && workdir === 2 && stage === 2) {
        lines.push(`A  ${escaped}`);
      } else if (head === 1 && workdir === 2 && stage === 1) {
        lines.push(` M ${escaped}`);
      } else if (head === 1 && workdir === 2 && stage === 2) {
        lines.push(`M  ${escaped}`);
      } else if (head === 1 && workdir === 0) {
        lines.push(` D ${escaped}`);
      } else if (head === 1 && workdir === 1 && stage === 0) {
        lines.push(`D  ${escaped}`);
      } else if (head === 1 && workdir === 2) {
        lines.push(` M ${escaped}`);
      }
    }

    return { lines };
  },

  async 'git-diff'({ root, req = {} }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        return { diff: '', truncated: false };
      }
    } catch {
      return { diff: '', truncated: false };
    }

    let filterFn = isVersionedPath;
    let targetRel;
    if (req.path && typeof req.path === 'string') {
      const full = resolveWorkspacePath(root, req.path);
      await assertNoSymlinkInPath(root, full);
      targetRel = path.relative(root, full).split(path.sep).join('/');
      filterFn = (f) => isVersionedPath(f) && (f === targetRel || f.startsWith(`${targetRel}/`));
    }

    let headOid;
    try {
      headOid = await git.resolveRef({ fs: safeGitFs, dir: root, ref: 'HEAD' });
    } catch {
      headOid = undefined;
    }

    const matrix = await git.statusMatrix({
      fs: safeGitFs,
      dir: root,
      filter: filterFn,
    });

    const startTime = Date.now();
    const TIMEOUT_MS = 10_000;
    const MAX_BYTES = 256 * 1024;
    let totalBytes = 0;
    let truncated = false;
    const outputChunks = [];

    for (const [filepath, head, workdir] of matrix) {
      if (Date.now() - startTime > TIMEOUT_MS) {
        truncated = true;
        break;
      }

      // Check if file has changes compared to HEAD
      const isModified = head === 1 && workdir === 2;
      const isDeleted = head === 1 && workdir === 0;
      const isNew = head === 0 && workdir === 2;

      if (!isModified && !isDeleted && !isNew) continue;

      let oldText = '';
      if (head === 1 && headOid) {
        try {
          const { blob } = await git.readBlob({
            fs: safeGitFs,
            dir: root,
            oid: headOid,
            filepath,
          });
          oldText = Buffer.from(blob).toString('utf8');
        } catch {
          oldText = '';
        }
      }

      let newText = '';
      if (workdir === 2) {
        try {
          const fullPath = path.join(root, filepath);
          await assertNoSymlinkInPath(root, fullPath);
          const buf = await fsp.readFile(fullPath);
          newText = buf.toString('utf8');
        } catch {
          newText = '';
        }
      }

      const hunks = computeUnifiedHunks(oldText, newText, 3);
      if (hunks.length === 0) continue;

      const escapedPath = filepath.split('/').map(escapeFileName).join('/');
      const fileHeader = `--- a/${escapedPath}\n+++ b/${escapedPath}\n`;

      const fileChunks = [fileHeader];
      for (const hunk of hunks) {
        const hunkHeader = `@@ -${hunk.oldStart},${hunk.oldCount} +${hunk.newStart},${hunk.newCount} @@\n`;
        fileChunks.push(hunkHeader);
        for (const line of hunk.lines) {
          fileChunks.push(`${line}\n`);
        }
      }

      for (const piece of fileChunks) {
        const pieceBytes = Buffer.byteLength(piece, 'utf8');
        if (totalBytes + pieceBytes > MAX_BYTES) {
          truncated = true;
          break;
        }
        outputChunks.push(piece);
        totalBytes += pieceBytes;
      }

      if (truncated) break;
    }

    if (truncated) {
      outputChunks.push('[diff truncado]\n');
    }

    return {
      diff: outputChunks.join(''),
      truncated,
    };
  },

  async 'git-log'({ root, req = {} }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        return { entries: [] };
      }
    } catch {
      return { entries: [] };
    }

    const n = typeof req.n === 'number' && req.n >= 1 && req.n <= 50 ? req.n : 10;

    let commits;
    try {
      commits = await git.log({
        fs: safeGitFs,
        dir: root,
        depth: n,
      });
    } catch (err) {
      if (
        err &&
        typeof err === 'object' &&
        (err.code === 'NotFoundError' || err.name === 'NotFoundError')
      ) {
        return { entries: [] };
      }
      throw err;
    }

    const entries = [];
    for (const item of commits) {
      const oid = item.oid.slice(0, 7);
      const author = escapeFileName(item.commit.author.name);
      const timestamp = item.commit.author.timestamp;
      const isoDate = new Date(timestamp * 1000).toISOString();
      const rawMsg = item.commit.message.split('\n')[0] ?? '';
      const message = escapeFileName(rawMsg);
      entries.push({ oid, author, date: isoDate, message });
    }

    return { entries };
  },

  async 'git-snapshot'({ root, req = {} }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        throw new Error('not-a-git-repository');
      }
    } catch (err) {
      if (err && typeof err === 'object' && 'code' in err && err.code === 'ENOENT') {
        throw new Error('not-a-git-repository', { cause: err });
      }
      throw err;
    }

    const changes = await git.statusMatrix({
      fs: safeGitFs,
      dir: root,
    });
    const pending = changes.filter(
      ([filepath, head, workdir, stage]) =>
        isVersionedPath(filepath) && (head !== workdir || workdir !== stage),
    );

    if (pending.length === 0) {
      return { committed: false };
    }

    for (const [filepath, , workdir] of pending) {
      if (workdir === 0) {
        await git.remove({ fs: safeGitFs, dir: root, filepath });
      } else {
        await git.add({ fs: safeGitFs, dir: root, filepath });
      }
    }

    const fallback = req.author ?? { name: 'Student', email: 'student@tpi.invalid' };
    const author = await configuredGitIdentity(root, fallback);
    const committer = author === fallback ? (req.committer ?? author) : author;
    const message = req.message ?? 'Save student work';

    const commitOid = await git.commit({
      fs: safeGitFs,
      dir: root,
      message,
      author,
      committer,
    });

    await assertNoGitSymlinks(root);

    return { committed: true, commitOid };
  },

  async 'git-commit'({ root }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        throw new Error('not-a-git-repository');
      }
    } catch (err) {
      if (err && typeof err === 'object' && 'code' in err && err.code === 'ENOENT') {
        throw new Error('not-a-git-repository', { cause: err });
      }
      throw err;
    }

    let branch;
    try {
      branch = await git.currentBranch({ fs: safeGitFs, dir: root });
    } catch {
      branch = undefined;
    }

    if (!branch) {
      throw new Error('rama-no-permitida');
    }

    const matrix = await git.statusMatrix({
      fs: safeGitFs,
      dir: root,
      filter: isVersionedPath,
    });

    const pending = matrix.filter(
      ([, head, workdir, stage]) => head !== workdir || workdir !== stage,
    );

    if (pending.length === 0) {
      throw new Error('sin-cambios');
    }

    for (const [filepath, , workdir] of pending) {
      if (workdir === 0) {
        await git.remove({ fs: safeGitFs, dir: root, filepath });
      } else {
        await git.add({ fs: safeGitFs, dir: root, filepath });
      }
    }

    const author = await configuredGitIdentity(root, {
      name: 'Alumno TPI',
      email: 'alumno@tpi.local',
    });
    const committer = author;
    const message = `tpi: checkpoint ${new Date().toISOString()}`;

    const commitOid = await git.commit({
      fs: safeGitFs,
      dir: root,
      message,
      author,
      committer,
    });

    await assertNoGitSymlinks(root);

    return { oid: commitOid };
  },

  async 'git-pack'({ root, req = {} }) {
    await assertNoGitSymlinks(root);
    const gitDir = path.join(root, '.git');
    try {
      const st = await fsp.stat(gitDir);
      if (!st.isDirectory()) {
        throw new Error('not-a-git-repository');
      }
    } catch (err) {
      if (err && typeof err === 'object' && 'code' in err && err.code === 'ENOENT') {
        throw new Error('not-a-git-repository', { cause: err });
      }
      throw err;
    }

    const oids = Array.isArray(req.oids) ? req.oids : [];
    if (oids.length === 0) {
      return { packBase64: '' };
    }

    const pack = await git.packObjects({
      fs: safeGitFs,
      dir: root,
      oids,
    });

    const packBuf = Buffer.isBuffer(pack.packfile)
      ? pack.packfile
      : Buffer.from(pack.packfile ?? []);

    return { packBase64: packBuf.toString('base64') };
  },
};

/** Traverses .git to ensure no symlinks exist in refs, packed-refs, or objects */
export async function assertNoGitSymlinks(root) {
  const gitDir = path.join(root, '.git');
  try {
    const st = await fsp.lstat(gitDir);
    if (st.isSymbolicLink()) throw new Error('symlink-in-git');
    if (!st.isDirectory()) return;
  } catch (err) {
    if (err && typeof err === 'object' && 'code' in err && err.code === 'ENOENT') return;
    throw err;
  }

  const checkDir = async (dir) => {
    const dirents = await fsp.readdir(dir, { withFileTypes: true });
    for (const d of dirents) {
      const full = path.join(dir, d.name);
      const st = await fsp.lstat(full);
      if (st.isSymbolicLink()) {
        throw new Error('symlink-in-git');
      }
      if (st.isDirectory()) {
        await checkDir(full);
      }
    }
  };

  await checkDir(gitDir);
}

/** Safe fs wrapper for isomorphic-git that blocks reading through symlinks */
export const safeGitFs = {
  promises: {
    ...fsp,
    async lstat(p) {
      const st = await fsp.lstat(p);
      if (st.isSymbolicLink()) throw new Error('symlink-in-git');
      return st;
    },
    async stat(p) {
      const st = await fsp.lstat(p);
      if (st.isSymbolicLink()) throw new Error('symlink-in-git');
      return fsp.stat(p);
    },
    async readFile(p, opts) {
      if (typeof p === 'string') {
        const st = await fsp.lstat(p);
        if (st.isSymbolicLink()) throw new Error('symlink-in-git');
      }
      return fsp.readFile(p, opts);
    },
    async readdir(p, opts) {
      if (typeof p === 'string') {
        const st = await fsp.lstat(p);
        if (st.isSymbolicLink()) throw new Error('symlink-in-git');
      }
      const entries = await fsp.readdir(p, { withFileTypes: true });
      for (const e of entries) {
        if (e.isSymbolicLink()) throw new Error('symlink-in-git');
      }
      return fsp.readdir(p, opts);
    },
    async readlink() {
      throw new Error('symlink-in-git');
    },
  },
};

function splitLines(t) {
  if (t === '') return [];
  const lines = t.split(/\r?\n/);
  if (lines.length > 0 && lines[lines.length - 1] === '') lines.pop();
  return lines;
}

function computeUnifiedHunks(oldText, newText, context = 3) {
  const oldLines = splitLines(oldText);
  const newLines = splitLines(newText);

  const n = oldLines.length;
  const m = newLines.length;
  const dp = Array.from({ length: n + 1 }, () => new Int32Array(m + 1));
  for (let i = 0; i < n; i++) {
    for (let j = 0; j < m; j++) {
      if (oldLines[i] === newLines[j]) {
        dp[i + 1][j + 1] = dp[i][j] + 1;
      } else {
        dp[i + 1][j + 1] = Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }
  }

  let i = n;
  let j = m;
  const edits = [];
  while (i > 0 || j > 0) {
    if (i > 0 && j > 0 && oldLines[i - 1] === newLines[j - 1]) {
      edits.push({ type: 'common', text: oldLines[i - 1], oldLine: i, newLine: j });
      i--;
      j--;
    } else if (j > 0 && (i === 0 || dp[i][j - 1] >= dp[i - 1][j])) {
      edits.push({ type: 'add', text: newLines[j - 1], newLine: j });
      j--;
    } else if (i > 0 && (j === 0 || dp[i][j - 1] < dp[i - 1][j])) {
      edits.push({ type: 'del', text: oldLines[i - 1], oldLine: i });
      i--;
    }
  }
  edits.reverse();

  const changeIndices = [];
  for (let idx = 0; idx < edits.length; idx++) {
    if (edits[idx].type !== 'common') {
      changeIndices.push(idx);
    }
  }
  if (changeIndices.length === 0) return [];

  const hunkRanges = [];
  let curStart = Math.max(0, changeIndices[0] - context);
  let curEnd = Math.min(edits.length, changeIndices[0] + 1 + context);

  for (let k = 1; k < changeIndices.length; k++) {
    const chIdx = changeIndices[k];
    const nextStart = Math.max(0, chIdx - context);
    const nextEnd = Math.min(edits.length, chIdx + 1 + context);

    if (nextStart <= curEnd) {
      curEnd = Math.max(curEnd, nextEnd);
    } else {
      hunkRanges.push([curStart, curEnd]);
      curStart = nextStart;
      curEnd = nextEnd;
    }
  }
  hunkRanges.push([curStart, curEnd]);

  const hunks = [];
  for (const [start, end] of hunkRanges) {
    const slice = edits.slice(start, end);
    let oldStart = 0;
    let oldCount = 0;
    let newStart = 0;
    let newCount = 0;

    for (const e of slice) {
      if (e.type === 'common') {
        if (oldStart === 0) oldStart = e.oldLine;
        if (newStart === 0) newStart = e.newLine;
        oldCount++;
        newCount++;
      } else if (e.type === 'del') {
        if (oldStart === 0) oldStart = e.oldLine;
        oldCount++;
      } else if (e.type === 'add') {
        if (newStart === 0) newStart = e.newLine;
        newCount++;
      }
    }

    if (oldStart === 0) {
      const firstOld = slice.find((e) => e.oldLine !== undefined);
      oldStart = firstOld
        ? firstOld.oldLine
        : start > 0 && edits[start - 1].oldLine
          ? edits[start - 1].oldLine + 1
          : 1;
    }
    if (newStart === 0) {
      const firstNew = slice.find((e) => e.newLine !== undefined);
      newStart = firstNew
        ? firstNew.newLine
        : start > 0 && edits[start - 1].newLine
          ? edits[start - 1].newLine + 1
          : 1;
    }

    const hunkLines = slice.map((e) => {
      if (e.type === 'common') return ` ${e.text}`;
      if (e.type === 'del') return `-${e.text}`;
      return `+${e.text}`;
    });

    hunks.push({
      oldStart,
      oldCount,
      newStart,
      newCount,
      lines: hunkLines,
    });
  }
  return hunks;
}

/** Creates an in-process fsd request handler. */
export function createFsdServer({ root = DEFAULT_WORKSPACE, operations = OPERATIONS } = {}) {
  // Git operations run one at a time: a periodic snapshot and a typed `git commit` that overlap
  // would both commit on the same parent, and one of the two commits would drop out of the branch.
  let gitTail = Promise.resolve();
  return {
    async handle(req) {
      if (!req || typeof req !== 'object') {
        return { ok: false, error: 'malformed-request' };
      }
      const { id, op } = req;
      const handler = operations[op];
      if (!handler) {
        return { id, ok: false, error: `unknown-operation: ${String(op)}` };
      }
      try {
        const run = () => handler({ root, req });
        const isGit = String(op).startsWith('git-');
        const pending = isGit ? gitTail.then(run, run) : run();
        if (isGit) gitTail = pending.catch(() => {});
        const result = await pending;
        const res = { id, ok: true, ...result };
        const line = JSON.stringify(res);
        if (Buffer.byteLength(line) > MAX_RESPONSE_BYTES) {
          return { id, ok: false, error: 'response-too-large' };
        }
        return res;
      } catch (err) {
        return {
          id,
          ok: false,
          error: err instanceof Error ? err.message : String(err),
        };
      }
    },
  };
}

/** CLI entry point when executed as standalone process */
export function startCli() {
  const root = process.argv[2] || DEFAULT_WORKSPACE;
  const server = createFsdServer({ root });
  const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout,
    terminal: false,
  });

  rl.on('line', async (line) => {
    if (line.trim() === '') return;
    let req;
    try {
      req = JSON.parse(line);
    } catch {
      process.stdout.write(`${JSON.stringify({ ok: false, error: 'invalid-json' })}\n`);
      return;
    }
    const res = await server.handle(req);
    process.stdout.write(`${JSON.stringify(res)}\n`);
  });
}

import { pathToFileURL } from 'node:url';
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  startCli();
}
