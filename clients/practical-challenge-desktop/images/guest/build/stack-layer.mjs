#!/usr/bin/env node
// Build a signed, reproducible squashfs layer for one pinned toolchain image.
import { execFile } from 'node:child_process';
import { createHash, createPrivateKey, createPublicKey, sign } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { cp, mkdir, readFile, readdir, rename, rm, stat, writeFile } from 'node:fs/promises';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { promisify } from 'node:util';
import { assertArchitecture, canonicalJson } from './guest-image.mjs';

const defaultRun = promisify(execFile);
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const PLATFORM = { aarch64: 'linux/arm64', x86_64: 'linux/amd64' };
const KINDS = new Set(['java', 'angular', 'typescript', 'javascript', 'static']);
const IMAGE_RE = /^[a-zA-Z0-9._:/-]+@sha256:[a-fA-F0-9]{64}$/;

export function parseStackLayerArgs(args) {
  const values = { templates: [] };
  for (let i = 0; i < args.length; i += 2) {
    const flag = args[i];
    if (
      !['--family', '--arch', '--toolchain-image', '--out', '--template'].includes(flag) ||
      !args[i + 1]
    )
      throw new Error(`invalid argument: ${flag ?? '(missing)'}`);
    if (flag === '--template') {
      const at = args[i + 1].indexOf('=');
      if (at < 1 || at === args[i + 1].length - 1) throw new Error('template must be kind=dir');
      values.templates.push({
        kind: args[i + 1].slice(0, at),
        dir: resolve(args[i + 1].slice(at + 1)),
      });
    } else {
      const key = {
        '--family': 'family',
        '--arch': 'arch',
        '--toolchain-image': 'toolchainImage',
        '--out': 'outDir',
      }[flag];
      if (values[key]) throw new Error(`duplicate argument: ${flag}`);
      values[key] = args[i + 1];
    }
  }
  if (!['maven', 'node'].includes(values.family)) throw new Error('family must be maven or node');
  assertArchitecture(values.arch);
  if (!IMAGE_RE.test(values.toolchainImage ?? ''))
    throw new Error('toolchain image must be pinned by sha256');
  if (!values.outDir) throw new Error('--out is required');
  if (!values.templates.length) throw new Error('at least one --template is required');
  const kinds = new Set();
  for (const template of values.templates) {
    if (
      !KINDS.has(template.kind) ||
      (values.family === 'maven' && template.kind !== 'java') ||
      (values.family === 'node' && template.kind === 'java') ||
      kinds.has(template.kind)
    )
      throw new Error(`invalid or duplicate template kind: ${template.kind}`);
    kinds.add(template.kind);
  }
  values.outDir = resolve(values.outDir);
  values.templates.sort((a, b) => a.kind.localeCompare(b.kind));
  return values;
}

/** Verify a built stage against the templates with networking disabled. */
export async function verifyOffline(
  family,
  { stage, templates, image, arch, runCommand = defaultRun },
) {
  const platform = PLATFORM[arch];
  const mounts = ['-v', `${stage}:/stack`, '-v', `${templates}:/templates:ro`];
  const user =
    process.platform === 'linux'
      ? [
          '--user',
          `${process.getuid()}:${process.getgid()}`,
          '-e',
          'HOME=/tmp',
          '-e',
          'MAVEN_CONFIG=/tmp/.m2',
        ]
      : [];
  const script =
    family === 'maven'
      ? 'set -eu; for proj in /templates/*; do cp -r "$proj" /tmp/proj; cd /tmp/proj; mvn -o -B -Dmaven.repo.local=/stack/m2 -Dmaven.test.failure.ignore=true test; rm -rf /tmp/proj; done'
      : 'set -eu; for proj in /templates/*; do cp -r "$proj" /tmp/proj; cd /tmp/proj; npm ci --offline --cache /stack/npm-cache --no-audit --no-fund; if node -e "process.exit(require(\'./package.json\').scripts?.test?0:1)"; then npm test || true; fi; rm -rf /tmp/proj; done';
  return runCommand(
    'docker',
    [
      'run',
      '--rm',
      '--network',
      'none',
      '--platform',
      platform,
      ...user,
      ...mounts,
      image,
      'sh',
      '-c',
      script,
    ],
    { maxBuffer: 64 * 1024 * 1024 },
  );
}

async function sha256Of(file) {
  const hash = createHash('sha256');
  for await (const chunk of createReadStream(file)) hash.update(chunk);
  return hash.digest('hex');
}

async function signingKey() {
  const encoded = process.env.TPI_GUEST_SIGNING_KEY || process.env.TPI_GUEST_DEV_SIGNING_KEY;
  if (encoded) return Buffer.from(encoded, 'base64').toString('utf8');
  const text = await readFile(join(ROOT, '.env'), 'utf8');
  const line = text.split(/\r?\n/).find((item) => item.startsWith('TPI_GUEST_DEV_SIGNING_KEY='));
  if (!line) throw new Error('TPI_GUEST_DEV_SIGNING_KEY is not set');
  return Buffer.from(line.slice(line.indexOf('=') + 1), 'base64').toString('utf8');
}

