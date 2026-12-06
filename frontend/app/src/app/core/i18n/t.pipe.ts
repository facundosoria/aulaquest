import { Pipe, PipeTransform, inject } from '@angular/core';

import { I18nParams } from './i18n.models';
import { I18nPort } from './i18n.port';

/**
 * Translates a key in templates: `{{ 'navbar.home' | t }}`.
 *
 * Impure on purpose: the result depends on the active language, which is read
 * from a signal so OnPush/zoneless views refresh when the language changes.
 */
@Pipe({ name: 't', standalone: true, pure: false })
export class TPipe implements PipeTransform {
  private readonly i18n = inject(I18nPort);

  transform(key: string, params?: I18nParams): string {
    return this.i18n.t(key, params);
  }
}
