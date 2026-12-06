import { DEV_HOST_ALIAS } from '../egress-policy';

/**
 * Precondition P2 of the repository provisioning port (design `environment-setup`, section 6.3), and
 * the backend origin the provisioner is told about:
 *
 * - `repo.url` is `https` (or `http` to a loopback backend in an unpackaged build), has no userinfo,
 *   query or fragment, and has the scheme, host and port of `API_GATEWAY_URL`;
 * - `repo.branch` is a valid branch name (`git check-ref-format --branch` rules) and does not start
 *   with `-`, using only `[A-Za-z0-9._/-]`.
 *
 * Raw/encoded dot segments and encoded separators are refused; endpoint selection and disabling
 * redirects (`http.followRedirects=false`) remain the adapter's obligation. The core has no `URL` (it is platform-free), so the address
 * is read with a strict pattern: anything it does not understand is refused, never guessed.
 */

export interface RepoPolicy {
  /** `API_GATEWAY_URL`: the one backend the repository may live on. */
  readonly apiGatewayUrl: string;
  /**
   * The app is unpackaged (development): plain `http` is accepted when the backend itself is a
   * loopback `http` address (the local mock server). Never set by a packaged build.
   */
  readonly allowInsecureLoopback: boolean;
}

export type RepoTargetIssue =
  | 'url-invalid'
  | 'scheme-not-allowed'
  | 'credentials-in-url'
  | 'query-or-fragment'
  | 'origin-mismatch'
  | 'branch-invalid';

export type RepoTargetCheck =
  { readonly ok: true } | { readonly ok: false; readonly issue: RepoTargetIssue };

interface Origin {
  readonly scheme: 'http' | 'https';
  readonly host: string;
  readonly port: number;
}

/** Whitespace, control characters and backslashes never belong in an address the app acts on. */
const FORBIDDEN_IN_URL = /[\s\\]/;
const URL_PARTS = /^(https?):\/\/([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/i;
const AUTHORITY = /^(\[[0-9a-fA-F:.]+\]|[^\s:/?#@[\]]+)(?::(\d{1,5}))?$/;
const LOOPBACK_HOST = /^(?:localhost|\[::1\]|127(?:\.\d{1,3}){3})$/;

function hasControlCharacter(value: string): boolean {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) return true;
  }
  return false;
}

interface Parsed {
  readonly origin: Origin;
  readonly hasUserinfo: boolean;
  readonly hasQueryOrFragment: boolean;
}

function parse(url: string): Parsed | undefined {
  if (FORBIDDEN_IN_URL.test(url) || hasControlCharacter(url)) return undefined;
  const parts = URL_PARTS.exec(url);
  if (parts === null) return undefined;
  const path = parts[3] ?? '';
  const dottedPath = path.replace(/%2e/gi, '.');
  if (
    /%(?:2f|5c|25)/i.test(path) ||
    dottedPath.split('/').some((part) => part === '..' || part === '.')
  )
    return undefined;
  const scheme = (parts[1] ?? '').toLowerCase();
  const authority = parts[2] ?? '';
  const hasUserinfo = authority.includes('@');
  const hostAndPort = hasUserinfo ? authority.slice(authority.lastIndexOf('@') + 1) : authority;
  const match = AUTHORITY.exec(hostAndPort);
  if (match === null || (scheme !== 'http' && scheme !== 'https')) return undefined;
  const port = match[2] === undefined ? (scheme === 'https' ? 443 : 80) : Number(match[2]);
  if (!Number.isInteger(port) || port < 1 || port > 65_535) return undefined;
  return {
    origin: { scheme, host: (match[1] ?? '').toLowerCase(), port },
    hasUserinfo,
    hasQueryOrFragment: parts[4] !== undefined || parts[5] !== undefined,
  };
}

const sameOrigin = (a: Origin, b: Origin): boolean =>
  a.scheme === b.scheme && a.host === b.host && a.port === b.port;

/** `git check-ref-format --branch` rules, plus "does not start with `-`" (P2). */
export function isValidBranchName(branch: string): boolean {
  if (!/^[A-Za-z0-9._/-]+$/.test(branch) || branch.length > 255) return false;
  if (branch.startsWith('-') || branch.startsWith('/') || branch.endsWith('/')) return false;
  if (branch.endsWith('.') || branch.endsWith('.lock')) return false;
  if (branch.includes('..') || branch.includes('//') || branch.includes('@{')) return false;
  // ASCII control characters, space, DEL and the characters git refuses in a ref name.
  if (hasControlCharacter(branch) || /[ ~^:?*[\\]/.test(branch)) return false;
  return !branch.split('/').some((part) => part.startsWith('.') || part.endsWith('.lock'));
}

/** P2: whether `repo` may be handed to a provisioner for the backend of `policy`. */
export function validateRepoTarget(
  repo: { readonly url: string; readonly branch: string },
  policy: RepoPolicy,
): RepoTargetCheck {
  const backend = parse(policy.apiGatewayUrl.trim());
  const target = parse(repo.url);
  if (target === undefined || backend === undefined) return { ok: false, issue: 'url-invalid' };
  if (target.hasUserinfo) return { ok: false, issue: 'credentials-in-url' };
  if (target.hasQueryOrFragment) return { ok: false, issue: 'query-or-fragment' };
  if (target.origin.scheme === 'http') {
    const loopbackBackend = LOOPBACK_HOST.test(backend.origin.host);
    if (!policy.allowInsecureLoopback || !loopbackBackend) {
      return { ok: false, issue: 'scheme-not-allowed' };
    }
  }
  if (!sameOrigin(target.origin, backend.origin)) return { ok: false, issue: 'origin-mismatch' };
  return isValidBranchName(repo.branch) ? { ok: true } : { ok: false, issue: 'branch-invalid' };
}

/**
 * `scheme://host:port` of the backend, which is `ProvisioningContext.backendOrigin`. Seen from a
 * container, a loopback backend of an unpackaged build is `host.docker.internal` (the same rewrite as
 * the IDE egress allowlist); anywhere else it is the address as configured. `undefined` when the URL
 * is not a usable backend address.
 */
export function backendOriginOf(
  apiGatewayUrl: string,
  options: { readonly viewedFromContainer: boolean; readonly developmentException: boolean },
): string | undefined {
  const parsed = parse(apiGatewayUrl.trim());
  if (parsed === undefined) return undefined;
  const { scheme, host, port } = parsed.origin;
  const rewrite =
    options.viewedFromContainer && options.developmentException && LOOPBACK_HOST.test(host);
  return `${scheme}://${rewrite ? DEV_HOST_ALIAS : host}:${String(port)}`;
}
