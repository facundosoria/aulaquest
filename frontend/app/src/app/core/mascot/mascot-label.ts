import { I18nPort } from '../i18n';
import type { MascotOption } from './mascot.models';

/** Name of a mascot: its translation when there is one, and the UI kit's name when there is not. */
export function mascotLabel(i18n: I18nPort, option: MascotOption): string {
  return i18n.has(option.labelKey) ? i18n.t(option.labelKey) : option.label;
}
