import { TemplateRefExpectation } from './challenge-authoring.models';
import {
  ComponentAddDiagnostic,
  ComponentAddField,
  ComponentAddIntent,
  ComponentAddTechnology,
  ComponentFunction,
  ExistingComponentRef,
  normalizeDisplayName,
} from './component-add.models';
import { WebStackOption, readableTechnologyName } from './technology-selection.models';

/** Public composition document of a challenge, on the `main` branch. */
export const COMPOSITION_PATH = '.tpi/composition.json';

/** Private evaluation document of a challenge, on the `tests` branch. */
export const COMPOSITION_EVALUATION_PATH = 'tests/composition-evaluation.json';

/** Model that publishes which components, and which web stacks, the platform offers. */
export const CAPABILITIES_ENDPOINT =
  '/practical-challenge/technology-catalog/composition-capabilities';

/** The ref the backend reads for an absent branch. */
const ZERO_SHA = '0'.repeat(40);

/*
 * The wire is snake_case; the case-converter interceptor turns it into the camelCase shapes below.
 * The documents carried as strings (`composition_json`) are never traversed.
 */

/** One (technology, function) pair of `GET /technology-catalog/composition-capabilities`. */
export interface CompositionCapabilityWire {
  readonly technologyId: string;
  readonly function: string;
  readonly available: boolean;
  readonly unavailableReason?: string | null;
}

export interface CompositionCapabilitiesWire {
  readonly maxComponents: number;
  /** Most HTTP services a composition may hold; absent on a backend that does not publish it. */
  readonly maxHttpServices?: number | null;
  readonly capabilities: readonly CompositionCapabilityWire[];
  /** Stacks the platform offers for a backend; the backend omits the key when it has none. */
  readonly webStacks?: readonly WebStackWire[] | null;
}

/** One (technology, framework, persistence) stack of the same capability model. */
export interface WebStackWire {
  readonly stackId: string;
  readonly technologyId: string;
  readonly framework?: string | null;
  readonly persistence?: string | null;
  readonly mode?: string | null;
  readonly available: boolean;
  readonly unavailableReason?: string | null;
  /** Challenge types that cannot author the stack; absent on an older backend. */
  readonly unsupportedChallengeTypes?: readonly string[] | null;
}

/** One warning the composition read publishes about what is being published. */
export interface CompositionWarningWire {
  readonly code: string;
  readonly componentId?: string | null;
  readonly message?: string | null;
}

/** The part of `GET /challenges/{id}/composition` this screen reads. */
export interface CompositionReadWire {
  readonly status: 'ABSENT' | 'PRESENT' | 'INVALID';
  readonly components?: readonly {
    readonly id: string;
    readonly technologyId: string;
    readonly function: string;
    readonly root: string;
    /** Readable name; an older backend does not return it. */
    readonly displayName?: string | null;
    /** `HTTP_SERVICE` or `CONSOLE`; absent on an older backend. */
    readonly mode?: string | null;
    /** Web stack of the component; a component with a stack is an HTTP service. */
    readonly stackId?: string | null;
  }[];
  /** What the professor should know before publishing; empty or absent when there is nothing. */
  readonly warnings?: readonly CompositionWarningWire[] | null;
}

export interface ScaffoldDiagnosticWire {
  readonly code: string;
  readonly field?: string | null;
  readonly componentId?: string | null;
  readonly message?: string | null;
  readonly repairable: boolean;
}

/** Answer of `POST /challenges/{id}/composition/scaffold-preview`. */
export interface ScaffoldPreviewWire {
  readonly status: 'PROPOSED' | 'REJECTED';
  readonly proposedFiles?: readonly { readonly path: string; readonly content: string }[];
  readonly proposedDeletedPaths?: readonly string[];
  readonly diagnostics?: readonly ScaffoldDiagnosticWire[];
  /** What the author should know about a proposal; never blocks it. */
  readonly warnings?: readonly CompositionWarningWire[] | null;
}

