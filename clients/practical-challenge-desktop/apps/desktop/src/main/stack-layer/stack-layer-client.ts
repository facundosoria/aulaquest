import { createHash, createPublicKey, verify } from 'node:crypto';
import {
  createReadStream,
  createWriteStream,
  existsSync,
  mkdirSync,
  readdirSync,
  statSync,
  unlinkSync,
  renameSync,
} from 'node:fs';
import { join } from 'node:path';
import { pipeline } from 'node:stream/promises';
import { Readable } from 'node:stream';
import type { ReadableStream as WebReadableStream } from 'node:stream/web';
import { canonicalizeJcs } from '@tpi/contracts';

/**
 * Standard SPKI prefix for Ed25519 public keys (RFC 8410), matching packaging/src/release-integrity.ts.
 */
const ED25519_SPKI_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');

/** Default size cap for stack layers: 2 GiB per design.md section 5. */
export const DEFAULT_MAX_LAYER_BYTES = 2 * 1024 * 1024 * 1024;

export class StackLayerError extends Error {
  constructor(
    readonly code:
      | 'missing_token'
      | 'http_error'
      | 'invalid_manifest'
      | 'unsupported_key'
      | 'signature_invalid'
      | 'digest_missing'
      | 'size_exceeded'
      | 'integrity_mismatch'
      | 'download_failed'
      | 'io_error'
      | 'no_session_stack',
    message: string,
  ) {
    super(message);
    this.name = 'StackLayerError';
  }
}

export type StackLayerFamily = 'maven' | 'node';

export interface StackLayerMeta {
  readonly sha256: string;
  readonly size: number;
}

export interface StackManifestBase {
  readonly stackId: string;
  readonly arch: 'aarch64' | 'x86_64';
  readonly layer: StackLayerMeta;
  readonly keyId: string;
}

export interface StackManifestV1 extends StackManifestBase {
  readonly schema: 1;
  readonly version: string;
  readonly images: readonly string[];
  readonly schemaVersion?: 1 | undefined;
}

export interface SignedStackManifestV1 extends StackManifestV1 {
  readonly signature: string;
}

export interface StackTemplateMeta {
  readonly kind: 'java' | 'angular' | 'typescript' | 'javascript' | 'static';
  readonly repository: string;
  readonly commit: string;
}

export interface StackManifestV2 extends StackManifestBase {
  readonly schemaVersion: 2;
  readonly family: StackLayerFamily;
  readonly toolchainImage: string;
  readonly templates?: readonly StackTemplateMeta[] | undefined;
  readonly schema?: 2 | undefined;
}

export interface SignedStackManifestV2 extends StackManifestV2 {
  readonly signature: string;
}

export type StackManifest = StackManifestV1 | StackManifestV2;
export type SignedStackManifest = SignedStackManifestV1 | SignedStackManifestV2;

export interface VerifiedLayerManifestItem {
  readonly family: StackLayerFamily;
  readonly manifest: SignedStackManifest;
  readonly isV1?: boolean | undefined;
}

export interface StackLayerFs {
  existsSync(path: string): boolean;
  mkdirSync(path: string, options?: { recursive?: boolean }): void;
  statSync(path: string): { size: number; isFile(): boolean };
  readFileSync(path: string, encoding: 'utf8'): string;
  readdirSync(path: string): string[];
  unlinkSync(path: string): void;
  renameSync(oldPath: string, newPath: string): void;
  openAppendStream?(path: string): NodeJS.WritableStream;
  createReadStream(path: string): NodeJS.ReadableStream;
}

export interface StackLayerClientDeps {
  readonly gatewayOrigin: string;
  readonly appDataDir?: string;
  readonly fetch?: typeof fetch;
  readonly clock?: { now(): number };
  readonly sleep?: (ms: number) => Promise<void>;
  readonly tokenProvider: (minValidityMs?: number) => Promise<string>;
  /** Sent as `X-Assessment-Contract`, which the backend requires on every session route. */
  readonly contractVersion?: string;
  readonly publicKeys?: Readonly<Record<string, string>>;
  readonly devPublicKey?: string;
  readonly packaged?: boolean;
  readonly maxLayerBytes?: number;
}

