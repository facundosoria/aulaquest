import { Pipe, PipeTransform, inject } from '@angular/core';

import { I18nPort } from '../i18n';

const ROLES: readonly string[] = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];

/**
 * Renders a role id (e.g. `PROFESSOR`) as its display label in the active language.
 * Unknown values are returned unchanged.
 *
 * Impure on purpose, like `TPipe`: the label depends on the language, which is read from
 * a signal so OnPush/zoneless views refresh when it changes.
 */
@Pipe({ name: 'roleLabel', standalone: true, pure: false })
export class RoleLabelPipe implements PipeTransform {
  private readonly i18n = inject(I18nPort);

  transform(role: string | null | undefined): string {
    this.i18n.lang();
    if (!role) return '';
    return ROLES.includes(role) ? this.i18n.t(`navbar.roles.${role}`) : role;
  }
}
