import { describe, expect, it } from 'vitest';
import type { IdeImageSource } from '../adapters/docker-ide-provider';
import { buildTutorialRuntimeOptions, readIncludeNodeAndCsharpArgument } from './tutorial-wiring';

const image: IdeImageSource = {
  resolve: () => Promise.resolve('repo@sha256:' + 'a'.repeat(64)),
};

const FORBIDDEN_KEYS = [
  'telemetry',
  'tutor',
  'assistant',
  'chats',
  'gitControl',
  'apiGatewayUrl',
] as const;

describe('buildTutorialRuntimeOptions', () => {
  const base = {
    image,
    egressImage: image,
    editorGatewayImage: image,
    packaged: true,
    ideLanguage: () => 'es',
    onWarning: () => undefined,
  };

  it('names none of the real assessment wiring, even when the build has every relay', () => {
    const options = buildTutorialRuntimeOptions({
      ...base,
      editorRelay: () => Promise.resolve(undefined),
      editorRelayJoin: {
        containerId: () => Promise.resolve('c1'),
        relayNeeded: () => Promise.resolve(true),
      },
      previewGateway: { upstreamHost: 'node', upstreamPort: 4200 },
    });
    const keys = Object.keys(options);
    for (const key of FORBIDDEN_KEYS) {
      expect(keys).not.toContain(key);
    }
    expect(options.developmentEgressException).toBe(false);
    expect(options.packaged).toBe(true);
    // No backend by design: the empty allowlist is not a broken API_GATEWAY_URL to warn about.
    expect(options.withoutBackend).toBe(true);
  });

  it('shares only the images, the language, the warnings and the relay of this build', () => {
    const minimal = buildTutorialRuntimeOptions(base);
    expect(Object.keys(minimal).sort()).toEqual(
      [
        'developmentEgressException',
        'editorGatewayImage',
        'egressImage',
        'ideLanguage',
        'image',
        'onWarning',
        'packaged',
        'withoutBackend',
      ].sort(),
    );
    expect(minimal.image).toBe(image);
    expect(minimal.egressImage).toBe(image);
    expect(minimal.editorGatewayImage).toBe(image);
  });

  it('passes the relay options through only when the build has them', () => {
    const relay = () => Promise.resolve(undefined);
    const options = buildTutorialRuntimeOptions({ ...base, editorRelay: relay });
    expect(options.editorRelay).toBe(relay);
    expect(options).not.toHaveProperty('editorRelayJoin');
    expect(options).not.toHaveProperty('previewGateway');
  });
});

describe('readIncludeNodeAndCsharpArgument', () => {
  it('accepts exactly one boolean', () => {
    expect(readIncludeNodeAndCsharpArgument([true])).toBe(true);
    expect(readIncludeNodeAndCsharpArgument([false])).toBe(false);
  });

  it.each([
    ['no argument', []],
    ['two arguments', [true, false]],
    ['a string', ['true']],
    ['a number', [1]],
    ['null', [null]],
    ['an object', [{ include: true }]],
    ['undefined', [undefined]],
  ])('refuses %s', (_name, args) => {
    expect(() => readIncludeNodeAndCsharpArgument(args)).toThrow(
      'The Node and C# choice is one boolean.',
    );
  });
});
