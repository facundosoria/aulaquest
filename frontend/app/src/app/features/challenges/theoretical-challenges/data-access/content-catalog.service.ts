import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { inlineErrors } from '../../data-access/challenge-error-message';
import { HttpGenericService } from '../../../../core/http';

import {
  ComposeContentRequest,
  DrawRule,
  ComposeQuestionRequest,
  ComposedContent,
  ChallengeHistoryEntry,
  ContentPointsImpact,
  DeactivationCheck,
  RecalculationConflict,
  EditContentRequest,
  EditableContent,
  LevelKind,
  NavigationMode,
  PresentationMode,
} from './content-catalog.models';

/**
 * API path of the "Mis cuestionarios" resource, shared by the listing and the
 * composition endpoints.
 */
export const CONTENTS_PATH = '/theoretical-challenge/contents';

/**
 * Builds the endpoint of the quiz a challenge currently has, read to edit it.
 * @param challengeId the engine challenge
 * @returns the by-challenge endpoint
 */
export const contentByChallengeEndpoint = (challengeId: string): string =>
  `${CONTENTS_PATH}/by-challenge/${challengeId}`;

/**
 * Access to "Mis cuestionarios": the professor's own composed contents.
 *
 * Composing a content is an imperative mutation, so it stays an Observable.
 */
@Injectable({ providedIn: 'root' })
export class ContentCatalogService {
  private readonly httpService = inject(HttpGenericService);
  /**
   * Composes a new content from the professor's own bank (HU60 CA2/CA3).
   * @param challengeId the engine challenge this content belongs to (HU64)
   * @param items the questions, already in their final order and with their points on 100
   * @param presentationMode how the student sees it (HU74)
   * @param navigation whether the student can go back to answered questions (HU74)
   * @param levelKind the shape of the arcade level (HU74)
   * @param shuffleQuestions whether each attempt draws its own question order (HU100)
   * @param courseCohortId HU51: the course cohort of the authoring context, if any
   * @param drawRules question pool: the rules of a quiz where each student gets some of its questions
   * @returns the created content
   */
  compose(
    challengeId: string,
    items: readonly ComposeQuestionRequest[],
    presentationMode: PresentationMode = 'CLASSIC',
    navigation: NavigationMode = 'FREE',
    levelKind: LevelKind = 'WALKWAY',
    shuffleQuestions = false,
    courseCohortId?: string,
    drawRules?: readonly DrawRule[],
  ): Observable<ComposedContent> {
    const request: ComposeContentRequest = {
      challengeId,
      items: [...items],
      presentationMode,
      navigation,
      levelKind,
      shuffleQuestions,
      // HU51: the course the challenge is published in; the backend validates it with Cursos.
      ...(courseCohortId ? { courseCohortId } : {}),
      // Question pool: absent keeps every question fixed, as before.
      ...(drawRules?.length ? { drawRules: [...drawRules] } : {}),
    };
    // The composer shows every composition failure on the page (HU51 adds the course ones).
    return this.httpService.post<ComposedContent, ComposeContentRequest>(CONTENTS_PATH, request, {
      context: inlineErrors(),
    });
  }

  /**
   * Reads the quiz a challenge has, as it was saved, to open it in the composer.
   * It answers how many attempts the quiz has, and 404 when the challenge has no quiz yet. The
   * composer shows both on the page, so no global notice.
   * @param challengeId the engine challenge
   * @returns the quiz with its questions and its open and submitted attempts
   */
  loadForEdit(challengeId: string): Observable<EditableContent> {
    return this.httpService.get<EditableContent>(contentByChallengeEndpoint(challengeId), {
      context: inlineErrors(),
    });
  }

  /**
   * Saves a new version of the quiz of a challenge (it recomposes: the new content has another id). The
   * attempts opened afterwards get it; the open and submitted ones keep their version, so the old
   * content is only retired when it had none. The edits of its saved questions travel here too, so the
   * backend applies them with the new version or not at all.
   * @param contentId the content being edited, the one `loadForEdit` returned
   * @param request the whole quiz, with the same rules as composing it, and the saved questions that changed
   * @returns the new content
   */
  update(contentId: string, request: EditContentRequest): Observable<ComposedContent> {
    return this.httpService.put<ComposedContent, EditContentRequest>(
      `${CONTENTS_PATH}/${contentId}`,
      request,
      { context: inlineErrors() },
    );
  }

  historyResource(
    challengeId: () => string | undefined,
  ): HttpResourceRef<ChallengeHistoryEntry[] | undefined> {
    return this.httpService.resource<ChallengeHistoryEntry[]>(() => {
      const id = challengeId();
      return id
        ? { url: `${contentByChallengeEndpoint(id)}/history`, context: inlineErrors() }
        : undefined;
    });
  }

  /**
   * Restores a version of the quiz.
   * @param historyId the history entry being restored; CREATE and EDIT_POINTS entries share a content,
   * so the back restores the points of this entry's own snapshot
   */
  restore(challengeId: string, contentId: string, historyId: number): Observable<ComposedContent> {
    return this.httpService.post<ComposedContent>(
      `${contentByChallengeEndpoint(challengeId)}/restore`,
      { contentId, history_id: historyId },
      { context: inlineErrors() },
    );
  }

  pointsImpact(
    contentId: string,
    items: readonly ComposeQuestionRequest[],
  ): Observable<ContentPointsImpact> {
    return this.httpService.post<ContentPointsImpact>(
      `${CONTENTS_PATH}/${contentId}/points/impact`,
      { items: items.map(({ itemVersionId, points }) => ({ itemVersionId, points })) },
      { context: inlineErrors() },
    );
  }

  updatePoints(
    contentId: string,
    items: readonly ComposeQuestionRequest[],
  ): Observable<ComposedContent> {
    return this.httpService.put<ComposedContent>(
      `${CONTENTS_PATH}/${contentId}/points`,
      { items: items.map(({ itemVersionId, points }) => ({ itemVersionId, points })) },
      { context: inlineErrors() },
    );
  }

  deactivationCheck(challengeId: string): Observable<DeactivationCheck> {
    return this.httpService.get<DeactivationCheck>(
      `${contentByChallengeEndpoint(challengeId)}/deactivation-check`,
      { context: inlineErrors() },
    );
  }

  conflictsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<RecalculationConflict[] | undefined> {
    return this.httpService.resource<RecalculationConflict[]>(() => {
      const id = cohortId();
      return id
        ? {
            url: '/theoretical-challenge/corrections/recalculation-conflicts',
            params: { cohortId: id },
            context: inlineErrors(),
          }
        : undefined;
    });
  }
}
