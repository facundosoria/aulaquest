/** Operating systems the connect tab has instructions for. */
export const AGENT_OS_IDS = ['linux', 'macos', 'windows'] as const;
export type AgentOs = (typeof AGENT_OS_IDS)[number];

export const AGENT_CLIENT_IDS = ['claude-code', 'codex', 'opencode', 'gemini'] as const;
export type AgentClientId = (typeof AGENT_CLIENT_IDS)[number];

export const DEFAULT_AGENT_CLIENT: AgentClientId = 'claude-code';

/** Name the server is registered under in every client. */
export const AGENT_SERVER_NAME = 'aulaquest';

/** Environment variable every snippet reads the token from: no snippet ever carries the token. */
export const AGENT_TOKEN_ENV = 'TPI_MCP_TOKEN';

/** An AI client the connect tab explains. Product names are not translated. */
export interface AgentClient {
  readonly id: AgentClientId;
  /** i18n key segment of its own texts (`steps.verify.<key>`). */
  readonly key: 'claudeCode' | 'codex' | 'opencode' | 'gemini';
  readonly title: string;
  /** Name on a phone, where the segmented control cannot fit the long ones. */
  readonly short: string;
  /** The team ran its commands locally; the others follow their official documentation. */
  readonly tested: boolean;
}

export const AGENT_CLIENTS: readonly AgentClient[] = [
  { id: 'claude-code', key: 'claudeCode', title: 'Claude Code', short: 'Claude', tested: true },
  { id: 'codex', key: 'codex', title: 'Codex CLI', short: 'Codex', tested: true },
  { id: 'opencode', key: 'opencode', title: 'opencode', short: 'opencode', tested: true },
  { id: 'gemini', key: 'gemini', title: 'Gemini CLI', short: 'Gemini', tested: false },
];

export function isAgentOs(value: unknown): value is AgentOs {
  return typeof value === 'string' && (AGENT_OS_IDS as readonly string[]).includes(value);
}

export function isAgentClientId(value: unknown): value is AgentClientId {
  return typeof value === 'string' && (AGENT_CLIENT_IDS as readonly string[]).includes(value);
}

export function agentClient(id: AgentClientId): AgentClient {
  return AGENT_CLIENTS.find(client => client.id === id) ?? AGENT_CLIENTS[0];
}

/** Best guess of the visitor's system from `navigator.platform` (or its client hints). */
export function detectAgentOs(platform: string | null | undefined): AgentOs {
  const value = (platform ?? '').toLowerCase();
  if (value.includes('win')) return 'windows';
  if (value.includes('mac')) return 'macos';
  return 'linux';
}

/** A translated sentence of a recipe: the key and its parameters. */
export interface AgentText {
  readonly key: string;
  readonly params?: Readonly<Record<string, string>>;
}

/** Everything the five steps and the help sections need for one client on one system. */
export interface AgentClientRecipe {
  /** Header of the shell snippets. */
  readonly shell: 'Terminal' | 'PowerShell';
  readonly windows: boolean;
  /** Loads the token into the environment without echoing it or keeping it in the history. */
  readonly save: string;
  /** Clients that read the variable at every start also get a way to keep it. */
  readonly persist: { readonly text: AgentText; readonly code: string } | null;
  readonly register: string;
  readonly registerNote: AgentText | null;
  /** opencode also needs two fields its `mcp add` cannot write. */
  readonly config: {
    readonly text: AgentText;
    readonly code: string;
    readonly filename: string;
  } | null;
  readonly verify: string;
  readonly verifyKey: string;
  readonly rotateText: AgentText;
  readonly rotate: string | null;
}

const KEYS = 'profile.agentAccess.install';

function rcFile(os: AgentOs): string {
  return os === 'macos' ? '~/.zshrc' : '~/.bashrc';
}

function homePath(os: AgentOs, unixPath: string, windowsPath: string): string {
  return os === 'windows' ? windowsPath : unixPath;
}

/**
 * The commands of `client` on `os`. A pure function: every snippet reads the token from
 * `TPI_MCP_TOKEN` and never contains it. `prompt` is the translated text PowerShell shows while
 * it waits for the token.
 */