async function metadata(template, runCommand) {
  const [repository, commit] = await Promise.all([
    runCommand('git', ['-C', template.dir, 'remote', 'get-url', 'origin']),
    runCommand('git', ['-C', template.dir, 'rev-parse', 'HEAD']),
  ]);
  const sha = commit.stdout.trim();
  if (!/^[a-f0-9]{40}$/.test(sha)) throw new Error(`template ${template.kind} has no Git commit`);
  return { kind: template.kind, repository: repository.stdout.trim(), commit: sha };
}

async function normalizeNpmCache(stage, epoch) {
  const cache = join(stage, 'npm-cache');
  await rm(join(cache, '_logs'), { recursive: true, force: true });
  await rm(join(cache, '_update-notifier-last-checked'), { force: true });
  await rm(join(cache, '_cacache', 'tmp'), { recursive: true, force: true });
  const index = join(cache, '_cacache', 'index-v5');
  async function visit(dir) {
    let items;
    try {
      items = await readdir(dir, { withFileTypes: true });
    } catch {
      return;
    }
    for (const item of items.sort((a, b) => a.name.localeCompare(b.name))) {
      const path = join(dir, item.name);
      if (item.isDirectory()) {
        await visit(path);
        continue;
      }
      const records = new Map();
      for (const line of (await readFile(path, 'utf8')).split('\n')) {
        const tab = line.indexOf('\t');
        if (tab < 0) continue;
        const entry = JSON.parse(line.slice(tab + 1));
        if (!entry.key || !entry.integrity) continue;
        const meta = entry.metadata ?? {};
        const normalized = {
          key: entry.key,
          integrity: entry.integrity,
          time: epoch * 1000,
          size: entry.size,
          metadata: {
            url: meta.url,
            resHeaders: { 'content-type': meta.resHeaders?.['content-type'] },
            options: meta.options,
          },
        };
        records.set(entry.key, normalized);
      }
      const output = [...records.values()]
        .sort((a, b) => a.key.localeCompare(b.key))
        .map((entry) => {
          const data = JSON.stringify(entry);
          return `${createHash('sha1').update(data).digest('hex')}\t${data}`;
        })
        .join('\n');
      await writeFile(path, `\n${output}\n`);
    }
  }
  await visit(index);
}

async function sortedPaths(root) {
  const paths = [];
  async function visit(dir) {
    for (const item of (await readdir(dir, { withFileTypes: true })).sort((a, b) =>
      a.name.localeCompare(b.name),
    )) {
      const path = join(dir, item.name);
      paths.push(relative(root, path));
      if (item.isDirectory()) await visit(path);
    }
  }
  await visit(root);
  return paths;
}

