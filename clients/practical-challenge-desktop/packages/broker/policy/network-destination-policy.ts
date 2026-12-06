import { err, ok, type Result } from '@tpi/contracts';

/**
 * Stage 0/1 MicroVM Security Invariants:
 * Working Assumption S1 is not approved (pending backend confirmation BK-0).
 * The guest VM has no NIC. The main process MUST NOT connect to OCI registries
 * or external dependency mirrors; these destinations are unapproved and declared disabled.
 */
export const OCI_REGISTRY_DESTINATIONS_ENABLED = false;
export const DEPENDENCY_MIRROR_DESTINATIONS_ENABLED = false;

/**
 * List of known OCI container registries that are declared disabled.
 * Any outbound request targeting these hosts must be rejected.
 */
export const DISABLED_OCI_REGISTRY_HOSTS = [
  'docker.io',
  'registry-1.docker.io',
  'auth.docker.io',
  'index.docker.io',
  'ghcr.io',
  'pkg.github.com',
  'quay.io',
  'gcr.io',
  'us.gcr.io',
  'eu.gcr.io',
  'asia.gcr.io',
  'public.ecr.aws',
] as const;

/**
 * List of known dependency mirrors and package registries that are declared disabled.
 * Any outbound request targeting these hosts must be rejected.
 */
export const DISABLED_DEPENDENCY_MIRROR_HOSTS = [
  'repo.maven.apache.org',
  'repo1.maven.org',
  'repo2.maven.org',
  'maven.apache.org',
  'registry.npmjs.org',
  'registry.yarnpkg.com',
  'pypi.org',
  'files.pythonhosted.org',
  'rubygems.org',
  'crates.io',
  'proxy.golang.org',
] as const;

export type NetworkPolicyViolationCode =
  | 'EMPTY_DESTINATION'
  | 'MALFORMED_URL'
  | 'DISALLOWED_PROTOCOL'
  | 'CREDENTIALS_FORBIDDEN'
  | 'IP_LITERAL_FORBIDDEN'
  | 'PATH_TRAVERSAL_DETECTED'
  | 'ENCODING_ATTACK_DETECTED'
  | 'DISALLOWED_HOST'
  | 'DISALLOWED_PORT'
  | 'UNAPPROVED_OCI_DESTINATION'
  | 'UNAPPROVED_DEPENDENCY_DESTINATION'
  | 'STUDENT_CONTROLLED_CONFIG_REJECTED';

export interface NetworkDestinationPolicyViolation {
  readonly code: NetworkPolicyViolationCode;
  readonly message: string;
}

export interface ValidatedOutboundDestination {
  /** Normalized lowercase origin: scheme + '://' + host + (port ? ':' + port : ''). */
  readonly origin: string;
  readonly protocol: 'http:' | 'https:';
  readonly hostname: string;
  readonly port: number;
  readonly pathname: string;
  readonly fullUrl: string;
}

export interface FixedNetworkPolicyOptions {
  /**
   * The exact allowed assessment gateway origin (e.g. "https://gateway.tpi.edu.ar").
   * Must be compiled in or fixed in code, never read from student-controlled env.
   */
  readonly gatewayOrigin: string;
  /**
   * Explicit flag indicating local loopback development mode (e.g. against mock-server).
   * Even in dev mode, only 127.0.0.1 or localhost is permitted as loopback.
   */
  readonly allowLoopbackDev?: boolean | undefined;
}

export interface FixedNetworkDestinationPolicy {
  readonly gatewayOrigin: string;
  readonly gatewayHostname: string;
  readonly gatewayPort: number;
  readonly gatewayProtocol: 'http:' | 'https:';
  readonly isLoopbackDev: boolean;
}

const fail = (
  code: NetworkPolicyViolationCode,
  message: string,
): Result<never, NetworkDestinationPolicyViolation> => err({ code, message });

/** Check if host matches an OCI container registry domain. */
export function isOciRegistryHost(hostname: string): boolean {
  const host = hostname.toLowerCase();
  for (const registry of DISABLED_OCI_REGISTRY_HOSTS) {
    if (host === registry || host.endsWith(`.${registry}`)) {
      return true;
    }
  }
  if (
    host.endsWith('.azurecr.io') ||
    host.includes('.ecr.') ||
    host.endsWith('.ecr.aws') ||
    host.includes('docker') ||
    host.includes('container-registry')
  ) {
    return true;
  }
  return false;
}

/** Check if host matches a dependency mirror domain. */
export function isDependencyMirrorHost(hostname: string): boolean {
  const host = hostname.toLowerCase();
  for (const mirror of DISABLED_DEPENDENCY_MIRROR_HOSTS) {
    if (host === mirror || host.endsWith(`.${mirror}`)) {
      return true;
    }
  }
  return false;
}

/** Regex detecting raw IPv4 dotted-quads. */
const IPV4_LITERAL = /^\d{1,3}(?:\.\d{1,3}){3}$/;

