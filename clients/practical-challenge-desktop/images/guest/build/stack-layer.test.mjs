import { generateKeyPairSync, verify } from 'node:crypto';
import { access, mkdtemp, mkdir, readFile, readdir, rm, stat, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { canonicalJson } from './guest-image.mjs';
import { buildStackLayer, parseStackLayerArgs, verifyOffline } from './stack-layer.mjs';

const image = `node:22@sha256:${'a'.repeat(64)}`;
const key = generateKeyPairSync('ed25519');
const keyPem = key.privateKey.export({ type: 'pkcs8', format: 'pem' });
const roots = [];
afterEach(async () =>
  Promise.all(roots.splice(0).map((root) => rm(root, { recursive: true, force: true }))),
);

it('parses and sorts family templates while rejecting unpinned images', () => {
  expect(
    parseStackLayerArgs([
      '--family',
      'node',
      '--arch',
      'x86_64',
      '--toolchain-image',
      image,
      '--out',
      '/tmp/out',
      '--template',
      'typescript=/tmp/ts',
      '--template',
      'javascript=/tmp/js',
    ]).templates.map((t) => t.kind),
  ).toEqual(['javascript', 'typescript']);
  expect(() =>
    parseStackLayerArgs([
      '--family',
      'node',
      '--arch',
      'x86_64',
      '--toolchain-image',
      'node:22',
      '--out',
      '/tmp/out',
      '--template',
      'javascript=/tmp/js',
    ]),
  ).toThrow('pinned');
  expect(() =>
    parseStackLayerArgs([
      '--family',
      'maven',
      '--arch',
      'x86_64',
      '--toolchain-image',
      image,
      '--out',
      '/tmp/out',
      '--template',
      'javascript=/tmp/js',
    ]),
  ).toThrow('template kind');
});

describe('offline layer verification', () => {
  it.each([
    [
      'maven',
      [
        'mvn',
        '-o',
        '-B',
        '-Dmaven.repo.local=/stack/m2',
        '-Dmaven.test.failure.ignore=true',
        'test',
      ],
    ],
    ['node', ['npm', 'ci', '--offline', '--cache', '/stack/npm-cache', '--no-audit', '--no-fund']],
  ])('constructs a networkless writable %s verification', async (family, expected) => {
    let call;
    await verifyOffline(family, {
      stage: '/tmp/stage',
      templates: '/tmp/templates',
      image,
      arch: 'x86_64',
      runCommand: async (command, args) => {
        call = [command, args];
        return { stdout: '' };
      },
    });
    expect(call[0]).toBe('docker');
    expect(call[1]).toContain('--network');
    expect(call[1]).toContain('none');
    expect(call[1]).toContain('/tmp/stage:/stack');
    expect(call[1].join(' ')).toContain(expected.join(' '));
  });
});

describe('signed layer build', () => {
  async function fixture() {
    const root = await mkdtemp(join(tmpdir(), 'tpi-layer-test-'));
    roots.push(root);
    const template = join(root, 'template');
    await mkdir(template);
    await writeFile(join(template, 'package-lock.json'), '{}');
    return { root, template };
  }
  async function build(root, template, suffix, verify = true, verificationError) {
    const outDir = join(root, suffix);
    const calls = [];
    const runCommand = async (command, args) => {
      calls.push([command, args]);
      if (command === 'docker') {
        const mounts = args.filter((arg, index) => args[index - 1] === '-v');
        if (args.includes('--network')) {
          for (const mount of mounts) await access(mount.slice(0, mount.indexOf(':')));
          const verifyStage = mounts[0].slice(0, mounts[0].indexOf(':'));
          const actualStage = join(root, suffix, '.stack-stage');
          const snapshot = async (dir) => {
            const entries = [];
            for (const name of await readdir(dir)) {
              const path = join(dir, name);
              if ((await stat(path)).isDirectory()) entries.push([name, await snapshot(path)]);
              else entries.push([name, await readFile(path)]);
            }
            return entries;
          };
          const before = await snapshot(actualStage);
          await writeFile(join(verifyStage, 'verification-mutated'), 'ignored');
          expect(await snapshot(actualStage)).toEqual(before);
          if (verificationError) throw new Error(verificationError);
          return { stdout: '' };
        }
        const mount = mounts[0].slice(0, mounts[0].indexOf(':'));
        await mkdir(join(mount, 'node'), { recursive: true });
        await writeFile(join(mount, 'node', 'bin'), 'node');
        await mkdir(join(mount, 'npm-cache'), { recursive: true });
        await writeFile(join(mount, 'npm-cache', 'pkg'), 'cached');
        const index = join(mount, 'npm-cache', '_cacache', 'index-v5');
        await mkdir(index, { recursive: true });
        const entry = {
          key: 'make-fetch-happen:request-cache:https://example.test/pkg.tgz',
          integrity: 'sha512:abc',
          size: 6,
          time: suffix === 'one' ? 100 : 200,
          metadata: {
            url: 'https://example.test/pkg.tgz',
            resHeaders: { 'content-type': 'application/octet-stream', date: suffix },
            options: { compress: true },
          },
        };
        await writeFile(join(index, 'entry'), `\nunused\t${JSON.stringify(entry)}\n`);
        await mkdir(join(mount, 'npm-cache', '_logs'), { recursive: true });
        await writeFile(join(mount, 'npm-cache', '_logs', 'debug'), suffix);
      } else if (command === 'mksquashfs') {
        const templates = await readFile(join(args[0], 'templates.json'));
        const index = await readFile(join(args[0], 'npm-cache', '_cacache', 'index-v5', 'entry'));
        await writeFile(args[1], Buffer.concat([Buffer.from('squashfs'), templates, index]));
      }
      return { stdout: '' };
    };
    const result = await buildStackLayer(
      {
        family: 'node',
        arch: 'x86_64',
        toolchainImage: image,
        outDir,
        templates: [{ kind: 'javascript', dir: template }],
      },
      {
        runCommand,
        keyPem,
        templateMetadata: {
          javascript: {
            kind: 'javascript',
            repository: 'https://example.test/template.git',
            commit: 'b'.repeat(40),
          },
        },
        verify,
      },
    );
    return { ...result, calls, outDir };
  }
  it('writes v2 metadata with an Ed25519 signature and a digest-named blob', async () => {
    const { root, template } = await fixture();
    const result = await build(root, template, 'one');
    const { signature, ...body } = result.manifest;
    expect(body).toMatchObject({
      schemaVersion: 2,
      arch: 'x86_64',
      family: 'node',
      toolchainImage: image,
      templates: [{ kind: 'javascript', commit: 'b'.repeat(40) }],
    });
    expect(
      verify(
        null,
        Buffer.from(canonicalJson(body)),
        key.publicKey,
        Buffer.from(signature, 'base64'),
      ),
    ).toBe(true);
    expect(result.layer).toBe(join(result.outDir, `${body.layer.sha256}.squashfs`));
    expect(result.calls.find(([cmd]) => cmd === 'docker')[1]).toContain('linux/amd64');
    expect(result.calls.find(([cmd]) => cmd === 'mksquashfs')[1]).toContain('-repro-time');
  });
  it('produces identical manifests and blobs from identical inputs', async () => {
    const { root, template } = await fixture();
    const first = await build(root, template, 'one');
    const second = await build(root, template, 'two');
    expect(first.manifest).toEqual(second.manifest);
    expect(await readFile(first.layer)).toEqual(await readFile(second.layer));
  });
  it('keeps verification from changing the layer hash or the real stage', async () => {
    const { root, template } = await fixture();
    const verified = await build(root, template, 'one');
    const skipped = await build(root, template, 'two', false);
    expect(verified.manifest.layer.sha256).toBe(skipped.manifest.layer.sha256);
    expect(await readdir(verified.outDir)).not.toContain('.stack-verify');
  });
  it('writes no squashfs or manifest when verification fails', async () => {
    const { root, template } = await fixture();
    await expect(build(root, template, 'failure', true, 'dependency missing')).rejects.toThrow(
      /^offline dependency verification failed: dependency missing$/,
    );
    const outDir = join(root, 'failure');
    await expect(readdir(outDir)).resolves.not.toContain('.stack-layer.squashfs');
    await expect(readFile(join(outDir, 'stack-manifest-node-x86_64.json'))).rejects.toThrow();
  });
});
