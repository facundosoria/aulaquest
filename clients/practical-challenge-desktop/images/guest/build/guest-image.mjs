#!/usr/bin/env node
import { createHash, generateKeyPairSync, sign, verify } from 'node:crypto';
import { mkdir, readFile, writeFile, readdir } from 'node:fs/promises';
import { join, relative, resolve, sep } from 'node:path';
import { pathToFileURL } from 'node:url';

export const ARCHITECTURES = Object.freeze(['aarch64', 'x86_64']);
const FORBIDDEN = [
  'CONFIG_NETDEVICES',
  'CONFIG_ETHERNET',
  'CONFIG_VIRTIO_NET',
  'CONFIG_TUN',
  'CONFIG_TAP',
  'CONFIG_WLAN',
  'CONFIG_INET',
];
const REQUIRED = [
  'CONFIG_NET',
  'CONFIG_UNIX',
  'CONFIG_VIRTIO_CONSOLE',
  'CONFIG_BLK_DEV',
  'CONFIG_VIRTIO_BLK',
  'CONFIG_SQUASHFS',
  'CONFIG_OVERLAY_FS',
  'CONFIG_DM_VERITY',
  'CONFIG_SECURITY_LANDLOCK',
  'CONFIG_SECCOMP',
  'CONFIG_NAMESPACES',
  'CONFIG_CGROUPS',
];
export function assertArchitecture(arch) {
  if (!ARCHITECTURES.includes(arch)) throw new Error(`unsupported architecture: ${arch}`);
  return arch;
}
export function validateKernelConfig(text) {
  for (const key of FORBIDDEN)
    if (new RegExp(`^${key}=(y|m)$`, 'm').test(text))
      throw new Error(`forbidden network option enabled: ${key}`);
  for (const key of REQUIRED)
    if (!new RegExp(`^${key}=(y|m)$`, 'm').test(text))
      throw new Error(`required kernel option missing: ${key}`);
  return { noNic: true };
}
export function canonicalJson(value) {
  if (value === null || typeof value !== 'object') return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(',')}]`;
  return `{${Object.entries(value)
    .filter(([, v]) => v !== undefined)
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))
    .map(([k, v]) => `${JSON.stringify(k)}:${canonicalJson(v)}`)
    .join(',')}}`;
}
export function sha256(bytes) {
  return createHash('sha256').update(bytes).digest('hex');
}
export function makeManifest({ arch, releaseVersion, artifacts, metadata = {} }) {
  assertArchitecture(arch);
  return {
    schemaVersion: '1.0.0',
    runtime: 'vm',
    architecture: arch,
    releaseVersion,
    artifacts: artifacts.slice().sort((a, b) => a.path.localeCompare(b.path)),
    metadata,
  };
}
export function signManifest(manifest, privateKey, keyId = 'dev-only') {
  const body = Buffer.from(canonicalJson(manifest));
  return {
    manifest,
    manifestHash: sha256(body),
    keyId,
    signature: sign(null, body, privateKey).toString('base64'),
  };
}
export function verifySignedManifest(signed, publicKey) {
  const body = Buffer.from(canonicalJson(signed.manifest));
  return (
    signed.manifestHash === sha256(body) &&
    verify(null, body, publicKey, Buffer.from(signed.signature, 'base64'))
  );
}
export async function listArtifacts(root) {
  const out = [];
  async function visit(dir) {
    for (const entry of (await readdir(dir, { withFileTypes: true })).sort((a, b) =>
      a.name.localeCompare(b.name),
    )) {
      const path = join(dir, entry.name);
      if (entry.isDirectory()) await visit(path);
      else {
        const bytes = await readFile(path);
        out.push({
          path: relative(root, path).split(sep).join('/'),
          sizeBytes: bytes.length,
          sha256: sha256(bytes),
        });
      }
    }
  }
  await visit(root);
  return out;
}
export async function writeDevManifest({ outDir, arch, releaseVersion = '0.0.0-dev' }) {
  const filesDir = join(outDir, 'payload');
  const keyDir = join(outDir, 'keys');
  await mkdir(filesDir, { recursive: true });
  await mkdir(keyDir, { recursive: true });
  const { privateKey, publicKey } = generateKeyPairSync('ed25519');
  const manifest = makeManifest({
    arch,
    releaseVersion,
    artifacts: await listArtifacts(filesDir),
    metadata: { signing: 'development-only', rootfs: 'squashfs+dm-verity', network: 'none' },
  });
  const signed = signManifest(manifest, privateKey);
  await writeFile(
    join(keyDir, 'guest-dev-public.pem'),
    publicKey.export({ type: 'spki', format: 'pem' }),
  );
  await writeFile(join(outDir, 'manifest.json'), JSON.stringify(signed, null, 2) + '\n');
  return signed;
}
export async function main(argv = process.argv.slice(2)) {
  const arch = argv[0] ?? 'aarch64';
  assertArchitecture(arch);
  const outDir = resolve(argv[1] ?? join('out', 'guest', arch));
  const signed = await writeDevManifest({ outDir, arch });
  console.log(
    JSON.stringify(
      {
        ok: true,
        arch,
        outDir,
        artifacts: signed.manifest.artifacts.length,
        manifestHash: signed.manifestHash,
      },
      null,
      2,
    ),
  );
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href)
  main().catch((error) => {
    console.error(`guest-image: ${error.message}`);
    process.exitCode = 1;
  });
