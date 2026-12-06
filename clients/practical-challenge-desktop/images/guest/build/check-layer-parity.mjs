#!/usr/bin/env node
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

export const SUPPORTED_ARCHITECTURES = Object.freeze(['aarch64', 'x86_64']);
const SHA256_HEX_RE = /^[0-9a-fA-F]{64}$/;

/**
 * Extracts a 64-hex SHA256 string from an image reference or raw digest string.
 * Examples:
 *   "maven:3.9-eclipse-temurin-21@sha256:11112222...64hex" -> "11112222...64hex"
 *   "sha256:11112222...64hex" -> "11112222...64hex"
 *   "11112222...64hex" -> "11112222...64hex"
 */
export function extractDigest(imageRef) {
  if (typeof imageRef !== 'string') return null;
  const trimmed = imageRef.trim();
  const atMatch = trimmed.match(/@sha256:([0-9a-fA-F]{64})$/);
  if (atMatch) return atMatch[1].toLowerCase();
  const prefixMatch = trimmed.match(/^sha256:([0-9a-fA-F]{64})$/);
  if (prefixMatch) return prefixMatch[1].toLowerCase();
  if (SHA256_HEX_RE.test(trimmed)) return trimmed.toLowerCase();
  return null;
}

/**
 * Parses backend stack configuration from a JavaScript object or string (JSON or file path).
 * Supports:
 * - array of image strings / digests
 * - object with toolchains: [ { alias, image }, ... ]
 * - object with stacks: [ { toolchains: [...] } ]
 * - object with languages: { java: { image }, typescript: { image } }
 * - map of { name: imageRef }
 */
export async function parseStackConfiguration(input) {
  let config = input;
  if (typeof input === 'string') {
    const trimmed = input.trim();
    if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
      config = JSON.parse(trimmed);
    } else {
      const content = await readFile(resolve(input), 'utf8');
      config = JSON.parse(content);
    }
  }

  const toolchains = [];

  function addToolchain(family, imageRef) {
    const digest = extractDigest(imageRef);
    if (!digest) {
      throw new Error(
        `Invalid or unpinned toolchain image reference (must contain @sha256:<64hex>): "${imageRef}"`,
      );
    }
    toolchains.push({
      family: family || 'unknown',
      imageRef,
      digest,
    });
  }

  if (Array.isArray(config)) {
    for (const item of config) {
      if (typeof item === 'string') {
        addToolchain(null, item);
      } else if (item && typeof item === 'object') {
        addToolchain(
          item.family || item.alias || null,
          item.image || item.toolchainImage || item.imageRef || item.digest,
        );
      }
    }
  } else if (config && typeof config === 'object') {
    if (Array.isArray(config.toolchains)) {
      for (const tc of config.toolchains) {
        addToolchain(
          tc.family || tc.alias || null,
          tc.image || tc.toolchainImage || tc.imageRef || tc.digest,
        );
      }
    } else if (Array.isArray(config.stacks)) {
      for (const stack of config.stacks) {
        if (Array.isArray(stack.toolchains)) {
          for (const tc of stack.toolchains) {
            addToolchain(
              tc.family || tc.alias || null,
              tc.image || tc.toolchainImage || tc.imageRef || tc.digest,
            );
          }
        }
      }
    } else if (config.languages && typeof config.languages === 'object') {
      for (const [lang, spec] of Object.entries(config.languages)) {
        if (spec && typeof spec === 'object' && spec.image) {
          addToolchain(lang, spec.image);
        }
      }
    } else {
      for (const [key, value] of Object.entries(config)) {
        if (typeof value === 'string') {
          addToolchain(key, value);
        } else if (
          value &&
          typeof value === 'object' &&
          (value.image || value.toolchainImage || value.digest)
        ) {
          addToolchain(key, value.image || value.toolchainImage || value.digest);
        }
      }
    }
  }

  if (toolchains.length === 0) {
    throw new Error('No toolchains found in stack configuration');
  }

  return toolchains;
}

/**
 * Finds the manifest file path for a given architecture and toolchain digest.
 * Layout per CONTRACTS.md C3:
 *   {root}/manifests/{arch}/{toolchainDigestHex}.json
 * Also supports:
 *   {root}/{arch}/{toolchainDigestHex}.json
 */
export function resolveManifestPath(baseDir, arch, digest) {
  const candidate1 = join(baseDir, 'manifests', arch, `${digest}.json`);
  if (existsSync(candidate1)) return candidate1;
  const candidate2 = join(baseDir, arch, `${digest}.json`);
  if (existsSync(candidate2)) return candidate2;
  return null;
}

/**
 * Checks layer parity across architectures for every toolchain in stack configuration.
 */
