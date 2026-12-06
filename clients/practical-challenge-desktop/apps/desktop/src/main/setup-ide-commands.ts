import type { SetupView } from '@tpi/core';
import type { IdeController } from './ide-controller';

interface SetupCommands {
  view(): SetupView & { readonly cancelling?: boolean };
  release(): Promise<SetupView>;
}

export function createSetupIdeCommands(
  controller: Pick<IdeController, 'status' | 'stop' | 'resume' | 'close'>,
  setup: () => SetupCommands | null,
) {
  const ready = (current: SetupCommands | null): current is SetupCommands => {
    const view = current?.view();
    return view?.state === 'ready' && view.cancelling !== true;
  };
  return {
    stop: () => (ready(setup()) ? controller.stop() : Promise.resolve(controller.status())),
    resume: () => (ready(setup()) ? controller.resume() : Promise.resolve(controller.status())),
    async close() {
      const current = setup();
      if (!ready(current)) return controller.status();
      const status = await controller.close();
      // A session transition can happen while Docker closes. Never release a replacement
      // orchestrator or an environment that is already being prepared/cancelled.
      if (status.state === 'idle' && setup() === current && ready(current)) await current.release();
      return status;
    },
  };
}
