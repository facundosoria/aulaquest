import type { Stack } from '@tpi/contracts';

/**
 * The aliases of a stack's components in the order they can start: every component comes after the
 * ones it `depends_on`. Components with no dependency between them keep their declared order. A v1
 * stack, or a v2 one without `depends_on`, is returned as declared. (The parser already rejects a
 * cycle or an unknown dependency; a stack that slipped through gets the remaining ones appended.)
 */
export function componentStartOrder(stack: Pick<Stack, 'toolchains'>): readonly string[] {
  const pending = stack.toolchains.map((toolchain) => ({
    alias: toolchain.alias,
    after: (toolchain.dependsOn ?? []).map((dependency) => dependency.componentId.toLowerCase()),
  }));
  const ordered: string[] = [];
  const started = new Set<string>();
  while (pending.length > 0) {
    const index = pending.findIndex((entry) => entry.after.every((id) => started.has(id)));
    const [next] = pending.splice(index === -1 ? 0 : index, 1);
    if (next === undefined) break;
    ordered.push(next.alias);
    started.add(next.alias.toLowerCase());
  }
  return ordered;
}

/**
 * The components a `RUN` of `toolchain` waits for before it starts: every `depends_on` target that
 * runs as a server, once (an `HTTP_API` and a `START_AFTER` on the same target wait together). A
 * `START_AFTER` on a `CONSOLE` component still orders the components, but there is nothing to wait
 * for at run time: a console program has no readiness and the composition never starts one.
 */
export function awaitedDependenciesOf(
  stack: Pick<Stack, 'toolchains'>,
  toolchain: Pick<Stack['toolchains'][number], 'dependsOn'>,
): readonly string[] {
  const awaited: string[] = [];
  for (const { componentId } of toolchain.dependsOn ?? []) {
    const target = stack.toolchains.find(
      (candidate) => candidate.alias.toLowerCase() === componentId.toLowerCase(),
    );
    if (target?.component?.mode === 'CONSOLE') continue;
    if (awaited.some((alias) => alias.toLowerCase() === componentId.toLowerCase())) continue;
    awaited.push(componentId);
  }
  return awaited;
}
