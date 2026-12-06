import { describe, expect, it } from 'vitest';
import {
  createSetupHarness,
  deferred,
  SETUP_SESSION_ID,
  stuck,
} from '../../../../packages/core/src/testing/setup-fakes';
import { clearEndedSessionTelemetry } from './session-telemetry-cleanup';

// Exercise the production adapter against the real orchestrator and its tracked session teardown.
describe('ended session telemetry cleanup', () => {
  it.each(['ready', 'reporting'] as const)(
    'clears only after held %s teardown stops the agent',
    async (phase) => {
      const cleanup = deferred<undefined>();
      const order: string[] = [];
      let durableSnapshot = true;
      const h = createSetupHarness({
        deps: {
          cleanup: {
            shutdown: async () => {
              order.push('shutdown-start');
              await cleanup.promise;
              // A last host-side snapshot save completes during shutdown.
              durableSnapshot = true;
              order.push('agent-stopped');
            },
          },
        },
      });
      const report = stuck();
      if (phase === 'reporting') h.steps.report.script(report.behavior);
      await h.orchestrator.start();
      if (phase === 'ready') await h.settled();
      else {
        // Drain preparation to the deliberately wedged report step.
        for (let count = 0; count < 40 && h.steps.report.calls.length === 0; count += 1)
          await h.flush();
        expect(h.steps.report.calls).toHaveLength(1);
      }
      h.session.set({ kind: 'unpaired' });
      const clearing = clearEndedSessionTelemetry(
        h.orchestrator,
        {
          clear: () => {
            order.push('clear');
            durableSnapshot = false;
            return Promise.resolve();
          },
        },
        SETUP_SESSION_ID,
      );
      await h.flush();
      expect(order).not.toContain('clear');
      if (phase === 'reporting') {
        expect(order).toEqual([]);
        h.time.advance(2_000);
        await h.flush();
      }
      expect(order).toEqual(['shutdown-start']);
      expect(durableSnapshot).toBe(true);
      cleanup.resolve(undefined);
      await clearing;
      expect(order).toEqual(['shutdown-start', 'agent-stopped', 'clear']);
      expect(durableSnapshot).toBe(false);
      // Clearing is not held indefinitely by a report that ignored abort; late completion stays inert.
      report.release({ kind: 'done' });
      await h.settled();
      expect(durableSnapshot).toBe(false);
      expect(order).toEqual(['shutdown-start', 'agent-stopped', 'clear']);
    },
  );
});
