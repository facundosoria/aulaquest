/** What the editor gateway needs to know to publish one session's editor. */
export interface EditorGatewayRequest {
  readonly sessionId: string;
  /** The editor as the gateway reaches it on the session network: the IDE container's own name. */
  readonly upstream: { readonly host: string; readonly port: number };
  /**
   * The `--internal` network the editor is reachable on by name (the one it shares with its proxy
   * and the gateway, never with a toolchain); the gateway joins it.
   */
  readonly internalNetwork: string;
  /** Loopback port to try first; another free one is used when it is taken. */
  readonly preferredPort: number;
  /**
   * Lowercased component alias of one backend preview. Only the preview gateway accepts it: each
   * instance gets its own container and bridge network, started and released independently.
   */
  readonly instance?: string;
}

/** Where the gateway itself is reachable from a container that shares its regular bridge. */
export interface EditorGatewayInternalEndpoint {
  /** The gateway container's name, which the bridge resolves. */
  readonly host: string;
  /** The port the gateway listens on inside its container. */
  readonly port: number;
  readonly sessionId: string;
  /** The gateway's regular bridge network (the one that publishes the port). */
  readonly network: string;
}

export interface EditorGatewayHandle {
  /** Releases this exact preview gateway only. Close its relay first; cleanup failures reject. */
  dispose?(): Promise<void>;
  readonly containerId: string;
  /** The loopback port the editor is published on, on the host. */
  readonly port: number;
  /**
   * How a container on the gateway's own network reaches it without going through the host's
   * loopback (which a bridge container cannot reach on a native Linux engine).
   */
  readonly internal?: EditorGatewayInternalEndpoint;
}

/**
 * The only thing that publishes the editor to the host (IDE-016). The IDE container itself sits on
 * an `--internal` network and publishes nothing; this is a purpose-built reverse proxy that forwards
 * to the one fixed editor upstream and enforces `Host` and `Origin` (loopback only, on HTTP and on
 * WebSocket upgrades).
 *
 * Serves: IDE-016, DSK-011.
 */
export interface EditorGatewayPort {
  /**
   * Starts the gateway of a session. If the preferred port is taken (or lost to a race) another
   * free loopback port is used. Rejects with `PortError` when it cannot be brought up; nothing is
   * left behind in that case. The caller removes the container with the session cleanup.
   */
  start(request: EditorGatewayRequest): Promise<EditorGatewayHandle>;
}
