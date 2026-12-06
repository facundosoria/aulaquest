import type { SetupOrchestrator } from '@tpi/core';
import type { TelemetryAgentHost } from './adapters/telemetry-agent-host';

/** Called externally after setup observed session loss; never from inside a setup run. */
export async function clearEndedSessionTelemetry(
  setup: Pick<SetupOrchestrator, 'whenSessionEnded'>,
  telemetry: Pick<TelemetryAgentHost, 'clear'>,
  sessionId: string,
): Promise<void> {
  // Unlike whenSettled, this excludes a report adapter that ignored abort after the grace period.
  await setup.whenSessionEnded();
  await telemetry.clear(sessionId).catch(() => undefined);
}
