import { describe, expect, it } from 'vitest';
import { parseStack, stackToWire } from '@tpi/contracts';
import {
  sqlFallbackSourceOf,
  sqlImageSourceOfStack,
  sqlRunnerImageOfStack,
  sqlStackOf,
} from './sql-image-source';

const SQL_IMAGE = `registro.example.invalid/aulaquest/sandbox-sql-h2@sha256:${'9'.repeat(64)}`;

function stackWire(runnerImages?: readonly { name: string; image: string }[]): unknown {
  return {
    schema_version: 1,
    toolchains: [],
    ...(runnerImages === undefined ? {} : { runner_images: runnerImages }),
    services: [],
    ports: [],
    network: { egress: 'NONE', hosts: [] },
  };
}

describe('SQL image source from the paired stack', () => {
  it('reads the pinned runner image from a v1 stack', () => {
    const stack = sqlStackOf(stackWire([{ name: 'sql', image: SQL_IMAGE }]));

    expect(stack).toBeDefined();
    expect(sqlRunnerImageOfStack(stack)).toBe(SQL_IMAGE);
    expect(sqlImageSourceOfStack(stack)).toEqual({ kind: 'registry', reference: SQL_IMAGE });
  });

  it('finds the runner name without caring about its case', () => {
    const stack = sqlStackOf(stackWire([{ name: 'SQL', image: SQL_IMAGE }]));

    expect(sqlRunnerImageOfStack(stack)).toBe(SQL_IMAGE);
  });

  it('returns nothing when the stack has no runner image', () => {
    const stack = sqlStackOf(stackWire());

    expect(stack?.runnerImages).toEqual([]);
    expect(sqlRunnerImageOfStack(stack)).toBeUndefined();
    expect(sqlImageSourceOfStack(stack)).toBeUndefined();
  });

  it('returns nothing when the delivered stack cannot be parsed', () => {
    expect(sqlStackOf({ schema_version: 1, toolchains: 'not-a-list' })).toBeUndefined();
  });

  it('keeps the development local build as the fallback when no stack image arrives', () => {
    const source = sqlFallbackSourceOf(false, 'C:/sandbox');
    expect(source).toMatchObject({ kind: 'local-build', contextDir: 'C:/sandbox' });
    if (source.kind === 'local-build') {
      expect(source.dockerfile.replaceAll('\\', '/')).toBe('C:/sandbox/images/sql-h2/Dockerfile');
    }
  });

  it('reports not-published for a packaged build with no delivered image', () => {
    expect(sqlFallbackSourceOf(true, 'C:/sandbox')).toMatchObject({
      kind: 'not-published',
    });
    expect(sqlFallbackSourceOf(false, undefined)).toMatchObject({ kind: 'not-published' });
  });

  it('round-trips the runner image through the wire', () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [],
      runnerImages: [{ name: 'sql', image: SQL_IMAGE }],
    });
    if (!parsed.ok) throw new Error('the fixture stack must be valid');
    const wire = stackToWire(parsed.value) as { runner_images?: unknown };

    expect(wire.runner_images).toEqual([{ name: 'sql', image: SQL_IMAGE }]);
  });
});