/** Body of the scaffold preview, in the shape the interceptor serializes to the wire. */
export interface ScaffoldPreviewRequest {
  readonly expectedRefs: readonly { readonly ref: string; readonly sha: string }[];
  readonly intent: {
    readonly technologyId: string;
    readonly function: ComponentFunction;
    readonly name: string;
    readonly rootPath: string;
    /** `display_name` on the wire; absent unless the author wrote one. */
    readonly displayName?: string;
  };
  readonly draft: {
    readonly compositionJson?: string;
    readonly evaluationJson?: string;
    readonly paths: readonly string[];
    /** Current content of every draft file, public and private, so a moved file keeps its edits. */
    readonly files: readonly { readonly path: string; readonly content: string }[];
  };
  /** Web stack of the new component (`stack_id` on the wire); absent when none was chosen. */
  readonly stackId?: string;
  /** Ask for the example endpoints (`include_examples` on the wire); absent when not asked. */
  readonly includeExamples?: boolean;
}

/** Body of `POST /challenges/{id}/composition/initial-preview`; its answer is a scaffold preview. */
export interface InitialPreviewRequest {
  readonly expectedRefs: readonly { readonly ref: string; readonly sha: string }[];
  readonly draft: {
    readonly compositionJson?: string;
    readonly paths: readonly string[];
    /** Current content of every draft file, public and private. */
    readonly files: readonly { readonly path: string; readonly content: string }[];
  };
}

/** The backend refused to propose the first composition; carries the codes it answered with. */
export class InitialCompositionRejected extends Error implements ScaffoldRejection {
  constructor(
    readonly codes: readonly string[],
    readonly repairable: boolean,
  ) {
    super('Initial composition rejected');
  }
}

/** The first composition would replace a draft file the author already has with other content. */
export class InitialCompositionClash extends Error {
  constructor() {
    super('Initial composition clashes with the draft');
  }
}

const isFunction = (value: string): value is ComponentFunction =>
  value === 'BACKEND' || value === 'FRONTEND';

/**
 * Technologies the author may add, exactly as the capability model publishes them. A function is
 * offered only when its pair is available; a technology with no available pair is listed as
 * unavailable with the first reason the backend gave, never invented. Unknown functions are ignored.
 * @param wire the capability model
 * @param names display names by catalog id; an id without a name is labelled by the id
 * @returns the technologies in the order the backend listed them
 */
export function toAddTechnologies(
  wire: CompositionCapabilitiesWire,
  names: ReadonlyMap<string, string>,
): readonly ComponentAddTechnology[] {
  const byId = new Map<string, { functions: ComponentFunction[]; reason: string | null }>();
  for (const capability of wire.capabilities) {
    if (!isFunction(capability.function)) continue;
    const entry = byId.get(capability.technologyId) ?? { functions: [], reason: null };
    if (capability.available) entry.functions.push(capability.function);
    else entry.reason ??= capability.unavailableReason ?? null;
    byId.set(capability.technologyId, entry);
  }
  return [...byId.entries()].map(([id, entry]) => ({
    id,
    name: names.get(id) ?? id,
    functions: entry.functions,
    available: entry.functions.length > 0,
    reason: entry.functions.length > 0 ? null : entry.reason,
  }));
}

/**
 * Web stacks the platform offers for a backend, exactly as the capability model publishes them.
 * An entry without an id names no stack to send, so it is dropped; an entry the backend does not
 * offer is kept, unavailable, with the code of the reason it gave for the screen to translate.
 * @param wire the capability model, absent while it was not read
 * @param names display names by catalog id; an id without a name reads as a readable fallback
 * @returns the stacks in the order the backend listed them, empty when it published none
 */
export function toWebStacks(
  wire: CompositionCapabilitiesWire | undefined,
  names: ReadonlyMap<string, string>,
): readonly WebStackOption[] {
  return (wire?.webStacks ?? []).flatMap((stack): WebStackOption[] => {
    if (!stack.stackId) return [];
    const available = stack.available === true;
    return [
      {
        id: stack.stackId,
        technologyId: stack.technologyId,
        technology: names.get(stack.technologyId) ?? readableTechnologyName(stack.technologyId),
        framework: stack.framework ?? null,
        persistence: stack.persistence ?? null,
        available,
        reasonCode: available ? null : (stack.unavailableReason ?? null),
        ...(Array.isArray(stack.unsupportedChallengeTypes)
          ? { unsupportedChallengeTypes: stack.unsupportedChallengeTypes }
          : {}),
      },
    ];
  });
}

