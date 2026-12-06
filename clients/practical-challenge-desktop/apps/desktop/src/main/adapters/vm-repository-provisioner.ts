import type { PinnedImage } from '@tpi/contracts';
import {
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  PortError,
  SessionEndedError,
  provisionFailure,
  type GuestVmFrame,
  type GuestVmPort,
  type ProvisionFailureReason,
  type ProvisionOptions,
  type ProvisionOutcome,
  type ProvisionRequest,
  type RepositoryProvisioner,
} from '@tpi/core';
import { deliveredIdentity } from './fixture-repository-provisioner';

export const VM_PROVISIONER_KIND = 'vm-provisioner';
export interface ScriptedFailure {
  readonly reason: ProvisionFailureReason;
  readonly retryAfterSec?: number;
  readonly detail?: string;
}
export interface VmRepositoryProvisionerOptions {
  readonly guestVm: GuestVmPort;
  readonly getVmId?: (sessionId: string) => string;
  readonly failureScript?: readonly ScriptedFailure[];
  readonly responseTimeoutMs?: number;
}
export interface VmRepositoryProvisioner extends RepositoryProvisioner {
  scriptFailure(
    reason: ProvisionFailureReason,
    extra?: { readonly retryAfterSec?: number; readonly detail?: string },
  ): void;
  remainingScript(): number;
}
export function createVmRepositoryProvisioner(
  options: VmRepositoryProvisionerOptions,
): VmRepositoryProvisioner {
  const getVmId = options.getVmId ?? ((sessionId: string) => `vm-${sessionId}`);
  const scriptQueue = [...(options.failureScript ?? [])];
  const timeoutMs = options.responseTimeoutMs ?? 300_000;
  return {
    kind: VM_PROVISIONER_KIND,
    requiredImages: (): readonly PinnedImage[] => [],
    scriptFailure(reason, extra) {
      scriptQueue.push({ reason, ...extra });
    },
    remainingScript: () => scriptQueue.length,
    async provision(
      request: ProvisionRequest,
      callOptions: ProvisionOptions,
    ): Promise<ProvisionOutcome> {
      const scripted = scriptQueue.shift();
      if (scripted)
        return provisionFailure(scripted.reason, {
          ...(scripted.retryAfterSec === undefined
            ? {}
            : { retryAfterSec: scripted.retryAfterSec }),
          ...(scripted.detail === undefined ? {} : { detail: scripted.detail }),
        });
      if (callOptions.signal.aborted) return provisionFailure('cancelled');
      try {
        await request.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);
      } catch (error) {
        return provisionFailure(
          error instanceof SessionEndedError ? 'session-ended' : 'auth-rejected',
          { detail: 'Session token could not be obtained' },
        );
      }
      const vmId = getVmId(request.sessionId);
      const health = await options.guestVm.health(vmId);
      if (health !== 'healthy')
        return provisionFailure('unavailable', { detail: `Guest VM is ${health}` });
      const channel = options.guestVm.channel(vmId);
      const id = `clone-${Date.now()}`;
      const identity = deliveredIdentity(request.repo);
      callOptions.onProgress({ phase: 'connecting' });
      try {
        const response = await new Promise<GuestVmFrame>((resolve, reject) => {
          let unsubscribe = (): void => {};
          const timer = setTimeout(() => {
            unsubscribe();
            reject(new PortError('timeout', 'Timed out waiting for guest clone.'));
          }, timeoutMs);
          unsubscribe = channel.onMessage((frame) => {
            if (frame.id !== id) return;
            clearTimeout(timer);
            unsubscribe();
            resolve(frame);
          });
          void Promise.resolve(
            channel.send({
              v: 1,
              s: 'git',
              id,
              t: 'clone',
              branch: request.repo.branch,
              attemptKey: request.attemptKey,
              ...(identity === undefined
                ? {}
                : { authorLogin: identity.login, authorEmail: identity.email }),
            }),
          ).catch(reject);
        });
        if (response.t === 'error') {
          const message =
            typeof response.message === 'string' ? response.message : 'Guest clone failed.';
          if (/401|403/.test(message))
            return provisionFailure('auth-rejected', { detail: message });
          if (/404/.test(message)) return provisionFailure('repo-not-ready', { detail: message });
          return provisionFailure('internal', { detail: message });
        }
        if (
          response.t !== 'clone-result' ||
          (response.kind !== 'provisioned' && response.kind !== 'already-present')
        )
          return provisionFailure('internal', { detail: 'Unexpected guest clone response.' });
        callOptions.onProgress({ phase: 'finalizing' });
        return {
          kind: response.kind,
          ...(typeof response.headCommit === 'string' ? { headCommit: response.headCommit } : {}),
        };
      } catch (error) {
        if (error instanceof PortError && error.code === 'timeout')
          return provisionFailure('timeout');
        return provisionFailure('internal', {
          detail: error instanceof Error ? error.message : String(error),
        });
      }
    },
  };
}
