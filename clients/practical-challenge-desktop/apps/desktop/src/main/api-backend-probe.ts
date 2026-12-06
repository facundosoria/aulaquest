import { isIP } from 'node:net';
import {
  ROLE_LABEL_KEY,
  sessionLabels,
  type ContainerEnginePort,
  type ContainerInfo,
} from '@tpi/core';
import { parseListeningPorts } from './listener-table';
import { ALIAS_LABEL_KEY } from './adapters/docker-toolchain-executor';

/** Dónde buscar un backend: la sesión, su red interna y cómo reconocer el contenedor de ese componente. */
export interface ApiBackendScope {
  readonly sessionId: string;
  readonly internalNetwork: string;
  /** Alias del componente: el contenedor lo declara en la etiqueta `tpi.alias`. */
  readonly alias: string;
  /** Imagen del componente, sólo para un contenedor sin etiqueta de alias (corrida de una versión anterior). */
  readonly image: string;
  /**
   * Con un solo backend la imagen alcanza para reconocer el contenedor, como siempre. Con varios, dos
   * pueden compartir imagen: sin etiqueta de alias el contenedor no se le atribuye a ninguno.
   */
  readonly matchByImage: boolean;
  /** Puertos que nunca son la API (los de los demás componentes). */
  readonly excludedPorts: readonly number[];
}

/** Un puerto en el que escucha el programa del alumno, alcanzable desde la red interna. */
export interface BackendListener {
  readonly id: string;
  /** IP del contenedor en la red interna: una ejecución de consola no tiene alias de red. */
  readonly host: string;
  readonly port: number;
}

/** Lo único que el controller necesita saber del contenedor del backend. */
export interface ApiBackendProbe {
  listeners(scope: ApiBackendScope): Promise<readonly BackendListener[]>;
}

const INSPECT_TIMEOUT_MS = 5_000;
const MAX_OUTPUT_BYTES = 65_536;
const TOOLCHAIN_ROLE = 'toolchain';

const repositoryOf = (image: string): string => image.split('@')[0] ?? image;

function isBackendContainer(info: ContainerInfo, scope: ApiBackendScope): boolean {
  if (info.state !== 'running' || info.labels[ROLE_LABEL_KEY] !== TOOLCHAIN_ROLE) return false;
  const alias = info.labels[ALIAS_LABEL_KEY];
  // El alias etiquetado manda: un contenedor de otro componente nunca es éste, aunque comparta imagen.
  if (alias !== undefined) return alias.toLowerCase() === scope.alias.toLowerCase();
  return (
    scope.matchByImage &&
    (scope.image === info.image || repositoryOf(scope.image) === repositoryOf(info.image))
  );
}

/**
 * Inspección acotada de los listeners de los contenedores de toolchain del backend de la sesión,
 * con `/proc/net/tcp` y `/proc/net/tcp6` (sin shell, un ejecutable fijo). Sólo lee: nunca
 * arranca ni detiene nada. Cualquier falla devuelve "sin listeners": el caller vuelve a preguntar.
 */
export function createEngineBackendProbe(engine: ContainerEnginePort): ApiBackendProbe {
  async function readTable(sessionId: string, containerId: string): Promise<string> {
    let output = '';
    const state = { overflow: false };
    const attached = await engine.attachProcess({
      containerId,
      sessionId,
      command: ['/bin/cat', '/proc/net/tcp', '/proc/net/tcp6'],
      onStdout: (chunk) => {
        if (Buffer.byteLength(output) + Buffer.byteLength(chunk) > MAX_OUTPUT_BYTES)
          state.overflow = true;
        else output += chunk;
      },
      onStderr: () => undefined,
    });
    const timer = setTimeout(() => {
      attached.stop();
    }, INSPECT_TIMEOUT_MS);
    try {
      const result = await attached.done;
      // `cat` sale con error si falta una de las dos tablas (un contenedor sin IPv6, por ejemplo) y
      // aun así imprime la otra: con salida útil se la aprovecha en vez de descartar los listeners IPv4.
      return !state.overflow && (result.exitCode === 0 || output !== '') ? output : '';
    } finally {
      clearTimeout(timer);
      attached.stop();
    }
  }

  async function inspect(
    scope: ApiBackendScope,
    listed: ContainerInfo,
  ): Promise<readonly BackendListener[]> {
    // El listado puede no traer las direcciones: se lee el contenedor entero y se revalida.
    const info = await engine.inspectContainer(listed.id);
    const host = info.addresses?.[scope.internalNetwork];
    if (!isBackendContainer(info, scope)) return [];
    if (host === undefined || isIP(host) !== 4 || host.startsWith('127.')) return [];
    const table = await readTable(scope.sessionId, info.id);
    return parseListeningPorts(table)
      .filter((port) => !scope.excludedPorts.includes(port))
      .map((port) => ({ id: `${info.id.slice(0, 12)}:${String(port)}`, host, port }));
  }

  return {
    async listeners(scope) {
      try {
        const containers = await engine.listContainers({
          labels: sessionLabels(scope.sessionId, { [ROLE_LABEL_KEY]: TOOLCHAIN_ROLE }),
        });
        const found = await Promise.all(
          containers
            .filter((info) => isBackendContainer(info, scope))
            .map((info) => inspect(scope, info).catch(() => [])),
        );
        return found.flat();
      } catch {
        return [];
      }
    },
  };
}