function verifyEd25519Signature(
  canonicalBytes: Buffer,
  signatureBase64: string,
  publicKeyPemOrDer: string | Buffer,
): boolean {
  let pubKeyObj;
  try {
    if (typeof publicKeyPemOrDer === 'string') {
      if (publicKeyPemOrDer.includes('-----BEGIN PUBLIC KEY-----')) {
        pubKeyObj = createPublicKey(publicKeyPemOrDer);
      } else {
        const decoded = Buffer.from(publicKeyPemOrDer, 'base64');
        if (
          decoded.length === ED25519_SPKI_PREFIX.length + 32 &&
          decoded.subarray(0, ED25519_SPKI_PREFIX.length).equals(ED25519_SPKI_PREFIX)
        ) {
          pubKeyObj = createPublicKey({
            key: decoded,
            format: 'der',
            type: 'spki',
          });
        } else if (decoded.length === 32) {
          pubKeyObj = createPublicKey({
            key: Buffer.concat([ED25519_SPKI_PREFIX, decoded]),
            format: 'der',
            type: 'spki',
          });
        } else {
          return false;
        }
      }
    } else if (Buffer.isBuffer(publicKeyPemOrDer)) {
      if (publicKeyPemOrDer.length === 32) {
        pubKeyObj = createPublicKey({
          key: Buffer.concat([ED25519_SPKI_PREFIX, publicKeyPemOrDer]),
          format: 'der',
          type: 'spki',
        });
      } else {
        pubKeyObj = createPublicKey({
          key: publicKeyPemOrDer,
          format: 'der',
          type: 'spki',
        });
      }
    } else {
      return false;
    }
  } catch {
    return false;
  }

  if (pubKeyObj.asymmetricKeyType !== 'ed25519') {
    return false;
  }

  try {
    const sigBuf = Buffer.from(signatureBase64, 'base64');
    return verify(null, canonicalBytes, pubKeyObj, sigBuf);
  } catch {
    return false;
  }
}

async function computeStreamSha256(
  stream: NodeJS.ReadableStream,
): Promise<{ sha256: string; size: number }> {
  const hash = createHash('sha256');
  let size = 0;
  for await (const chunk of stream) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    size += buf.length;
    hash.update(buf);
  }
  return { sha256: hash.digest('hex'), size };
}

export class StackLayerClient {
  private readonly gatewayOrigin: string;
  private readonly appDataDir: string;
  private readonly doFetch: typeof fetch;
  private readonly tokenProvider: (minValidityMs?: number) => Promise<string>;
  private readonly publicKeys: Readonly<Record<string, string>>;
  private readonly devPublicKey: string | undefined;
  private readonly packaged: boolean;
  private readonly contractVersion: string | undefined;
  private readonly maxLayerBytes: number;
  private readonly sleep: (ms: number) => Promise<void>;

  constructor(deps: StackLayerClientDeps) {
    if (!deps.gatewayOrigin || !deps.gatewayOrigin.trim()) {
      throw new TypeError('gatewayOrigin is required');
    }
    this.gatewayOrigin = deps.gatewayOrigin.replace(/\/+$/, '');
    this.appDataDir = deps.appDataDir ?? process.cwd();
    this.doFetch = deps.fetch ?? fetch;
    this.tokenProvider = deps.tokenProvider;
    this.publicKeys = deps.publicKeys ?? {};
    this.devPublicKey = deps.devPublicKey;
    this.packaged = deps.packaged ?? false;
    this.contractVersion = deps.contractVersion;
    this.maxLayerBytes = deps.maxLayerBytes ?? DEFAULT_MAX_LAYER_BYTES;
    this.sleep = deps.sleep ?? ((ms) => new Promise((resolve) => setTimeout(resolve, ms)));
  }

