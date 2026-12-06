import type { WebConfig } from './web-config';
import { formatAccessLine } from './web-config';
import type { WebIpcBus } from './web-ipc-bus';
import type { createWebServer, IdeLogin, ListeningWebServer } from './web-server';

export interface WebUiDeps {
  readonly config: WebConfig;
  readonly bus: WebIpcBus;
  readonly createServer: typeof createWebServer;
  /** Absolute directory with the built renderer. */
  readonly rendererRoot: string;
  readonly allowedChannels: ReadonlySet<string>;
  /** Request body limit per channel (bytes), for the channels that carry uploads. */
  readonly bodyLimits?: Readonly<Record<string, number>>;
  readonly ideLogin: () => Promise<IdeLogin | undefined>;
  /**
   * Prints a line straight to stdout. It is the one place the session token is shown, so it must NOT
   * be the redacted logger.
   */
  readonly writeLine: (line: string) => void;
  /** Receives a generic message; never the token or an error object. */
  readonly onError: (message: string) => void;
}

export interface WebUi {
  readonly server: ListeningWebServer;
  close(): Promise<void>;
}

/** Starts the HTTP server of the browser UI and tells the student where to open it. */
export async function startWebUi(deps: WebUiDeps): Promise<WebUi> {
  const server = await deps
    .createServer({
      bus: deps.bus,
      rendererRoot: deps.rendererRoot,
      allowedChannels: deps.allowedChannels,
      ...(deps.bodyLimits === undefined ? {} : { bodyLimits: deps.bodyLimits }),
      publicPort: deps.config.publicPort,
      ideLogin: deps.ideLogin,
    })
    .listen({ host: deps.config.host, port: deps.config.port });
  deps.writeLine(formatAccessLine(deps.config.publicPort, server.token));
  return {
    server,
    async close() {
      try {
        await server.close();
      } catch {
        deps.onError('the web server did not close cleanly');
      }
    },
  };
}
