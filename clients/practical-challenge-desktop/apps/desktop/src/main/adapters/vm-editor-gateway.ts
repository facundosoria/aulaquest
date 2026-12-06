import {
  PortError,
  isValidSessionId,
  type EditorGatewayHandle,
  type EditorGatewayPort,
  type EditorGatewayRequest,
} from '@tpi/core';

export const VM_EDITOR_GATEWAY_ROLE = 'vm-editor-gateway';

export interface VmEditorGatewayOptions {
  readonly onWarning?: (message: string) => void;
}

export interface VmEditorGateway extends EditorGatewayPort {
  /** Closes any resources associated with the gateway. In VM mode this is a no-op. */
  close(): Promise<void>;
}

/**
 * Null `EditorGatewayPort` adapter for the microVM runtime (TPI_RUNTIME=vm).
 *
 * In VM mode, the student edits code in the native Monaco workbench inside the
 * Electron renderer window rather than code-server inside a container. Therefore,
 * no containerized reverse proxy or host port binding is needed.
 */
export function createVmEditorGateway(options?: VmEditorGatewayOptions): VmEditorGateway {
  if (options?.onWarning) {
    // Preserved for diagnostic logging
  }
  let closed = false;

  return {
    start(request: EditorGatewayRequest): Promise<EditorGatewayHandle> {
      if (closed) {
        return Promise.reject(
          new PortError('unavailable', 'The VM editor gateway has already been closed.'),
        );
      }

      if (!isValidSessionId(request.sessionId)) {
        return Promise.reject(
          new PortError('denied', `"${request.sessionId}" is not a valid session id.`),
        );
      }

      const port = request.preferredPort;

      return Promise.resolve({
        containerId: `vm-editor-gateway-${request.sessionId}`,
        port,
        internal: {
          host: '127.0.0.1',
          port,
          sessionId: request.sessionId,
          network: request.internalNetwork,
        },
      });
    },

    close(): Promise<void> {
      closed = true;
      return Promise.resolve();
    },
  };
}
