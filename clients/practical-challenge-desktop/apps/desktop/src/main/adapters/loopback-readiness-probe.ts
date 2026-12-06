import { connect } from 'node:net';
import { request } from 'node:http';
import type { ReadinessProbePort } from '@tpi/core';

/** One attempt never waits longer than this: the Runner repeats it until the component's deadline. */
const ATTEMPT_TIMEOUT_MS = 1_000;
const LOOPBACK = '127.0.0.1';

/**
 * The readiness checks a stack can declare, run against the loopback port the engine published for
 * the component: one TCP connect, or one HTTP GET answered 2xx on the declared path. The host is
 * fixed to loopback and nothing else is expressible: no command, no other host, no redirect.
 */
export function createLoopbackReadinessProbe(
  /**
   * Container mode: the address on the session forwarder network where the app can dial the
   * forwarder of a published port (the host loopback is not the app's own). Absent: loopback.
   */
  endpointOf?: (hostPort: number) => { readonly host: string; readonly port: number } | undefined,
): ReadinessProbePort {
  return {
    check: (hostPort, readiness) => {
      const target = endpointOf?.(hostPort) ?? { host: LOOPBACK, port: hostPort };
      return readiness.kind === 'TCP'
        ? tcpAnswers(target.host, target.port)
        : httpAnswers(target.host, target.port, readiness.path ?? '/');
    },
  };
}

function tcpAnswers(host: string, hostPort: number): Promise<boolean> {
  return new Promise((resolve) => {
    const socket = connect({ host, port: hostPort });
    const settle = (answered: boolean): void => {
      socket.destroy();
      resolve(answered);
    };
    socket.setTimeout(ATTEMPT_TIMEOUT_MS, () => {
      settle(false);
    });
    socket.once('connect', () => {
      settle(true);
    });
    socket.once('error', () => {
      settle(false);
    });
  });
}

function httpAnswers(host: string, hostPort: number, path: string): Promise<boolean> {
  return new Promise((resolve) => {
    const req = request(
      { host, port: hostPort, path, method: 'GET', timeout: ATTEMPT_TIMEOUT_MS },
      (response) => {
        response.resume();
        const status = response.statusCode ?? 0;
        resolve(status >= 200 && status < 300);
      },
    );
    req.once('timeout', () => {
      req.destroy();
      resolve(false);
    });
    req.once('error', () => {
      resolve(false);
    });
    req.end();
  });
}
