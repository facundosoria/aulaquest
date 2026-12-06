import type { IdeRuntimeOptions } from '../runtime';
import type { IdeImageSource } from '../adapters/docker-ide-provider';

/**
 * Options of the tutorial's IDE runtime. Built from scratch on purpose: it names no telemetry, tutor,
 * assistant, chats, Git control, API gateway or development exception, so the tutorial IDE has no
 * way out and reports nothing. Only the images, the container relay of this build and the language
 * are shared with the real runtime.
 */
export function buildTutorialRuntimeOptions(input: {
  readonly image: IdeImageSource;
  readonly egressImage: IdeImageSource;
  readonly editorGatewayImage: IdeImageSource;
  readonly packaged: boolean;
  readonly ideLanguage: () => string;
  readonly onWarning: (message: string) => void;
  /** The tutorial's own run events, local only: they tick the checklist and go nowhere else. */
  readonly onRunEvent?: NonNullable<IdeRuntimeOptions['onRunEvent']>;
  /** Container mode only: the same relay the real runtime uses, when this build has one. */
  readonly editorRelay?: NonNullable<IdeRuntimeOptions['editorRelay']>;
  readonly editorRelayJoin?: NonNullable<IdeRuntimeOptions['editorRelayJoin']>;
  readonly previewGateway?: NonNullable<IdeRuntimeOptions['previewGateway']>;
}): IdeRuntimeOptions {
  return {
    image: input.image,
    egressImage: input.egressImage,
    editorGatewayImage: input.editorGatewayImage,
    packaged: input.packaged,
    developmentEgressException: false,
    withoutBackend: true,
    ideLanguage: input.ideLanguage,
    onWarning: input.onWarning,
    ...(input.onRunEvent === undefined ? {} : { onRunEvent: input.onRunEvent }),
    ...(input.editorRelay === undefined ? {} : { editorRelay: input.editorRelay }),
    ...(input.editorRelayJoin === undefined ? {} : { editorRelayJoin: input.editorRelayJoin }),
    ...(input.previewGateway === undefined ? {} : { previewGateway: input.previewGateway }),
  };
}

/**
 * The argument of `tutorial:set-include-extra`: exactly one boolean. Anything else is refused before
 * the controller sees it.
 */
export function readIncludeNodeAndCsharpArgument(args: readonly unknown[]): boolean {
  if (args.length !== 1 || typeof args[0] !== 'boolean') {
    throw new Error('The Node and C# choice is one boolean.');
  }
  return args[0];
}
