import { describe, expect, it } from 'vitest';
import { parsePinnedImage } from '@tpi/contracts';
import { MAVEN_IMAGE, NODE_IMAGE, loadExampleStack, type ExampleStackName } from './example-stack';

describe('example stack', () => {
  it('is a valid CON-400 stack with one Maven toolchain pinned by digest', () => {
    const stack = loadExampleStack();
    expect(stack.toolchains.map((t) => t.alias)).toEqual(['maven']);
    expect(parsePinnedImage(MAVEN_IMAGE).ok).toBe(true);
    expect(stack.toolchains[0]).toMatchObject({
      image: MAVEN_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
    });
    expect(stack.network).toEqual({ egress: 'ALLOWLIST', hosts: [] });
  });

  it('is the Maven stack unless the Node one is asked for', () => {
    expect(loadExampleStack('maven')).toEqual(loadExampleStack());
  });

  it('refuses to load a built-in stack that does not satisfy CON-400, and names it', () => {
    // A stack that is not valid at all stands in for a constant that stopped being valid.
    expect(() => loadExampleStack('broken' as ExampleStackName)).toThrow(
      /The built-in broken example stack is invalid/,
    );
  });
});

describe('Node example stack', () => {
  it('is a valid CON-400 stack with one node toolchain pinned by digest', () => {
    const stack = loadExampleStack('node');
    expect(stack.toolchains.map((t) => t.alias)).toEqual(['node']);
    expect(parsePinnedImage(NODE_IMAGE)).toMatchObject({ ok: true, value: { repository: 'node' } });
    expect(stack.toolchains[0]).toMatchObject({
      image: NODE_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
    });
    expect(stack.services).toEqual([]);
    expect(stack.ports).toEqual([
      {
        name: 'frontend',
        containerPort: 4200,
        hostPort: 4200,
        protocol: 'tcp',
        toolchain: 'node',
      },
    ]);
  });

  it('keeps the closed egress of the Maven stack: baseline registries only, no extra hosts', () => {
    expect(loadExampleStack('node').network).toEqual(loadExampleStack('maven').network);
    expect(loadExampleStack('node').network).toEqual({ egress: 'ALLOWLIST', hosts: [] });
  });
});
