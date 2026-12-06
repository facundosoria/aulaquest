import { describe, expect, it } from 'vitest';
import { MAVEN_IMAGE } from '../example-stack';
import { buildTutorialStack } from './tutorial-stack';

describe('buildTutorialStack', () => {
  it('builds the one-toolchain stack with the given digest', () => {
    const stack = buildTutorialStack(MAVEN_IMAGE);
    expect(stack.toolchains).toHaveLength(1);
    const [toolchain] = stack.toolchains;
    expect(toolchain?.alias).toBe('maven');
    expect(toolchain?.image).toBe(MAVEN_IMAGE);
    expect(toolchain?.workdir).toBe('/workspace');
    expect(toolchain?.kinds).toEqual(['BUILD', 'RUN', 'TEST']);
    expect(toolchain?.limits).toMatchObject({
      cpus: 2,
      memoryMb: 1536,
      timeoutSec: 600,
      pids: 512,
    });
  });

  it('keeps the network on the platform baseline with no extra hosts', () => {
    const stack = buildTutorialStack(MAVEN_IMAGE);
    expect(stack.network).toMatchObject({ egress: 'ALLOWLIST', hosts: [] });
  });

  it('rejects an image that is only a tag', () => {
    expect(() => buildTutorialStack('maven:3.9-eclipse-temurin-21')).toThrow(/tutorial stack/);
  });

  it('rejects an empty image reference', () => {
    expect(() => buildTutorialStack('')).toThrow(/tutorial stack/);
  });

  it('rejects a digest with the wrong length', () => {
    expect(() => buildTutorialStack(`maven@sha256:${'a'.repeat(10)}`)).toThrow(/tutorial stack/);
  });
});
