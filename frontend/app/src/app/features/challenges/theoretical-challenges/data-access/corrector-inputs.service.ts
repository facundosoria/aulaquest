import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';

import { KeyTerm, KeyTermsResponse, UpdateKeyTermsRequest } from './corrector-inputs.models';
import { CORRECTIONS_PATH } from './manual-correction.service';

/**
 * Builds the endpoint of the key terms of the question of one correction (llm 4.109.0).
 * @param correctionId the correction the professor is grading
 * @returns `/theoretical-challenge/corrections/{id}/key-terms`
 */
export const keyTermsPath = (correctionId: string): string =>
  `${CORRECTIONS_PATH}/${encodeURIComponent(correctionId)}/key-terms`;

/**
 * What the professor leaves for the no-AI corrector of Servicio de LLM / Inteligencia Artificial: the key terms of an open question
 * (for every answer of that question). Every read and write is quiet: the screen tells a failure
 * next to the editor.
 */
@Injectable({ providedIn: 'root' })
export class CorrectorInputsService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reads the key terms of the question of a correction, while the editor is open.
   * Call it in an injection context.
   * @param correctionId the correction, or undefined to read nothing
   * @returns the resource with the saved terms
   */
  keyTermsResource(
    correctionId: () => string | undefined,
  ): HttpResourceRef<KeyTermsResponse | undefined> {
    return this.httpService.resource<KeyTermsResponse>(() => {
      const id = correctionId();
      return id ? { url: keyTermsPath(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * Replaces the key terms of the question for all its answers; the waiting ones ask for their
   * suggestion again.
   * @param correctionId the correction the professor changed them from
   * @param keyTerms the terms; empty goes back to the ones Servicio de LLM / Inteligencia Artificial picks
   * @returns the saved terms and how many answers ask again
   */
  saveKeyTerms(correctionId: string, keyTerms: readonly KeyTerm[]): Observable<KeyTermsResponse> {
    return this.httpService.put<KeyTermsResponse, UpdateKeyTermsRequest>(
      keyTermsPath(correctionId),
      { keyTerms: keyTerms.map(term => ({ term: term.term, synonyms: [...term.synonyms] })) },
      { context: skipErrorToast() },
    );
  }
}
