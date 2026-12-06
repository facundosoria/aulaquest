import { readFileSync } from 'node:fs';
import type { Stack } from '@tpi/contracts';
import {
  StackLayerClient,
  StackLayerError,
  type SignedStackManifest,
  type StackLayerClientDeps,
  type VerifiedLayerManifestItem,
} from './stack-layer-client';

/** The OCI digests (`sha256:<64 hex>`) the session stack requires the layer to carry. */
export function stackImageDigests(stack: Stack): string[] {
  const digests = new Set<string>();
  for (const entry of [...stack.toolchains, ...stack.services]) {
    const match = /@(sha256:[a-f0-9]{64})$/i.exec(entry.image);
    if (match?.[1] !== undefined) digests.add(match[1].toLowerCase());
  }
  return [...digests];
}

/** A stack layer built in this checkout, used in development when the gateway serves none. */
export interface LocalStackLayer {
  readonly manifestPath: string;
  readonly layerPath: string;
}

export interface ResolvedStackDisk {
  readonly family: string;
  readonly path: string;
  readonly isV1?: boolean | undefined;
}

export interface StackDiskResolverOptions {
  readonly client: Pick<StackLayerClient, 'fetchManifest' | 'ensureLayer'> &
    Partial<
      Pick<
        StackLayerClient,
        'verifyAndParseManifest' | 'verifyExistingLayer' | 'fetchManifests' | 'ensureLayers'
      >
    >;
  readonly arch: 'aarch64' | 'x86_64';
  /**
   * Development only. Used when the gateway answers 404 to the manifest: the layer is verified like a
   * downloaded one (signature, image digests, sha256) and any mismatch fails closed. The composition
   * root never passes it in a packaged app.
   */
  readonly localLayer?: LocalStackLayer;
  /** The stack of the session (the one its pairing exchange delivered); undefined when it is not known. */
  readonly stack: (sessionId: string) => Stack | undefined;
  readonly onWarning?: (message: string) => void;
}

/** The stack the layers of a session are resolved for: the session's own, never a default one. */
function sessionStackOf(options: StackDiskResolverOptions, sessionId: string): Stack {
  const stack = options.stack(sessionId);
  if (stack === undefined) {
    throw new StackLayerError(
      'no_session_stack',
      'The session stack is not known: no stack layer is resolved for it.',
    );
  }
  return stack;
}

/** Verifies the layer built in this checkout with the same checks as a downloaded one, then returns its disk entry. */
async function verifyLocalLayer(
  options: StackDiskResolverOptions,
  local: LocalStackLayer,
  sessionId: string,
): Promise<ResolvedStackDisk[]> {
  const { client } = options;
  if (client.verifyAndParseManifest === undefined || client.verifyExistingLayer === undefined) {
    throw new StackLayerError(
      'invalid_manifest',
      'The stack layer client cannot verify a local layer',
    );
  }
  let raw: unknown;
  try {
    raw = JSON.parse(readFileSync(local.manifestPath, 'utf8'));
  } catch {
    throw new StackLayerError('io_error', 'The local stack layer manifest could not be read');
  }
  const manifest: SignedStackManifest = client.verifyAndParseManifest(raw, options.arch);
  const digests = stackImageDigests(sessionStackOf(options, sessionId));
  if ('images' in manifest && Array.isArray(manifest.images)) {
    for (const digest of digests) {
      if (!manifest.images.includes(digest)) {
        throw new StackLayerError(
          'digest_missing',
          `Required session stack image digest '${digest}' is not listed in the local manifest`,
        );
      }
    }
  } else if ('toolchainImage' in manifest && typeof manifest.toolchainImage === 'string') {
    const match = /@(sha256:[a-f0-9]{64})$/i.exec(manifest.toolchainImage);
    const digest = match?.[1]?.toLowerCase();
    if (digest && digests.length > 0 && !digests.map((d) => d.toLowerCase()).includes(digest)) {
      throw new StackLayerError(
        'digest_missing',
        `Required session stack image digest '${digest}' is not listed in the local manifest`,
      );
    }
  }
  if (
    !(await client.verifyExistingLayer(local.layerPath, manifest.layer.sha256, manifest.layer.size))
  ) {
    throw new StackLayerError(
      'integrity_mismatch',
      'The local stack layer does not match its signed manifest',
    );
  }
  options.onWarning?.(
    'The gateway serves no stack layer: using the local development layer (its signed manifest verified).',
  );
  const family = 'family' in manifest ? manifest.family : 'maven';
  const isV1 = !('family' in manifest);
  return [{ family, path: local.layerPath, isV1 }];
}