  /**
   * Fetches the signed manifest for the given session and architecture (v1 route).
   * Verifies Ed25519 signature with pinned keys (rejecting dev-only in packaged builds),
   * validates schema, arch match, and size cap.
   */
  async fetchManifest(sessionId: string, arch: 'aarch64' | 'x86_64'): Promise<SignedStackManifest> {
    const token = await this.tokenProvider();
    if (!token) {
      throw new StackLayerError(
        'missing_token',
        'No session token available for stack layer manifest request',
      );
    }

    const url = `${this.gatewayOrigin}/api/practical-challenge/assessment/sessions/${encodeURIComponent(
      sessionId,
    )}/stack-layer/manifest?arch=${encodeURIComponent(arch)}`;

    let response: Response;
    try {
      response = await this.doFetch(url, {
        method: 'GET',
        headers: {
          Authorization: `Bearer ${token}`,
          ...(this.contractVersion === undefined
            ? {}
            : { 'X-Assessment-Contract': this.contractVersion }),
          Accept: 'application/json',
        },
      });
    } catch (err: unknown) {
      throw new StackLayerError(
        'http_error',
        `Failed to reach gateway for manifest: ${(err as Error).message}`,
      );
    }

    if (!response.ok) {
      throw new StackLayerError(
        'http_error',
        `Manifest request failed with HTTP ${response.status} ${response.statusText}`,
      );
    }

    const text = await response.text();
    let raw: unknown;
    try {
      raw = JSON.parse(text);
    } catch {
      throw new StackLayerError('invalid_manifest', 'Stack manifest is not valid JSON');
    }

    return this.verifyAndParseManifest(raw, arch);
  }

  /**
   * Fetches the list of stack layers for the session (C3).
   * Calls GET .../stack-layer/manifests?arch=.
   * If the server answers 404 on that route (older backend), falls back to the v1 '/manifest' as a single maven layer.
   */
  async fetchManifests(
    sessionId: string,
    arch: 'aarch64' | 'x86_64',
  ): Promise<VerifiedLayerManifestItem[]> {
    const token = await this.tokenProvider();
    if (!token) {
      throw new StackLayerError(
        'missing_token',
        'No session token available for stack layer manifest request',
      );
    }

    const v2Url = `${this.gatewayOrigin}/api/practical-challenge/assessment/sessions/${encodeURIComponent(
      sessionId,
    )}/stack-layer/manifests?arch=${encodeURIComponent(arch)}`;

    let response: Response;
    try {
      response = await this.doFetch(v2Url, {
        method: 'GET',
        headers: {
          Authorization: `Bearer ${token}`,
          ...(this.contractVersion === undefined
            ? {}
            : { 'X-Assessment-Contract': this.contractVersion }),
          Accept: 'application/json',
        },
      });
    } catch (err: unknown) {
      throw new StackLayerError(
        'http_error',
        `Failed to reach gateway for manifests: ${(err as Error).message}`,
      );
    }

    if (response.status === 404) {
      // Fallback to v1 single maven layer
      const v1Manifest = await this.fetchManifest(sessionId, arch);
      return [{ family: 'maven', manifest: v1Manifest, isV1: true }];
    }

    if (!response.ok) {
      throw new StackLayerError(
        'http_error',
        `Manifests request failed with HTTP ${response.status} ${response.statusText}`,
      );
    }

    const text = await response.text();
    let raw: unknown;
    try {
      raw = JSON.parse(text);
    } catch {
      throw new StackLayerError('invalid_manifest', 'Stack manifests response is not valid JSON');
    }

    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
      throw new StackLayerError('invalid_manifest', 'Manifests response must be an object');
    }

    const respObj = raw as Record<string, unknown>;
    if (respObj['arch'] !== arch) {
      throw new StackLayerError(
        'invalid_manifest',
        `Manifests response arch mismatch: expected ${arch}, got ${String(respObj['arch'])}`,
      );
    }

    if (!Array.isArray(respObj['layers'])) {
      throw new StackLayerError('invalid_manifest', 'Manifests response layers must be an array');
    }

