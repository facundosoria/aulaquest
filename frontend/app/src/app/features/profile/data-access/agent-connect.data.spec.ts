import { describe, expect, it } from 'vitest';

import {
  AGENT_CLIENT_IDS,
  AGENT_CLIENTS,
  AGENT_OS_IDS,
  agentClient,
  buildClientRecipe,
  detectAgentOs,
  isAgentClientId,
  isAgentOs,
} from './agent-connect.data';

const URL = 'https://mcp.example.test/mcp';
const PROMPT = 'Paste your token';

function snippets(
  clientId: (typeof AGENT_CLIENT_IDS)[number],
  os: (typeof AGENT_OS_IDS)[number],
): string[] {
  const recipe = buildClientRecipe(clientId, os, URL, PROMPT);
  return [
    recipe.save,
    recipe.persist?.code,
    recipe.register,
    recipe.config?.code,
    recipe.verify,
    recipe.rotate,
  ].filter((code): code is string => !!code);
}

describe('agent connect recipes', () => {
  it('offers only the four approved clients, Gemini marked as not tested', () => {
    expect(AGENT_CLIENTS.map(client => client.id)).toEqual([
      'claude-code',
      'codex',
      'opencode',
      'gemini',
    ]);
    expect(AGENT_CLIENTS.filter(client => !client.tested).map(client => client.id)).toEqual([
      'gemini',
    ]);
  });

  for (const clientId of AGENT_CLIENT_IDS) {
    for (const os of AGENT_OS_IDS) {
      it(`never puts a token in the ${clientId} snippets on ${os}`, () => {
        const all = snippets(clientId, os).join('\n');
        expect(all).not.toContain('tpi_agent_');
        expect(all).toContain('TPI_MCP_TOKEN');
        expect(buildClientRecipe(clientId, os, URL, PROMPT).register).toContain(URL);
      });
    }
  }

  it('uses PowerShell syntax on Windows and a shell elsewhere', () => {
    const windows = buildClientRecipe('claude-code', 'windows', URL, PROMPT);
    expect(windows.shell).toBe('PowerShell');
    expect(windows.save).toContain('Read-Host "Paste your token" -AsSecureString');
    expect(windows.register).toContain('$env:TPI_MCP_TOKEN');
    expect(windows.register).toContain(' `\n');

    const linux = buildClientRecipe('claude-code', 'linux', URL, PROMPT);
    expect(linux.shell).toBe('Terminal');
    expect(linux.save).toBe('read -rs TPI_MCP_TOKEN && export TPI_MCP_TOKEN');
    expect(linux.register).toContain(' \\\n');
  });

  it('keeps the token for clients that read the environment, in the right rc file', () => {
    expect(buildClientRecipe('claude-code', 'linux', URL, PROMPT).persist).toBeNull();
    expect(buildClientRecipe('gemini', 'linux', URL, PROMPT).persist).toBeNull();
    expect(buildClientRecipe('codex', 'macos', URL, PROMPT).persist?.code).toContain('~/.zshrc');
    expect(buildClientRecipe('opencode', 'linux', URL, PROMPT).persist?.code).toContain(
      '~/.bashrc',
    );
    expect(buildClientRecipe('codex', 'windows', URL, PROMPT).persist?.code).toContain(
      'SetEnvironmentVariable',
    );
  });

  it('adds the opencode entry with oauth off and no timeout override', () => {
    const recipe = buildClientRecipe('opencode', 'linux', URL, PROMPT);
    const entry = JSON.parse(recipe.config?.code ?? '{}') as {
      mcp: { servers: Record<string, unknown> };
    };
    expect(entry.mcp.servers['aulaquest']).toEqual({
      type: 'remote',
      url: URL,
      headers: { Authorization: 'Bearer {env:TPI_MCP_TOKEN}' },
      oauth: false,
    });
  });

  it('points the verify text at the client', () => {
    expect(buildClientRecipe('codex', 'linux', URL, PROMPT).verifyKey).toBe(
      'profile.agentAccess.install.steps.verify.codex',
    );
  });

  it('guesses the system from the platform string', () => {
    expect(detectAgentOs('Win32')).toBe('windows');
    expect(detectAgentOs('MacIntel')).toBe('macos');
    expect(detectAgentOs('Linux x86_64')).toBe('linux');
    expect(detectAgentOs(undefined)).toBe('linux');
  });

  it('accepts only known systems and clients from the query', () => {
    expect(isAgentOs('macos')).toBe(true);
    expect(isAgentOs('beos')).toBe(false);
    expect(isAgentClientId('codex')).toBe(true);
    expect(isAgentClientId('cursor')).toBe(false);
    expect(agentClient('gemini').title).toBe('Gemini CLI');
  });
});