/**
 * Resolves the verified stack layer disks for a session start. A gateway that does not serve layers (the
 * route answers 404) boots the guest without one, so editing still works; any integrity failure fails closed.
 * Returns an ordered list { family, path } of verified layer disks.
 */
export function createStackDiskResolver(
  options: StackDiskResolverOptions,
): (sessionId: string) => Promise<ResolvedStackDisk[] | undefined> {
  return async (sessionId) => {
    // Fail closed before any request: a session without its own stack never gets another one's layers.
    const stack = sessionStackOf(options, sessionId);
    let layerItems: VerifiedLayerManifestItem[];
    try {
      if (typeof options.client.fetchManifests === 'function') {
        layerItems = await options.client.fetchManifests(sessionId, options.arch);
      } else {
        const manifest = await options.client.fetchManifest(sessionId, options.arch);
        layerItems = [{ family: 'maven', manifest, isV1: true }];
      }
    } catch (error) {
      if (
        error instanceof StackLayerError &&
        error.code === 'http_error' &&
        /HTTP 404/.test(error.message)
      ) {
        if (options.localLayer !== undefined) {
          return verifyLocalLayer(options, options.localLayer, sessionId);
        }
        options.onWarning?.(
          'The gateway serves no stack layer: Maven runs without a pre-loaded repository.',
        );
        return undefined;
      }
      throw error;
    }

    const digests = stackImageDigests(stack);
    if (typeof options.client.ensureLayers === 'function') {
      return options.client.ensureLayers(sessionId, layerItems, digests);
    }

    const disks: ResolvedStackDisk[] = [];
    const activeSha256s = layerItems.map((item) => item.manifest.layer.sha256);
    for (const item of layerItems) {
      const diskPath = await options.client.ensureLayer(
        sessionId,
        item.manifest,
        digests,
        ...(layerItems.length > 1 ? [activeSha256s] : []),
      );
      disks.push({
        family: item.family,
        path: diskPath,
        ...(item.isV1 !== undefined ? { isV1: item.isV1 } : {}),
      });
    }
    return disks;
  };
}

/** Builds the client for the main process: only the gateway origin, with the pinned or development keys. */
export function createStackLayerClient(
  deps: Pick<
    StackLayerClientDeps,
    'gatewayOrigin' | 'appDataDir' | 'tokenProvider' | 'packaged' | 'publicKeys' | 'contractVersion'
  > & {
    readonly devPublicKeyPath?: string;
  },
): StackLayerClient {
  let devPublicKey: string | undefined;
  if (deps.packaged !== true && deps.devPublicKeyPath !== undefined) {
    try {
      devPublicKey = readFileSync(deps.devPublicKeyPath, 'utf8');
    } catch {
      devPublicKey = undefined;
    }
  }
  return new StackLayerClient({
    gatewayOrigin: deps.gatewayOrigin,
    tokenProvider: deps.tokenProvider,
    ...(deps.contractVersion === undefined ? {} : { contractVersion: deps.contractVersion }),
    ...(deps.appDataDir === undefined ? {} : { appDataDir: deps.appDataDir }),
    ...(deps.packaged === undefined ? {} : { packaged: deps.packaged }),
    ...(deps.publicKeys === undefined ? {} : { publicKeys: deps.publicKeys }),
    ...(devPublicKey === undefined ? {} : { devPublicKey }),
  });
}
