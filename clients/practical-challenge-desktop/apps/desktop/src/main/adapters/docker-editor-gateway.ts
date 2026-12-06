import { createHash } from 'node:crypto';
import {
  PortError,
  SERVICE_ALIAS_PATTERN,
  ROLE_LABEL_KEY,
  STUDENT_USER,
  isSafeResourceRef,
  isValidSessionId,
  sessionLabels,
  type ContainerEnginePort,
  type EditorGatewayHandle,
  type EditorGatewayRequest,
} from '@tpi/core';
import type { IdeImageSource } from './docker-ide-provider';

export type GatewayRole = 'editor-gateway' | 'preview-gateway' | 'api-gateway';

export const EDITOR_GATEWAY_ROLE = 'editor-gateway' as const satisfies GatewayRole;
export const PREVIEW_GATEWAY_ROLE = 'preview-gateway' as const satisfies GatewayRole;
/** Rol adicional de la pestaña API: comparte imagen y hardening, pero tiene recursos propios. */
export const API_GATEWAY_ROLE = 'api-gateway' as const satisfies GatewayRole;
/** Role label for the editor gateway's regular bridge network. */
export const EDITOR_GATEWAY_NETWORK_ROLE = 'editor-gateway-network';
/** Label that tells apart the gateways of several backend previews of one session. */
export const GATEWAY_INSTANCE_LABEL_KEY = 'tpi.gateway-instance';
/** Port the gateway listens on inside its container (`images/editor-gateway`). */
export const EDITOR_GATEWAY_CONTAINER_PORT = 8080;
/**
 * Memory of every gateway container (editor, preview and API roles). Measured: 12-71 MB of cgroup
 * memory, so 96 MB leaves room for anon peaks under load and keeps the gateways small inside the WSL VM ceiling.
 */
export const GATEWAY_MEMORY_MB = 96;

export interface DockerGatewayDeps {
  readonly engine: ContainerEnginePort;
  /** Where the editor gateway image comes from (`images/editor-gateway`). */
  readonly image: IdeImageSource;
  /** Returns `preferred` when it is free on loopback, otherwise another free loopback port. */
  readonly findPort: (preferred: number) => Promise<number>;
}

const PORT_TAKEN = /port is already allocated|address already in use|ports are not available/i;
const MAX_PORT_ATTEMPTS = 3;

const DNS_LABEL_MAX = 63;
const INSTANCE_HASH_LENGTH = 8;

/**
 * Token of one instance inside a resource name: 8 hex of the sha256 of the lowercased alias (what
 * keeps two aliases apart) plus as much of the alias as fits, so the container name stays within
 * a DNS label and ends alphanumeric.
 */
function instanceToken(sessionId: string, alias: string): string {
  const lower = alias.toLowerCase();
  const hash = createHash('sha256').update(lower).digest('hex').slice(0, INSTANCE_HASH_LENGTH);
  const room = DNS_LABEL_MAX - `tpi-pvgw-${sessionId}-`.length - INSTANCE_HASH_LENGTH - 1;
  const prefix = room > 0 ? lower.slice(0, room).replace(/-+$/, '') : '';
  return prefix === '' ? hash : `${hash}-${prefix}`;
}

/**
 * Names of the resources of one session's gateway for a given role. An `instance` (the alias of a
 * backend preview) gives that preview its own container and network.
 */
export function gatewayResourceNames(
  sessionId: string,
  role: GatewayRole,
  legacyNaming = false,
  instance?: string,
) {
  if (instance !== undefined) {
    const token = instanceToken(sessionId, instance);
    // The API tab has one gateway per component too; its names never collide with a preview's.
    const kind = role === API_GATEWAY_ROLE ? 'ap' : 'pv';
    return {
      container: `tpi-${kind}gw-${sessionId}-${token}`,
      network: `tpi-${kind}nw-${sessionId}-${token}`,
    };
  }
  const rolePrefix = legacyNaming ? '' : `${role}-`;
  return {
    container: `tpi-edgw-${rolePrefix}${sessionId}`,
    /** Regular bridge: the only reason it exists is that Docker publishes ports through it. */
    network: `tpi-edg-${rolePrefix}${sessionId}`,
  };
}

