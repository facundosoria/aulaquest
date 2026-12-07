import type { HelpSources } from '../../../core/ui/help-hint/help-hint.models';
import type { THEORY_HELP_TOPICS, TypeWithHelp } from './help-topics';

/** The definitions were written and approved by the owner of the topic. */
const OWNER = 'defined by the module team (el equipo del módulo), 2026-10-22';

/** The helps of the draft review (HU120), approved by their owner. */
/** The helps of the quiz composer (help hint PR): the owner of the PR approved them. */
const COMPOSER_OWNER = 'defined by the module team, 2026-11-01';

const DRAFT_OWNER = 'defined by the module team (el equipo del módulo), 2026-10-24';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic and each entry for at
 * least one source: a help without evidence does not compile.
 */
export const THEORY_HELP_SOURCES: Readonly<Record<keyof typeof THEORY_HELP_TOPICS, HelpSources>> = {
  // HU56 keeps the queue anonymous; HU121 makes the feedback the only text the student reads.
  correctionQueue: [
    'tpi-theoristcal-challenge@develop:src/main/java/ar/edu/utn/frc/tup/p4/dtos/corrections/PendingCorrectionResponse.java',
    'tpi-theoristcal-challenge@develop:docs/app_doc/hu121-devolucion-del-docente.md',
    'defined by the module team (el equipo del módulo), 2026-10-25',
  ],
  // The text was the subtitle of the integrity list; HU115 shows the student name only there.
  integrityQueue: ['defined by the module team (el equipo del módulo), 2026-10-28'],
  // Twenty is the most categories one question can be in (HU110); past it the backend answers 422.
  categories: [
    '2026-PIV-TPI-FE@c76330797:src/app/features/challenges/theoretical-challenges/data-access/item-category.models.ts (L4-L5)',
    OWNER,
  ],
  // The approval rules and the frozen version come from what the review screen already said.
  draftVersion: [
    'tpi-llm:docs/contracts/equipos/tema-04-desafios-teoricos.md (§5, E8 and E9)',
    '2026-PIV-TPI-FE@ddd1bd956:src/app/features/challenges/theoretical-challenges/data-access/draft-review.rules.ts (canApproveDraft)',
    '2026-PIV-TPI-FE@ddd1bd956:src/assets/i18n/es.json (theoretical.draftReview.approvalHint, approvedHint)',
    DRAFT_OWNER,
  ],
  // An imported question is not duplicated: the bank answers 200 for an origin it already has (HU84).
  quizComposer: [
    '2026-PIV-TPI-FE@c76330797:src/app/features/challenges/theoretical-challenges/pages/compose-quiz-page/compose-quiz-page.component.ts',
    COMPOSER_OWNER,
  ],
  quizBankPicker: [
    '2026-PIV-TPI-FE@c76330797:src/app/features/challenges/theoretical-challenges/ui/quiz-composer/quiz-bank-panel.component.html',
    COMPOSER_OWNER,
  ],
  quizNavigationMode: [
    '2026-PIV-TPI-FE@c76330797:src/assets/i18n/es.json (myQuiz.mode.navigationFreeHint, navigationForwardHint)',
    COMPOSER_OWNER,
  ],
  quizRandomOrder: [
    '2026-PIV-TPI-FE@c76330797:src/assets/i18n/es.json (myQuiz.mode.randomOrderOnHint, randomOrderOffHint)',
    COMPOSER_OWNER,
  ],
  draftImport: [
    '2026-PIV-TPI-FE@ddd1bd956:src/app/features/challenges/theoretical-challenges/data-access/question-import.ts',
    '2026-PIV-TPI-FE@ddd1bd956:src/assets/i18n/es.json (theoretical.draftReview.importHint)',
    DRAFT_OWNER,
  ],
};

/** Where the text of each question type comes from: what its editor already tells the professor. */
const FORM = '2026-PIV-TPI-FE@c76330797:src/assets/i18n/es.json';
const EDITOR =
  '2026-PIV-TPI-FE@c76330797:src/app/features/challenges/theoretical-challenges/ui/theory-item-form';

/** Evidence behind the help of each question type. */
export const THEORY_TYPE_HELP_SOURCES: Readonly<Record<TypeWithHelp, HelpSources>> = {
  MULTIPLE_CHOICE: [`${EDITOR}/theory-choice-editor.component.html`, OWNER],
  TRUE_FALSE: [`${EDITOR}/theory-item-form.component.html (TRUE_FALSE)`, OWNER],
  MATCHING: [`${EDITOR}/theory-matching-editor.component.html`, OWNER],
  ORDERING: [`${FORM} (theoryForm.orderingHelp)`, OWNER],
  SHORT_ANSWER: [`${FORM} (theoryForm.acceptedAny)`, OWNER],
  NUMERIC: [`${FORM} (theoryForm.numericHelp)`, OWNER],
  MISSING_WORD: [`${FORM} (theoryForm.mwHelp)`, OWNER],
  OPEN_ANSWER: [`${FORM} (theoryForm.openHelp)`, OWNER],
  CLOZE: [`${FORM} (theoryForm.clozeHelp)`, OWNER],
  CALCULATED: [`${FORM} (theoryForm.variablesHelp)`, OWNER],
  CALCULATED_MULTIPLE_CHOICE: [`${FORM} (theoryForm.distractorsHelp)`, OWNER],
};