export async function buildStackLayer(
  options,
  { runCommand = defaultRun, keyPem, templateMetadata, verify = true } = {},
) {
  const { family, arch, toolchainImage, outDir, templates } = options;
  // Validate programmatic callers through the same contract as the CLI.
  parseStackLayerArgs([
    '--family',
    family,
    '--arch',
    arch,
    '--toolchain-image',
    toolchainImage,
    '--out',
    outDir,
    ...templates.flatMap((t) => ['--template', `${t.kind}=${t.dir}`]),
  ]);
  const epoch = Number(process.env.SOURCE_DATE_EPOCH ?? 0);
  if (!Number.isSafeInteger(epoch) || epoch < 0) throw new Error('invalid SOURCE_DATE_EPOCH');
  const keyId = process.env.TPI_GUEST_KEY_ID?.trim() || 'dev-only';
  if (keyId !== 'dev-only' && !process.env.TPI_GUEST_SIGNING_KEY && !keyPem)
    throw new Error('release key ID requires TPI_GUEST_SIGNING_KEY');
  await mkdir(outDir, { recursive: true });
  const stage = join(outDir, '.stack-stage');
  const staged = join(outDir, '.stack-templates');
  const verificationStage = join(outDir, '.stack-verify');
  const unsuffixed = join(outDir, '.stack-layer.squashfs');
  await rm(stage, { recursive: true, force: true });
  await rm(staged, { recursive: true, force: true });
  await rm(verificationStage, { recursive: true, force: true });
  await rm(unsuffixed, { force: true });
  await mkdir(stage, { recursive: true });
  await mkdir(staged, { recursive: true });
  try {
    const ordered = [...templates].sort((a, b) => a.kind.localeCompare(b.kind));
    const entries = [];
    for (const template of ordered) {
      const dir = join(staged, template.kind);
      await cp(resolve(template.dir), dir, {
        recursive: true,
        filter: (source) =>
          !source.split('/').some((part) => part === '.git' || part === 'node_modules'),
      });
      entries.push(templateMetadata?.[template.kind] ?? (await metadata(template, runCommand)));
    }
    const image = toolchainImage;
    // On Linux the container runs as the builder, so the layer files are not owned by root. The Maven image
    // points MAVEN_CONFIG at /root/.m2, which that user cannot create; its home is /tmp instead.
    const user =
      process.platform === 'linux'
        ? [
            '--user',
            `${process.getuid()}:${process.getgid()}`,
            '-e',
            'HOME=/tmp',
            '-e',
            'MAVEN_CONFIG=/tmp/.m2',
          ]
        : [];
    // A template is a challenge starter, so its tests fail on purpose: running them still downloads the test
    // provider, and a failing test must not fail the layer.
    const script =
      family === 'maven'
        ? 'set -eu; cp -rL /usr/share/maven /stack/maven; cp -rL /opt/java/openjdk /stack/jdk; rm -rf /stack/jdk/jmods /stack/jdk/man /stack/jdk/lib/src.zip; for proj in /templates/*; do cp -r "$proj" /tmp/proj; cd /tmp/proj; mvn -B -q -Dmaven.repo.local=/stack/m2 -Dmaven.test.failure.ignore=true test dependency:resolve-plugins dependency:resolve; rm -rf /tmp/proj; done'
        : 'set -eu; cp -a /usr/local /stack/node; mkdir -p /stack/npm-cache; for proj in /templates/*; do cp -r "$proj" /tmp/proj; cd /tmp/proj; npm ci --ignore-scripts=false --cache /stack/npm-cache --no-audit --no-fund; rm -rf /tmp/proj; done';
    await runCommand(
      'docker',
      [
        'run',
        '--rm',
        '--platform',
        PLATFORM[arch],
        ...user,
        '-v',
        `${stage}:/stack`,
        '-v',
        `${staged}:/templates:ro`,
        image,
        'sh',
        '-c',
        script,
      ],
      { maxBuffer: 64 * 1024 * 1024 },
    );
    if (family === 'node') await normalizeNpmCache(stage, epoch);
    await writeFile(join(stage, 'templates.json'), `${JSON.stringify(entries)}\n`);
    if (verify) {
      await cp(stage, verificationStage, { recursive: true, preserveTimestamps: true });
      try {
        await verifyOffline(family, {
          stage: verificationStage,
          templates: staged,
          image,
          arch,
          runCommand,
        });
      } catch (error) {
        const details = `${error.message}\n${error.stderr ?? ''}`;
        const dockerUnavailable =
          /cannot connect to.*docker|docker daemon|error during connect|is the docker daemon running|failed to connect to.*docker|network is unreachable|failed to resolve|timed? ?out|econn|no space left/i.test(
            details,
          );
        throw new Error(
          `offline dependency verification failed${dockerUnavailable ? ' (docker unavailable)' : ''}: ${error.message}`,
          { cause: error },
        );
      } finally {
        await rm(verificationStage, { recursive: true, force: true });
      }
    }
    const paths = await sortedPaths(stage);
    const sortFile = join(outDir, '.stack-sort');
    await writeFile(
      sortFile,
      paths.map((path, index) => `${path} ${paths.length - index}`).join('\n') + '\n',
    );
    try {
      await runCommand(
        'mksquashfs',
        [
          stage,
          unsuffixed,
          '-noappend',
          '-all-root',
          '-no-xattrs',
          '-comp',
          'xz',
          '-processors',
          '1',
          '-repro-time',
          String(epoch),
          '-sort',
          sortFile,
        ],
        { maxBuffer: 64 * 1024 * 1024 },
      );
    } finally {
      await rm(sortFile, { force: true });
    }
    const digest = await sha256Of(unsuffixed);
    const layer = join(outDir, `${digest}.squashfs`);
    await rm(layer, { force: true });
    await rename(unsuffixed, layer);
    const manifest = {
      schemaVersion: 2,
      stackId: `${family}-${toolchainImage.split('@sha256:')[1]}`,
      arch,
      family,
      toolchainImage,
      templates: entries,
      layer: { sha256: digest, size: (await stat(layer)).size },
      keyId,
    };
    const privateKey = createPrivateKey(keyPem ?? (await signingKey()));
    const signed = {
      ...manifest,
      signature: sign(null, Buffer.from(canonicalJson(manifest)), privateKey).toString('base64'),
    };
    await writeFile(
      join(outDir, `stack-manifest-${family}-${arch}.json`),
      `${JSON.stringify(signed, null, 2)}\n`,
    );
    if (keyId === 'dev-only') {
      await mkdir(join(outDir, 'keys'), { recursive: true });
      await writeFile(
        join(outDir, 'keys/dev-public.pem'),
        createPublicKey(privateKey).export({ type: 'spki', format: 'pem' }),
      );
    }
    return { layer, manifest: signed };
  } finally {
    await rm(stage, { recursive: true, force: true });
    await rm(staged, { recursive: true, force: true });
    await rm(verificationStage, { recursive: true, force: true });
    await rm(unsuffixed, { force: true });
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const options = parseStackLayerArgs(process.argv.slice(2));
    buildStackLayer(options).then(
      ({ layer, manifest }) =>
        console.log(
          JSON.stringify({
            ok: true,
            layer,
            sha256: manifest.layer.sha256,
            size: manifest.layer.size,
          }),
        ),
      (error) => {
        console.error(`stack-layer: ${error.message}`);
        process.exitCode = 1;
      },
    );
  } catch (error) {
    console.error(`stack-layer: ${error.message}`);
    process.exitCode = 2;
  }
}
