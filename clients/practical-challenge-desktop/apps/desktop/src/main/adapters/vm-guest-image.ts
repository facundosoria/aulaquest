import { createHash, createPublicKey, verify } from 'node:crypto';
import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { app } from 'electron';
import { PortError } from '@tpi/core';
import { bakedReleasePublicKeys } from '../baked-release-keys';

export class VmGuestImageError extends Error {
  constructor(
    readonly code: 'missing' | 'invalid' | 'integrity' | 'unsupported',
    message: string,
  ) {
    super(message);
    this.name = 'VmGuestImageError';
  }
}

/**
 * Classifies a guest image failure for the setup flow: a missing image is `not-found`
 * (environment missing), a signature or hash mismatch is `integrity`, anything else is unknown.
 */
export function guestImageErrorToPortError(error: unknown): unknown {
  if (!(error instanceof VmGuestImageError)) return error;
  const code =
    error.code === 'missing' ? 'not-found' : error.code === 'integrity' ? 'integrity' : 'unknown';
  return new PortError(code, error.message, { cause: error });
}

function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== 'object') return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(',')}]`;
  return `{${Object.entries(value as Record<string, unknown>)
    .filter(([, v]) => v !== undefined)
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([k, v]) => `${JSON.stringify(k)}:${canonicalJson(v)}`)
    .join(',')}}`;
}

async function sha256File(path: string): Promise<string> {
  const hash = createHash('sha256');
  await new Promise<void>((resolve, reject) => {
    const stream = createReadStream(path);
    stream.on('data', (chunk: Buffer) => hash.update(chunk));
    stream.once('end', resolve);
    stream.once('error', reject);
  });
  return hash.digest('hex');
}

export interface VerifiedVmGuestImage {
  readonly imageDir: string;
  readonly kernelPath: string;
  readonly rootfsPath: string;
  readonly appDiskPath: string;
  readonly kernelCmdline: string;
  readonly digest: `sha256:${string}`;
}

export interface VmGuestImageOptions {
  readonly repoRoot?: string;
  readonly resourcesPath?: string;
  readonly packaged?: boolean;
  readonly publicKeys?: Readonly<Record<string, string>>;
}
interface SignedManifest {
  manifest: {
    runtime: string;
    architecture: string;
    artifacts: Array<{ path: string; sizeBytes: number; sha256: string }>;
    metadata?: { kernelCmdline?: string };
  };
  manifestHash: string;
  keyId?: string;
  signature: string;
}

export async function resolveVmGuestImage(
  options: VmGuestImageOptions = {},
): Promise<VerifiedVmGuestImage> {
  const arch = process.arch === 'arm64' ? 'aarch64' : 'x86_64';
  const packaged = options.packaged ?? app.isPackaged;
  const imageDir = packaged
    ? join(options.resourcesPath ?? process.resourcesPath, 'guest', arch)
    : join(options.repoRoot ?? process.cwd(), 'out', 'guest', arch);
  const manifestPath = join(imageDir, 'guest-manifest.json');
  const legacyManifestPath = join(imageDir, 'manifest.json');
  const selectedManifest = existsSync(manifestPath) ? manifestPath : legacyManifestPath;
  if (!existsSync(selectedManifest))
    throw new VmGuestImageError('missing', `Guest manifest is missing: ${selectedManifest}`);
  let signed: SignedManifest;
  try {
    signed = JSON.parse(readFileSync(selectedManifest, 'utf8')) as SignedManifest;
  } catch {
    throw new VmGuestImageError('invalid', 'Guest manifest is not valid JSON.');
  }
  const manifest = signed.manifest;
  if (
    manifest.runtime !== 'vm' ||
    manifest.architecture !== arch ||
    typeof signed.manifestHash !== 'string' ||
    typeof signed.signature !== 'string'
  ) {
    throw new VmGuestImageError(
      'unsupported',
      'Guest manifest runtime or architecture is invalid.',
    );
  }
  if (packaged && signed.keyId === 'dev-only')
    throw new VmGuestImageError(
      'unsupported',
      'Development guest image keys are not accepted in packaged builds.',
    );
  const body = Buffer.from(canonicalJson(manifest));
  const manifestHash = createHash('sha256').update(body).digest('hex');
  if (manifestHash !== signed.manifestHash)
    throw new VmGuestImageError('integrity', 'Guest manifest hash mismatch.');
  const keyId = typeof signed.keyId === 'string' ? signed.keyId : '';
  const devKeyPath = existsSync(join(imageDir, 'keys', 'dev-public.pem'))
    ? join(imageDir, 'keys', 'dev-public.pem')
    : join(imageDir, 'keys', 'guest-dev-public.pem');
  const publicKeyPem: string | undefined = packaged
    ? (options.publicKeys ?? bakedReleasePublicKeys())[keyId]
    : existsSync(devKeyPath)
      ? readFileSync(devKeyPath, 'utf8')
      : undefined;
  if (!publicKeyPem)
    throw new VmGuestImageError('missing', 'Guest image verification key is missing.');
  if (!verify(null, body, createPublicKey(publicKeyPem), Buffer.from(signed.signature, 'base64')))
    throw new VmGuestImageError('integrity', 'Guest manifest signature is invalid.');
  const paths = new Map<string, { path: string; sizeBytes: number; sha256: string }>();
  for (const artifact of manifest.artifacts) {
    const path = existsSync(join(imageDir, artifact.path))
      ? join(imageDir, artifact.path)
      : join(imageDir, 'payload', artifact.path);
    if (!existsSync(path))
      throw new VmGuestImageError('missing', `Guest artifact is missing: ${artifact.path}`);
    if (statSync(path).size !== artifact.sizeBytes || (await sha256File(path)) !== artifact.sha256)
      throw new VmGuestImageError(
        'integrity',
        `Guest artifact integrity mismatch: ${artifact.path}`,
      );
    paths.set(artifact.path, { ...artifact, path });
  }
  const artifact = (name: string): string => paths.get(name)?.path ?? join(imageDir, name);
  const kernelCmdline = manifest.metadata?.kernelCmdline;
  if (typeof kernelCmdline !== 'string')
    throw new VmGuestImageError('invalid', 'Guest manifest kernel command line is missing.');
  return {
    imageDir,
    kernelPath: artifact('Image'),
    rootfsPath: artifact('rootfs.squashfs'),
    appDiskPath: artifact('app.squashfs'),
    kernelCmdline,
    digest: `sha256:${manifestHash}`,
  };
}
