import { DefaultUrlSerializer, ParamMap } from '@angular/router';

import type { I18nPort } from '../../../core/i18n';
import type { PageCrumb } from '../../../core/layout/breadcrumb/breadcrumb.service';
import { returnDestinationLabelKey } from '../../../core/layout/navigation/return-destination.util';
import { stripOrganizationRoutePrefix } from '../../../core/organization/organization-route.util';
import { safeReturnUrl } from '../../../core/utils/safe-return-url';

/**
 * Course context carried through challenge authoring when the professor started
 * from a course section. Every field is optional and only present when the URL
 * carries a valid value; consumers can pass the result straight to
 * `queryParams` so the context survives the next screen of the flow.
 */
export interface ChallengeAuthoringContext {
  readonly origin?: 'course';
  readonly courseCohortId?: string;
  readonly sectionId?: string;
  readonly returnUrl?: string;
  /** Roadmap unit whose new challenge node waits for this challenge: created back on the course. */
  readonly nodeUnitId?: string;
  /** Reusable Motor challenge title, optionally inherited from the roadmap node name. */
  readonly title?: string;
  /**
   * Roadmap node already created and linked to this challenge, hidden until it is ready. The course
   * then only reports the challenge and opens the node; no node editor waits for it.
   */
  readonly nodeId?: string;
  /** Whether that node becomes visible to students once the challenge is published. */
  readonly publishVisible?: boolean;
  /**
   * Whether the roadmap node lets this challenge use the AI. Absent when the flow did not start from a
   * node: the course's own AI setting then decides.
   */
  readonly usesAi?: boolean;
  /** Programming language chosen when the challenge was created; absent means the default (Java). */
  readonly language?: string;
  /**
   * Initial instruction for the practical authoring copilot when the flow already knows what the
   * challenge is about, e.g. the guided recovery flow. It only prefills the panel; the professor
   * still starts the generation and reviews the proposal.
   */
  readonly copilotInstruction?: string;
  /**
   * The course page that opened the editor waits for it on a step of its own: `content` is the
   * «Contenido» step of the page that adds a challenge to a section. The way back names it. `grades`:
   * the course grades page opened the recalculation page, which goes straight back to it.
   */
  readonly returnTo?: 'content' | 'grades';
}

/** Canonical UUID form: eight-four-four-four-twelve hexadecimal digits. */
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Language code as the catalog writes it (`JAVA`, `JAVASCRIPT`): the backend decides whether it is served. */
const LANGUAGE_PATTERN = /^[A-Z][A-Z0-9_]{0,31}$/;

/** Plain identifier: roadmap ids are opaque, so only their character set is checked. */
const ID_PATTERN = /^[\w-]{1,64}$/;

/** Largest copilot instruction that travels in the URL; the panel trims what it receives. */
const COPILOT_INSTRUCTION_MAX = 1_000;

function readUuid(params: Pick<ParamMap, 'get'>, name: string): string | undefined {
  const value = params.get(name)?.trim() ?? '';
  return UUID_PATTERN.test(value) ? value : undefined;
}

/**
 * Reads the allowlisted challenge-authoring context out of a query-param map.
 * Angular already decoded each value once, so `returnUrl` goes straight to
 * `safeReturnUrl`: local paths keep their literal query and fragment, and
 * anything that could redirect off-origin is dropped. Invalid or absent fields
 * are omitted instead of guessed.
 */
export function readChallengeAuthoringContext(
  params: Pick<ParamMap, 'get'> | null,
): ChallengeAuthoringContext {
  if (!params) {
    return {};
  }
  const origin = params.get('origin')?.trim();
  const courseCohortId = readUuid(params, 'courseCohortId');
  const sectionId = readUuid(params, 'sectionId');
  const nodeUnitId = params.get('nodeUnitId')?.trim() ?? '';
  const nodeId = params.get('nodeId')?.trim() ?? '';
  const title = params.get('title')?.trim() ?? '';
  const language = params.get('language')?.trim().toUpperCase() ?? '';
  const usesAi = params.get('usesAi')?.trim();
  const publishVisible = params.get('publishVisible')?.trim();
  const copilotInstruction = params.get('copilotInstruction')?.trim() ?? '';
  const returnTo = params.get('returnTo')?.trim();
  let returnUrl = safeReturnUrl(params.get('returnUrl'));
  if (returnUrl) {
    try {
      // Validate router syntax without changing the original query or fragment.
      new DefaultUrlSerializer().parse(returnUrl);
    } catch {
      returnUrl = null;
    }
  }
  return {
    ...(origin === 'course' ? { origin: 'course' as const } : {}),
    ...(courseCohortId ? { courseCohortId } : {}),
    ...(sectionId ? { sectionId } : {}),
    ...(returnUrl ? { returnUrl } : {}),
    ...(ID_PATTERN.test(nodeUnitId) ? { nodeUnitId } : {}),
    ...(ID_PATTERN.test(nodeId) ? { nodeId } : {}),
    ...(title.length > 0 && title.length <= 100 ? { title } : {}),
    ...(usesAi === 'true' || usesAi === 'false' ? { usesAi: usesAi === 'true' } : {}),
    ...(publishVisible === 'true' || publishVisible === 'false'
      ? { publishVisible: publishVisible === 'true' }
      : {}),
    ...(LANGUAGE_PATTERN.test(language) ? { language } : {}),
    ...(copilotInstruction.length > 0 && copilotInstruction.length <= COPILOT_INSTRUCTION_MAX
      ? { copilotInstruction }
      : {}),
    // Only with a way back: the step it names is on the return page.
    ...((returnTo === 'content' || returnTo === 'grades') && returnUrl ? { returnTo } : {}),
  };
}

