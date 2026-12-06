/**
 * An in-memory `ContainerEnginePort` for the unit tests of the repository provisioners: volumes are
 * small virtual file systems, containers are records, and `attachProcess` understands exactly the
 * commands the fixture adapter runs (`ls`, `cat`, `mkdir`, `mv`, `rm` and the four `sh -c` scripts it
 * exports). It enforces the same policy guards as the Docker adapter (`assertContainerSpecAllowed`,
 * `assertAttachAllowed`, the volume and session-label rules), so a spec the real engine would refuse
 * is refused here too. What it cannot prove is that the real scripts do what the model does: the
 * integration test of the adapter runs the same conformance suite on real Docker for that.
 * Not part of the production build.
 */
import { createHash } from 'node:crypto';
import {
  PortError,
  assertAttachAllowed,
  assertContainerSpecAllowed,
  attemptLabels,
  workspaceVolumeLabels,
  SESSION_LABEL_KEY,
  isVolumeUsableBy,
  type AttachedProcess,
  type AttachRequest,
  type ContainerEnginePort,
  type ContainerInfo,
  type ContainerSpec,
  type Labels,
  type NetworkInfo,
  type NetworkSpec,
  type ResourceFilter,
  type ResourceRef,
  type VolumeSpec,
  type WorkspaceRef,
} from '@tpi/core';
import type {
  WorkspaceEntry,
  WorkspaceProbe,
} from '../../../../../../packages/core/src/testing/repository-provisioner.contract';
import {
  COMMIT_SCRIPT,
  EXTRACT_SCRIPT,
  HEAD_SCRIPT,
  IDENTITY_SCRIPT,
  WRITE_FILE_SCRIPT,
} from '../fixture-repository-provisioner';
import { GIT_CLONE_SCRIPT, GIT_REMOTE_SCRIPT } from '../git-proxy-repository-provisioner';
import { readTar } from './tar-reader';

interface Node {
  readonly kind: 'dir' | 'file';
  readonly content: Uint8Array;
  readonly uid: number;
  readonly gid: number;
}

interface FakeVolume {
  readonly labels: Labels;
  /** Absolute paths under `/workspace`, no trailing slash. The root itself is implicit. */
  readonly nodes: Map<string, Node>;
}

interface FakeContainer {
  readonly id: string;
  readonly spec: ContainerSpec;
  state: 'created' | 'running';
}

export interface ExecResult {
  readonly exitCode: number;
  readonly stdout?: string;
  readonly stderr?: string;
}

/**
 * Sees every command before the model runs it. Return a result to replace it, `'hang'` to leave it
 * running until the attachment is stopped (cancellation tests), or `undefined` to let it run.
 */
export type ExecInterceptor = (
  argv: readonly string[],
  stdin: string,
) => ExecResult | 'hang' | undefined;

export interface FakeWorkspaceEngine extends ContainerEnginePort {
  /** The workspace probe of the conformance suite, over the fake volumes. */
  readonly probe: WorkspaceProbe;
  /** Creates the labelled workspace volume of one scenario (P4) and returns its reference. */
  createWorkspace(identity: {
    readonly sessionId: string;
    readonly attemptKey: string;
  }): Promise<WorkspaceRef>;
  /** Every command run through `attachProcess`, in order (argv only). */
  readonly execLog: (readonly string[])[];
  intercept(interceptor: ExecInterceptor | undefined): void;
  /** Names of the containers that exist right now. */
  containerNames(): string[];
  /** Raw file listing of a volume, for the tests that plant partial states by hand. */
  files(volume: string): Map<string, string>;
  plant(
    volume: string,
    absolutePath: string,
    content: string,
    owner?: { readonly uid: number; readonly gid: number },
  ): void;
  plantDir(volume: string, absolutePath: string): void;
  /** Removes a file or a whole directory (what a misbehaving adapter would do). */
  unplant(volume: string, absolutePath: string): void;
}

const hex = (value: string | Uint8Array): string =>
  createHash('sha256').update(value).digest('hex');
const decode = (bytes: Uint8Array): string => new TextDecoder().decode(bytes);
const encode = (text: string): Uint8Array => new TextEncoder().encode(text);
const ROOT = '/workspace';

