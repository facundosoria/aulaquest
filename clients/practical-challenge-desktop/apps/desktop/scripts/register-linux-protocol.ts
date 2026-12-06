/**
 * Registers the `tpi-assessment://` link handler of THIS clone for the current user on Linux
 * (DSK-030), so a pairing link opened in the browser starts the development app.
 *
 *   npm run dev:link              register
 *   npm run dev:link -- --remove  remove what it wrote
 *
 * It writes one desktop entry under the user's data directory and runs `xdg-mime`; it never needs
 * `sudo`. On Windows and macOS there is nothing to do.
 */
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { electronSandboxHelper } from './support/electron-sandbox';
import { needsNoSandbox } from '../src/main/linux-sandbox';
import {
  DEV_ENTRY_FILE,
  LINK_MIME_TYPE,
  registerDevProtocol,
  type DevLinkDeps,
} from '../src/main/linux-desktop-entry';

const remove = process.argv.includes('--remove');
const root = process.cwd();
const appPath = resolve(root, 'apps/desktop');

const deps: DevLinkDeps = {
  platform: process.platform,
  env: process.env,
  homeDir: homedir(),
  readFile: (path) => (existsSync(path) ? readFileSync(path, 'utf8') : undefined),
  writeFile: (path, content) => {
    writeFileSync(path, content, 'utf8');
  },
  mkdirp: (path) => {
    mkdirSync(path, { recursive: true });
  },
  removeFile: (path) => {
    const existed = existsSync(path);
    rmSync(path, { force: true });
    return existed;
  },
  run: (command, args) => {
    const result = spawnSync(command, [...args], { stdio: 'ignore' });
    return { ok: result.error === undefined && result.status === 0 };
  },
};

function electronBinary(): string {
  if (!existsSync(join(appPath, 'package.json'))) {
    throw new Error('Run this from the repository root (apps/desktop was not found).');
  }
  const binary = createRequire(join(root, 'package.json'))('electron') as unknown;
  if (typeof binary !== 'string' || !existsSync(binary)) {
    throw new Error('The Electron binary was not found. Run "npm ci" first.');
  }
  return binary;
}

try {
  const result = registerDevProtocol(deps, {
    electronPath: remove ? '' : electronBinary(),
    // The OS starts a new Electron for each link: without the switch it aborts (SUID sandbox)
    // before it can hand the link to the running app.
    electronArgs: needsNoSandbox({
      platform: process.platform,
      sandbox: remove ? undefined : electronSandboxHelper(join(root, 'package.json')),
    })
      ? ['--no-sandbox']
      : [],
    appPath,
    remove,
  });
  if (result.kind === 'unsupported') {
    console.log('Nothing to do: the link handler is registered by the app itself on this system.');
  } else if (result.kind === 'removed') {
    console.log(
      result.existed
        ? `Removed ${result.entryPath}.`
        : `Nothing to remove: ${result.entryPath} does not exist.`,
    );
    console.log(
      `Note: ~/.config/mimeapps.list may still name ${DEV_ENTRY_FILE}; it is harmless once the entry is gone.`,
    );
  } else {
    console.log(`${result.changed ? 'Wrote' : 'Already up to date:'} ${result.entryPath}`);
    console.log(`${LINK_MIME_TYPE} -> ${DEV_ENTRY_FILE}`);
    console.log('Check it with:  xdg-mime query default ' + LINK_MIME_TYPE);
    if (!existsSync(join(appPath, 'out/main/index.js'))) {
      console.log(
        'Note: the app is not built yet. Run "npm run dev" (or "npm run build") once so a link can start it.',
      );
    }
    console.log('Switch back to the installed app with:');
    console.log(`  xdg-mime default tpi-assessment.desktop ${LINK_MIME_TYPE}`);
  }
} catch (error) {
  console.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
}
