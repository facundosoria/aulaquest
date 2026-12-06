import { randomBytes } from 'node:crypto';
import { parsePinnedImage, type Result, type RunEvent } from '@tpi/contracts';
import {
  createImageProvisioner,
  type HostSystemPort,
  createSessionResourceCleaner,
  provisionFailure,
  type PlatformImageSources,
  type ProvisionOutcome,
  type ProvisionRequest,
} from '@tpi/core';
import { IPC_CHANNELS, type IdeStatus, type SessionView } from '../../shared/ipc';
import type { TutorialView } from '../../shared/tutorial';
import { toIdeImageSource } from '../adapters/image-sources';
import type { IpcBus } from '../ipc-bus';
import type { IdeEditor } from '../ide-controller';
import { createIdeController } from '../ide-controller';
import type { ImageLock } from '../image-lock';
import { createIdeRuntime, type IdeRuntimeOptions } from '../runtime';
import { buildTutorialRuntimeOptions, readIncludeNodeAndCsharpArgument } from './tutorial-wiring';
import { createSampleRepositoryProvisioner } from './sample-provisioner';
import { createTutorialCleaner, type TutorialCleaner } from './tutorial-cleanup';
import {
  createTutorialController,
  type TutorialController,
  type TutorialSampleArgs,
} from './tutorial-controller';
import { newTutorialIds } from './tutorial-ids';
import { fetchToolchainCatalog } from './toolchain-catalog';

/**
 * Wires the "prepare my equipment" tutorial into the main process. The tutorial owns a SECOND IDE
 * runtime, built without anything the real assessment has: no telemetry, no tutor, no assistant, no
 * saved chats, no Git relay and no backend exit (`apiGatewayUrl` absent). Its containers and volumes
 * are labelled with the tutorial's own ids, so a real session's cleanup never reaches them and the
 * tutorial's cleaner never reaches a real session's (see `tutorial-ids.ts`).
 */

/** A credential accessor for the tutorial: it has no session, so it never has a token. */
const NO_SESSION_CREDENTIALS: ProvisionRequest['credentials'] = {
  token: () => Promise.reject(new Error('The tutorial has no session token.')),
};

export interface RegisterTutorialDeps {
  readonly bus: IpcBus;
  /** `API_GATEWAY_URL` of the typed config. Read only for the public toolchain list. */
  readonly apiGatewayUrl: string;
  /** The real session, read for the exclusion. Only `view().kind` is used. */
  readonly session: { view(): SessionView };
  /** The one editor window of the app (the tutorial opens it like the real IDE does). */
  readonly editor: IdeEditor;
  readonly imageSources: PlatformImageSources;
  readonly host: HostSystemPort;
  readonly lock: Result<ImageLock, readonly string[]>;
  readonly packaged: boolean;
  readonly ideLanguage: () => string;
  readonly editorRelay?: IdeRuntimeOptions['editorRelay'];
  readonly editorRelayJoin?: IdeRuntimeOptions['editorRelayJoin'];
  readonly previewGateway?: IdeRuntimeOptions['previewGateway'];
  /** A line for the developer log; never shown to the student. */
  readonly log: (message: string) => void;
  /** `app.quit()`: the tutorial's "Cerrar la aplicación" button. The quit handler cleans up. */
  readonly quit: () => void;
}

export interface TutorialWiring {
  readonly controller: TutorialController;
  /** The real session changed: the tutorial gives up what the session needs. */
  onSessionChanged(): Promise<void>;
  /** Called once the saved session has been read back at start-up (`sessionController.start()`). */
  markSessionRestored(): void;
  /** Resolves once no tutorial work is in progress. The real session waits for it before it starts. */
  whenIdle(): Promise<void>;
  /** Like `whenIdle`, and also holds while a failed cleanup is pending (it retries it). */
  whenReadyForSession(): Promise<void>;
  /** Removes the leftovers of earlier tutorial runs. Call once after the startup recovery. */
  recover(): Promise<void>;
  /** App quit: stops what the tutorial runs and removes its resources. */
  shutdown(): Promise<void>;
}