/**
 * The query params that bring a side page of the editor (recalculation, retest) back to the editor
 * with its way back intact. It leaves out what only seeds a new challenge (title, language,
 * copilot instruction), which must not reapply when the editor is reopened.
 */
export function authoringReturnQueryParams(
  params: Pick<ParamMap, 'get'> | null,
): Record<string, string | boolean> {
  const seeds = new Set(['title', 'language', 'copilotInstruction']);
  return Object.fromEntries(
    Object.entries(readChallengeAuthoringContext(params)).filter(([key]) => !seeds.has(key)),
  );
}

/**
 * Whether the authoring flow was opened from a roadmap node and goes back to it: the way back then
 * names the node, not the course. A flow that waits on the «Contenido» step names that step instead.
 */
export function returnsToNode(context: ChallengeAuthoringContext): boolean {
  return Boolean(context.nodeUnitId && context.returnUrl) && context.returnTo !== 'content';
}

/** History-state key under which a challenge created for a roadmap node travels back. */
export const CREATED_CHALLENGE_STATE_KEY = 'createdChallengeForNode';

/**
 * Challenge authored from a roadmap node editor, handed back to the course when the author leaves
 * the authoring flow; the course reads the rest of it from the Motor and creates the node.
 */
export interface CreatedChallengeForNode {
  readonly nodeUnitId: string;
  readonly challengeId: string;
  /** The node the course page already created for it; absent when a node editor waits instead. */
  readonly nodeId?: string;
  /** Whether that node becomes visible to students once the challenge is published. */
  readonly publishVisible?: boolean;
  /**
   * The content editor saved the challenge at least once in this tab, so the roadmap wizard may
   * continue even if the editor is left without saving again. A failed save, or an editor that
   * never saved, leaves it out.
   */
  readonly contentSaved?: boolean;
}

/**
 * History state that hands the challenge back to the node editor that asked for it, or undefined
 * when the authoring flow was not opened from one.
 * @param context the authoring context of the flow
 * @param challengeId the challenge handed back
 * @param contentSaved whether its content was saved at least once in this tab
 */
export function nodeHandBackState(
  context: ChallengeAuthoringContext,
  challengeId: string | undefined,
  contentSaved = false,
): Record<string, CreatedChallengeForNode> | undefined {
  if (!context.nodeUnitId || !context.returnUrl || !challengeId) return undefined;
  return {
    [CREATED_CHALLENGE_STATE_KEY]: {
      nodeUnitId: context.nodeUnitId,
      challengeId,
      ...(context.nodeId ? { nodeId: context.nodeId } : {}),
      ...(context.publishVisible === undefined ? {} : { publishVisible: context.publishVisible }),
      ...(contentSaved ? { contentSaved: true } : {}),
    },
  };
}

/**
 * Whether a history state hands back, with its content saved, the challenge a page waits for.
 * @param state the history state the page was opened with
 * @param challengeId the challenge the page waits for
 * @returns true only for that challenge, saved
 */
export function handsBackSavedContent(state: unknown, challengeId: string): boolean {
  if (typeof state !== 'object' || state === null) return false;
  const handBack = (state as Record<string, unknown>)[CREATED_CHALLENGE_STATE_KEY] as
    Partial<CreatedChallengeForNode> | undefined;
  return handBack?.contentSaved === true && handBack.challengeId === challengeId;
}

/**
 * Builds the cold-load parent breadcrumbs for a challenge authoring/view screen:
 * `Mis cursos › <Course>` (always linking to `/courses/:id/general`, preserving `#section-...`
 * when `returnUrl` itself is the course General page), plus an explicit destination crumb when
 * `returnUrl` points to a distinct screen (such as the challenge node wizard or the roadmap map).
 */
export function authoringParentCrumbs(
  courseId: string,
  courseLabel: string | null,
  returnUrl: string | undefined,
  i18n: Pick<I18nPort, 't'>,
): PageCrumb[] {
  const generalPath = `/courses/${encodeURIComponent(courseId)}/general`;
  const returnClean = returnUrl ? stripOrganizationRoutePrefix(returnUrl) : null;
  const returnsToGeneral =
    returnClean !== null && /^\/courses\/[^/]+\/general\/?$/.test(returnClean);
  const crumbs: PageCrumb[] = [{ label: i18n.t('navbar.items.courses'), path: '/courses' }];
  if (courseLabel) {
    crumbs.push({
      label: courseLabel,
      path: returnsToGeneral && returnUrl ? returnUrl : generalPath,
    });
  }
  if (returnUrl && returnClean && !returnsToGeneral) {
    const destinationKey = returnDestinationLabelKey(returnClean);
    if (destinationKey) {
      crumbs.push({ label: i18n.t(destinationKey), path: returnUrl });
    }
  }
  return crumbs;
}
