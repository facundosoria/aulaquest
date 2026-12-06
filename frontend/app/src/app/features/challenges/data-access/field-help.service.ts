import { Injectable, inject } from '@angular/core';

import { I18nParams, I18nPort } from '../../../core/i18n';
import { AuthoringParametersService } from './authoring-parameters.service';

/** Every field that explains itself: the basic ones and each advanced option. */
export type HelpField =
  | 'audience'
  | 'bulkRectify'
  | 'type'
  | 'retries'
  | 'approvalThreshold'
  | 'difficulty'
  | 'timeLimitMinutes'
  | 'onTimeLimit'
  | 'cooldownMinutes'
  | 'latePolicy'
  | 'latePenaltyPercent'
  | 'gradingMode'
  | 'maxScore'
  | 'thresholdInclusive'
  | 'scoreRounding'
  | 'countedAttempt'
  | 'retryPenaltyPercent'
  | 'qualityVariationEnabled'
  | 'aiAdjustmentEnabled'
  | 'itemsAllowed'
  | 'allowedItemEffects'
  | 'maxItemsPerAttempt'
  | 'llmAllowed'
  | 'resultsVisibility'
  | 'correctionRelease'
  | 'modality'
  | 'language'
  | 'frontend'
  | 'description'
  | 'challengeCard'
  | 'rulesCard';

/** Dictionary key of the label each field already shows, used to name its help button. */
const LABEL_KEYS: Record<HelpField, string> = {
  audience: 'challengeAudience.title',
  bulkRectify: 'rectifyAnswers.bulk.modalTitle',
  type: 'challengeForm.fields.type',
  retries: 'challengeForm.fields.retries',
  approvalThreshold: 'challengeHelp.names.approvalThreshold',
  difficulty: 'challengeForm.fields.difficulty',
  timeLimitMinutes: 'challengeSettings.window.timeLimitMinutes',
  onTimeLimit: 'challengeSettings.window.onTimeLimit',
  cooldownMinutes: 'challengeSettings.window.cooldownMinutes',
  latePolicy: 'challengeSettings.window.latePolicy',
  latePenaltyPercent: 'challengeSettings.window.latePenaltyPercent',
  gradingMode: 'challengeSettings.grading.gradingMode',
  maxScore: 'challengeSettings.grading.maxScore',
  thresholdInclusive: 'challengeSettings.grading.thresholdInclusive',
  scoreRounding: 'challengeSettings.grading.scoreRounding',
  countedAttempt: 'challengeSettings.grading.countedAttempt',
  retryPenaltyPercent: 'challengeSettings.grading.retryPenaltyPercent',
  qualityVariationEnabled: 'challengeSettings.rewards.qualityVariationEnabled',
  aiAdjustmentEnabled: 'challengeSettings.rewards.aiAdjustmentEnabled',
  itemsAllowed: 'challengeSettings.items.itemsAllowed',
  allowedItemEffects: 'challengeSettings.items.allowedItemEffects',
  maxItemsPerAttempt: 'challengeSettings.items.maxItemsPerAttempt',
  llmAllowed: 'challengeCreate.rules.aiLabel',
  resultsVisibility: 'challengeSettings.visibility.resultsVisibility',
  correctionRelease: 'challengeCreate.rules.correctionReleaseLabel',
  modality: 'challengeCreate.ui.definition.modality',
  language: 'contentPage.language',
  frontend: 'practicalFrontend.label',
  description: 'challengeCreate.richText.descriptionLabel',
  challengeCard: 'challengeCreate.ui.definition.title',
  rulesCard: 'challengeCreate.rules.title',
};

/**
 * Explanation of each authoring field: what it does, when to use it and what it risks, plus the
 * Backoffice value it depends on (PAR-xx) when the engine could provide it.
 *
 * Reading `text` inside a computed keeps it in sync with the language and with the parameters.
 */
@Injectable({ providedIn: 'root' })
export class FieldHelpService {
  private readonly i18n = inject(I18nPort);
  private readonly parameters = inject(AuthoringParametersService);

  /** Help text of a field, with the live Backoffice figure as a last line when it is known. */
  text(field: HelpField): string {
    this.i18n.lang();
    const base = this.i18n.t(`challengeHelp.${field}`);
    const live = this.liveLine(field);
    return live ? `${base}\n${live}` : base;
  }

  /**
   * The help text cut into steps, one per idea: a line break, or a sentence end followed by a
   * short capitalized label and a colon, starts a new step.
   */
  steps(field: HelpField): string[] {
    return this.text(field)
      .split(/\n|(?<=\.)\s+(?=\p{Lu}[\p{L} ]{0,12}:)/u)
      .filter(step => step.trim() !== '');
  }

  /** Name of the field, as its label shows it; the title of its help. */
  name(field: HelpField): string {
    this.i18n.lang();
    return this.i18n.t(LABEL_KEYS[field]);
  }

  /** Accessible name of the help button of a field. */
  label(field: HelpField): string {
    this.i18n.lang();
    return this.i18n.t('challengeHelp.ariaLabel', { field: this.i18n.t(LABEL_KEYS[field]) });
  }

  /**
   * The Backoffice figure behind the field, or an empty text when it is not available. A table the
   * engine leaves out shows "—" instead of breaking every help of the screen.
   */
  private liveLine(field: HelpField): string {
    const parameters = this.parameters.parameters();
    if (!parameters) {
      return '';
    }
    const t = (key: string, params: I18nParams): string =>
      this.i18n.t(`challengeHelp.live.${key}`, params);
    switch (field) {
      case 'retries':
        return t('retries', { max: parameters.maxRetries });
      case 'difficulty':
        return t('xp', {
          easy: parameters.xpByDifficulty?.['easy'] ?? '—',
          medium: parameters.xpByDifficulty?.['medium'] ?? '—',
          hard: parameters.xpByDifficulty?.['hard'] ?? '—',
        });
      case 'qualityVariationEnabled':
        return t('quality', { percent: parameters.qualityVariationPercent });
      case 'aiAdjustmentEnabled':
        return t('ai', { percent: parameters.aiAdjustmentPercent });
      default:
        return '';
    }
  }
}
