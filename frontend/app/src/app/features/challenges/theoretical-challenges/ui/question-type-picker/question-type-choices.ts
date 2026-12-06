import { I18nPort } from '../../../../../core/i18n';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import { QuestionTypeChoice } from './question-type-picker.component';

/**
 * The rows of the panel of types (HU122), the same wherever a question is written: the quiz
 * composer and the bank editor read the name and the description of each type from here.
 * @param i18n the translations, read again by the caller when the language changes
 * @param types the types the page offers
 * @returns one row per type, in the order given
 */
export function questionTypeChoicesOf(
  i18n: I18nPort,
  types: readonly TheoryItemType[],
): QuestionTypeChoice[] {
  return types.map(type => ({
    type,
    title: i18n.t(`myQuiz.types.${type}`),
    description: i18n.t(`myQuiz.composer.typeHints.${type}`),
  }));
}
