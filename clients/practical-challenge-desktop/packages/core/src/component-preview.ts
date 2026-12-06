import type { ComponentRole, PortMapping, Stack } from '@tpi/contracts';
import { componentStartOrder } from './component-order';

/** A preview target: the port it opens and the component that declares it. */
export interface PreviewDeclaration {
  readonly port: Stack['ports'][number];
  /** The route the component declares (`preview_path`); absent means the application root. */
  readonly path?: string | undefined;
  /** The alias of the component that owns the port. */
  readonly alias: string;
  /** What kind of server the component runs; absent on a v1 stack. */
  readonly mode?: ComponentRole['mode'] | undefined;
}

/** The component a port belongs to; a v1 stack has none. */
function componentOf(
  stack: Pick<Stack, 'toolchains'>,
  port: PortMapping,
): Stack['toolchains'][number] | undefined {
  return stack.toolchains.find(
    (toolchain) => toolchain.alias.toLowerCase() === port.toolchain?.toLowerCase(),
  );
}

/**
 * The port whose server the student previews when the stack names one. An explicit `preview` flag
 * names it, whichever kind of server flags it. Without a flag a v2 stack previews the only browser dev server, and when
 * there is none, the only backend that declares the page it opens (`preview_path`): a Spring
 * component alone in the composition is previewable at its Swagger UI, and a CONSOLE component
 * never confirms one. No candidate, or several and none flagged, keeps the preview unavailable:
 * guessing one would be wrong. A v1 stack keeps its rule: the first port a toolchain owns.
 */
function declaredPreviewPort(
  stack: Pick<Stack, 'schemaVersion' | 'ports' | 'toolchains'>,
): Stack['ports'][number] | undefined {
  if (stack.schemaVersion === 1) return stack.ports.find((port) => port.toolchain !== undefined);
  const flagged = stack.ports.find((port) => port.preview === true);
  if (flagged !== undefined) return flagged;
  const devServers = stack.ports.filter(
    (port) => componentOf(stack, port)?.component?.mode === 'BROWSER_DEV_SERVER',
  );
  if (devServers.length > 0) return devServers.length === 1 ? devServers[0] : undefined;
  const declaredRoutes = stack.ports.filter(
    (port) => componentOf(stack, port)?.previewPath !== undefined,
  );
  return declaredRoutes.length === 1 ? declaredRoutes[0] : undefined;
}

type PreviewStack = Pick<Stack, 'schemaVersion' | 'ports' | 'toolchains'>;

function declarationOf(stack: PreviewStack, port: PortMapping): PreviewDeclaration | undefined {
  const owner = componentOf(stack, port);
  if (owner === undefined) return undefined;
  return {
    port,
    alias: owner.alias,
    ...(owner.component === undefined ? {} : { mode: owner.component.mode }),
    ...(owner.previewPath === undefined ? {} : { path: owner.previewPath }),
  };
}

/**
 * Every preview the stack declares, in component start order. A v2 stack lists each flagged port
 * (at most one per component); with no flag it keeps the fallbacks of `declaredPreviewPort`, a list of
 * zero or one. A v1 stack previews the first port a toolchain owns, at the application root.
 */
export function previewTargetsOf(stack: PreviewStack): readonly PreviewDeclaration[] {
  if (stack.schemaVersion === 1) {
    const port = stack.ports.find((candidate) => candidate.toolchain !== undefined);
    const owner = port === undefined ? undefined : componentOf(stack, port);
    return port === undefined || owner === undefined ? [] : [{ port, alias: owner.alias }];
  }
  const flagged = stack.ports.filter((port) => port.preview === true);
  const ports = flagged.length > 0 ? flagged : [declaredPreviewPort(stack)];
  const order = componentStartOrder(stack).map((alias) => alias.toLowerCase());
  return ports
    .flatMap((port) => {
      const declaration = port === undefined ? undefined : declarationOf(stack, port);
      return declaration === undefined ? [] : [declaration];
    })
    .map((declaration) => ({
      declaration,
      index: order.indexOf(declaration.alias.toLowerCase()),
    }))
    .sort((a, b) => a.index - b.index)
    .map(({ declaration }) => declaration);
}
