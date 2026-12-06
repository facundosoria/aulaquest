import { Pipe, PipeTransform, inject } from '@angular/core';

import { I18nParams } from './i18n.models';
import { I18nPort } from './i18n.port';

/**
 * Translates a key built from a value the backend sends (`'state.' + value | tOr: 'state.unknown'`).
 * A value the dictionary does not know reads as the fallback sentence, never as the raw value or the
 * key: the screen does not show identifiers.
 */
@Pipe({ name: 'tOr', standalone: true, pure: false })
export class TOrPipe implements PipeTransform {
  private readonly i18n = inject(I18nPort);

  transform(key: string, fallbackKey: string, params?: I18nParams): string {
    return this.i18n.has(key) ? this.i18n.t(key, params) : this.i18n.t(fallbackKey, params);
  }
}
