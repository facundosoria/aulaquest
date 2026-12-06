import { mkdir, mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { checkLayerParity, extractDigest, parseStackConfiguration } from './check-layer-parity.mjs';

let tempDirs = [];

afterEach(async () => {
  await Promise.all(tempDirs.splice(0).map((dir) => rm(dir, { recursive: true, force: true })));
});

async function makeTempDir() {
  const dir = await mkdtemp(join(tmpdir(), 'tpi-parity-test-'));
  tempDirs.push(dir);
  return dir;
}

const DIGEST_MAVEN = 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa';
const DIGEST_NODE = 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb';
const LAYER_MAVEN_ARM = '1111111111111111111111111111111111111111111111111111111111111111';
const LAYER_MAVEN_X86 = '2222222222222222222222222222222222222222222222222222222222222222';
const LAYER_NODE_ARM = '3333333333333333333333333333333333333333333333333333333333333333';
const LAYER_NODE_X86 = '4444444444444444444444444444444444444444444444444444444444444444';

function makeManifest({ arch, family, toolchainImage, layerSha }) {
  return {
    schemaVersion: 2,
    stackId: `${family}-${toolchainImage.split('@sha256:')[1]}`,
    arch,
    family,
    toolchainImage,
    templates: [],
    layer: { sha256: layerSha, size: 1024 },
    keyId: 'dev-only',
    signature: 'mock-sig',
  };
}

describe('extractDigest', () => {
  it('extracts digest from full image reference with @sha256:', () => {
    expect(extractDigest(`maven:3.9-eclipse-temurin-21@sha256:${DIGEST_MAVEN}`)).toBe(DIGEST_MAVEN);
  });

  it('extracts digest from sha256: prefix', () => {
    expect(extractDigest(`sha256:${DIGEST_NODE}`)).toBe(DIGEST_NODE);
  });

  it('extracts raw 64-hex string and normalizes to lowercase', () => {
    expect(extractDigest(DIGEST_MAVEN.toUpperCase())).toBe(DIGEST_MAVEN);
  });

  it('returns null for unpinned or invalid strings', () => {
    expect(extractDigest('maven:latest')).toBeNull();
    expect(extractDigest('node:22')).toBeNull();
    expect(extractDigest(123)).toBeNull();
    expect(extractDigest(null)).toBeNull();
  });
});

describe('parseStackConfiguration', () => {
  it('parses array of image strings', async () => {
    const list = [`maven:3.9@sha256:${DIGEST_MAVEN}`, `node:22@sha256:${DIGEST_NODE}`];
    const parsed = await parseStackConfiguration(list);
    expect(parsed).toHaveLength(2);
    expect(parsed[0].digest).toBe(DIGEST_MAVEN);
    expect(parsed[1].digest).toBe(DIGEST_NODE);
  });

  it('parses toolchains array config', async () => {
    const config = {
      toolchains: [
        { alias: 'maven', image: `temurin:21@sha256:${DIGEST_MAVEN}` },
        { alias: 'node', image: `node:22@sha256:${DIGEST_NODE}` },
      ],
    };
    const parsed = await parseStackConfiguration(config);
    expect(parsed).toHaveLength(2);
    expect(parsed[0].family).toBe('maven');
    expect(parsed[0].digest).toBe(DIGEST_MAVEN);
  });

  it('parses languages map config', async () => {
    const config = {
      languages: {
        java: { image: `java@sha256:${DIGEST_MAVEN}` },
        typescript: { image: `node@sha256:${DIGEST_NODE}` },
      },
    };
    const parsed = await parseStackConfiguration(config);
    expect(parsed).toHaveLength(2);
    expect(parsed[0].family).toBe('java');
    expect(parsed[0].digest).toBe(DIGEST_MAVEN);
  });

  it('parses JSON string config', async () => {
    const json = JSON.stringify([`tool@sha256:${DIGEST_MAVEN}`]);
    const parsed = await parseStackConfiguration(json);
    expect(parsed).toHaveLength(1);
    expect(parsed[0].digest).toBe(DIGEST_MAVEN);
  });

  it('throws on unpinned image reference', async () => {
    await expect(parseStackConfiguration(['unpinned-image'])).rejects.toThrow(
      'Invalid or unpinned toolchain image reference',
    );
  });

  it('throws on empty config', async () => {
    await expect(parseStackConfiguration([])).rejects.toThrow(
      'No toolchains found in stack configuration',
    );
  });
});

describe('checkLayerParity', () => {
  it('succeeds when all toolchains have valid manifests for both aarch64 and x86_64', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;

    // Create manifest directory structure: manifests/{arch}/{digest}.json
    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });

    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(true);
    expect(result.errors).toHaveLength(0);
    expect(result.checked).toHaveLength(1);
    expect(result.checked[0].arches).toEqual(['aarch64', 'x86_64']);
  });

  it('fails when a toolchain has no layer for one arch (e.g. x86_64 missing)', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(false);
    expect(result.errors.length).toBeGreaterThan(0);
    expect(result.errors[0]).toContain('Missing layer manifest');
    expect(result.errors[0]).toContain('x86_64');
  });

  it('fails when manifest contains a different toolchain digest than configured', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;
    const differentImg = `maven:3.9@sha256:${DIGEST_NODE}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });

    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: differentImg, // differs!
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(false);
    expect(result.errors.some((e) => e.includes('differs from configured digest'))).toBe(true);
  });

  it('fails when toolchain digests differ between architectures', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;
    const otherImg = `maven:3.9@sha256:${DIGEST_NODE}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });

    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: otherImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(false);
    expect(result.errors.length).toBeGreaterThan(0);
  });

  it('fails when referenced blob file does not exist in blobs directory', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });
    await mkdir(join(baseDir, 'blobs'), { recursive: true });

    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(false);
    expect(result.errors.some((e) => e.includes('blob file is missing'))).toBe(true);
  });

  it('succeeds when blob file exists in blobs directory', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });
    await mkdir(join(baseDir, 'blobs'), { recursive: true });

    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    await writeFile(join(baseDir, 'blobs', LAYER_MAVEN_ARM), 'layer-arm');
    await writeFile(join(baseDir, 'blobs', LAYER_MAVEN_X86), 'layer-x86');

    const result = await checkLayerParity({
      config: [mavenImg],
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(true);
  });

  it('succeeds for multi-toolchain composite stack when both maven and node have parity', async () => {
    const baseDir = await makeTempDir();
    const mavenImg = `maven:3.9@sha256:${DIGEST_MAVEN}`;
    const nodeImg = `node:22@sha256:${DIGEST_NODE}`;

    await mkdir(join(baseDir, 'manifests', 'aarch64'), { recursive: true });
    await mkdir(join(baseDir, 'manifests', 'x86_64'), { recursive: true });

    // Maven
    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_MAVEN}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'maven',
          toolchainImage: mavenImg,
          layerSha: LAYER_MAVEN_X86,
        }),
      ),
    );

    // Node
    await writeFile(
      join(baseDir, 'manifests', 'aarch64', `${DIGEST_NODE}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'aarch64',
          family: 'node',
          toolchainImage: nodeImg,
          layerSha: LAYER_NODE_ARM,
        }),
      ),
    );
    await writeFile(
      join(baseDir, 'manifests', 'x86_64', `${DIGEST_NODE}.json`),
      JSON.stringify(
        makeManifest({
          arch: 'x86_64',
          family: 'node',
          toolchainImage: nodeImg,
          layerSha: LAYER_NODE_X86,
        }),
      ),
    );

    const result = await checkLayerParity({
      config: {
        toolchains: [
          { alias: 'maven', image: mavenImg },
          { alias: 'node', image: nodeImg },
        ],
      },
      manifestsDir: baseDir,
    });

    expect(result.ok).toBe(true);
    expect(result.checked).toHaveLength(2);
  });
});