export function buildClientRecipe(
  clientId: AgentClientId,
  os: AgentOs,
  serverUrl: string,
  prompt: string,
): AgentClientRecipe {
  const client = agentClient(clientId);
  const windows = os === 'windows';
  const cont = windows ? ' `' : ' \\';
  const env = windows ? `$env:${AGENT_TOKEN_ENV}` : `$${AGENT_TOKEN_ENV}`;
  const name = AGENT_SERVER_NAME;
  const save = windows
    ? [
        `$secure = Read-Host "${prompt}" -AsSecureString`,
        `$env:${AGENT_TOKEN_ENV} = [System.Net.NetworkCredential]::new("", $secure).Password`,
        'Remove-Variable secure',
      ].join('\n')
    : `read -rs ${AGENT_TOKEN_ENV} && export ${AGENT_TOKEN_ENV}`;
  const persistText: AgentText = windows
    ? { key: `${KEYS}.steps.save.persistWindows`, params: { client: client.title } }
    : { key: `${KEYS}.steps.save.persistUnix`, params: { client: client.title, file: rcFile(os) } };
  const persist = {
    text: persistText,
    code: windows
      ? `[Environment]::SetEnvironmentVariable("${AGENT_TOKEN_ENV}", $env:${AGENT_TOKEN_ENV}, "User")`
      : [
          'mkdir -p ~/.config/aulaquest && chmod 700 ~/.config/aulaquest',
          `(umask 077 && printf '%s' "$${AGENT_TOKEN_ENV}" > ~/.config/aulaquest/token)`,
          `echo 'export ${AGENT_TOKEN_ENV}="$(cat ~/.config/aulaquest/token 2>/dev/null)"' >> ${rcFile(os)}`,
        ].join('\n'),
  };
  const base = {
    shell: windows ? ('PowerShell' as const) : ('Terminal' as const),
    windows,
    save,
    verifyKey: `${KEYS}.steps.verify.${client.key}`,
  };

  switch (clientId) {
    case 'codex':
      return {
        ...base,
        persist,
        register: [
          `codex mcp add ${name}${cont}`,
          `  --url ${serverUrl}${cont}`,
          `  --bearer-token-env-var ${AGENT_TOKEN_ENV}`,
        ].join('\n'),
        registerNote: { key: `${KEYS}.steps.register.codex` },
        config: null,
        verify: 'codex mcp list',
        rotateText: { key: `${KEYS}.manage.rotateEnv`, params: { client: 'Codex' } },
        rotate: null,
      };
    case 'gemini':
      return {
        ...base,
        persist: null,
        register: [
          `gemini mcp add --transport http${cont}`,
          `  --header "Authorization: Bearer ${env}"${cont}`,
          `  ${name} ${serverUrl}`,
        ].join('\n'),
        registerNote: {
          key: `${KEYS}.steps.register.gemini`,
          params: {
            file: homePath(os, '~/.gemini/settings.json', '%USERPROFILE%\\.gemini\\settings.json'),
          },
        },
        config: null,
        verify: 'gemini mcp list',
        rotateText: { key: `${KEYS}.manage.rotateGemini` },
        rotate: `gemini mcp remove ${name}`,
      };
    case 'opencode': {
      const file = homePath(
        os,
        '~/.config/opencode/opencode.json',
        '%USERPROFILE%\\.config\\opencode\\opencode.json',
      );
      const entry = {
        mcp: {
          servers: {
            [name]: {
              type: 'remote',
              url: serverUrl,
              headers: { Authorization: `Bearer {env:${AGENT_TOKEN_ENV}}` },
              oauth: false,
            },
          },
        },
      };
      return {
        ...base,
        persist,
        register: [
          `opencode mcp add ${name}${cont}`,
          `  --url ${serverUrl}${cont}`,
          `  --header 'Authorization=Bearer {env:${AGENT_TOKEN_ENV}}'${cont}`,
          '  --global',
        ].join('\n'),
        registerNote: null,
        config: {
          text: { key: `${KEYS}.steps.register.opencodeEdit`, params: { file } },
          code: JSON.stringify(entry, null, 2),
          filename: 'opencode.json',
        },
        verify: 'opencode mcp list',
        rotateText: { key: `${KEYS}.manage.rotateEnv`, params: { client: 'opencode' } },
        rotate: null,
      };
    }
    case 'claude-code':
    default:
      return {
        ...base,
        persist: null,
        register: [
          `claude mcp add --transport http --scope user ${name}${cont}`,
          `  ${serverUrl}${cont}`,
          `  --header "Authorization: Bearer ${env}"`,
        ].join('\n'),
        registerNote: {
          key: `${KEYS}.steps.register.claudeCode`,
          params: { file: homePath(os, '~/.claude.json', '%USERPROFILE%\\.claude.json') },
        },
        config: null,
        verify: `claude mcp get ${name}`,
        rotateText: { key: `${KEYS}.manage.rotateClaudeCode` },
        rotate: `claude mcp remove ${name} --scope user`,
      };
  }
}
