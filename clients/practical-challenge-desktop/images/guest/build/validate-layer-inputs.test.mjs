import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import {
  main,
  parseCliArgs,
  parseTemplateItem,
  validateFamily,
  validateLayerInputs,
  validateTemplateUrl,
  validateToolchainImage,
} from './validate-layer-inputs.mjs';

let tempDirs = [];

afterEach(async () => {
  await Promise.all(tempDirs.splice(0).map((dir) => rm(dir, { recursive: true, force: true })));
});

async function makeTempDir() {
  const dir = await mkdtemp(join(tmpdir(), 'tpi-val-test-'));
  tempDirs.push(dir);
  return dir;
}

const VALID_SHA = '5c8a32d1ef84b3e8111111111111111111111111111111111111111111111111';
const VALID_COMMIT = '4a71b83d8e920000000000000000000000000000';

describe('validateFamily', () => {
  it('accepts maven and node', () => {
    expect(validateFamily('maven')).toBe('maven');
    expect(validateFamily('node')).toBe('node');
    expect(validateFamily('MAVEN')).toBe('maven');
  });

  it('rejects unsupported or empty family', () => {
    expect(() => validateFamily('python')).toThrow(/invalid family/);
    expect(() => validateFamily('')).toThrow(/family is required/);
    expect(() => validateFamily(null)).toThrow(/family is required/);
  });
});

describe('validateToolchainImage', () => {
  it('accepts valid pinned image with tag', () => {
    const res = validateToolchainImage(`maven:3.9-eclipse-temurin-21@sha256:${VALID_SHA}`);
    expect(res.image).toBe(`maven:3.9-eclipse-temurin-21@sha256:${VALID_SHA}`);
    expect(res.digest).toBe(VALID_SHA);
  });

  it('accepts registry path with tag', () => {
    const res = validateToolchainImage(
      `docker.io/library/node:22-bookworm-slim@sha256:${VALID_SHA}`,
    );
    expect(res.digest).toBe(VALID_SHA);
  });

  it('accepts image without tag', () => {
    const res = validateToolchainImage(`node@sha256:${VALID_SHA}`);
    expect(res.digest).toBe(VALID_SHA);
  });

  it('rejects unpinned image without sha256', () => {
    expect(() => validateToolchainImage('maven:3.9')).toThrow(/invalid toolchain image/);
  });

  it('rejects uppercase sha256 digest', () => {
    expect(() => validateToolchainImage(`node@sha256:${VALID_SHA.toUpperCase()}`)).toThrow(
      /invalid toolchain image/,
    );
  });

  it('rejects invalid digest length', () => {
    expect(() => validateToolchainImage('node@sha256:1234abcd')).toThrow(/invalid toolchain image/);
  });
});

describe('validateTemplateUrl', () => {
  it('accepts valid repository under default org', () => {
    expect(
      validateTemplateUrl('https://github.com/2026-P4-BE/practical-challenge-template-java.git'),
    ).toBe('https://github.com/2026-P4-BE/practical-challenge-template-java.git');
    expect(validateTemplateUrl('https://github.com/2026-P4-BE/template-node')).toBe(
      'https://github.com/2026-P4-BE/template-node',
    );
  });

  it('rejects repository outside default org', () => {
    expect(() => validateTemplateUrl('https://github.com/other-org/template-java.git')).toThrow(
      /not allowed: must start with/,
    );
  });

  it('rejects malicious or invalid repo paths', () => {
    expect(() => validateTemplateUrl('https://github.com/2026-P4-BE/../../malicious/repo')).toThrow(
      /invalid repository name/,
    );
  });

  it('supports custom allowlist prefix', () => {
    const customPrefix = 'https://github.com/custom-org/';
    expect(validateTemplateUrl('https://github.com/custom-org/my-repo', customPrefix)).toBe(
      'https://github.com/custom-org/my-repo',
    );
  });

  it('supports custom regex pattern', () => {
    const regex = '^https://gitlab\\.com/my-group/[a-z0-9-]+$';
    expect(validateTemplateUrl('https://gitlab.com/my-group/test-repo', null, regex)).toBe(
      'https://gitlab.com/my-group/test-repo',
    );
    expect(() => validateTemplateUrl('https://github.com/other/repo', null, regex)).toThrow(
      /does not match allowed pattern/,
    );
  });
});

