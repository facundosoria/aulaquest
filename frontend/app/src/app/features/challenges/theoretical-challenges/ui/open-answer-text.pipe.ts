import { Pipe, PipeTransform } from '@angular/core';

import { openAnswerText } from '../data-access/open-answer-text';

/** The text of an open answer, never its raw JSON (see {@link openAnswerText}). */
@Pipe({ name: 'openAnswerText' })
export class OpenAnswerTextPipe implements PipeTransform {
  transform(raw: string | null | undefined): string | null {
    return openAnswerText(raw);
  }
}
