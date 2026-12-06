#!/usr/bin/env node
import { writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

export const VALID_FAMILIES = Object.freeze(['maven', 'node']);
export const VALID_KINDS = Object.freeze(['java', 'angular', 'typescript', 'javascript', 'static']);

export const TOOLCHAIN_IMAGE_REGEX = /^[a-z0-9./_-]+(:[A-Za-z0-9._-]+)?@sha256:[0-9a-f]{64}$/;
export const COMMIT_HEX_REGEX = /^[0-9a-f]{40}$/;
export const DEFAULT_ALLOWED_PREFIX = 'https://github.com/2026-P4-BE/';
export const REPO_NAME_REGEX = /^[a-zA-Z0-9_.-]+(?:\.git)?$/;

/**
 * Validates toolchain family.
 */
export function validateFamily(family) {
  if (!family || typeof family !== 'string') {
    throw new Error('family is required');
  }
  const normalized = family.trim().toLowerCase();
  if (!VALID_FAMILIES.includes(normalized)) {
    throw new Error(`invalid family "${family}": must be one of ${VALID_FAMILIES.join(', ')}`);
  }
  return normalized;
}

/**
 * Validates toolchain OCI image reference pinned by sha256 digest.
 */
export function validateToolchainImage(image) {
  if (!image || typeof image !== 'string') {
    throw new Error('toolchain image is required');
  }
  const trimmed = image.trim();
  if (!TOOLCHAIN_IMAGE_REGEX.test(trimmed)) {
    throw new Error(
      `invalid toolchain image "${image}": must match pattern ^[a-z0-9./_-]+(:[A-Za-z0-9._-]+)?@sha256:[0-9a-f]{64}$`,
    );
  }
  const digest = trimmed.split('@sha256:')[1];
  return { image: trimmed, digest };
}

/**
 * Validates template repository URL against allowlist.
 */
export function validateTemplateUrl(
  url,
  allowedPrefix = DEFAULT_ALLOWED_PREFIX,
  allowedRegex = null,
) {
  if (!url || typeof url !== 'string') {
    throw new Error('template URL is required');
  }
  const trimmed = url.trim();

  if (allowedRegex) {
    const regex = typeof allowedRegex === 'string' ? new RegExp(allowedRegex) : allowedRegex;
    if (!regex.test(trimmed)) {
      throw new Error(`template URL "${url}" does not match allowed pattern ${regex}`);
    }
    return trimmed;
  }

  const prefix = allowedPrefix || DEFAULT_ALLOWED_PREFIX;
  if (!trimmed.startsWith(prefix)) {
    throw new Error(`template URL "${url}" is not allowed: must start with "${prefix}"`);
  }

  const repoPart = trimmed.slice(prefix.length);
  if (!repoPart || !REPO_NAME_REGEX.test(repoPart)) {
    throw new Error(`template URL "${url}" has invalid repository name "${repoPart}"`);
  }

  return trimmed;
}

/**
 * Parses and validates an individual template spec: kind=url#commit
 */
export function parseTemplateItem(
  item,
  family,
  allowedPrefix = DEFAULT_ALLOWED_PREFIX,
  allowedRegex = null,
) {
  if (!item || typeof item !== 'string') {
    throw new Error('template item must be a non-empty string');
  }
  const trimmed = item.trim();
  const eqIdx = trimmed.indexOf('=');
  if (eqIdx <= 0) {
    throw new Error(`invalid template spec "${item}": must be kind=url#commit`);
  }
  const kind = trimmed.slice(0, eqIdx).trim().toLowerCase();
  const rest = trimmed.slice(eqIdx + 1).trim();

  if (!VALID_KINDS.includes(kind)) {
    throw new Error(`invalid template kind "${kind}": must be one of ${VALID_KINDS.join(', ')}`);
  }

  if (family === 'maven' && kind !== 'java') {
    throw new Error(`family "maven" only accepts kind "java", got "${kind}"`);
  }
  if (family === 'node' && kind === 'java') {
    throw new Error(`family "node" does not accept kind "java", got "${kind}"`);
  }

  const hashIdx = rest.indexOf('#');
  if (hashIdx <= 0 || hashIdx === rest.length - 1) {
    throw new Error(`invalid template spec "${item}": missing commit hash after #`);
  }

  const rawUrl = rest.slice(0, hashIdx).trim();
  const commit = rest
    .slice(hashIdx + 1)
    .trim()
    .toLowerCase();

  const url = validateTemplateUrl(rawUrl, allowedPrefix, allowedRegex);

  if (!COMMIT_HEX_REGEX.test(commit)) {
    throw new Error(
      `invalid commit hash "${commit}" for template "${kind}": must be mandatory 40 lowercase hex characters`,
    );
  }

  return { kind, url, commit };
}

/**
 * Validates the full set of stack layer build inputs.
 */
export function validateLayerInputs({
  family,
  toolchainImage,
  templateRepos,
  allowedPrefix = process.env.ALLOWED_REPO_PREFIX || DEFAULT_ALLOWED_PREFIX,
  allowedRegex = process.env.ALLOWED_REPO_REGEX || null,
}) {
  const validatedFamily = validateFamily(family);
  const { image: validatedImage, digest } = validateToolchainImage(toolchainImage);

  if (!templateRepos) {
    throw new Error('at least one template repo is required');
  }

  const items = Array.isArray(templateRepos)
    ? templateRepos.flatMap((r) => r.trim().split(/\s+/)).filter(Boolean)
    : templateRepos.trim().split(/\s+/).filter(Boolean);

  if (items.length === 0) {
    throw new Error('at least one template repo is required');
  }

  const templates = [];
  const seenKinds = new Set();

  for (const item of items) {
    const parsed = parseTemplateItem(item, validatedFamily, allowedPrefix, allowedRegex);
    if (seenKinds.has(parsed.kind)) {
      throw new Error(`duplicate template kind "${parsed.kind}"`);
    }
    seenKinds.add(parsed.kind);
    templates.push(parsed);
  }

  // Deterministic order by kind
  templates.sort((a, b) => a.kind.localeCompare(b.kind));

  return {
    ok: true,
    family: validatedFamily,
    toolchainImage: validatedImage,
    toolchainDigest: digest,
    templates,
  };
}

export function parseCliArgs(argv) {
  const options = {
    family: process.env.FAMILY || null,
    toolchainImage: process.env.TOOLCHAIN_IMAGE || null,
    templateRepos: process.env.TEMPLATE_REPOS || null,
    allowedPrefix: process.env.ALLOWED_REPO_PREFIX || DEFAULT_ALLOWED_PREFIX,
    allowedRegex: process.env.ALLOWED_REPO_REGEX || null,
    outJson: null,
  };

  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--family' && argv[i + 1]) {
      options.family = argv[++i];
    } else if (arg === '--toolchain-image' && argv[i + 1]) {
      options.toolchainImage = argv[++i];
    } else if (arg === '--template-repos' && argv[i + 1]) {
      options.templateRepos = options.templateRepos
        ? `${options.templateRepos} ${argv[++i]}`
        : argv[++i];
    } else if (arg === '--allowed-prefix' && argv[i + 1]) {
      options.allowedPrefix = argv[++i];
    } else if (arg === '--allowed-regex' && argv[i + 1]) {
      options.allowedRegex = argv[++i];
    } else if (arg === '--out-json' && argv[i + 1]) {
      options.outJson = argv[++i];
    }
  }

  return options;
}

export async function main(argv = process.argv.slice(2)) {
  const options = parseCliArgs(argv);
  try {
    const result = validateLayerInputs(options);
    if (options.outJson) {
      await writeFile(resolve(options.outJson), `${JSON.stringify(result, null, 2)}\n`);
    }
    console.log(JSON.stringify(result, null, 2));
  } catch (error) {
    console.error(`validate-layer-inputs: ${error.message}`);
    process.exit(1);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch((err) => {
    console.error(`validate-layer-inputs fatal: ${err.message}`);
    process.exit(1);
  });
}
