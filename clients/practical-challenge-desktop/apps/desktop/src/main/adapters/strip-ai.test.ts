import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { describe, expect, it } from 'vitest';

/**
 * `images/ide/strip-ai.mjs` removes the built-in AI/agent features of code-server while the image is
 * built (IDE-009, IDE-011). The patch is a pure function and the script has post-conditions, so both
 * are covered here without Docker.
 */
const IDE_DIR = fileURLToPath(new URL('../../../../../images/ide/', import.meta.url));
const SCRIPT = join(IDE_DIR, 'strip-ai.mjs');

const strip = (await import(/* @vite-ignore */ pathToFileURL(SCRIPT).href)) as {
  REMOVED_EXTENSIONS: string[];
  REMOVED_PRODUCT_KEYS: string[];
  CONFIGURATION_DEFAULTS: Record<string, unknown>;
  patchProduct: (product: Record<string, unknown>) => Record<string, unknown>;
};

describe('patchProduct', () => {
  it('drops the keys that wire the chat agent and switches every AI feature off by default', () => {
    const patched = strip.patchProduct({
      nameShort: 'code-server',
      defaultChatAgent: { extensionId: 'GitHub.copilot' },
      voiceWsUrl: 'wss://example.invalid',
      aiConfig: { ariaKey: 'x' },
      agentsTelemetryAppName: 'agents',
      configurationDefaults: { 'editor.fontSize': 14 },
    });
    expect(patched['nameShort']).toBe('code-server');
    for (const key of strip.REMOVED_PRODUCT_KEYS) expect(patched, key).not.toHaveProperty(key);
    expect(patched['configurationDefaults']).toMatchObject({
      'editor.fontSize': 14,
      'chat.disableAIFeatures': true,
      'chat.agent.enabled': false,
      'telemetry.telemetryLevel': 'off',
    });
  });

  it('does not mutate its input and works without existing defaults', () => {
    const input = { defaultChatAgent: {} };
    const patched = strip.patchProduct(input);
    expect(input).toEqual({ defaultChatAgent: {} });
    expect(patched['configurationDefaults']).toEqual(strip.CONFIGURATION_DEFAULTS);
  });

  it('removes the Copilot extension and the sign-in extensions that come with it', () => {
    expect(strip.REMOVED_EXTENSIONS).toEqual(
      expect.arrayContaining(['copilot', 'github', 'github-authentication']),
    );
  });
});

