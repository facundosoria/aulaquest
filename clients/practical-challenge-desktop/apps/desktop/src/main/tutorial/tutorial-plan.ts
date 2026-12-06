import { isDigest, type Result } from '@tpi/contracts';
import {
  DEFAULT_DOTNET_IMAGE_BYTES,
  DEFAULT_MAVEN_IMAGE_BYTES,
  DEFAULT_NODE_IMAGE_BYTES,
  estimatedImageSizeBytes,
  type ImageToEnsure,
} from '@tpi/core';
import type { ImageLock } from '../image-lock';
import type { ToolchainCatalog, ToolchainFamily } from './toolchain-catalog';

/**
 * What the "prepare the equipment" tutorial downloads: the three platform images of the build's
 * lockfile, the Java toolchain when the backend declares it and, when the student asks for them, the Node and C# toolchains the
 * backend declares. Pure: the caller hands in the lock and the catalog, and gets the list to pull.
 */

export interface TutorialPlanInput {
  /** The bundled lock, or the parse result of it (a parse failure is reported as unusable). */
  readonly lock: ImageLock | Result<ImageLock, readonly string[]>;
  readonly catalog: ToolchainCatalog;
  /** The student ticked the Node and C# box. */
  readonly includeNodeAndCsharp: boolean;
}

export type TutorialPlan = {
  readonly ok: true;
  readonly images: readonly ImageToEnsure[];
  /** Sum of the estimated sizes of `images`; never a zero for an unknown image. */
  readonly totalBytes: number;
  /** Families the student asked for that the backend does not declare yet. */
  readonly omitted: readonly ToolchainFamily[];
  /** Families whose images are in `images`. */
  readonly families: readonly ToolchainFamily[];
  /**
   * The backend declares Java. When it does not, the plan has no Java image, nothing replaces it and
   * the hello-world cannot run; the platform and the other available toolchains are still planned.
   */
  readonly javaAvailable: boolean;
};

export type TutorialPlanFailure = { readonly ok: false; readonly reason: 'lock-unusable' };

const PLATFORM_IMAGES = [
  { key: 'ide', role: 'ide' },
  { key: 'editorGateway', role: 'editor-gateway' },
  { key: 'egressProxy', role: 'egress-proxy' },
] as const;

/** The catalog already says which family an image is, so its size does not come from its name. */
const FAMILY_DEFAULT_BYTES: Readonly<Record<ToolchainFamily, number>> = {
  java: DEFAULT_MAVEN_IMAGE_BYTES,
  node: DEFAULT_NODE_IMAGE_BYTES,
  csharp: DEFAULT_DOTNET_IMAGE_BYTES,
};

const OPTIONAL_FAMILIES: readonly ToolchainFamily[] = ['node', 'csharp'];

function usableLock(input: TutorialPlanInput['lock']): ImageLock | undefined {
  const lock = 'ok' in input ? (input.ok ? input.value : undefined) : input;
  if (lock === undefined || lock.stub) return undefined;
  for (const { key } of PLATFORM_IMAGES) {
    const entry = lock.images[key];
    if (entry.repository.trim() === '' || !isDigest(entry.digest)) return undefined;
  }
  return lock;
}

export function buildTutorialPlan(input: TutorialPlanInput): TutorialPlan | TutorialPlanFailure {
  const lock = usableLock(input.lock);
  if (lock === undefined) return { ok: false, reason: 'lock-unusable' };

  const java = input.catalog.java;

  const images: ImageToEnsure[] = PLATFORM_IMAGES.map(({ key, role }) => {
    const entry = lock.images[key];
    return {
      reference: `${entry.repository}@${entry.digest}`,
      role,
      origin: 'registry',
      ...(entry.sizeBytes === undefined ? {} : { sizeBytes: entry.sizeBytes }),
    };
  });
  const families: ToolchainFamily[] = [];
  if (java.status === 'ready') {
    images.push({
      reference: java.imageRef,
      role: 'toolchain',
      origin: 'registry',
      sizeBytes: FAMILY_DEFAULT_BYTES.java,
    });
    families.push('java');
  }
  const omitted: ToolchainFamily[] = [];
  if (input.includeNodeAndCsharp) {
    for (const family of OPTIONAL_FAMILIES) {
      const entry = input.catalog[family];
      if (entry.status === 'ready') {
        images.push({
          reference: entry.imageRef,
          role: 'toolchain',
          origin: 'registry',
          sizeBytes: FAMILY_DEFAULT_BYTES[family],
        });
        families.push(family);
      } else {
        omitted.push(family);
      }
    }
  }

  const totalBytes = images.reduce((sum, image) => sum + estimatedImageSizeBytes(image), 0);
  return {
    ok: true,
    images,
    totalBytes,
    omitted,
    families,
    javaAvailable: java.status === 'ready',
  };
}
