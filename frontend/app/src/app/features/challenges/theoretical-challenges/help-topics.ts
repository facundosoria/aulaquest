import type { HelpTopic } from '../../../core/ui/help-hint/help-hint.models';
import type { TheoryItemType } from './data-access/theory-bank.models';

/** The question types with a help: «Calculada simple» has none until its text is approved. */
export const TYPES_WITH_HELP = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'MATCHING',
  'ORDERING',
  'SHORT_ANSWER',
  'NUMERIC',
  'MISSING_WORD',
  'OPEN_ANSWER',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_MULTIPLE_CHOICE',
] as const satisfies readonly TheoryItemType[];

/** A question type with a help. */
export type TypeWithHelp = (typeof TYPES_WITH_HELP)[number];

/** The help of a question type: its name, as the type select shows it, and what it is. */
const typeTopic = (type: TypeWithHelp): HelpTopic => ({
  id: `type-${type}`,
  titleKey: `theoryBank.type.${type}`,
  stepKeys: [`theoryBankUi.help.types.${type}.step1`],
});

/** The help of each question type, beside the type select of the editor. */
export const THEORY_TYPE_HELP_TOPICS = Object.fromEntries(
  TYPES_WITH_HELP.map(type => [type, typeTopic(type)]),
) as Readonly<Record<TypeWithHelp, HelpTopic>>;

/**
 * Help of each concept of the theoretical challenges screens. The texts live in the
 * `theoryBankUi.help.*` dictionaries. The evidence behind each text is in `help-sources.ts`, which
 * only the spec reads, so it does not travel in the bundle.
 */
export const THEORY_HELP_TOPICS: Readonly<
  Record<
    | 'categories'
    | 'draftVersion'
    | 'draftImport'
    | 'correctionQueue'
    | 'integrityQueue'
    | 'quizComposer'
    | 'quizBankPicker'
    | 'quizNavigationMode'
    | 'quizRandomOrder',
    HelpTopic
  >
> = {
  correctionQueue: {
    id: 'correctionQueue',
    titleKey: 'manualCorrection.help.title',
    stepKeys: ['manualCorrection.help.step1', 'manualCorrection.help.step2'],
    staffKey: 'manualCorrection.help.staff',
  },
  integrityQueue: {
    id: 'integrityQueue',
    titleKey: 'integrity.help.title',
    stepKeys: ['integrity.help.step1'],
  },
  categories: {
    id: 'categories',
    titleKey: 'theoryBankUi.help.categories.title',
    stepKeys: [
      'theoryBankUi.help.categories.step1',
      'theoryBankUi.help.categories.step2',
      'theoryBankUi.help.categories.step3',
    ],
    staffKey: 'theoryBankUi.help.categories.staff',
  },
  draftVersion: {
    id: 'draftVersion',
    titleKey: 'theoryBankUi.help.draftVersion.title',
    stepKeys: [
      'theoryBankUi.help.draftVersion.step1',
      'theoryBankUi.help.draftVersion.step2',
      'theoryBankUi.help.draftVersion.step3',
    ],
    staffKey: 'theoryBankUi.help.draftVersion.staff',
  },
  quizComposer: {
    id: 'quizComposer',
    titleKey: 'myQuiz.help.quizComposer.title',
    stepKeys: [
      'myQuiz.help.quizComposer.step1',
      'myQuiz.help.quizComposer.step2',
      'myQuiz.help.quizComposer.step3',
    ],
    staffKey: 'myQuiz.help.quizComposer.staff',
  },
  quizBankPicker: {
    id: 'quizBankPicker',
    titleKey: 'myQuiz.help.quizBankPicker.title',
    stepKeys: [
      'myQuiz.help.quizBankPicker.step1',
      'myQuiz.help.quizBankPicker.step2',
      'myQuiz.help.quizBankPicker.step3',
    ],
    staffKey: 'myQuiz.help.quizBankPicker.staff',
  },
  quizNavigationMode: {
    id: 'quizNavigationMode',
    titleKey: 'myQuiz.help.quizNavigationMode.title',
    stepKeys: [
      'myQuiz.help.quizNavigationMode.step1',
      'myQuiz.help.quizNavigationMode.step2',
      'myQuiz.help.quizNavigationMode.step3',
    ],
    staffKey: 'myQuiz.help.quizNavigationMode.staff',
  },
  quizRandomOrder: {
    id: 'quizRandomOrder',
    titleKey: 'myQuiz.help.quizRandomOrder.title',
    stepKeys: [
      'myQuiz.help.quizRandomOrder.step1',
      'myQuiz.help.quizRandomOrder.step2',
      'myQuiz.help.quizRandomOrder.step3',
    ],
    staffKey: 'myQuiz.help.quizRandomOrder.staff',
  },
  draftImport: {
    id: 'draftImport',
    titleKey: 'theoryBankUi.help.draftImport.title',
    stepKeys: ['theoryBankUi.help.draftImport.step1', 'theoryBankUi.help.draftImport.step2'],
  },
};
