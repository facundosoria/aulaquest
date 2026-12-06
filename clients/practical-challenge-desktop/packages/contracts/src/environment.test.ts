import { describe, expect, it } from 'vitest';
import { publicEnvironmentSchema } from './environment';

const D = 'a'.repeat(64);
const REF = `ghcr.io/org/tpi-java@sha256:${D}`;

const body = (overrides: Record<string, unknown> = {}): Record<string, unknown> => ({
  image_ref: `ghcr.io/org/tpi-desktop@sha256:${D}`,
  requirements: {
    minimum: { ram_gb: 8, disk_gb: 20, cpu_cores: 4 },
    recommended: { ram_gb: 16, disk_gb: 40, cpu_cores: 8 },
    docker_version: '24.0',
    windows_build: 19045,
  },
  install_commands: { windows: 'iwr ...', linux: 'curl ...' },
  open_commands: null,
  toolchains: {
    java: { status: 'ready', image_ref: REF },
    node: { status: 'not-configured', missing_property: 'node.image' },
    csharp: { status: 'not-configured' },
  },
  ...overrides,
});

const toolchainsWith = (java: unknown): Record<string, unknown> => ({
  toolchains: {
    java,
    node: { status: 'not-configured' },
    csharp: { status: 'not-configured' },
  },
});

describe('publicEnvironmentSchema', () => {
  it('accepts every key the endpoint returns', () => {
    expect(publicEnvironmentSchema.safeParse(body()).success).toBe(true);
  });

  it('accepts an unpublished desktop image and absent command blocks', () => {
    const parsed = publicEnvironmentSchema.safeParse(
      body({ image_ref: null, install_commands: null, open_commands: null }),
    );
    expect(parsed.success).toBe(true);
  });

  it.each([
    ['a tag without digest', 'maven:3.9-eclipse-temurin-21'],
    ['a bare sha256', `sha256:${D}`],
    ['a repository that starts with a dash', `-evil@sha256:${D}`],
    ['a digest that is too short', `maven@sha256:${'a'.repeat(63)}`],
  ])('rejects a toolchain image that is %s', (_name, imageRef) => {
    const parsed = publicEnvironmentSchema.safeParse(
      body(toolchainsWith({ status: 'ready', image_ref: imageRef })),
    );
    expect(parsed.success).toBe(false);
  });

  it('rejects a desktop image that is not pinned', () => {
    expect(publicEnvironmentSchema.safeParse(body({ image_ref: `sha256:${D}` })).success).toBe(
      false,
    );
  });

  it('rejects an unknown key at the top level', () => {
    expect(publicEnvironmentSchema.safeParse(body({ surprise: 1 })).success).toBe(false);
  });

  it('rejects an unknown key inside a toolchain', () => {
    const parsed = publicEnvironmentSchema.safeParse(
      body(toolchainsWith({ status: 'ready', image_ref: REF, extra: true })),
    );
    expect(parsed.success).toBe(false);
  });

  it('rejects a ready toolchain without an image', () => {
    const parsed = publicEnvironmentSchema.safeParse(body(toolchainsWith({ status: 'ready' })));
    expect(parsed.success).toBe(false);
  });

  it('rejects a missing_property that is not a short plain name', () => {
    const parsed = publicEnvironmentSchema.safeParse(
      body(toolchainsWith({ status: 'not-configured', missing_property: 'a value; rm -rf' })),
    );
    expect(parsed.success).toBe(false);
  });
});