describe('parseTemplateItem', () => {
  it('parses valid java item for maven', () => {
    const item = `java=https://github.com/2026-P4-BE/template-java.git#${VALID_COMMIT}`;
    const parsed = parseTemplateItem(item, 'maven');
    expect(parsed).toEqual({
      kind: 'java',
      url: 'https://github.com/2026-P4-BE/template-java.git',
      commit: VALID_COMMIT,
    });
  });

  it('rejects non-java kind for maven', () => {
    const item = `angular=https://github.com/2026-P4-BE/template-ng.git#${VALID_COMMIT}`;
    expect(() => parseTemplateItem(item, 'maven')).toThrow(
      /family "maven" only accepts kind "java"/,
    );
  });

  it('parses valid node kinds for node family', () => {
    for (const kind of ['angular', 'typescript', 'javascript', 'static']) {
      const item = `${kind}=https://github.com/2026-P4-BE/template-${kind}#${VALID_COMMIT}`;
      const parsed = parseTemplateItem(item, 'node');
      expect(parsed.kind).toBe(kind);
    }
  });

  it('rejects java kind for node family', () => {
    const item = `java=https://github.com/2026-P4-BE/template-java.git#${VALID_COMMIT}`;
    expect(() => parseTemplateItem(item, 'node')).toThrow(
      /family "node" does not accept kind "java"/,
    );
  });

  it('rejects missing or non-40 hex commit', () => {
    const noCommit = 'java=https://github.com/2026-P4-BE/template-java.git';
    expect(() => parseTemplateItem(noCommit, 'maven')).toThrow(/missing commit hash after #/);

    const shortCommit = 'java=https://github.com/2026-P4-BE/template-java.git#1234abcd';
    expect(() => parseTemplateItem(shortCommit, 'maven')).toThrow(
      /must be mandatory 40 lowercase hex characters/,
    );

    const upperCommit = `java=https://github.com/2026-P4-BE/template-java.git#${VALID_COMMIT.toUpperCase()}`;
    expect(() => parseTemplateItem(upperCommit, 'maven')).toBeDefined(); // commit is normalized to lowercase!
  });
});

describe('validateLayerInputs', () => {
  it('validates a complete valid maven request', () => {
    const result = validateLayerInputs({
      family: 'maven',
      toolchainImage: `maven:3.9@sha256:${VALID_SHA}`,
      templateRepos: `java=https://github.com/2026-P4-BE/template-java.git#${VALID_COMMIT}`,
    });

    expect(result.ok).toBe(true);
    expect(result.family).toBe('maven');
    expect(result.toolchainDigest).toBe(VALID_SHA);
    expect(result.templates).toHaveLength(1);
    expect(result.templates[0].kind).toBe('java');
  });

  it('validates a composite node request with multiple templates', () => {
    const result = validateLayerInputs({
      family: 'node',
      toolchainImage: `node:22@sha256:${VALID_SHA}`,
      templateRepos: [
        `typescript=https://github.com/2026-P4-BE/template-ts.git#${VALID_COMMIT}`,
        `angular=https://github.com/2026-P4-BE/template-ng.git#${VALID_COMMIT}`,
      ],
    });

    expect(result.ok).toBe(true);
    expect(result.templates).toHaveLength(2);
    // Sort order: angular, typescript
    expect(result.templates[0].kind).toBe('angular');
    expect(result.templates[1].kind).toBe('typescript');
  });

  it('rejects duplicate template kinds', () => {
    expect(() =>
      validateLayerInputs({
        family: 'node',
        toolchainImage: `node:22@sha256:${VALID_SHA}`,
        templateRepos: `angular=https://github.com/2026-P4-BE/template-ng1#${VALID_COMMIT} angular=https://github.com/2026-P4-BE/template-ng2#${VALID_COMMIT}`,
      }),
    ).toThrow(/duplicate template kind "angular"/);
  });

  it('rejects empty template list', () => {
    expect(() =>
      validateLayerInputs({
        family: 'maven',
        toolchainImage: `maven:3.9@sha256:${VALID_SHA}`,
        templateRepos: '',
      }),
    ).toThrow(/at least one template repo is required/);
  });
});

describe('main and CLI execution', () => {
  it('parses CLI args and writes JSON output file when --out-json is specified', async () => {
    const dir = await makeTempDir();
    const outJson = join(dir, 'validated.json');

    const argv = [
      '--family',
      'maven',
      '--toolchain-image',
      `maven:3.9@sha256:${VALID_SHA}`,
      '--template-repos',
      `java=https://github.com/2026-P4-BE/template-java.git#${VALID_COMMIT}`,
      '--out-json',
      outJson,
    ];

    await main(argv);

    const written = JSON.parse(await readFile(outJson, 'utf8'));
    expect(written.ok).toBe(true);
    expect(written.family).toBe('maven');
    expect(written.toolchainDigest).toBe(VALID_SHA);
    expect(written.templates).toHaveLength(1);
  });

  it('parses CLI args correctly via parseCliArgs', () => {
    const args = parseCliArgs([
      '--family',
      'node',
      '--toolchain-image',
      `node@sha256:${VALID_SHA}`,
      '--template-repos',
      'static=https://github.com/2026-P4-BE/repo#1111111111111111111111111111111111111111',
    ]);
    expect(args.family).toBe('node');
    expect(args.toolchainImage).toBe(`node@sha256:${VALID_SHA}`);
    expect(args.templateRepos).toContain('static=https://github.com/2026-P4-BE/repo');
  });
});