function matches(labels: Labels, filter: ResourceFilter): boolean {
  for (const [key, value] of Object.entries(filter.labels ?? {})) {
    if (labels[key] !== value) return false;
  }
  return (filter.hasLabelKeys ?? []).every((key) => key in labels);
}

export function createFakeWorkspaceEngine(): FakeWorkspaceEngine {
  const volumes = new Map<string, FakeVolume>();
  const networks = new Map<string, { id: string; spec: NetworkSpec }>();
  const containers = new Map<string, FakeContainer>();
  const execLog: (readonly string[])[] = [];
  let interceptor: ExecInterceptor | undefined;
  let counter = 0;
  let workspaces = 0;
  const nextId = (): string => {
    counter += 1;
    return hex(`fake-${String(counter)}`);
  };

  const mountedVolume = (container: FakeContainer): FakeVolume => {
    const mount = container.spec.mounts?.[0];
    const volume = mount === undefined ? undefined : volumes.get(mount.volume);
    if (volume === undefined) throw new PortError('not-found', 'The container has no volume.');
    return volume;
  };

  // --- the model of the commands -------------------------------------------------------------

  const inside = (path: string): string | undefined =>
    path === ROOT || path.startsWith(`${ROOT}/`) ? path : undefined;
  const parentOf = (path: string): string => path.slice(0, path.lastIndexOf('/'));
  const under = (volume: FakeVolume, dir: string): string[] =>
    [...volume.nodes.keys()].filter((p) => p.startsWith(`${dir}/`));
  const isDir = (volume: FakeVolume, path: string): boolean =>
    path === ROOT || volume.nodes.get(path)?.kind === 'dir';

  function mkdirP(volume: FakeVolume, path: string): void {
    for (let p = path; p !== ROOT && p.startsWith(`${ROOT}/`); p = parentOf(p)) {
      if (!volume.nodes.has(p)) {
        volume.nodes.set(p, { kind: 'dir', content: new Uint8Array(0), uid: 1000, gid: 1000 });
      }
    }
  }

  function writeFile(volume: FakeVolume, path: string, content: Uint8Array): boolean {
    if (!isDir(volume, parentOf(path))) return false;
    volume.nodes.set(path, { kind: 'file', content, uid: 1000, gid: 1000 });
    return true;
  }

  function treeHash(volume: FakeVolume, dir: string): string {
    const lines = under(volume, dir)
      .filter((p) => !p.startsWith(`${dir}/.git/`) && volume.nodes.get(p)?.kind === 'file')
      .sort()
      .map(
        (p) => `${p.slice(dir.length)}:${hex(volume.nodes.get(p)?.content ?? new Uint8Array(0))}`,
      );
    return hex(lines.join('\n'));
  }

  function execute(volume: FakeVolume, argv: readonly string[], stdin: string): ExecResult {
    const [program, ...args] = argv;
    const fail = (stderr: string, exitCode = 1): ExecResult => ({ exitCode, stderr });
    switch (program) {
      case '/bin/ls': {
        const dir = inside(args.at(-1) ?? '');
        if (dir === undefined || !isDir(volume, dir)) return fail('ls: cannot access', 2);
        const names = under(volume, dir)
          .filter((p) => !p.slice(dir.length + 1).includes('/'))
          .map((p) => p.slice(dir.length + 1))
          .sort();
        return { exitCode: 0, stdout: names.map((n) => `${n}\n`).join('') };
      }
      case '/bin/cat': {
        const node = volume.nodes.get(inside(args[0] ?? '') ?? '');
        return node?.kind === 'file'
          ? { exitCode: 0, stdout: decode(node.content) }
          : fail('cat: No such file or directory');
      }
      case '/bin/mkdir': {
        const dir = inside(args.at(-1) ?? '');
        if (dir === undefined) return fail('mkdir: outside the workspace');
        mkdirP(volume, dir);
        return { exitCode: 0 };
      }
      case '/bin/mv': {
        const [from, to] = [inside(args.at(-2) ?? ''), inside(args.at(-1) ?? '')];
        if (from === undefined || to === undefined || !volume.nodes.has(from)) {
          return fail('mv: cannot stat');
        }
        if (!isDir(volume, parentOf(to)) || volume.nodes.has(to)) return fail('mv: cannot move');
        for (const path of [from, ...under(volume, from)]) {
          const node = volume.nodes.get(path);
          if (node === undefined) continue;
          volume.nodes.delete(path);
          volume.nodes.set(`${to}${path.slice(from.length)}`, node);
        }
        return { exitCode: 0 };
      }
      case '/bin/rm': {
        const target = inside(args.at(-1) ?? '');
        if (target === undefined || target === ROOT) return fail('rm: refusing');
        for (const path of [target, ...under(volume, target)]) volume.nodes.delete(path);
        return { exitCode: 0 };
      }
      case '/bin/sh':
        return executeScript(volume, args, stdin);
      default:
        return fail(`${String(program)}: not found`, 127);
    }
  }

  function executeScript(volume: FakeVolume, args: readonly string[], stdin: string): ExecResult {
    const [flag, script, , ...positional] = args;
    if (flag !== '-c') return { exitCode: 2, stderr: 'sh: expected -c' };
    if (script === WRITE_FILE_SCRIPT) {
      const path = inside(positional[0] ?? '');
      return path !== undefined && writeFile(volume, path, encode(stdin))
        ? { exitCode: 0 }
        : { exitCode: 1, stderr: 'sh: cannot create file' };
    }
    // The review workspace uses the same extraction and then hands the volume to the workspace
    // user; the fake writes every entry as 1000 already, so the suffix is modeled by writing it.
    if (
      script !== undefined &&
      (script === EXTRACT_SCRIPT || script.startsWith('base64 -d | tar -x --no-same-owner -C "$1"'))
    ) {
      const dir = inside(positional[0] ?? '');
      if (dir === undefined || !isDir(volume, dir)) return { exitCode: 2, stderr: 'tar: no dir' };
      let bytes: Uint8Array;
      try {
        const binary = Buffer.from(stdin.replace(/\s+/g, ''), 'base64');
        if (binary.toString('base64') !== stdin.replace(/\s+/g, '')) throw new Error('bad base64');
        bytes = new Uint8Array(binary);
      } catch {
        return { exitCode: 1, stderr: 'base64: invalid input' };
      }
      for (const entry of readTar(bytes)) {
        const target = `${dir}/${entry.path}`;
        mkdirP(volume, parentOf(target));
        writeFile(volume, target, entry.data);
      }
      return { exitCode: 0 };
    }
    if (script === COMMIT_SCRIPT) {
      const dir = inside(positional[0] ?? '');
      const branch = positional[1] ?? '';
      if (dir === undefined || !isDir(volume, dir)) return { exitCode: 1, stderr: 'git: no dir' };
      const commit = hex(`${treeHash(volume, dir)}:${branch}`).slice(0, 40);
      mkdirP(volume, `${dir}/.git/refs/heads`);
      writeFile(volume, `${dir}/.git/HEAD`, encode(`ref: refs/heads/${branch}\n`));
      writeFile(volume, `${dir}/.git/index`, encode(treeHash(volume, dir)));
      writeFile(volume, `${dir}/.git/refs/heads/${branch}`, encode(`${commit}\n`));
      writeFile(volume, `${dir}/.git/config`, encode('[core]\n\tbare = false\n'));
      return { exitCode: 0, stdout: `${commit}\n` };
    }
    if (script === GIT_CLONE_SCRIPT) {
      const dir = inside(positional[0] ?? '');
      const url = positional[1] ?? '';
      const branch = positional[2] ?? '';
      if (dir === undefined || !isDir(volume, dir)) return { exitCode: 1, stderr: 'git: no dir' };
      const commit = hex(`clone:${url}:${branch}`).slice(0, 40);
      mkdirP(volume, `${dir}/.git/refs/heads`);
      writeFile(volume, `${dir}/.git/HEAD`, encode(`ref: refs/heads/${branch}\n`));
      writeFile(volume, `${dir}/.git/index`, encode(commit));
      writeFile(volume, `${dir}/.git/refs/heads/${branch}`, encode(`${commit}\n`));
      writeFile(
        volume,
        `${dir}/.git/config`,
        encode(`[core]\n\tbare = false\n[remote "origin"]\n\turl = ${url}\n`),
      );
      writeFile(volume, `${dir}/README.md`, encode(`# Cloned from ${url}\n`));
      return { exitCode: 0, stdout: `${commit}\n` };
    }
    if (script === GIT_REMOTE_SCRIPT) {
      const dir = inside(positional[0] ?? '');
      const url = positional[1] ?? '';
      if (dir === undefined || !isDir(volume, dir)) return { exitCode: 1, stderr: 'git: no dir' };
      const configPath = `${dir}/.git/config`;
      const current = decode(volume.nodes.get(configPath)?.content ?? new Uint8Array(0));
      const updated = current.includes('[remote "origin"]')
        ? current.replace(/(^\s*url\s*=\s*).*$/m, `$1${url}`)
        : `${current.trimEnd()}\n[remote "origin"]\n\turl = ${url}\n`;
      writeFile(volume, configPath, encode(updated));
      return { exitCode: 0 };
    }
    if (script === IDENTITY_SCRIPT) {
      const dir = inside(positional[0] ?? '');
      const name = positional[1] ?? '';
      const email = positional[2] ?? '';
      if (dir === undefined || !isDir(volume, dir)) return { exitCode: 1, stderr: 'git: no dir' };
      const configPath = `${dir}/.git/config`;
      if (!volume.nodes.has(configPath)) return { exitCode: 1, stderr: 'git: no config' };
      const existing = decode(volume.nodes.get(configPath)?.content ?? new Uint8Array(0));
      // `git config --local user.name/email` updates the `[user]` section in place, creating it.
      const withoutUser = existing.replace(/\[user\][^[]*/g, '');
      const user = `[user]\n\tname = ${name}\n\temail = ${email}\n`;
      writeFile(volume, configPath, encode(`${withoutUser}${user}`));
      return { exitCode: 0, stdout: `${name}\n${email}\n` };
    }
    if (script === HEAD_SCRIPT) {
      const head = decode(volume.nodes.get(`${ROOT}/.git/HEAD`)?.content ?? new Uint8Array(0));
      const ref = /^ref: (.+)\n?$/.exec(head)?.[1];
      const commit = ref === undefined ? undefined : volume.nodes.get(`${ROOT}/.git/${ref}`);
      return commit === undefined
        ? { exitCode: 128, stderr: 'fatal: Needed a single revision' }
        : { exitCode: 0, stdout: decode(commit.content) };
    }
    return { exitCode: 127, stderr: 'sh: unknown script' };
  }

  // --- the engine ---------------------------------------------------------------------------

  function info(c: FakeContainer): ContainerInfo {
    return {
      id: c.id,
      name: c.spec.name,
      image: c.spec.image,
      state: c.state,
      labels: c.spec.labels,
    };
  }

  const engine: FakeWorkspaceEngine = {
    ping: () => Promise.resolve(true),
    version: () =>
      Promise.resolve({ engineVersion: '29.0.0', apiVersion: '1.50', os: 'linux', arch: 'amd64' }),
    dataRoot: () => Promise.resolve(undefined),
    pullByDigest: () => Promise.resolve(),
    hasImage: () => Promise.resolve(true),
    inspectImage: () => Promise.resolve(undefined),

    createContainer(spec) {
      assertContainerSpecAllowed(spec);
      for (const mount of spec.mounts ?? []) {
        const volume = volumes.get(mount.volume);
        if (volume === undefined) {
          return Promise.reject(new PortError('not-found', `Volume "${mount.volume}" is missing.`));
        }
        if (!isVolumeUsableBy(volume.labels, spec.labels)) {
          return Promise.reject(
            new PortError(
              'denied',
              `Volume "${mount.volume}" belongs to another session or attempt.`,
            ),
          );
        }
      }
      if ([...containers.values()].some((c) => c.spec.name === spec.name)) {
        return Promise.reject(new PortError('conflict', `Container name "${spec.name}" is taken.`));
      }
      const id = nextId();
      containers.set(id, { id, spec, state: 'created' });
      return Promise.resolve(id);
    },
    startContainer(id) {
      const container = containers.get(id);
      if (container === undefined) return Promise.reject(new PortError('not-found', id));
      container.state = 'running';
      return Promise.resolve();
    },
    stopContainer: () => Promise.resolve(),
    killContainer: () => Promise.resolve(),
    waitContainer: () => Promise.resolve(0),
    containerLogs: () => Promise.resolve({ stdout: '', stderr: '' }),
    streamLogs: () => {
      throw new PortError('unknown', 'streamLogs is not modelled.');
    },
    inspectContainer(id) {
      const container = containers.get(id);
      return container === undefined
        ? Promise.reject(new PortError('not-found', `No such container: ${id}`))
        : Promise.resolve(info(container));
    },
    removeContainer(id) {
      return containers.delete(id)
        ? Promise.resolve()
        : Promise.reject(new PortError('not-found', `No such container: ${id}`));
    },
    listContainers: (filter) =>
      Promise.resolve(
        [...containers.values()].filter((c) => matches(c.spec.labels, filter)).map(info),
      ),

    attachProcess(request: AttachRequest): Promise<AttachedProcess> {
      assertAttachAllowed(request);
      const container = containers.get(request.containerId);
      if (container === undefined) {
        return Promise.reject(
          new PortError('not-found', `No such container: ${request.containerId}`),
        );
      }
      if (container.spec.labels[SESSION_LABEL_KEY] !== request.sessionId) {
        return Promise.reject(new PortError('denied', 'Container of another session.'));
      }
      if (container.state !== 'running') {
        return Promise.reject(new PortError('conflict', 'Container is not running.'));
      }
      execLog.push([...request.command]);
      let stdin = '';
      let finish: (result: { exitCode: number | null }) => void = () => undefined;
      const done = new Promise<{ exitCode: number | null }>((resolve) => {
        finish = resolve;
      });
      let started = false;
      const run = (): void => {
        if (started) return;
        started = true;
        const decision = interceptor?.(request.command, stdin);
        if (decision === 'hang') return; // settles when `stop()` is called
        void Promise.resolve().then(() => {
          let result: ExecResult;
          try {
            result = decision ?? execute(mountedVolume(container), request.command, stdin);
          } catch {
            result = { exitCode: 1, stderr: 'fake engine error' };
          }
          if (result.stdout !== undefined && result.stdout !== '') request.onStdout(result.stdout);
          if (result.stderr !== undefined && result.stderr !== '') request.onStderr(result.stderr);
          finish({ exitCode: result.exitCode });
        });
      };
      return Promise.resolve({
        write: (text) => {
          stdin += text;
        },
        endInput: run,
        stop: () => {
          started = true;
          finish({ exitCode: null });
        },
        done,
      });
    },

    attachGitControl(request) {
      const container = containers.get(request.containerId);
      if (
        container === undefined ||
        container.spec.labels[SESSION_LABEL_KEY] !== request.sessionId ||
        !['repository-provisioner', 'ide', 'git-relay'].includes(
          container.spec.labels['tpi.role'] ?? '',
        ) ||
        container.state !== 'running'
      ) {
        return Promise.reject(new PortError('denied', 'Git control attachment refused.'));
      }
      // Simulates the fixed helper's startup-ready frame for deterministic provisioner tests.
      const ready = Buffer.alloc(9);
      ready[0] = 4;
      request.onStdout(ready);
      let finish: (result: { exitCode: number | null }) => void = () => undefined;
      const done = new Promise<{ exitCode: number | null }>((resolve) => {
        finish = resolve;
      });
      return Promise.resolve({
        write: (chunk) => {
          const frame = Buffer.from(chunk);
          if (frame[0] === 9 && frame.readUInt32BE(1) === 0) {
            const ready = Buffer.alloc(9);
            ready[0] = 10;
            request.onStdout(ready);
          }
          return true;
        },
        onDrain: () => undefined,
        endInput: () => {
          finish({ exitCode: 0 });
        },
        stop: () => {
          finish({ exitCode: null });
        },
        done,
      });
    },

    createNetwork(spec) {
      const id = nextId();
      networks.set(spec.name, { id, spec });
      return Promise.resolve(id);
    },
    inspectNetwork(name): Promise<NetworkInfo> {
      const network = networks.get(name);
      return network === undefined
        ? Promise.reject(new PortError('not-found', name))
        : Promise.resolve({
            id: network.id,
            name,
            internal: network.spec.internal,
            hostIsolated: network.spec.hostIsolated === true,
            labels: network.spec.labels,
          });
    },
    removeNetwork(id) {
      for (const [name, network] of networks) {
        if (network.id === id) networks.delete(name);
      }
      return Promise.resolve();
    },
    listNetworks: (filter): Promise<readonly ResourceRef[]> =>
      Promise.resolve(
        [...networks.entries()]
          .filter(([, n]) => matches(n.spec.labels, filter))
          .map(([name, n]) => ({ id: n.id, name, labels: n.spec.labels })),
      ),

    createVolume(spec: VolumeSpec) {
      if (volumes.has(spec.name)) {
        return Promise.reject(new PortError('conflict', `Volume "${spec.name}" exists.`));
      }
      volumes.set(spec.name, { labels: spec.labels, nodes: new Map() });
      return Promise.resolve(spec.name);
    },
    inspectVolume(name) {
      const volume = volumes.get(name);
      if (volume === undefined) return Promise.reject(new PortError('not-found', name));
      return Promise.resolve({
        name,
        labels: volume.labels,
        driver: 'local',
        options: {},
        mountpoint: `/var/lib/docker/volumes/${name}/_data`,
      });
    },
    removeVolume(name) {
      return volumes.delete(name)
        ? Promise.resolve()
        : Promise.reject(new PortError('not-found', name));
    },
    listVolumes: (filter): Promise<readonly ResourceRef[]> =>
      Promise.resolve(
        [...volumes.entries()]
          .filter(([, v]) => matches(v.labels, filter))
          .map(([name, v]) => ({ id: name, name, labels: v.labels })),
      ),

    async createWorkspace({ sessionId, attemptKey }) {
      workspaces += 1;
      const volume = `tpi-ws-${attemptKey}-${String(workspaces)}`;
      await engine.createVolume({
        name: volume,
        labels: attemptLabels(sessionId, attemptKey, workspaceVolumeLabels(sessionId)),
      });
      return { volume, mountPath: '/workspace', owner: { uid: 1000, gid: 1000 } };
    },
    execLog,
    intercept(next) {
      interceptor = next;
    },
    containerNames: () => [...containers.values()].map((c) => c.spec.name),
    files(volume) {
      const out = new Map<string, string>();
      for (const [path, node] of volumes.get(volume)?.nodes ?? []) {
        if (node.kind === 'file') out.set(path, decode(node.content));
      }
      return out;
    },
    plant(volume, absolutePath, content, owner) {
      const fake = volumes.get(volume);
      if (fake === undefined) throw new Error(`no such volume ${volume}`);
      mkdirP(fake, parentOf(absolutePath));
      writeFile(fake, absolutePath, encode(content));
      if (owner !== undefined) {
        fake.nodes.set(absolutePath, {
          kind: 'file',
          content: encode(content),
          uid: owner.uid,
          gid: owner.gid,
        });
      }
    },

    unplant(volume, absolutePath) {
      const fake = volumes.get(volume);
      if (fake === undefined) throw new Error(`no such volume ${volume}`);
      for (const path of [absolutePath, ...under(fake, absolutePath)]) fake.nodes.delete(path);
    },

    plantDir(volume, absolutePath) {
      const fake = volumes.get(volume);
      if (fake === undefined) throw new Error(`no such volume ${volume}`);
      mkdirP(fake, absolutePath);
    },

    probe: {
      list(workspace) {
        const volume = volumes.get(workspace.volume);
        const entries: WorkspaceEntry[] = [...(volume?.nodes ?? [])].map(([path, node]) => ({
          path: path.slice(ROOT.length + 1),
          kind: node.kind,
          uid: node.uid,
          gid: node.gid,
          ...(node.kind === 'file' ? { digest: hex(node.content) } : {}),
        }));
        return Promise.resolve(entries);
      },
      write(workspace, path, content) {
        const volume = volumes.get(workspace.volume);
        if (volume === undefined) return Promise.reject(new Error('no such volume'));
        const absolute = `${ROOT}/${path}`;
        mkdirP(volume, parentOf(absolute));
        writeFile(volume, absolute, encode(content));
        return Promise.resolve();
      },
      read(workspace, path) {
        const node = volumes.get(workspace.volume)?.nodes.get(`${ROOT}/${path}`);
        return Promise.resolve(node?.kind === 'file' ? decode(node.content) : undefined);
      },
      filesContaining(workspace, needle) {
        const found = [...(volumes.get(workspace.volume)?.nodes ?? [])]
          .filter(([, node]) => node.kind === 'file' && decode(node.content).includes(needle))
          .map(([path]) => path.slice(ROOT.length + 1));
        return Promise.resolve(found);
      },
    },
  };
  return engine;
}
