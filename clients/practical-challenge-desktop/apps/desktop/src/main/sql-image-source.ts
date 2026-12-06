import { join } from 'node:path';
import { parseStack, stackFromWire, type Stack } from '@tpi/contracts';
import type { SqlImageSource } from './adapters/sql-environment';

/** The only runner image the stack carries today. */
export const SQL_RUNNER_NAME = 'sql';

const NO_SOURCE =
  'The SQL runner image has no source in this build (set TPI_SQL_IMAGE_CONTEXT to a Sandbox checkout in development).';

/**
 * The delivered stack, parsed from the wire. A stack that cannot be parsed yields `undefined`: the SQL
 * runtime then falls back to the development source or to `not-published`, exactly as before.
 */
export function sqlStackOf(wire: unknown): Stack | undefined {
  if (wire === undefined) return undefined;
  const parsed = parseStack(stackFromWire(wire));
  return parsed.ok ? parsed.value : undefined;
}

/** The SQL runner image declared by the stack, if any. */
export function sqlRunnerImageOfStack(stack: Stack | undefined): string | undefined {
  return stack?.runnerImages?.find((runner) => runner.name.toLowerCase() === SQL_RUNNER_NAME)
    ?.image;
}

/** Where the SQL runtime gets its image from: the delivered stack wins, then the build fallback. */
export function sqlImageSourceOfStack(stack: Stack | undefined): SqlImageSource | undefined {
  const image = sqlRunnerImageOfStack(stack);
  return image === undefined ? undefined : { kind: 'registry', reference: image };
}

/** The source this build can use when the paired stack carries no SQL runner image. */
export function sqlFallbackSourceOf(
  packaged: boolean,
  context: string | undefined,
): SqlImageSource {
  if (!packaged && context !== undefined && context !== '') {
    return {
      kind: 'local-build',
      contextDir: context,
      dockerfile: join(context, 'images', 'sql-h2', 'Dockerfile'),
    };
  }
  return { kind: 'not-published', detail: NO_SOURCE };
}