    const result: VerifiedLayerManifestItem[] = [];
    for (const layerItem of respObj['layers']) {
      if (!layerItem || typeof layerItem !== 'object' || Array.isArray(layerItem)) {
        throw new StackLayerError('invalid_manifest', 'Layer item must be an object');
      }
      const itemObj = layerItem as Record<string, unknown>;
      const family = itemObj['family'];
      if (family !== 'maven' && family !== 'node') {
        throw new StackLayerError(
          'invalid_manifest',
          `Invalid layer family in manifests: ${String(family)}`,
        );
      }

      let manifestObj: unknown;
      if (typeof itemObj['manifest'] === 'string') {
        try {
          const decoded = Buffer.from(itemObj['manifest'], 'base64').toString('utf8');
          manifestObj = JSON.parse(decoded);
        } catch {
          try {
            manifestObj = JSON.parse(itemObj['manifest']);
          } catch {
            throw new StackLayerError(
              'invalid_manifest',
              'Layer item manifest base64 is invalid or not valid JSON',
            );
          }
        }
      } else if (typeof itemObj['manifest'] === 'object' && itemObj['manifest'] !== null) {
        manifestObj = itemObj['manifest'];
      } else {
        throw new StackLayerError('invalid_manifest', 'Missing layer item manifest');
      }

      const verifiedManifest = this.verifyAndParseManifest(manifestObj, arch);
      if ('family' in verifiedManifest && verifiedManifest.family !== family) {
        throw new StackLayerError(
          'invalid_manifest',
          `Layer item family '${family}' mismatches manifest family '${verifiedManifest.family}'`,
        );
      }

      result.push({
        family,
        manifest: verifiedManifest,
        isV1: false,
      });
    }

