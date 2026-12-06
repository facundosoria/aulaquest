/**
 * Presets for the openai-compatible protocol: they fill the name and base URL in the second step
 * of "Agregar proveedor". The backend does not expose them; they are a front-end convenience.
 */
export interface OpenAiCompatiblePreset {
  readonly key: string;
  readonly name: string;
  readonly baseUrl: string;
  readonly keyPlaceholder: string;
  /** Header the provider needs to group requests into a session; empty when it needs none. */
  readonly sessionHeader?: string;
}

/** Same list as the approved mockup. `custom` leaves name and URL empty. */
export const OPENAI_COMPATIBLE_PRESETS: readonly OpenAiCompatiblePreset[] = [
  { key: 'groq', name: 'Groq', baseUrl: 'https://api.groq.com/openai/v1', keyPlaceholder: 'gsk_…' },
  { key: 'openai', name: 'OpenAI', baseUrl: 'https://api.openai.com/v1', keyPlaceholder: 'sk-…' },
  {
    key: 'openrouter',
    name: 'OpenRouter',
    baseUrl: 'https://openrouter.ai/api/v1',
    keyPlaceholder: 'sk-or-…',
  },
  {
    key: 'deepseek',
    name: 'DeepSeek',
    baseUrl: 'https://api.deepseek.com/v1',
    keyPlaceholder: 'sk-…',
  },
  { key: 'mistral', name: 'Mistral', baseUrl: 'https://api.mistral.ai/v1', keyPlaceholder: '' },
  {
    key: 'opencode',
    name: 'OpenCode Go',
    baseUrl: 'https://opencode.ai/inference/go/openai/v1',
    keyPlaceholder: '',
    sessionHeader: 'x-opencode-session',
  },
  { key: 'custom', name: '', baseUrl: '', keyPlaceholder: '' },
];

/** Protocol key whose form offers the presets. */
export const OPENAI_COMPATIBLE = 'openai-compatible';

/** Protocol key of the own toxicity classifier, an external service whose base URL is a bare host. */
export const TOXICITY_PROTOCOL = 'onnx-toxicity';

/**
 * Where the fixed-URL protocols call. The backend does not expose it; it is shown so the admin
 * knows the destination, as in the mockup. `null` means the model runs inside llm-service.
 */
export const FIXED_DESTINATIONS: Readonly<Record<string, string | null>> = {
  anthropic: 'https://api.anthropic.com/v1',
  gemini: 'https://generativelanguage.googleapis.com/v1beta',
  'onnx-local': null,
};

/**
 * @param url an absolute URL
 * @returns its host, or, when it is not a URL, the text up to its first path, query or fragment,
 *   without any `user:password@` in front
 */
export function hostOf(url: string): string {
  const parsed = parsedUrl(url);
  return parsed ? parsed.host : rawParts(url).authority;
}

/**
 * Hosting platforms that give every service its own long subdomain. Only these are shortened:
 * any other host is shown whole, so "toxicity.utn.edu.ar" never turns into "edu.ar".
 */
const PLATFORM_DOMAINS: readonly string[] = ['azurecontainerapps.io'];

/**
 * @param url an absolute URL
 * @returns the platform domain when the host is a service of a known hosting platform
 *   ("svc.env.chilecentral.azurecontainerapps.io" gives "azurecontainerapps.io"), so a card names
 *   the platform and not the service behind it; otherwise the full host, as {@link hostOf}
 */
export function platformHostOf(url: string): string {
  const host = hostOf(url);
  const name = host.toLowerCase().replace(/:\d+$/, '').replace(/\.$/, '');
  return PLATFORM_DOMAINS.find(domain => name.endsWith(`.${domain}`)) ?? host;
}

/**
 * The base URL as the detail shows it: scheme, host and path, never the user, password, query
 * or fragment, which may carry a key.
 *
 * @param url the configured base URL
 * @returns the URL without those parts
 */
export function displayUrl(url: string): string {
  const parsed = parsedUrl(url);
  if (parsed) {
    return `${parsed.origin}${parsed.pathname === '/' ? '' : parsed.pathname}`;
  }
  const { scheme, authority, path } = rawParts(url);
  return `${scheme}${authority}${path}`;
}

/** @param url text to parse, kept only when it names a host ("host:8080/v1" does not) */
function parsedUrl(url: string): URL | null {
  try {
    const parsed = new URL(url);
    return parsed.host ? parsed : null;
  } catch {
    return null;
  }
}

/**
 * Splits a URL that does not parse into its scheme, its host without any `user:password@`, and
 * its path without query or fragment.
 *
 * @param text the raw URL
 */
function rawParts(text: string): { scheme: string; authority: string; path: string } {
  const scheme = /^[a-z][a-z\d+.-]*:\/\//i.exec(text)?.[0] ?? '';
  const rest = text.slice(scheme.length).split(/[?#]/)[0];
  const slash = rest.indexOf('/');
  const authority = slash < 0 ? rest : rest.slice(0, slash);
  return {
    scheme,
    authority: authority.slice(authority.lastIndexOf('@') + 1),
    path: slash < 0 ? '' : rest.slice(slash),
  };
}
