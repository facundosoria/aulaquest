import { describe, expect, it } from 'vitest';
import {
  DEFAULT_DOTNET_IMAGE_BYTES,
  DEFAULT_MAVEN_IMAGE_BYTES,
  DEFAULT_NODE_IMAGE_BYTES,
  DEFAULT_SERVICE_IMAGE_BYTES,
  DEFAULT_SQL_RUNNER_BYTES,
  DEFAULT_UNKNOWN_IMAGE_BYTES,
  estimatedImageSizeBytes,
  estimatedImagesBytes,
} from './image-sizes';

describe('conservative image sizes for the disk check (audit 2026-11-10)', () => {
  it('never returns zero or undefined, even for an unknown image', () => {
    expect(estimatedImageSizeBytes({ reference: 'weird@sha256:x' })).toBe(
      DEFAULT_UNKNOWN_IMAGE_BYTES,
    );
    expect(
      estimatedImageSizeBytes({ reference: 'maven@sha256:x', role: 'toolchain', sizeBytes: 0 }),
    ).toBe(DEFAULT_MAVEN_IMAGE_BYTES);
  });

  it('a real size always wins over the default', () => {
    expect(
      estimatedImageSizeBytes({ reference: 'node@sha256:x', role: 'toolchain', sizeBytes: 123 }),
    ).toBe(123);
  });

  it.each([
    ['maven@sha256:x', 'toolchain', DEFAULT_MAVEN_IMAGE_BYTES],
    ['node@sha256:x', 'toolchain', DEFAULT_NODE_IMAGE_BYTES],
    ['node:22@sha256:x', 'toolchain', DEFAULT_NODE_IMAGE_BYTES],
    ['tpi-node@sha256:x', 'toolchain', DEFAULT_NODE_IMAGE_BYTES],
    ['ghcr.io/x/node-22@sha256:x', 'toolchain', DEFAULT_NODE_IMAGE_BYTES],
    ['ghcr.io/x/sandbox_node22@sha256:x', 'toolchain', DEFAULT_NODE_IMAGE_BYTES],
    ['ghcr.io/x/nodemon@sha256:x', 'toolchain', DEFAULT_UNKNOWN_IMAGE_BYTES],
    ['mcr.microsoft.com/dotnet/sdk@sha256:x', 'toolchain', DEFAULT_DOTNET_IMAGE_BYTES],
    ['sandbox-dotnet@sha256:x', 'toolchain', DEFAULT_DOTNET_IMAGE_BYTES],
    ['sandbox-sql-h2@sha256:x', 'sql-runner', DEFAULT_SQL_RUNNER_BYTES],
    ['postgres@sha256:x', 'service', DEFAULT_SERVICE_IMAGE_BYTES],
    ['mysql@sha256:x', 'service', DEFAULT_SERVICE_IMAGE_BYTES],
    ['custom@sha256:x', 'toolchain', DEFAULT_UNKNOWN_IMAGE_BYTES],
    ['ghcr.io/org/tpi-ide@sha256:x', 'ide', DEFAULT_UNKNOWN_IMAGE_BYTES],
  ])('defaults %s (%s) to %d bytes', (reference, role, expected) => {
    expect(estimatedImageSizeBytes({ reference, role })).toBe(expected);
  });

  it('adds every missing image, including the ones without a size', () => {
    expect(
      estimatedImagesBytes([
        { reference: 'maven@sha256:x', role: 'toolchain' },
        { reference: 'node@sha256:x', role: 'toolchain' },
        { reference: 'custom@sha256:x', role: 'toolchain' },
      ]),
    ).toBe(DEFAULT_MAVEN_IMAGE_BYTES + DEFAULT_NODE_IMAGE_BYTES + DEFAULT_UNKNOWN_IMAGE_BYTES);
    expect(estimatedImagesBytes([])).toBe(0);
  });
});