export async function checkLayerParity({ config, manifestsDir, arches = SUPPORTED_ARCHITECTURES }) {
  const toolchains = await parseStackConfiguration(config);
  const resolvedManifestsDir = resolve(manifestsDir);
  const errors = [];
  const checked = [];

  for (const tc of toolchains) {
    const { digest, imageRef, family } = tc;
    const archManifests = {};

    for (const arch of arches) {
      const manifestPath = resolveManifestPath(resolvedManifestsDir, arch, digest);
      if (!manifestPath) {
        errors.push(
          `Missing layer manifest for toolchain "${imageRef}" (digest: ${digest}) on arch "${arch}". Expected at ${join(resolvedManifestsDir, 'manifests', arch, `${digest}.json`)}`,
        );
        continue;
      }

      let content;
      try {
        content = JSON.parse(await readFile(manifestPath, 'utf8'));
      } catch (err) {
        errors.push(`Failed to parse manifest at ${manifestPath}: ${err.message}`);
        continue;
      }

      // Check architecture in manifest
      if (content.arch && content.arch !== arch) {
        errors.push(
          `Manifest at ${manifestPath} has mismatched arch "${content.arch}" (expected "${arch}")`,
        );
      }

      // Check toolchain digest in manifest
      const manifestToolchainImage = content.toolchainImage;
      const manifestDigest = extractDigest(
        manifestToolchainImage || (content.images && content.images[0]),
      );
      if (manifestDigest && manifestDigest !== digest) {
        errors.push(
          `Manifest at ${manifestPath} specifies toolchain digest "${manifestDigest}", which differs from configured digest "${digest}"`,
        );
      }

      // Check layer.sha256 existence and format
      const layerSha = content.layer?.sha256;
      if (!layerSha || !SHA256_HEX_RE.test(layerSha)) {
        errors.push(
          `Manifest at ${manifestPath} has invalid or missing layer.sha256: "${layerSha}"`,
        );
      } else {
        // If blobs directory exists, verify the blob is present
        const blobDir1 = join(resolvedManifestsDir, 'blobs');
        const blobDir2 = join(resolvedManifestsDir, '..', 'blobs');
        const blobPath1 = join(blobDir1, layerSha);
        const blobPath2 = join(blobDir2, layerSha);
        if (existsSync(blobDir1) && !existsSync(blobPath1)) {
          errors.push(
            `Manifest at ${manifestPath} references blob "${layerSha}" but blob file is missing at ${blobPath1}`,
          );
        } else if (existsSync(blobDir2) && !existsSync(blobPath2) && !existsSync(blobDir1)) {
          errors.push(
            `Manifest at ${manifestPath} references blob "${layerSha}" but blob file is missing at ${blobPath2}`,
          );
        }
      }

      archManifests[arch] = { manifestPath, content, manifestDigest };
    }

    // Verify consistency across architectures
    const archKeys = Object.keys(archManifests);
    if (archKeys.length === arches.length) {
      const firstArch = archKeys[0];
      const firstManifest = archManifests[firstArch];
      for (let i = 1; i < archKeys.length; i++) {
        const otherArch = archKeys[i];
        const otherManifest = archManifests[otherArch];
        if (
          firstManifest.manifestDigest &&
          otherManifest.manifestDigest &&
          firstManifest.manifestDigest !== otherManifest.manifestDigest
        ) {
          errors.push(
            `Toolchain digest mismatch between architectures for "${imageRef}": ${firstArch}=${firstManifest.manifestDigest} vs ${otherArch}=${otherManifest.manifestDigest}`,
          );
        }
      }
    }

    checked.push({
      toolchain: imageRef,
      digest,
      family,
      arches: archKeys,
    });
  }

  return {
    ok: errors.length === 0,
    errors,
    checked,
  };
}

export async function main(argv = process.argv.slice(2)) {
  let configPath = null;
  let manifestsDir = null;

  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--config' && argv[i + 1]) {
      configPath = argv[++i];
    } else if (
      (arg === '--manifests-dir' || arg === '--manifests' || arg === '--dir') &&
      argv[i + 1]
    ) {
      manifestsDir = argv[++i];
    } else if (!arg.startsWith('--')) {
      if (!configPath) configPath = arg;
      else if (!manifestsDir) manifestsDir = arg;
    }
  }

  if (!configPath || !manifestsDir) {
    console.error(
      'Usage: check-layer-parity.mjs [--config] <configPath|json> [--manifests-dir] <manifestsDir>',
    );
    process.exit(2);
  }

  const result = await checkLayerParity({ config: configPath, manifestsDir });
  if (!result.ok) {
    console.error('Check layer parity FAILED with errors:');
    for (const err of result.errors) {
      console.error(`  - ${err}`);
    }
    process.exit(1);
  }

  console.log(
    JSON.stringify(
      {
        ok: true,
        checkedToolchains: result.checked.length,
        toolchains: result.checked,
      },
      null,
      2,
    ),
  );
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch((err) => {
    console.error(`check-layer-parity: ${err.message}`);
    process.exit(1);
  });
}
