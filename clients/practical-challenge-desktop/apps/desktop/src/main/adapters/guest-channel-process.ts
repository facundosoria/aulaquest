import type { AttachedProcess, GuestVmChannel, GuestVmFrame, GuestVmStreamName } from '@tpi/core';
import { getChannelPortMux } from './vm-port-mux';

/**
 * Adapts one multiplexed VM stream to the line-oriented process contract used by the
 * Docker implementation. The guest receives the exact protocol object (the envelope
 * is only the channel transport), so control and runner messages remain unchanged.
 */
export type GuestProcessAttach = typeof attachGuestChannelProcess;

export function attachGuestChannelProcess(
  channel: GuestVmChannel,
  stream: Extract<GuestVmStreamName, 'control' | 'runner'>,
  onStdout: (text: string) => void,
  onStderr: (text: string) => void = () => undefined,
): AttachedProcess {
  // The VM channel is shared by logical processes; attach its port handler once per session.
  // A closed channel has nothing left to route, so the process keeps its existing failure path.
  if (!channel.isClosed) getChannelPortMux(channel);
  let settled = false;
  let resolveDone!: (result: { readonly exitCode: number | null }) => void;
  const done = new Promise<{ readonly exitCode: number | null }>((resolve) => {
    resolveDone = resolve;
  });
  const unsubscribe = channel.onMessage((frame) => {
    if (frame.s !== stream) return;
    const payload = { ...frame } as Record<string, unknown>;
    delete payload['v'];
    delete payload['s'];
    delete payload['id'];
    onStdout(`${JSON.stringify(payload)}\n`);
  });
  const finish = (exitCode: number | null): void => {
    if (settled) return;
    settled = true;
    unsubscribe();
    resolveDone({ exitCode });
  };
  const sendLine = (text: string): void => {
    if (settled) return;
    const line = text.endsWith('\n') ? text.slice(0, -1) : text;
    try {
      const payload = JSON.parse(line) as Record<string, unknown>;
      const type = payload['t'];
      if (typeof type !== 'string' || type.length === 0) {
        onStderr('guest-channel-missing-type');
        finish(null);
        return;
      }
      const frame: GuestVmFrame = { ...payload, v: 1, s: stream, t: type };
      void Promise.resolve(channel.send(frame)).catch((error: unknown) => {
        onStderr(error instanceof Error ? error.message : 'guest-channel-send-failed');
        finish(null);
      });
    } catch {
      onStderr('guest-channel-invalid-json');
      finish(null);
    }
  };
  return {
    write: sendLine,
    endInput: () => {
      finish(0);
    },
    // A VM channel is shared by all multiplexed streams; stopping this logical process must
    // detach only this listener and must never close the guest's shared host channel.
    stop: () => {
      finish(0);
    },
    done,
  };
}