describe('strip-ai.mjs as a build step', () => {
  function tree(extra: Record<string, unknown> = {}): string {
    const root = mkdtempSync(join(tmpdir(), 'tpi-vscode-'));
    for (const name of [...strip.REMOVED_EXTENSIONS, 'git']) {
      mkdirSync(join(root, 'extensions', name), { recursive: true });
      writeFileSync(join(root, 'extensions', name, 'package.json'), '{}');
    }
    writeFileSync(
      join(root, 'product.json'),
      JSON.stringify({ defaultChatAgent: { extensionId: 'GitHub.copilot' }, ...extra }),
    );
    return root;
  }

  it('patches product.json and deletes the extensions, keeping the others', () => {
    const root = tree();
    const run = spawnSync(process.execPath, [SCRIPT, root], { encoding: 'utf8' });
    expect(run.status, run.stderr).toBe(0);
    const product = JSON.parse(readFileSync(join(root, 'product.json'), 'utf8')) as Record<
      string,
      Record<string, unknown>
    >;
    expect(product).not.toHaveProperty('defaultChatAgent');
    expect(product['configurationDefaults']?.['chat.disableAIFeatures']).toBe(true);
    for (const name of strip.REMOVED_EXTENSIONS) {
      expect(existsSync(join(root, 'extensions', name)), name).toBe(false);
    }
    expect(existsSync(join(root, 'extensions', 'git'))).toBe(true);
  });

  it('fails the build when the layout it expects is not there', () => {
    const empty = mkdtempSync(join(tmpdir(), 'tpi-vscode-'));
    const run = spawnSync(process.execPath, [SCRIPT, empty], { encoding: 'utf8' });
    expect(run.status).not.toBe(0);
    expect(run.stderr).toContain('product.json not found');
  });

  it('seeds user settings that switch the AI features off, from a root-owned copy', () => {
    const settings = JSON.parse(readFileSync(join(IDE_DIR, 'settings.json'), 'utf8')) as Record<
      string,
      unknown
    >;
    expect(settings).toMatchObject({
      'chat.disableAIFeatures': true,
      'chat.agent.enabled': false,
      // Open on the right so that the assistant (a secondary side bar view) is visible at start.
      'workbench.secondarySideBar.defaultVisibility': 'visible',
    });
    expect(readFileSync(join(IDE_DIR, 'Dockerfile'), 'utf8')).toContain(
      'COPY --chmod=0644 settings.json /opt/tpi/settings.json',
    );
    expect(readFileSync(join(IDE_DIR, 'entrypoint.sh'), 'utf8')).toContain(
      'cp /opt/tpi/settings.json "${USER_SETTINGS_DIR}/settings.json"',
    );
  });

  it('starts every session with the dark colour theme as a user setting the student can change', () => {
    const settings = JSON.parse(readFileSync(join(IDE_DIR, 'settings.json'), 'utf8')) as Record<
      string,
      unknown
    >;
    expect(settings['workbench.colorTheme']).toBe('Default Dark Modern');
    // A user setting, not a machine or policy one: the student's own change wins.
    const entrypoint = readFileSync(join(IDE_DIR, 'entrypoint.sh'), 'utf8');
    expect(entrypoint).toContain('${USER_SETTINGS_DIR}/settings.json');
    expect(entrypoint).not.toMatch(/Machine\/settings\.json/);
  });

  it('keeps the generated Node directories out of the explorer, the search and the file watcher', () => {
    const settings = JSON.parse(readFileSync(join(IDE_DIR, 'settings.json'), 'utf8')) as Record<
      string,
      unknown
    >;
    expect(settings['files.exclude']).toEqual({ '**/node_modules': true });
    expect(settings['search.exclude']).toEqual({
      '**/node_modules': true,
      '**/.angular': true,
      '**/dist': true,
    });
    expect(settings['files.watcherExclude']).toEqual({
      '**/node_modules/**': true,
      '**/.angular/**': true,
      '**/dist/**': true,
    });
    // Nothing Java related is hidden: `target` stays visible and searchable.
    expect(JSON.stringify(settings)).not.toContain('target');
  });

  it('is part of the image build, in the stage that still can write the tree', () => {
    const dockerfile = readFileSync(join(IDE_DIR, 'Dockerfile'), 'utf8');
    const fetchStage = dockerfile.slice(0, dockerfile.indexOf('# Stage 2'));
    expect(fetchStage).toContain('strip-ai.mjs');
  });
});

describe('AI surface of the image (levelled AI assistance, IDE-011)', () => {
  const read = (name: string): string => readFileSync(join(IDE_DIR, name), 'utf8');

  it('keeps Copilot and the built-in chat out: the own extension is the only AI client', () => {
    expect(strip.REMOVED_EXTENSIONS).toContain('copilot');
    expect(strip.REMOVED_PRODUCT_KEYS).toContain('defaultChatAgent');
    expect(strip.CONFIGURATION_DEFAULTS).toMatchObject({
      'chat.disableAIFeatures': true,
      'chat.agent.enabled': false,
    });
    expect(read('entrypoint.sh')).not.toContain('--enable-proposed-api');
    expect(read('entrypoint.sh')).not.toContain('chatLanguageModels');
  });

  it('names no AI vendor or endpoint anywhere in the image sources', () => {
    const sources = ['Dockerfile', 'entrypoint.sh', 'settings.json', 'runner/tpi-bridge.mjs'].map(
      read,
    );
    for (const text of sources) {
      for (const vendor of ['api.openai.com', 'githubcopilot', 'api.anthropic.com', 'openrouter']) {
        expect(text).not.toContain(vendor);
      }
    }
  });

  it('forwards the ai frame to the app and nowhere else', () => {
    const bridge = read('runner/tpi-bridge.mjs');
    expect(bridge).toContain("frame.t === 'ai'");
    expect(bridge).toContain("op: 'ai'");
    expect(bridge).toContain("op: 'chats'");
    expect(bridge).not.toMatch(/fetch\(|https?\.request|net\.connect\((?!SOCKET)/);
  });

  it('lets the telemetry agent read the AI-related user settings', () => {
    expect(read('entrypoint.sh')).toContain('chmod a+r "${USER_SETTINGS_DIR}/settings.json"');
  });

  it('exposes the launched-by hint only through tpi-run', () => {
    expect(read('runner/tpi-run.mjs')).toContain("process.env.TPI_LAUNCHED_BY === 'AGENT'");
  });
});
