import {
  parseDigest,
  parsePinnedImage,
  vmEnvironmentReportPayloadSchema,
  vmGuestImageViewSchema,
  type Digest,
  type Stack,
  type VmEnvironmentReportPayload,
  type VmGuestImageView,
} from '@tpi/contracts';
import {
  PortError,
  type ImageOrigin,
  type ImageSourcePort,
  type PlatformImageSources,
  type ResolvedImage,
} from '@tpi/core';
import { sha256Jcs } from '@tpi/core/assessment-telemetry';

export interface VmGuestImageConfig {
  /** Digest of the guest rootfs image (must be sha256:<64 hex>). */
  readonly digest: string;
  /** Full reference, defaults to `tpi-guest-image@<digest>`. */
  readonly reference?: string;
  /** Origin of the image, defaults to 'registry'. */
  readonly origin?: ImageOrigin;
  /** Uncompressed image size in bytes if known. */
  readonly sizeBytes?: number;
}

export interface IdeImageSourceLike {
  resolve(): Promise<string>;
  cancel?(): void;
}

/**
 * Creates an `ImageSourcePort` for the microVM guest rootfs image.
 */
export function createVmGuestImageSource(config: VmGuestImageConfig): ImageSourcePort {
  const parsed = parseDigest(config.digest);
  if (!parsed.ok) {
    throw new PortError('invalid-response', `Invalid VM guest image digest: ${config.digest}`);
  }

  const digest: Digest = parsed.value;
  const reference = config.reference ?? `tpi-guest-image@${digest}`;
  const origin: ImageOrigin = config.origin ?? 'registry';
  const sizeBytes = config.sizeBytes;

  return {
    resolve(): Promise<ResolvedImage> {
      return Promise.resolve({
        reference,
        digest,
        origin,
        ...(sizeBytes !== undefined ? { sizeBytes } : {}),
      });
    },
  };
}

/**
 * Null ImageSourcePort for components not needed in VM runtime (such as editorGateway or egressProxy).
 */
export function createNullImageSource(roleName: string): ImageSourcePort {
  return {
    resolve(): Promise<ResolvedImage> {
      return Promise.reject(
        new PortError('not-found', `${roleName} container image is not used in VM runtime`),
      );
    },
  };
}

/**
 * Creates the platform image sources for the VM runtime.
 * In VM mode, `ide` resolves the microVM guest rootfs image, while `editorGateway`
 * and `egressProxy` are null adapters since those services run in the host or are absent.
 */
export function createVmPlatformImageSources(
  guestSourceOrConfig: ImageSourcePort | VmGuestImageConfig,
): PlatformImageSources {
  const ide: ImageSourcePort =
    'resolve' in guestSourceOrConfig
      ? guestSourceOrConfig
      : createVmGuestImageSource(guestSourceOrConfig);

  return {
    ide,
    editorGateway: createNullImageSource('editor-gateway'),
    egressProxy: createNullImageSource('egress-proxy'),
  };
}

/**
 * Converts an `ImageSourcePort` into the string-resolving shape consumed by runner/session.
 */
export function toIdeImageSource(source: ImageSourcePort): IdeImageSourceLike {
  return {
    async resolve(): Promise<string> {
      const resolved = await source.resolve();
      return resolved.reference;
    },
    cancel(): void {
      source.cancel?.();
    },
  };
}

/**
 * Builds a `VmGuestImageView` conforming to `vmGuestImageViewSchema` from contracts.
 */
export function toVmGuestImageView(resolved: ResolvedImage, present = true): VmGuestImageView {
  const view: VmGuestImageView = {
    ref: resolved.reference,
    digest: resolved.digest,
    present,
    ...(resolved.sizeBytes !== undefined ? { sizeBytes: resolved.sizeBytes } : {}),
  };
  return vmGuestImageViewSchema.parse(view);
}

// -------------------------------------------------------------------------------------------------
// VM Engine and Digest Reporting Support (DSK-041, CON-101)
// -------------------------------------------------------------------------------------------------

export interface VmEnvironmentReportInput {
  readonly appVersion: string;
  readonly os: string;
  /** Name of the hypervisor/engine, e.g. 'virtualization-framework'. */
  readonly vmEngine: string;
  /** Version of the engine, e.g. '9.0.0'. */
  readonly vmEngineVersion: string;
  /** Optional detail or hypervisor backend, e.g. 'microvm-kvm' or 'whpx'. */
  readonly hypervisorDetail?: string;
  /** Guest rootfs digest (sha256:<64 hex>). */
  readonly guestImageDigest: string;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
}

/**
 * Formats the VM engine identification string for wire compatibility in `dockerVersion`.
 * Per DSK-041 and fixture `CON-101-env-reported-vm-v1`, this field retains the name `dockerVersion`
 * but conveys the microVM engine and hypervisor type (e.g. `qemu-9.0.0 (microvm-kvm)`).
 */
export function formatVmEngineVersion(
  engine: string,
  version: string,
  hypervisorDetail?: string,
): string {
  const base = `${engine}-${version}`;
  return hypervisorDetail ? `${base} (${hypervisorDetail})` : base;
}

/**
 * Builds the CON-101 / DSK-041 environment report payload in microVM mode.
 * Preserves the exact wire compatibility required by the backend platform:
 * - `dockerVersion`: carries the VM engine and hypervisor version.
 * - `ideImageDigest`: carries the guest rootfs cryptographic digest.
 * - `toolchainImageDigests`: carries the pinned OCI stack toolchain digests.
 * - `stackHash`: SHA-256 JCS of the session stack.
 */
export function createVmEnvironmentReportPayload(
  input: VmEnvironmentReportInput,
): VmEnvironmentReportPayload {
  const guestDigest = parseDigest(input.guestImageDigest);
  if (!guestDigest.ok) {
    throw new TypeError(
      `The running microVM guest rootfs image must expose a valid SHA-256 digest: ${input.guestImageDigest}`,
    );
  }

  const toolchainImageDigests = input.stack.toolchains.map((toolchain) => {
    const image = parsePinnedImage(toolchain.image);
    if (!image.ok) {
      throw new TypeError(
        `Toolchain ${toolchain.alias} is not pinned by digest: ${toolchain.image}`,
      );
    }
    return image.value.digest;
  });

  const dockerVersion = formatVmEngineVersion(
    input.vmEngine,
    input.vmEngineVersion,
    input.hypervisorDetail,
  );

  const payload: VmEnvironmentReportPayload = {
    appVersion: input.appVersion,
    os: input.os,
    dockerVersion,
    ideImageDigest: guestDigest.value,
    toolchainImageDigests,
    stackHash: sha256Jcs(input.reportedStack ?? input.stack),
  };

  return vmEnvironmentReportPayloadSchema.parse(payload);
}
