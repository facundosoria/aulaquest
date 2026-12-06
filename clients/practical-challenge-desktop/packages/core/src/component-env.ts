import type { RunKind, Stack, Toolchain } from '@tpi/contracts';

/** What a frontend dev server reads to find the backends of its composition. */
export const SERVICE_URL_PREFIX = 'TPI_SERVICE_';
export const API_TARGET_ENV = 'TPI_API_TARGET';

interface Backend {
  readonly alias: string;
  readonly url: string;
}

/** `api-b` -> `TPI_SERVICE_API_B_URL`. Component ids are `[a-z][a-z0-9-]*`, so the name is a valid env key. */
function serviceUrlKey(alias: string): string {
  return `${SERVICE_URL_PREFIX}${alias.toUpperCase().replaceAll('-', '_')}_URL`;
}

/** The HTTP services of the stack, reachable by their component id on the session network. */
function backendsOf(stack: Pick<Stack, 'ports' | 'toolchains'>): readonly Backend[] {
  const backends: Backend[] = [];
  for (const toolchain of stack.toolchains) {
    if (toolchain.component?.mode !== 'HTTP_SERVICE') continue;
    const port = stack.ports.find(
      (mapping) => mapping.toolchain?.toLowerCase() === toolchain.alias.toLowerCase(),
    );
    if (port === undefined) continue;
    backends.push({
      alias: toolchain.alias,
      url: `http://${toolchain.alias}:${port.containerPort}`,
    });
  }
  return backends;
}

/**
 * The backend the frontend talks to by default: the only HTTP service it depends on; when it names
 * none, the only HTTP service of the stack. Several candidates (or none) pick nothing: guessing
 * between backends would be wrong, so the template reads `TPI_SERVICE_<ID>_URL` explicitly.
 */
function apiTargetOf(toolchain: Toolchain, backends: readonly Backend[]): Backend | undefined {
  const byAlias = new Map(backends.map((backend) => [backend.alias.toLowerCase(), backend]));
  const depended = new Map<string, Backend>();
  for (const dependency of toolchain.dependsOn ?? []) {
    const backend = byAlias.get(dependency.componentId.toLowerCase());
    if (backend !== undefined) depended.set(backend.alias, backend);
  }
  if (depended.size > 0) return depended.size === 1 ? [...depended.values()][0] : undefined;
  return backends.length === 1 ? backends[0] : undefined;
}

/**
 * The environment a v2 frontend dev server (`FRONTEND` / `BROWSER_DEV_SERVER`) gets on a `RUN`, so a
 * template never hardcodes a host: `TPI_SERVICE_<ID>_URL=http://<alias>:<port>` for each HTTP service
 * and `TPI_API_TARGET` for the one it talks to. Any other run, and any v1 stack, gets nothing. The
 * platform environment (HOME, proxy, profile) always wins over this on merge.
 */
export function componentRunEnvOf(
  stack: Pick<Stack, 'schemaVersion' | 'ports' | 'toolchains'>,
  toolchain: Toolchain,
  kind: RunKind,
): Readonly<Record<string, string>> {
  if (stack.schemaVersion !== 2 || kind !== 'RUN') return {};
  if (toolchain.component?.mode !== 'BROWSER_DEV_SERVER') return {};
  const backends = backendsOf(stack);
  if (backends.length === 0) return {};
  const env: Record<string, string> = {};
  for (const backend of backends) env[serviceUrlKey(backend.alias)] = backend.url;
  const target = apiTargetOf(toolchain, backends);
  if (target !== undefined) env[API_TARGET_ENV] = target.url;
  return env;
}
