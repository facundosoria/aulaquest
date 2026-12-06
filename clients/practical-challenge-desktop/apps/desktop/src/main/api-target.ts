import { toolchainFamily } from '@tpi/core';
import type { Stack } from '@tpi/contracts';
import type { ApiLanguage, ApiTargetRole } from '../shared/api';
import { egressResourceNames } from './adapters/docker-egress-gateway';

/** Destino que el stack declara de antemano (componente v2 `HTTP_SERVICE`): alias y puerto. */
export interface DeclaredApiTarget {
  readonly host: string;
  readonly port: number;
}

/**
 * Un componente del desafío tal como lo necesita la pestaña API: quién es, qué lenguaje corre, cómo
 * reconocer su contenedor y, si el stack lo declara, su puerto. Se deriva únicamente del stack (jamás
 * del renderer). Sin puerto declarado el destino sale de los listeners de su contenedor.
 */
export interface ApiTargetSpec {
  /** Alias del componente (en v1, el del toolchain). Identifica el destino de punta a punta. */
  readonly id: string;
  /** Nombre legible: el `display_name` del contrato o, si no llegó, el id. */
  readonly name: string;
  readonly role: ApiTargetRole;
  readonly language: ApiLanguage | undefined;
  readonly framework: string | undefined;
  /** Carpeta del componente dentro del workspace (`/workspace/api-alumnos`); en v1, la del toolchain. */
  readonly workdir: string;
  /** Imagen del toolchain: sólo sirve para reconocer el contenedor cuando no hay otro dato (v1). */
  readonly image: string;
  /** Puerto declarado por un componente v2 `HTTP_SERVICE`; ausente en v1 y en consola. */
  readonly declared?: DeclaredApiTarget;
  /** Ruta del documento OpenAPI que el componente declara; ausente significa probar las usuales. */
  readonly openapiPath?: string;
  /** Puertos de los demás componentes: nunca son la API de éste. */
  readonly excludedPorts: readonly number[];
}

/** Lo que la pestaña API sabe del desafío: la sesión y la lista de componentes. */
export interface ApiAssociation {
  readonly sessionId: string;
  readonly attemptKey: string | undefined;
  readonly internalNetwork: string;
  /** Todos los componentes en el orden de la composición, backends y fronts. */
  readonly targets: readonly ApiTargetSpec[];
}

/** Los destinos a los que se les puede pegar: los backends. */
export const backendsOf = (association: ApiAssociation): readonly ApiTargetSpec[] =>
  association.targets.filter((target) => target.role === 'backend');

const LANGUAGE_OF_FAMILY: Readonly<Record<string, ApiLanguage | undefined>> = {
  maven: 'java',
  dotnet: 'csharp',
  node: 'node',
};

/** Lo que Practical conoce de la tecnología (`technology_id`) tiene prioridad sobre la herramienta. */
const LANGUAGE_OF_TECHNOLOGY: Readonly<Record<string, ApiLanguage | undefined>> = {
  java: 'java',
  csharp: 'csharp',
  javascript: 'node',
  typescript: 'node',
  node: 'node',
};

type Toolchain = Stack['toolchains'][number];

/**
 * El lenguaje de un componente. En v1 sólo Java y C# cuentan como backend (un desafío de JavaScript o
 * TypeScript solo no tiene pestaña, como siempre). En v2 el rol viene declarado, así que un backend Node
 * también la tiene.
 */
function languageOf(toolchain: Toolchain, v2: boolean): ApiLanguage | undefined {
  const technology = toolchain.technologyId?.toLowerCase();
  const declared = technology === undefined ? undefined : LANGUAGE_OF_TECHNOLOGY[technology];
  const fromFamily = LANGUAGE_OF_FAMILY[toolchainFamily(toolchain)];
  const language = declared ?? fromFamily;
  if (language === 'node' && !v2) return undefined;
  return language;
}

const sameAlias = (a: string, b: string | undefined): boolean =>
  b !== undefined && a.toLowerCase() === b.toLowerCase();

/** v2: el puerto del componente `HTTP_SERVICE` (el marcado `preview`, o el primero declarado). */
function declaredTarget(stack: Stack, toolchain: Toolchain): DeclaredApiTarget | undefined {
  if (stack.schemaVersion !== 2 || toolchain.component?.mode !== 'HTTP_SERVICE') return undefined;
  const eligible = stack.ports.filter((port) => sameAlias(toolchain.alias, port.toolchain));
  const chosen = eligible.find((port) => port.preview === true) ?? eligible[0];
  return chosen === undefined ? undefined : { host: toolchain.alias, port: chosen.containerPort };
}

function specOf(stack: Stack, toolchain: Toolchain, role: ApiTargetRole): ApiTargetSpec {
  const v2 = stack.schemaVersion === 2;
  const declared = role === 'backend' ? declaredTarget(stack, toolchain) : undefined;
  const openapiPath = toolchain.api?.openapiPath;
  return {
    id: toolchain.alias,
    name: toolchain.displayName ?? toolchain.alias,
    role,
    language: languageOf(toolchain, v2) ?? (role === 'frontend' ? 'node' : undefined),
    framework: toolchain.framework,
    workdir: toolchain.workdir,
    image: toolchain.image,
    ...(declared === undefined ? {} : { declared }),
    ...(openapiPath === undefined ? {} : { openapiPath }),
    excludedPorts: stack.ports
      .filter((port) => port.toolchain === undefined || !sameAlias(toolchain.alias, port.toolchain))
      .map((port) => port.containerPort),
  };
}

/**
 * La pestaña API aparece en todo desafío con al menos un backend con API: Java o C# (v1 o v2) y, en v2,
 * también Node. Depende de lo que hace el programa del alumno, no del stack. No aparece en JS solo, TS
 * solo (v1), SQL ni front solo. Un desafío con varios componentes lista a todos: cada backend es un
 * destino y cada front se muestra sin API propia.
 */
export function resolveApiAssociation(
  stack: Stack,
  sessionId: string,
  attemptKey?: string,
): ApiAssociation | undefined {
  const v2 = stack.schemaVersion === 2;
  const targets: ApiTargetSpec[] = [];
  for (const toolchain of stack.toolchains) {
    const frontend = toolchain.component?.function === 'FRONTEND';
    if (!frontend && languageOf(toolchain, v2) !== undefined) {
      targets.push(specOf(stack, toolchain, 'backend'));
    } else if (frontend) {
      targets.push(specOf(stack, toolchain, 'frontend'));
    }
  }
  if (!targets.some((target) => target.role === 'backend')) return undefined;
  return {
    sessionId,
    attemptKey,
    internalNetwork: egressResourceNames(sessionId).internal,
    targets,
  };
}