    return result;
  }

  /**
   * Validates and verifies a signed manifest (v1 and v2 schemas).
   */
  verifyAndParseManifest(raw: unknown, expectedArch: 'aarch64' | 'x86_64'): SignedStackManifest {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
      throw new StackLayerError('invalid_manifest', 'Stack manifest must be an object');
    }

    const obj = raw as Record<string, unknown>;
    const isV1 = obj['schema'] === 1 || obj['schemaVersion'] === 1;
    const isV2 = obj['schemaVersion'] === 2 && obj['schema'] === undefined;
    const schemaVal = obj['schemaVersion'] ?? obj['schema'];

    if (!isV1 && !isV2) {
      throw new StackLayerError(
        'invalid_manifest',
        `Unsupported manifest schema: ${String(schemaVal)}`,
      );
    }

    if (typeof obj['stackId'] !== 'string' || !obj['stackId']) {
      throw new StackLayerError('invalid_manifest', 'Missing or invalid stackId');
    }

    if (obj['arch'] !== expectedArch) {
      throw new StackLayerError(
        'invalid_manifest',
        `Manifest arch mismatch: expected ${expectedArch}, got ${String(obj['arch'])}`,
      );
    }

    if (typeof obj['keyId'] !== 'string' || !obj['keyId']) {
      throw new StackLayerError('invalid_manifest', 'Missing or invalid keyId');
    }

    if (typeof obj['signature'] !== 'string' || !obj['signature']) {
      throw new StackLayerError('invalid_manifest', 'Missing or invalid signature');
    }

    const layer = obj['layer'] as Record<string, unknown> | undefined;
    if (!layer || typeof layer !== 'object') {
      throw new StackLayerError('invalid_manifest', 'Missing layer object');
    }
    if (typeof layer['sha256'] !== 'string' || !/^[0-9a-f]{64}$/.test(layer['sha256'])) {
      throw new StackLayerError('invalid_manifest', 'Invalid layer sha256 digest format');
    }
    if (
      typeof layer['size'] !== 'number' ||
      layer['size'] <= 0 ||
      !Number.isInteger(layer['size'])
    ) {
      throw new StackLayerError('invalid_manifest', 'Invalid layer size');
    }
    if (layer['size'] > this.maxLayerBytes) {
      throw new StackLayerError(
        'size_exceeded',
        `Layer declared size (${layer['size']} bytes) exceeds cap (${this.maxLayerBytes} bytes)`,
      );
    }

    if (isV1) {
      if (typeof obj['version'] !== 'string' || !obj['version']) {
        throw new StackLayerError('invalid_manifest', 'Missing or invalid version');
      }
      if (!Array.isArray(obj['images']) || !obj['images'].every((img) => typeof img === 'string')) {
        throw new StackLayerError('invalid_manifest', 'Missing or invalid images list');
      }
    }

    if (isV2) {
      if (obj['family'] !== 'maven' && obj['family'] !== 'node') {
        throw new StackLayerError(
          'invalid_manifest',
          `Invalid manifest family: ${String(obj['family'])}, expected 'maven' or 'node'`,
        );
      }
      if (
        typeof obj['toolchainImage'] !== 'string' ||
        !/^.+@sha256:[0-9a-fA-F]{64}$/.test(obj['toolchainImage'])
      ) {
        throw new StackLayerError(
          'invalid_manifest',
          `Invalid toolchainImage format: ${String(obj['toolchainImage'])}`,
        );
      }
      if (obj['templates'] !== undefined) {
        if (!Array.isArray(obj['templates'])) {
          throw new StackLayerError('invalid_manifest', 'templates must be an array');
        }
        const validKinds = new Set(['java', 'angular', 'typescript', 'javascript', 'static']);
        for (const t of obj['templates']) {
          if (
            !t ||
            typeof t !== 'object' ||
            !validKinds.has((t as Record<string, unknown>)['kind'] as string) ||
            typeof (t as Record<string, unknown>)['repository'] !== 'string' ||
            typeof (t as Record<string, unknown>)['commit'] !== 'string' ||
            !/^[0-9a-fA-F]{40}$/.test((t as Record<string, unknown>)['commit'] as string)
          ) {
            throw new StackLayerError('invalid_manifest', 'Invalid template item in manifest');
          }
        }
      }
    }

    const keyId = obj['keyId'];
    if (this.packaged && keyId === 'dev-only') {
      throw new StackLayerError(
        'unsupported_key',
        'Development guest image keys are not accepted in packaged builds.',
      );
    }

    const publicKeyPem = this.packaged
      ? this.publicKeys[keyId]
      : (this.publicKeys[keyId] ?? this.devPublicKey);
    if (!publicKeyPem) {
      throw new StackLayerError(
        'unsupported_key',
        `Signing keyId '${keyId}' is not recognized or pinned.`,
      );
    }

    // Canonicalize without the signature field
    const { signature, ...unsignedManifest } = obj;
    let canonicalText: string;
    try {
      canonicalText = canonicalizeJcs(unsignedManifest);
    } catch (err: unknown) {
      throw new StackLayerError(
        'invalid_manifest',
        `JCS canonicalization failed: ${(err as Error).message}`,
      );
    }

    const verified = verifyEd25519Signature(
      Buffer.from(canonicalText, 'utf8'),
      signature,
      publicKeyPem,
    );
    if (!verified) {
      throw new StackLayerError(
        'signature_invalid',
        'Manifest Ed25519 signature verification failed',
      );
    }

    return obj as unknown as SignedStackManifest;
  }

  /**
   * Directory where stack layers are cached: <appDataDir>/vm/stack-layers
   */
  getLayersDir(): string {
    return join(this.appDataDir, 'vm', 'stack-layers');
  }

  /**
   * Evicts cached layer files not matching the active sha256 digests.
   */
  evictUnusedLayers(activeSha256s: readonly string[]): void {
    const keep = new Set(activeSha256s);
    const layersDir = this.getLayersDir();
    if (!existsSync(layersDir)) return;
    try {
      const files = readdirSync(layersDir);
      for (const file of files) {
        const match = /^([0-9a-f]{64})\.(squashfs|partial)$/.exec(file);
        if (!match || !match[1]) continue;
        const fileSha256 = match[1];
        if (!keep.has(fileSha256)) {
          try {
            unlinkSync(join(layersDir, file));
          } catch {
            // ignore
          }
        }
      }
    } catch {
      // ignore readdir error
    }
  }

  /**
   * Re-verifies every time before returning the verified path for attaching.
   */
  async verifyExistingLayer(
    filePath: string,
    expectedSha256: string,
    expectedSize: number,
  ): Promise<boolean> {
    if (!existsSync(filePath)) {
      return false;
    }
    try {
      const st = statSync(filePath);
      if (st.size !== expectedSize) {
        return false;
      }
      const readStream = createReadStream(filePath);
      const { sha256, size } = await computeStreamSha256(readStream);
      return sha256 === expectedSha256 && size === expectedSize;
    } catch {
      return false;
    }
  }

  /**
   * Ensures the layer is downloaded, verified, and cached.
   * Evicts any layers not present in activeSha256s.
   * Re-verifies every time before returning.
   */
  async ensureLayer(
    sessionId: string,
    manifest: SignedStackManifest,
    expectedImageDigests: readonly string[],
    activeSha256s?: readonly string[],
  ): Promise<string> {
    // 1. Verify expected image digests
    if ('images' in manifest && Array.isArray(manifest.images)) {
      for (const expectedDigest of expectedImageDigests) {
        if (!manifest.images.includes(expectedDigest)) {
          throw new StackLayerError(
            'digest_missing',
            `Required session stack image digest '${expectedDigest}' is not listed in manifest images: [${manifest.images.join(', ')}]`,
          );
        }
      }
    } else if ('toolchainImage' in manifest && typeof manifest.toolchainImage === 'string') {
      const match = /@(sha256:[a-f0-9]{64})$/i.exec(manifest.toolchainImage);
      const digest = match?.[1]?.toLowerCase();
      if (
        digest &&
        expectedImageDigests.length > 0 &&
        !expectedImageDigests.map((d) => d.toLowerCase()).includes(digest)
      ) {
        throw new StackLayerError(
          'digest_missing',
          `Required session stack image digest '${digest}' is not listed in stack toolchains: [${expectedImageDigests.join(', ')}]`,
        );
      }
    }

    const layersDir = this.getLayersDir();
    if (!existsSync(layersDir)) {
      mkdirSync(layersDir, { recursive: true });
    }

    const sha256 = manifest.layer.sha256;
    const expectedSize = manifest.layer.size;
    const finalPath = join(layersDir, `${sha256}.squashfs`);
    const partialPath = join(layersDir, `${sha256}.partial`);

    // 2. Evict cache entries not matching active layers
    this.evictUnusedLayers(activeSha256s ?? [sha256]);

    // 3. Check if final file exists and is valid (re-verify sha256 streamed EVERY time)
    if (await this.verifyExistingLayer(finalPath, sha256, expectedSize)) {
      return finalPath;
    }

    // If corrupted or mismatched, delete it
    if (existsSync(finalPath)) {
      try {
        unlinkSync(finalPath);
      } catch {
        // ignore
      }
    }

    // 4. Download with Range resume and bounded retries (max 5, backoff)
    await this.downloadWithResumeAndRetries(sessionId, sha256, expectedSize, partialPath);

    // 5. Verify the downloaded partial file
    const partialStream = createReadStream(partialPath);
    const result = await computeStreamSha256(partialStream);
    if (result.sha256 !== sha256 || result.size !== expectedSize) {
      if (existsSync(partialPath)) {
        unlinkSync(partialPath);
      }
      throw new StackLayerError(
        'integrity_mismatch',
        `Downloaded layer mismatch: expected sha256=${sha256} size=${expectedSize}, got sha256=${result.sha256} size=${result.size}`,
      );
    }

    // 6. Atomic rename to <sha256>.squashfs (mode 0600)
    try {
      renameSync(partialPath, finalPath);
    } catch (err: unknown) {
      if (existsSync(partialPath)) {
        unlinkSync(partialPath);
      }
      throw new StackLayerError(
        'io_error',
        `Failed to rename layer to final path: ${(err as Error).message}`,
      );
    }

    return finalPath;
  }

  /**
   * Ensures all given layers are downloaded, verified, and cached across N layers.
   */
  async ensureLayers(
    sessionId: string,
    layerItems: readonly VerifiedLayerManifestItem[],
    expectedImageDigests: readonly string[],
  ): Promise<Array<{ family: StackLayerFamily; path: string; isV1?: boolean }>> {
    const activeSha256s = layerItems.map((item) => item.manifest.layer.sha256);
    this.evictUnusedLayers(activeSha256s);

    const results: Array<{ family: StackLayerFamily; path: string; isV1?: boolean }> = [];
    for (const item of layerItems) {
      const path = await this.ensureLayer(
        sessionId,
        item.manifest,
        expectedImageDigests,
        activeSha256s,
      );
      results.push({
        family: item.family,
        path,
        ...(item.isV1 !== undefined ? { isV1: item.isV1 } : {}),
      });
    }
    return results;
  }

  private async downloadWithResumeAndRetries(
    sessionId: string,
    sha256: string,
    expectedSize: number,
    partialPath: string,
  ): Promise<void> {
    const maxRetries = 5;
    let attempt = 0;

    while (attempt < maxRetries) {
      attempt++;
      let currentBytes = 0;
      if (existsSync(partialPath)) {
        const st = statSync(partialPath);
        currentBytes = st.size;
        if (currentBytes > expectedSize) {
          unlinkSync(partialPath);
          currentBytes = 0;
        } else if (currentBytes === expectedSize) {
          // Already have all bytes, will verify
          return;
        }
      }

      const token = await this.tokenProvider();
      const url = `${this.gatewayOrigin}/api/practical-challenge/assessment/sessions/${encodeURIComponent(
        sessionId,
      )}/stack-layer/blob/${encodeURIComponent(sha256)}`;

      const headers: Record<string, string> = {
        Authorization: `Bearer ${token}`,
        ...(this.contractVersion === undefined
          ? {}
          : { 'X-Assessment-Contract': this.contractVersion }),
      };
      if (currentBytes > 0) {
        headers['Range'] = `bytes=${currentBytes}-`;
      }

      try {
        const response = await this.doFetch(url, {
          method: 'GET',
          headers,
        });

        if (response.status === 416) {
          // Bad Range: delete partial and start fresh
          if (existsSync(partialPath)) {
            unlinkSync(partialPath);
          }
          currentBytes = 0;
          continue;
        }

        if (response.status !== 200 && response.status !== 206) {
          throw new StackLayerError(
            'download_failed',
            `HTTP ${response.status} ${response.statusText}`,
          );
        }

        // Write chunk by chunk to partialPath
        if (!response.body) {
          throw new StackLayerError('download_failed', 'Response body is empty');
        }

        // Node Readable from response.body
        const stream = Readable.fromWeb(response.body as WebReadableStream);
        const writeStream = createWriteStream(partialPath, {
          flags: currentBytes > 0 && response.status === 206 ? 'a' : 'w',
          mode: 0o600,
        });

        await pipeline(stream, writeStream);

        // Check if full size downloaded
        const st = statSync(partialPath);
        if (st.size === expectedSize) {
          return;
        }
      } catch (err: unknown) {
        if (attempt >= maxRetries) {
          if (existsSync(partialPath)) {
            unlinkSync(partialPath);
          }
          throw new StackLayerError(
            'download_failed',
            `Layer download failed after ${maxRetries} attempts: ${(err as Error).message}`,
          );
        }
        // Exponential backoff: 200ms, 400ms, 800ms...
        const backoffMs = Math.min(1000 * Math.pow(2, attempt - 1), 5000);
        await this.sleep(backoffMs);
      }
    }
  }

  /**
   * Returns the verified absolute path to be attached read-only as a virtio-blk disk.
   * Throws if the file does not exist or fails verification.
   */
  async getVerifiedDiskPath(manifest: SignedStackManifest): Promise<string> {
    const finalPath = join(this.getLayersDir(), `${manifest.layer.sha256}.squashfs`);
    const valid = await this.verifyExistingLayer(
      finalPath,
      manifest.layer.sha256,
      manifest.layer.size,
    );
    if (!valid) {
      throw new StackLayerError(
        'integrity_mismatch',
        `Stack layer at ${finalPath} is missing or corrupted. Run ensureLayer first.`,
      );
    }
    return finalPath;
  }
}