/** Dotted-quad or numeric/hex/octal IP tricks or IPv6 literals. */
function isIpAddressOrTrick(host: string): boolean {
  if (IPV4_LITERAL.test(host)) return true;
  if (host.startsWith('[') && host.endsWith(']')) return true;
  if (host.includes(':')) return true;
  // Pure decimal integer IP representation (e.g. 2130706433 for 127.0.0.1)
  if (/^\d+$/.test(host)) return true;
  // Hexadecimal or octal IP segments (e.g. 0x7f.0.0.1 or 0177.0.0.1)
  if (/^(?:0x[0-9a-f]+|0[0-7]+)(?:\.(?:0x[0-9a-f]+|0[0-7]+|\d+)){1,3}$/i.test(host)) return true;
  return false;
}

function isLoopback(host: string): boolean {
  return host === '127.0.0.1' || host === 'localhost' || host === '[::1]' || host === '::1';
}

/** Detects traversal tokens or encoding attacks in raw URLs. */
function detectUrlTraversalOrEncodingAttacks(raw: string): NetworkPolicyViolationCode | null {
  for (let i = 0; i < raw.length; i += 1) {
    const code = raw.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) {
      return 'ENCODING_ATTACK_DETECTED';
    }
  }
  if (raw.includes('\\')) {
    return 'PATH_TRAVERSAL_DETECTED';
  }
  if (raw.includes('\0') || /%00/i.test(raw)) {
    return 'ENCODING_ATTACK_DETECTED';
  }
  if (/%2e/i.test(raw) || /%2f/i.test(raw) || /%5c/i.test(raw) || /%25/i.test(raw)) {
    return 'ENCODING_ATTACK_DETECTED';
  }

  const withoutProto = raw.replace(/^[a-z][a-z0-9+.-]*:\/\//i, '');
  if (withoutProto.startsWith('//') || withoutProto.includes('//')) {
    return 'PATH_TRAVERSAL_DETECTED';
  }

  const pathOnly = withoutProto.split('?')[0] ?? '';
  const rawSegments = pathOnly.split('/');
  for (const seg of rawSegments) {
    if (seg === '..' || seg === '.') {
      return 'PATH_TRAVERSAL_DETECTED';
    }
  }

  return null;
}

/**
 * Creates and validates a fixed NetworkDestinationPolicy.
 * Fails closed if the gateway origin is missing, malformed, or invalid.
 */
export function createFixedNetworkDestinationPolicy(
  options: FixedNetworkPolicyOptions,
): Result<FixedNetworkDestinationPolicy, NetworkDestinationPolicyViolation> {
  if (typeof options.gatewayOrigin !== 'string' || options.gatewayOrigin.trim() === '') {
    return fail('EMPTY_DESTINATION', 'gatewayOrigin must be a non-empty string.');
  }

  const rawOrigin = options.gatewayOrigin.trim();
  const attack = detectUrlTraversalOrEncodingAttacks(rawOrigin);
  if (attack !== null) {
    return fail(attack, 'Invalid character or attack pattern in gatewayOrigin.');
  }

  let parsed: URL;
  try {
    parsed = new URL(rawOrigin);
  } catch {
    return fail('MALFORMED_URL', `Failed to parse gatewayOrigin "${rawOrigin}".`);
  }

  if (parsed.username || parsed.password) {
    return fail('CREDENTIALS_FORBIDDEN', 'gatewayOrigin must not contain credentials.');
  }

  const isDev = options.allowLoopbackDev === true;
  const rawProto = parsed.protocol.toLowerCase();

  if (rawProto !== 'https:' && rawProto !== 'http:') {
    return fail(
      'DISALLOWED_PROTOCOL',
      `Disallowed gateway protocol "${parsed.protocol}"; only https: (or http: in dev loopback) is permitted.`,
    );
  }
  const proto: 'http:' | 'https:' = rawProto;

  if (proto === 'http:' && !isDev) {
    return fail(
      'DISALLOWED_PROTOCOL',
      'Insecure HTTP gateway origin is prohibited in production; https: is required.',
    );
  }

  const hostname = parsed.hostname.toLowerCase().replace(/\.$/, '');
  if (hostname === '') {
    return fail('MALFORMED_URL', 'Invalid hostname in gatewayOrigin.');
  }

  if (isIpAddressOrTrick(hostname)) {
    if (!isDev || !isLoopback(hostname)) {
      return fail(
        'IP_LITERAL_FORBIDDEN',
        `IP literal host "${hostname}" is prohibited; use canonical hostname.`,
      );
    }
  }

  const port = parsed.port === '' ? (proto === 'https:' ? 443 : 80) : Number(parsed.port);
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    return fail('DISALLOWED_PORT', `Invalid gateway port "${parsed.port}".`);
  }

  const canonicalOrigin = `${proto}//${hostname}${parsed.port !== '' ? `:${String(port)}` : ''}`;

  return ok({
    gatewayOrigin: canonicalOrigin,
    gatewayHostname: hostname,
    gatewayPort: port,
    gatewayProtocol: proto,
    isLoopbackDev: isDev,
  });
}

