import { describe, expect, it } from 'vitest';
import { toolchainFamily } from './toolchain-family';

const DIGEST = `sha256:${'a'.repeat(64)}`;

describe('toolchainFamily', () => {
  it('is node for the alias node and for the official node image under any alias', () => {
    expect(toolchainFamily({ alias: 'node', image: `node@${DIGEST}` })).toBe('node');
    expect(toolchainFamily({ alias: 'Node', image: `maven@${DIGEST}` })).toBe('node');
    expect(toolchainFamily({ alias: 'frontend', image: `node@${DIGEST}` })).toBe('node');
  });

  it('recognises Maven explicitly and leaves unknown tools without Maven extractors', () => {
    expect(toolchainFamily({ alias: 'maven', image: `maven@${DIGEST}` })).toBe('maven');
    expect(toolchainFamily({ alias: 'jdk', image: `eclipse-temurin@${DIGEST}` })).toBe('unknown');
    expect(toolchainFamily({ alias: 'app', image: 'not an image' })).toBe('unknown');
    expect(toolchainFamily({ alias: 'nodejs', image: `node-red@${DIGEST}` })).toBe('unknown');
  });

  it('recognises the dotnet alias with a platform image and the official SDK image', () => {
    expect(toolchainFamily({ alias: 'dotnet', image: `registry.example/csharp@${DIGEST}` })).toBe(
      'dotnet',
    );
    expect(
      toolchainFamily({
        alias: 'backend',
        image: `mcr.microsoft.com/dotnet/sdk:10.0.401@${DIGEST}`,
      }),
    ).toBe('dotnet');
  });

  it('follows the runner profile a v2 component declares, whatever its alias and image', () => {
    expect(
      toolchainFamily({
        alias: 'api',
        image: `ghcr.io/example/tpi-dotnet-desktop@${DIGEST}`,
        runnerProfile: 'dotnet',
      }),
    ).toBe('dotnet');
    expect(toolchainFamily({ alias: 'web', image: `node@${DIGEST}`, runnerProfile: 'node' })).toBe(
      'node',
    );
    expect(
      toolchainFamily({ alias: 'api', image: `eclipse-temurin@${DIGEST}`, runnerProfile: 'maven' }),
    ).toBe('maven');
  });
});