export function registerTutorial(deps: RegisterTutorialDeps): TutorialWiring {
  // The runtime is built before the controller, and the controller needs the runtime's ports: the
  // run events reach it through this late binding. Only this runtime's own runs pass through here.
  let onRunEvent: (event: RunEvent) => void = () => undefined;
  const runtime = createIdeRuntime(
    buildTutorialRuntimeOptions({
      image: toIdeImageSource(deps.imageSources.ide),
      egressImage: toIdeImageSource(deps.imageSources.egressProxy),
      editorGatewayImage: toIdeImageSource(deps.imageSources.editorGateway),
      packaged: deps.packaged,
      ideLanguage: deps.ideLanguage,
      onWarning: (message) => {
        deps.log(message);
      },
      onRunEvent: (event) => {
        onRunEvent(event);
      },
      ...(deps.editorRelay === undefined ? {} : { editorRelay: deps.editorRelay }),
      ...(deps.editorRelayJoin === undefined ? {} : { editorRelayJoin: deps.editorRelayJoin }),
      ...(deps.previewGateway === undefined ? {} : { previewGateway: deps.previewGateway }),
    }),
  );
  const engine = runtime.engine;

  // Same contract as the real controller, minus supervision, the API tab and the frontend preview.
  // No `schedule`: the controller does not poll the tutorial's IDE.
  const ide = createIdeController({
    provider: runtime.provider,
    editor: deps.editor,
    publish: (status: IdeStatus) => {
      deps.bus.broadcast(IPC_CHANNELS.ideStatusChanged, status);
    },
  });

  const cleaner: TutorialCleaner = createTutorialCleaner({
    engine,
    cleaner: createSessionResourceCleaner(engine),
    log: deps.log,
  });
  const imageProvisioner = createImageProvisioner({
    engine,
    host: deps.host,
    onWarning: deps.log,
  });
  const sampleProvisioner = createSampleRepositoryProvisioner();

  let resolveRestored: () => void = () => undefined;
  const restored = new Promise<void>((resolve) => {
    resolveRestored = resolve;
  });

  /** The tutorial's sample: the IDE image the app ships, pinned by digest, and no backend at all. */
  const provisionSample = async (args: TutorialSampleArgs): Promise<ProvisionOutcome> => {
    try {
      const resolved = await deps.imageSources.ide.resolve();
      const ideImage = parsePinnedImage(resolved.reference);
      if (!ideImage.ok) return provisionFailure('internal', { detail: ideImage.error });
      return await sampleProvisioner.provision(
        {
          sessionId: args.sessionId,
          attemptKey: args.attemptKey,
          // The sample never reads the repository: there is no backend behind the tutorial.
          repo: { url: '', branch: '' },
          workspace: {
            volume: args.workspaceVolume,
            mountPath: '/workspace',
            owner: { uid: 1000, gid: 1000 },
          },
          credentials: NO_SESSION_CREDENTIALS,
          context: {
            engine,
            ideImage: ideImage.value,
            backendOrigin: '',
            packaged: deps.packaged,
          },
        },
        { signal: args.signal, onProgress: args.onProgress },
      );
    } catch {
      return provisionFailure('internal', { detail: 'The tutorial could not prepare its sample.' });
    }
  };

  const controller = createTutorialController({
    session: {
      restored: () => restored,
      kind: () => deps.session.view().kind,
    },
    catalog: () => fetchToolchainCatalog({ gatewayUrl: deps.apiGatewayUrl, fetch }),
    lock: deps.lock,
    imageProvisioner,
    ide,
    provisionSample,
    cleaner,
    newIds: () => newTutorialIds(() => randomBytes(6).toString('hex')),
    publish: (view: TutorialView) => {
      deps.bus.broadcast(IPC_CHANNELS.tutorialChanged, view);
    },
    log: deps.log,
    quit: deps.quit,
  });
  onRunEvent = (event) => {
    controller.onRunEvent(event);
  };

  deps.bus.handle(IPC_CHANNELS.tutorialState, () => controller.view());
  deps.bus.handle(IPC_CHANNELS.tutorialOpen, () => controller.open());
  deps.bus.handle(IPC_CHANNELS.tutorialSetIncludeExtra, (...args: unknown[]) =>
    controller.setIncludeNodeAndCsharp(readIncludeNodeAndCsharpArgument(args)),
  );
  deps.bus.handle(IPC_CHANNELS.tutorialAccept, () => controller.accept());
  deps.bus.handle(IPC_CHANNELS.tutorialCancel, () => controller.cancel());
  deps.bus.handle(IPC_CHANNELS.tutorialFinishEditor, () => controller.finishEditor());
  deps.bus.handle(IPC_CHANNELS.tutorialLeave, () => controller.leave());
  deps.bus.handle(IPC_CHANNELS.tutorialRetryCleanup, () => controller.retryCleanup());
  deps.bus.handle(IPC_CHANNELS.tutorialQuit, () => controller.quit());

  return {
    controller,
    onSessionChanged: () => controller.onSessionChanged(),
    markSessionRestored: () => {
      resolveRestored();
    },
    whenIdle: () => controller.whenIdle(),
    whenReadyForSession: () => controller.whenReadyForSession(),
    recover: () => controller.recover(),
    shutdown: async () => {
      await controller.cancel();
      await controller.finishEditor();
      await controller.whenIdle();
      await ide.shutdown();
    },
  };
}