/**
 * The most HTTP services the composition may hold, as the capability model publishes it.
 * @param wire the capability model, absent while it was not read
 * @returns the limit, or null when it is not published (the backend then judges by itself)
 */
export function toHttpServicesLimit(wire: CompositionCapabilitiesWire | undefined): number | null {
  const limit = wire?.maxHttpServices;
  // Zero is a real limit (the deployment admits no HTTP service); only a non-count means "not published".
  return typeof limit === 'number' && Number.isInteger(limit) && limit >= 0 ? limit : null;
}

/**
 * Components the composition already holds, to keep a new id and root clear of them.
 * @param read the composition read of the challenge
 * @param added components added to the draft and not saved yet
 * @returns ids and roots
 */
export function toExistingComponents(
  read: CompositionReadWire | undefined,
  added: readonly ExistingComponentRef[],
): readonly ExistingComponentRef[] {
  const saved = (read?.components ?? []).map(component => ({
    id: component.id,
    rootPath: component.root,
    ...(component.displayName?.trim() ? { displayName: component.displayName.trim() } : {}),
    ...(component.mode === 'HTTP_SERVICE' || component.stackId ? { httpService: true } : {}),
  }));
  return [...saved, ...added.filter(item => !saved.some(known => known.id === item.id))];
}

/**
 * Refs in the shape the composition endpoints compare: an absent branch is the all-zero sha, not
 * null (`template/sync` accepts null, these endpoints would call it stale).
 * @param refs refs the editor baseline was served at
 * @returns the refs to send
 */
export function toCompositionRefs(
  refs: readonly TemplateRefExpectation[],
): { ref: string; sha: string }[] {
  return refs.map(item => ({ ref: item.ref, sha: item.sha ?? ZERO_SHA }));
}

/**
 * Builds the scaffold preview body from the author intent and the draft the editor holds.
 * @param intent what the author asked for
 * @param refs refs of the baseline the editor holds
 * @param draftFiles every file of the draft
 * @returns the request body, with the stack and the example endpoints only when they were asked
 */
export function toScaffoldPreviewRequest(
  intent: ComponentAddIntent,
  refs: readonly TemplateRefExpectation[],
  draftFiles: readonly { readonly path: string; readonly content: string }[],
): ScaffoldPreviewRequest {
  const compositionJson = draftFiles.find(file => file.path === COMPOSITION_PATH)?.content;
  const evaluationJson = draftFiles.find(
    file => file.path === COMPOSITION_EVALUATION_PATH,
  )?.content;
  // Empty or omitted does not travel: a backend that does not know the field yet gets the usual body.
  const displayName = normalizeDisplayName(intent.displayName ?? '');
  return {
    expectedRefs: toCompositionRefs(refs),
    intent: {
      technologyId: intent.technologyId,
      function: intent.function,
      name: intent.name,
      rootPath: intent.rootPath,
      ...(displayName ? { displayName } : {}),
    },
    draft: {
      ...(compositionJson !== undefined ? { compositionJson } : {}),
      ...(evaluationJson !== undefined ? { evaluationJson } : {}),
      paths: draftFiles.map(file => file.path),
      files: toDraftFiles(draftFiles),
    },
    ...(intent.stackId ? { stackId: intent.stackId } : {}),
    ...(intent.includeExamples ? { includeExamples: true } : {}),
  };
}

/**
 * Builds the initial preview body: the refs and the draft the editor holds, without an intent
 * because the backend derives the first composition from the stack of the challenge itself.
 * @param refs refs of the baseline the editor holds
 * @param draftFiles every file of the draft
 * @returns the request body
 */