/** Backward-compatible alias for editor-gateway role (legacy naming). */
export function editorGatewayResourceNames(sessionId: string) {
  return gatewayResourceNames(sessionId, EDITOR_GATEWAY_ROLE, true);
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/**
 * `EditorGatewayPort` over `ContainerEnginePort`. One hardened container per session (non-root,
 * `cap-drop=ALL`, `no-new-privileges`, read-only rootfs, limits, no secret in its environment): it
 * joins the session `--internal` network, to reach the editor by name, and its own regular network,
 * which is what lets Docker publish its single port on `127.0.0.1`. Every create goes through the
 * adapter and its policy guard, and every resource carries `tpi.session`, so the session cleaner
 * removes it all.
 */
export function createDockerGatewayByRole(
  role: GatewayRole,
  deps: DockerGatewayDeps,
  legacyNaming = false,
) {
  const engine = deps.engine;

  function assertRequest(request: EditorGatewayRequest): void {
    const { instance } = request;
    if (
      instance !== undefined &&
      ((role !== PREVIEW_GATEWAY_ROLE && role !== API_GATEWAY_ROLE) ||
        !SERVICE_ALIAS_PATTERN.test(instance))
    ) {
      throw new PortError(
        'denied',
        'A gateway instance must be a DNS-safe component alias of a preview or API gateway.',
      );
    }
    const names = gatewayResourceNames(request.sessionId, role, legacyNaming, instance);
    if (
      !isValidSessionId(request.sessionId) ||
      !isSafeResourceRef(names.container) ||
      !isSafeResourceRef(names.network) ||
      !isSafeResourceRef(request.upstream.host) ||
      !isSafeResourceRef(request.internalNetwork)
    ) {
      throw new PortError('denied', `"${request.sessionId}" is not a valid session id.`);
    }
  }

  const instanceLabel = (instance: string | undefined): Record<string, string> =>
    instance === undefined ? {} : { [GATEWAY_INSTANCE_LABEL_KEY]: instance };

  async function ensureNetwork(
    sessionId: string,
    name: string,
    role: GatewayRole,
    instance: string | undefined,
  ): Promise<void> {
    const existing = await engine.listNetworks({ labels: sessionLabels(sessionId) });
    if (existing.some((network) => network.name === name)) return;
    try {
      await engine.createNetwork({
        name,
        internal: false,
        labels: sessionLabels(sessionId, {
          [ROLE_LABEL_KEY]: `${role}-network`,
          ...instanceLabel(instance),
        }),
      });
    } catch (error) {
      if (!(error instanceof PortError && error.code === 'conflict')) throw error;
    }
  }

  return {
    async start(request: EditorGatewayRequest): Promise<EditorGatewayHandle> {
      assertRequest(request);
      const { sessionId } = request;
      const instance = request.instance?.toLowerCase();
      const names = gatewayResourceNames(sessionId, role, legacyNaming, instance);
      const image = await deps.image.resolve();
      if (!(await engine.hasImage(image))) {
        throw new PortError(
          'not-found',
          `The editor gateway image ${image} is not available locally.`,
        );
      }
      // A previous Electron process can die after creating this gateway (for example during IDE
      // crash recovery). Reclaim only the same session/role resource before retrying; otherwise
      // Docker rejects the deterministic name and the user sees a misleading preview error.
      const listContainers = (engine as Partial<Pick<ContainerEnginePort, 'listContainers'>>)
        .listContainers;
      if (listContainers !== undefined) {
        const stale = await listContainers({
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: role, ...instanceLabel(instance) }),
        });
        for (const container of stale) {
          if (container.name === names.container) {
            await engine.removeContainer(container.id, { force: true }).catch(() => undefined);
          }
        }
      }
      await ensureNetwork(sessionId, names.network, role, instance);

      let lastError: unknown;
      for (let attempt = 0; attempt < MAX_PORT_ATTEMPTS; attempt += 1) {
        const port = await deps.findPort(attempt === 0 ? request.preferredPort : 0);
        const containerId = await engine.createContainer({
          name: names.container,
          image,
          user: STUDENT_USER,
          // Regular network first: the published port goes through it. The internal one is joined
          // before the container starts, and is how it reaches the editor.
          network: names.network,
          extraNetworks: [request.internalNetwork],
          // Not secrets: where to listen, which Host is the right one, and the fixed upstream.
          env: {
            TPI_GATEWAY_LISTEN_PORT: String(EDITOR_GATEWAY_CONTAINER_PORT),
            TPI_GATEWAY_PUBLIC_PORT: String(port),
            TPI_GATEWAY_UPSTREAM_HOST: request.upstream.host,
            TPI_GATEWAY_UPSTREAM_PORT: String(request.upstream.port),
          },
          tmpfs: [{ target: '/tmp', sizeMb: 4, mode: '1777' }],
          ports: [
            {
              containerPort: EDITOR_GATEWAY_CONTAINER_PORT,
              hostPort: port,
              protocol: 'tcp',
              hostIp: '127.0.0.1',
            },
          ],
          limits: { cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 },
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: role, ...instanceLabel(instance) }),
          readOnlyRootFs: true,
          dropAllCapabilities: true,
          noNewPrivileges: true,
        });
        try {
          await engine.startContainer(containerId);
          let disposing: Promise<void> | undefined;
          return {
            ...(role === PREVIEW_GATEWAY_ROLE || role === API_GATEWAY_ROLE
              ? {
                  dispose: () =>
                    (disposing ??= (async () => {
                      const info = await engine.inspectContainer(containerId);
                      if (
                        info.id !== containerId ||
                        info.labels['tpi.session'] !== sessionId ||
                        info.labels[ROLE_LABEL_KEY] !== role ||
                        info.labels[GATEWAY_INSTANCE_LABEL_KEY] !== instance
                      ) {
                        throw new PortError(
                          'denied',
                          'Preview gateway ownership changed before cleanup.',
                        );
                      }
                      await engine.removeContainer(containerId, { force: true });
                      const networks = await engine.listNetworks({
                        labels: sessionLabels(sessionId, {
                          [ROLE_LABEL_KEY]: `${role}-network`,
                          ...instanceLabel(instance),
                        }),
                      });
                      const network = networks.find(
                        (item) =>
                          item.name === names.network &&
                          item.labels['tpi.session'] === sessionId &&
                          item.labels[ROLE_LABEL_KEY] === `${role}-network` &&
                          item.labels[GATEWAY_INSTANCE_LABEL_KEY] === instance,
                      );
                      if (network === undefined)
                        throw new PortError(
                          'denied',
                          'Preview gateway network ownership changed before cleanup.',
                        );
                      await engine.removeNetwork(network.id);
                    })()),
                }
              : {}),
            containerId,
            port,
            internal: {
              host: names.container,
              port: EDITOR_GATEWAY_CONTAINER_PORT,
              sessionId,
              network: names.network,
            },
          };
        } catch (error) {
          lastError = error;
          await engine.removeContainer(containerId, { force: true }).catch(() => undefined);
          // The port was free when picked but taken before docker bound it: pick again.
          if (!PORT_TAKEN.test(messageOf(error))) throw error;
        }
      }
      throw lastError;
    },
  };
}

/** Backward-compatible editor gateway factory (legacy naming for existing sessions). */
export function createDockerEditorGateway(deps: DockerGatewayDeps) {
  return createDockerGatewayByRole(EDITOR_GATEWAY_ROLE, deps, true);
}

/** Preview gateway factory using the same hardened image and policy. */
export function createDockerPreviewGateway(deps: DockerGatewayDeps) {
  return createDockerGatewayByRole(PREVIEW_GATEWAY_ROLE, deps, false);
}

/** API gateway factory: un tercer rol con los mismos recursos acotados y su propio dispose. */
export function createDockerApiGateway(deps: DockerGatewayDeps) {
  return createDockerGatewayByRole(API_GATEWAY_ROLE, deps, false);
}
