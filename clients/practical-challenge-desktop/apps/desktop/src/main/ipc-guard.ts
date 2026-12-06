/**
 * IPC sender guard: only the app's own main window may drive privileged handlers. It lives apart
 * from `index.ts` (excluded from coverage because it needs the Electron runtime) so the rule is
 * unit-tested.
 */
export function assertTrustedSender(sender: unknown, trusted: unknown): void {
  if (trusted === null || trusted === undefined || sender !== trusted) {
    throw new Error('Unauthorized sender');
  }
}