/**
 * Validates an outbound main-process network destination against the fixed allowlist.
 *
 * Rules:
 * 1. OCI container registries are rejected (declared disabled).
 * 2. Dependency mirrors are rejected (declared disabled).
 * 3. Only the exact approved gateway origin is permitted.
 * 4. Traversal, encoding tricks, user credentials, and unexpected ports/hosts fail closed.
 */
export function validateOutboundDestination(
  rawDestination: string | URL,
  policy: FixedNetworkDestinationPolicy,
): Result<ValidatedOutboundDestination, NetworkDestinationPolicyViolation> {
  if (typeof rawDestination !== 'string' && !(rawDestination instanceof URL)) {
    return fail('EMPTY_DESTINATION', 'Outbound destination cannot be empty.');
  }

  const rawString =
    typeof rawDestination === 'string' ? rawDestination.trim() : rawDestination.href;
  if (rawString === '') {
    return fail('EMPTY_DESTINATION', 'Outbound destination cannot be empty.');
  }

  // Pre-parse security checks
  const attack = detectUrlTraversalOrEncodingAttacks(rawString);
  if (attack !== null) {
    return fail(
      attack,
      attack === 'PATH_TRAVERSAL_DETECTED'
        ? 'Path traversal detected in destination URL.'
        : 'Disallowed encoding or character trick detected in destination URL.',
    );
  }

  let parsed: URL;
  try {
    parsed = typeof rawDestination === 'string' ? new URL(rawString) : rawDestination;
  } catch {
    return fail('MALFORMED_URL', `Failed to parse destination URL "${rawString}".`);
  }

  if (parsed.username || parsed.password) {
    return fail(
      'CREDENTIALS_FORBIDDEN',
      'User credentials in outbound URL are strictly forbidden.',
    );
  }

  const rawProto = parsed.protocol.toLowerCase();
  if (rawProto !== 'https:' && rawProto !== 'http:') {
    return fail(
      'DISALLOWED_PROTOCOL',
      `Outbound protocol "${parsed.protocol}" is not allowed; only HTTP(S) to gateway is permitted.`,
    );
  }
  const proto: 'http:' | 'https:' = rawProto;

  if (proto === 'http:' && !policy.isLoopbackDev) {
    return fail('DISALLOWED_PROTOCOL', 'Insecure HTTP connections are prohibited in production.');
  }

  const hostname = parsed.hostname.toLowerCase().replace(/\.$/, '');

  // 1. Check unapproved dependency mirrors
  if (isDependencyMirrorHost(hostname)) {
    return fail(
      'UNAPPROVED_DEPENDENCY_DESTINATION',
      `Outbound connection to dependency mirror "${hostname}" is unapproved and declared disabled in the microVM runtime.`,
    );
  }

  // 2. Check unapproved OCI destinations
  if (isOciRegistryHost(hostname)) {
    return fail(
      'UNAPPROVED_OCI_DESTINATION',
      `Outbound connection to OCI registry "${hostname}" is unapproved and declared disabled in the microVM runtime.`,
    );
  }

  // 3. IP address check
  if (isIpAddressOrTrick(hostname)) {
    if (!policy.isLoopbackDev || !isLoopback(hostname)) {
      return fail(
        'IP_LITERAL_FORBIDDEN',
        `Direct IP connection to "${hostname}" is forbidden; allowlist accepts approved hostnames only.`,
      );
    }
  }

  // 4. Host allowlist check
  if (hostname !== policy.gatewayHostname) {
    return fail(
      'DISALLOWED_HOST',
      `Destination host "${hostname}" is not allowlisted; only gateway "${policy.gatewayHostname}" is permitted.`,
    );
  }

  // 5. Port check
  const port = parsed.port === '' ? (proto === 'https:' ? 443 : 80) : Number(parsed.port);
  if (!Number.isInteger(port) || port !== policy.gatewayPort) {
    return fail(
      'DISALLOWED_PORT',
      `Port ${String(port)} is not allowlisted; only port ${String(policy.gatewayPort)} is permitted.`,
    );
  }

  // 6. Path traversal check on pathname
  const pathSegments = parsed.pathname.split('/');
  for (const seg of pathSegments) {
    if (seg === '..' || seg === '.') {
      return fail(
        'PATH_TRAVERSAL_DETECTED',
        `Path traversal segment "${seg}" detected in destination pathname.`,
      );
    }
  }

  const origin = `${proto}//${hostname}${parsed.port !== '' ? `:${String(port)}` : ''}`;

  return ok({
    origin,
    protocol: proto,
    hostname,
    port,
    pathname: parsed.pathname,
    fullUrl: parsed.href,
  });
}

/** Boolean check returning true only if destination is permitted under the policy. */
export function isOutboundDestinationAllowed(
  destination: string | URL,
  policy: FixedNetworkDestinationPolicy,
): boolean {
  return validateOutboundDestination(destination, policy).ok;
}