export function toInitialPreviewRequest(
  refs: readonly TemplateRefExpectation[],
  draftFiles: readonly { readonly path: string; readonly content: string }[],
): InitialPreviewRequest {
  const compositionJson = draftFiles.find(file => file.path === COMPOSITION_PATH)?.content;
  return {
    expectedRefs: toCompositionRefs(refs),
    draft: {
      ...(compositionJson !== undefined ? { compositionJson } : {}),
      paths: draftFiles.map(file => file.path),
      files: toDraftFiles(draftFiles),
    },
  };
}

function toDraftFiles(
  draftFiles: readonly { readonly path: string; readonly content: string }[],
): { path: string; content: string }[] {
  return draftFiles.map(file => ({ path: file.path, content: file.content }));
}

const FIELD_OF: Readonly<Record<string, ComponentAddField>> = {
  name: 'name',
  rootPath: 'rootPath',
  displayName: 'displayName',
  display_name: 'displayName',
  root_path: 'rootPath',
  technologyId: 'technology',
  technology_id: 'technology',
  function: 'function',
};

/** What the screen does with a scaffold answer. */
export type ScaffoldOutcome =
  | {
      readonly kind: 'proposed';
      readonly files: readonly { path: string; content: string }[];
      /**
       * Repository paths the proposal removes (the root project moved to its own folder); the
       * moved files travel in {@link files}. Empty when the proposal only adds.
       */
      readonly deletedPaths: readonly string[];
      /** Warnings of the proposal by code and component; the backend message is not kept. */
      readonly warnings: readonly { readonly code: string; readonly componentId: string | null }[];
    }
  | {
      readonly kind: 'rejected';
      /** Field-level rejections the dialog can show next to its inputs. */
      readonly diagnostics: readonly ComponentAddDiagnostic[];
      /** Codes the dialog has no field for (stale refs, template source, ...). */
      readonly codes: readonly string[];
      /** Whether the author can fix it by changing the dialog values. */
      readonly repairable: boolean;
    };

/** A refusal of a composition preview: what the backend answered and whether the author can fix it. */
export interface ScaffoldRejection {
  readonly codes: readonly string[];
  readonly repairable: boolean;
}

/**
 * Reads the publish warnings of the composition. The backend message is never shown: the screen
 * translates each code, so a warning keeps its component and its own copy.
 * @param wire the composition read, absent while it was not read
 * @returns one entry per warning, with the component it is about when the backend named one
 */
export function toCompositionWarnings(
  wire: CompositionReadWire | undefined,
): readonly { readonly code: string; readonly componentId: string | null }[] {
  return (wire?.warnings ?? []).map(warning => ({
    code: warning.code,
    componentId: warning.componentId ?? null,
  }));
}

/**
 * Reads a scaffold answer. A proposal that has no file is refused: an empty proposal would be a
 * fake success. A proposal may also remove paths (the root project moved to its own folder).
 * @param wire the answer of the preview
 * @returns a proposal to merge into the draft, or the rejections
 */
export function toScaffoldOutcome(wire: ScaffoldPreviewWire): ScaffoldOutcome {
  const files = wire.proposedFiles ?? [];
  if (wire.status === 'PROPOSED' && files.length > 0) {
    return {
      kind: 'proposed',
      files: files.map(file => ({ ...file })),
      deletedPaths: [...(wire.proposedDeletedPaths ?? [])],
      warnings: (wire.warnings ?? []).map(warning => ({
        code: warning.code,
        componentId: warning.componentId ?? null,
      })),
    };
  }
  const diagnostics = wire.diagnostics ?? [];
  const fieldLevel = diagnostics.flatMap((item): ComponentAddDiagnostic[] => {
    const field = item.field ? (FIELD_OF[item.field] ?? null) : null;
    return field ? [{ code: item.code, field }] : [];
  });
  return {
    kind: 'rejected',
    diagnostics: fieldLevel,
    codes: diagnostics.filter(item => !item.field || !FIELD_OF[item.field]).map(item => item.code),
    repairable: diagnostics.length > 0 && diagnostics.every(item => item.repairable),
  };
}
