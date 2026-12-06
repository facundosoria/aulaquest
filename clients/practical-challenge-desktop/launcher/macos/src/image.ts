import { createHash, createPublicKey, verify } from 'node:crypto';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';

export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== 'object') return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(',')}]`;
  return `{${Object.entries(value as Record<string, unknown>)
    .filter(([, v]) => v !== undefined)
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([k, v]) => `${JSON.stringify(k)}:${canonicalJson(v)}`)
    .join(',')}}`;
}

export class GuestImageVerificationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'GuestImageVerificationError';
  }
}

/** Verifies the signed guest manifest and all files it declares before the runner is spawned. */
export function verifyGuestImage(
  imageDir: string,
  manifestPath = join(imageDir, 'manifest.json'),
  publicKeyPath = join(imageDir, 'keys', 'guest-dev-public.pem'),
  rejectDevelopmentKey = false,
): void {
  if (!existsSync(manifestPath) || !existsSync(publicKeyPath))
    throw new GuestImageVerificationError('Signed guest manifest or public key is missing.');
  const signed = JSON.parse(readFileSync(manifestPath, 'utf8')) as {
    manifest: {
      runtime: string;
      artifacts: Array<{ path: string; sizeBytes: number; sha256: string }>;
    };
    manifestHash: string;
    keyId?: string;
    signature: string;
  };
  if (rejectDevelopmentKey && signed.keyId === 'dev-only')
    throw new GuestImageVerificationError('Development guest image keys are not accepted here.');
  const body = Buffer.from(canonicalJson(signed.manifest));
  const hash = createHash('sha256').update(body).digest('hex');
  if (
    signed.manifest.runtime !== 'vm' ||
    signed.manifestHash !== hash ||
    !verify(
      null,
      body,
      createPublicKey(readFileSync(publicKeyPath)),
      Buffer.from(signed.signature, 'base64'),
    )
  )
    throw new GuestImageVerificationError('Guest image manifest signature or runtime is invalid.');
  for (const artifact of signed.manifest.artifacts) {
    const path = existsSync(join(imageDir, artifact.path))
      ? join(imageDir, artifact.path)
      : join(imageDir, 'payload', artifact.path);
    if (!existsSync(path))
      throw new GuestImageVerificationError(`Signed guest artifact is missing: ${artifact.path}`);
    if (statSync(path).size !== artifact.sizeBytes)
      throw new GuestImageVerificationError(
        `Signed guest artifact size mismatch: ${artifact.path}`,
      );
    const digest = createHash('sha256');
    const bytes = readFileSync(path);
    if (digest.update(bytes).digest('hex') !== artifact.sha256)
      throw new GuestImageVerificationError(
        `Signed guest artifact digest mismatch: ${artifact.path}`,
      );
  }
}
