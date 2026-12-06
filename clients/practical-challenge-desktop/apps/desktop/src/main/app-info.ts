import type { AppInfo, OpenWebResult } from '../shared/ipc';
import type { RuntimeFlavour } from './runtime-flavour';

/**
 * What the window tells the student about this run (container mode, C5): where the session secrets
 * live and whether a web link can open a browser. Decided here, in main, from the flavour and the
 * typed config; the renderer only displays it.
 */
export function appInfoOf(input: {
  readonly flavour: RuntimeFlavour;
  readonly secretStore?: 'volume';
  /** Web mode (`TPI_UI=web`): the page is in the student's browser, never on the server host. */
  readonly forceCopyLinks?: boolean;
}): AppInfo {
  const container = input.flavour === 'container' || input.flavour === 'container-demo';
  return {
    secretStorage: input.secretStore === 'volume' ? 'unencrypted-volume' : 'system',
    // A container has no desktop browser to hand a URL to (`shell.openExternal` does nothing).
    webLinks: container || input.forceCopyLinks === true ? 'copy' : 'browser',
  };
}

/**
 * "Open the web page": the URL is always the configured one (the renderer never chooses it). Where
 * no browser can be opened it comes back to be shown as text with a Copy button.
 */
export async function openWebOutcome(
  webLinks: AppInfo['webLinks'],
  url: string,
  openExternal: (url: string) => Promise<void>,
): Promise<OpenWebResult> {
  if (webLinks === 'copy') return { kind: 'copy', url };
  await openExternal(url);
  return { kind: 'opened' };
}
