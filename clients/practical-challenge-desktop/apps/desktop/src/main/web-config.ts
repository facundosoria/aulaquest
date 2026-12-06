import { buildAccessUrl } from './web-server';
import { m } from '@tpi/core';

/** Where the web UI listens and which port the browser uses to reach it. */
export interface WebConfig {
  readonly host: string;
  readonly port: number;
  /** The port in the link; differs from `port` behind `docker -p 127.0.0.1:P:Q`. */
  readonly publicPort: number;
}

/**
 * The browser mode is no longer supported (the native window is the only mode): `TPI_UI=web` is
 * refused, any other value keeps the Electron window. The caller stops the process on the error.
 */
export function resolveWebConfig(env: NodeJS.ProcessEnv): WebConfig | undefined {
  if (env['TPI_UI'] === 'web') {
    throw new Error(
      'TPI_UI=web: browser mode is no longer supported. Start the app as a window (see docs/container-mode.md).',
    );
  }
  return undefined;
}

/** The one line that shows the student where to go; it carries the session token. */
export function formatAccessLine(publicPort: number, token: string): string {
  return m('webConfig.abri-este-enlace-en-tu', { url: buildAccessUrl(publicPort, token) });
}
