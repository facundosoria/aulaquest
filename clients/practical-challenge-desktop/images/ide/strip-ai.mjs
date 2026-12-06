#!/usr/bin/env node
// Build-time hardening of the code-server tree (IDE-009, IDE-011).
//
// code-server 4.140 (VS Code 1.140) bundles a Chat / Agent panel, the GitHub Copilot extension and
// the sign-in and tunnel extensions that go with it. The only AI in the IDE is ours (a later unit,
// through the platform backend), so none of that may be present or reachable:
//   - the bundled extensions are deleted (`copilot`, `github`, `github-authentication`,
//     `microsoft-authentication`, `tunnel-forwarding`);
//   - `product.json` loses `defaultChatAgent` (the workbench only builds its Chat view, the setup
//     flow and the status-bar entry when a default chat agent is defined), the voice endpoint and
//     the AI telemetry key;
//   - `configurationDefaults` switch the AI features off for the server side (the extension host).
//     The web workbench never receives them (the server hands the browser only a trimmed
//     `productConfiguration`), so what hides the Chat UI in the editor is the user settings file the
//     entrypoint seeds on every start (`settings.json`, same keys).
// It runs while the image is built, in the stage that downloads code-server, so the final image
// holds a tree that is read-only for the student. The script fails the build if the layout of the
// release changed (a missing file or an extension that did not go away), so a bump of the
// code-server version cannot silently bring the panel back.
//
// Usage: node strip-ai.mjs <path to lib/vscode>
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const REMOVED_EXTENSIONS = [
  'copilot',
  'github',
  'github-authentication',
  'microsoft-authentication',
  'tunnel-forwarding',
];

/** `product.json` keys that exist only to wire the built-in AI/agent features. */
export const REMOVED_PRODUCT_KEYS = [
  'defaultChatAgent',
  'voiceWsUrl',
  'aiConfig',
  'agentsTelemetryAppName',
];

/** Defaults every user starts with; the first one hides every built-in AI feature in the UI. */
export const CONFIGURATION_DEFAULTS = {
  'chat.disableAIFeatures': true,
  'chat.agent.enabled': false,
  'workbench.secondarySideBar.defaultVisibility': 'hidden',
  'telemetry.telemetryLevel': 'off',
  'update.mode': 'none',
};

/** Returns the patched `product.json` object; pure so that it can be tested. */
export function patchProduct(product) {
  const patched = { ...product };
  for (const key of REMOVED_PRODUCT_KEYS) delete patched[key];
  patched.configurationDefaults = {
    ...(product.configurationDefaults ?? {}),
    ...CONFIGURATION_DEFAULTS,
  };
  return patched;
}

function main(root) {
  const productFile = join(root, 'product.json');
  if (!existsSync(productFile)) throw new Error(`${productFile} not found`);
  const product = JSON.parse(readFileSync(productFile, 'utf8'));
  writeFileSync(productFile, `${JSON.stringify(patchProduct(product), null, 2)}\n`);

  for (const name of REMOVED_EXTENSIONS) {
    rmSync(join(root, 'extensions', name), { recursive: true, force: true });
  }

  // Post-conditions: fail the build instead of shipping an image that still has the panel.
  const after = JSON.parse(readFileSync(productFile, 'utf8'));
  for (const key of REMOVED_PRODUCT_KEYS) {
    if (key in after) throw new Error(`product.json still has ${key}`);
  }
  if (after.configurationDefaults['chat.disableAIFeatures'] !== true) {
    throw new Error('chat.disableAIFeatures is not set');
  }
  for (const name of REMOVED_EXTENSIONS) {
    if (existsSync(join(root, 'extensions', name)))
      throw new Error(`extension ${name} is still there`);
  }
  console.log(
    `strip-ai: removed ${REMOVED_EXTENSIONS.length} extensions and ${REMOVED_PRODUCT_KEYS.length} product keys, AI features off by default`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main(process.argv[2] ?? '/opt/code-server/lib/vscode');
}
