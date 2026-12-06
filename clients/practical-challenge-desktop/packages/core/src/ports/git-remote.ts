export type PushTrigger = 'auto' | 'manual' | 'submit';

export interface PushRequest {
  readonly sessionId: string;
  readonly workspacePath: string;
  readonly trigger: PushTrigger;
}

export type PushOutcome =
  | { readonly pushed: true; readonly commitSha: string }
  | {
      readonly pushed: false;
      readonly reason: 'nothing-to-push' | 'attempt-not-active' | 'rejected';
    };

/**
 * Remote git operations toward the platform. The session JWT is sent as `Authorization: Bearer`.
 *
 * Serves: IDE-010 (git remote), DSK-013 (submit), DSK-014 (periodic auto-push), CON-207.
 */
export interface GitRemotePort {
  push(request: PushRequest): Promise<PushOutcome>;
}
