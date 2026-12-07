import { computed, effect, inject, signal, untracked } from '@angular/core';

import type { GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { isInlineType } from '../practical-challenges/data-access/inline-attempt.models';
import { LanguageCatalogService } from '../practical-challenges/data-access/language-catalog.service';
import {
  ChallengeType as PracticalChallengeType,
  CREATABLE_WORKSPACE_TYPES,
  FORM_PRACTICAL_TYPES,
  ProgrammingLanguage,
  fixedLanguageOf,
} from '../practical-challenges/data-access/practical-challenges.models';
import {
  type ChallengeComposition,
  publishedChallengeTypes,
  toChallengeComposition,
} from '../practical-challenges/data-access/technology-selection.models';
import { TechnologySelectionStore } from '../practical-challenges/data-access/technology-selection.store';
import { VPCR_ENABLED } from '../practical-challenges/data-access/vpcr.flag';
import {
  CHALLENGE_SETTINGS_DEFAULTS,
  type ChallengeSettings,
  DEFAULT_TUTOR_MODE,
  allowsSingleAttempt,
  resolveChallengeSettings,
  withoutRetiredAiCeiling,
  withoutRetryOptions,
} from '../types/challenge-settings';
import type {
  ChallengeDifficulty,
  ChallengeType,
  CreateChallengeRequest,
} from '../types/challenge-response';
import { DESCRIPTION_HTML_MAX_LENGTH } from '../utils/challenge-html.util';
import { baseXpFor, settingsContext, xpRangeFor } from '../utils/challenge-authoring.util';
import { AuthoringParametersService } from './authoring-parameters.service';
import type { ChallengeFormField, RefusedValues } from './challenge-refusal';

/**
 * Settings a new challenge starts with: one hour per attempt. Rewards are not authorable: the engine
 * resolves the XP from the difficulty (PAR-01) and the coins from the platform amount (PAR-03), so
 * both stay null.
 */
export const CREATE_SETTINGS: ChallengeSettings = {
  ...CHALLENGE_SETTINGS_DEFAULTS,
  timeLimitMinutes: 60,
  coins: null,
  llmAllowed: false,
};

/** Workspace modalities (a repository the student works in): the ones that can use the AI evaluator. */
export const isWorkspaceType = (value: string): boolean =>
  (CREATABLE_WORKSPACE_TYPES as readonly string[]).includes(value);

const CLOSING_TAG_PATTERN = /<\/[a-z][a-z0-9-]*\s*>/i;
const SELF_CLOSING_TAG_PATTERN = /<[a-z][a-z0-9-]*(?:\s[^>]*)?\/>/i;
const TAG_WITH_EQ_ATTR_PATTERN =
  /<[a-z][a-z0-9-]*(?:\s+[a-z_:][a-z0-9_.:-]*)*\s+[a-z_:][a-z0-9_.:-]*\s*=\s*(?:"[^"]*"|'[^']*'|[^\s"'=<>`]+)[^>]*>/i;
const KNOWN_TAG_OPENING_PATTERN = /<([a-z][a-z0-9-]*)(\s+[^>]*)?\s*>/gi;
const BOOLEAN_ATTR_LIST_PATTERN = /^\s+[a-z_:][a-z0-9_.:-]*(?:\s+[a-z_:][a-z0-9_.:-]*)*$/i;
const IDENTIFIER_CHAR_PATTERN = /[A-Za-z0-9_$]/;

const KNOWN_HTML_TAGS: ReadonlySet<string> = new Set([
  'a',
  'abbr',
  'address',
  'area',
  'article',
  'aside',
  'audio',
  'b',
  'base',
  'bdi',
  'bdo',
  'blockquote',
  'body',
  'br',
  'button',
  'canvas',
  'caption',
  'cite',
  'code',
  'col',
  'colgroup',
  'data',
  'datalist',
  'dd',
  'del',
  'details',
  'dfn',
  'dialog',
  'div',
  'dl',
  'dt',
  'em',
  'embed',
  'fieldset',
  'figcaption',
  'figure',
  'footer',
  'form',
  'h1',
  'h2',
  'h3',
  'h4',
  'h5',
  'h6',
  'head',
  'header',
  'hgroup',
  'hr',
  'html',
  'i',
  'iframe',
  'img',
  'input',
  'ins',
  'kbd',
  'label',
  'legend',
  'li',
  'link',
  'main',
  'map',
  'mark',
  'marquee',
  'math',
  'menu',
  'meta',
  'meter',
  'nav',
  'noscript',
  'object',
  'ol',
  'optgroup',
  'option',
  'output',
  'p',
  'param',
  'picture',
  'pre',
  'progress',
  'q',
  'rp',
  'rt',
  'ruby',
  's',
  'samp',
  'script',
  'search',
  'section',
  'select',
  'slot',
  'small',
  'source',
  'span',
  'strong',
  'style',
  'sub',
  'summary',
  'sup',
  'svg',
  'table',
  'tbody',
  'td',
  'template',
  'textarea',
  'tfoot',
  'th',
  'thead',
  'time',
  'title',
  'tr',
  'track',
  'u',
  'ul',
  'var',
  'video',
  'wbr',
]);

/**
 * Whether a string contains HTML/XML markup (closing tags like `</b>`, self-closing tags like
 * `<br/>`, tags with explicit `=` attributes like `<img src=x>`, `Hola<img src=x>` or
 * `<custom-tag attr=1>`, or known HTML opening tags such as `<br>`, `<div>`, `<script async>` or
 * `<input disabled>` not immediately preceded by an identifier character).
 * Generic type syntax such as `List<T>`, `Optional<String>`, `Map<K, V>`, `Set<S>`,
 * `Ordenar con <T extends Comparable<T>>`, and mathematical comparisons like
 * `Complejidad O(n) < O(n²)` or `Si a <b y c> d` are allowed.
 */
export const hasHtmlTags = (value: string): boolean => {
  if (
    CLOSING_TAG_PATTERN.test(value) ||
    SELF_CLOSING_TAG_PATTERN.test(value) ||
    TAG_WITH_EQ_ATTR_PATTERN.test(value)
  ) {
    return true;
  }

  for (const match of value.matchAll(KNOWN_TAG_OPENING_PATTERN)) {
    const tagName = match[1]?.toLowerCase() ?? '';
    const attrs = match[2] ?? '';
    const prevChar = match.index > 0 ? value[match.index - 1] : '';
    if (IDENTIFIER_CHAR_PATTERN.test(prevChar) || !KNOWN_HTML_TAGS.has(tagName)) {
      continue;
    }
    if (!attrs) return true;
    // Known HTML tags with boolean attributes (e.g. `<script async>`, `<input disabled>`).
    // Single-letter tags with loose prose tokens (e.g. `Si a <b y c> d`) are kept allowed unless
    // they carry `=` attributes (handled above) or closing/self-closing syntax.
    if (tagName.length > 1 && BOOLEAN_ATTR_LIST_PATTERN.test(attrs)) {
      return true;
    }
  }

  return false;
};

const DIFFICULTIES: readonly ChallengeDifficulty[] = ['BASIC', 'MEDIUM', 'ADVANCED'];

/** Language and frontend of a form where nothing has been picked yet. */
const DEFAULT_LANGUAGE: string = ProgrammingLanguage.Java;
const DEFAULT_FRONTEND_KIND = 'none';

/**
 * What the IDE tutorial cannot use, at its neutral value: no AI (tutor, adjustment), no store items, no time
 * limit or cooldown, no experience or coins. The tutorial gives no rewards and never waits for a grade, so a
 * rule left on would only cost the author or the student something for nothing, or cut the tutorial short.
 */
function tutorialSettings(chosen: ChallengeSettings): ChallengeSettings {
  return {
    ...chosen,
    llmAllowed: false,
    tutorMode: null,
    aiAdjustmentEnabled: false,
    qualityVariationEnabled: false,
    itemsAllowed: false,
    allowedItemEffects: [],
    maxItemsPerAttempt: null,
    timeLimitMinutes: null,
    onTimeLimit: null,
    cooldownMinutes: 0,
    coins: null,
    xp: null,
  };
}

/**
 * The definition and rules of a challenge as the authoring screens ask for them: the values, the
 * engine's validation and the request they become. Shared by the challenge creation page and the
 * course page that adds a challenge to a section, so both validate and send the same thing.
 * Call it in an injection context (a field initializer of a component) whose providers include a
 * `TechnologySelectionStore`: the practical language and frontend follow what it resolves.
 */
export function createChallengeDraftForm() {
  const i18n = inject(I18nPort);
  const authoringParameters = inject(AuthoringParametersService);
  const languageCatalog = inject(LanguageCatalogService);
  /** The technologies picked and the backend's answer; the language and frontend follow it. */
  const selection = inject(TechnologySelectionStore);
  /** VPCR stays off the modality select while its screens are visually validated. */
  const vpcrEnabled = inject(VPCR_ENABLED);

  const title = signal('');
  const description = signal('');
  const type = signal<ChallengeType>('PRACTICAL');
  const difficulty = signal<ChallengeDifficulty>('MEDIUM');
  const retries = signal('2');
  const approvalThreshold = signal('60');
  /** Configurable behavior of the new challenge (el equipo del módulo-HU37). */
  const settings = signal<ChallengeSettings>({ ...CREATE_SETTINGS });
  const practicalType = signal<string>(PracticalChallengeType.AlgorithmsWithAutomaticTests);
  const programmingLanguage = signal<string>(DEFAULT_LANGUAGE);
  const frontendKind = signal<string>(DEFAULT_FRONTEND_KIND);
  const aiEvaluator = signal(false);
  /** The author asked for the IDE tutorial; only counts for a practical workspace challenge (`ideTutorial`). */
  const ideTutorialChosen = signal(false);
  const hasSubmitted = signal(false);
  /** Values the engine refused on the last submit; each field shows it until it changes. */
  const refused = signal<RefusedValues>({});
  /** Modality the resolved technologies offer instead of the current one, until the author confirms. */
  const pendingType = signal<string | null>(null);

  const languageOptions = computed<GenericSelectOption[]>(() =>
    languageCatalog.languages().map(language => ({ value: language.code, label: language.name })),
  );
  /**
   * The one language the ticked technologies stand for, or null when they name none or several. It is read
   * from what is ticked now, so the modalities offered never depend on which answer arrived last.
   */
  const pickedLanguage = computed<string | null>(() => {
    const options = selection.options();
    const languages = new Set(
      selection.selection().flatMap(id => {
        const language = options.find(option => option.id === id)?.language;
        return language ? [language] : [];
      }),
    );
    return languages.size === 1 ? ([...languages][0] ?? null) : null;
  });
  /**
   * The language the modalities are narrowed by: the one the ticked technologies stand for, or else the one the
   * resolver answered for exactly this pick. Never the last answer received for an earlier pick.
   */
  const modalityLanguage = computed<string | null>(
    () =>
      pickedLanguage() ?? (selection.resolved() ? (selection.result()?.language ?? null) : null),
  );
  /**
   * Types the form has a flow for that the technology catalog publishes for the language of the pick
   * (`challenge_types`); which language accepts which type is never decided here. SQL has no
   * project to build: besides the query it only offers the inline modalities (bug hunting and code
   * completion), where SQL is the language of the one file the student reads.
   */
  const creatableTypes = computed<readonly PracticalChallengeType[]>(() => {
    const language = modalityLanguage();
    // With no language to narrow by (nothing ticked, or an unresolved mixed pick) every modality the
    // catalog publishes is offered: the list never stays narrowed by a pick that is no longer there.
    const published = language
      ? publishedChallengeTypes(selection.options(), language)
      : new Set(
          selection
            .options()
            .flatMap(option => option.combinations.map(pair => pair.challengeType)),
        );
    const publishedForForm = FORM_PRACTICAL_TYPES.filter(value => published.has(value));
    return language === String(ProgrammingLanguage.Sql)
      ? publishedForForm.filter(
          value => value === PracticalChallengeType.SqlQuery || isInlineType(value),
        )
      : publishedForForm;
  });
  /** Whether the catalog publishes the type for the resolved language and the form has its flow. */
  const isCreatableType = (value: string): value is PracticalChallengeType =>
    (creatableTypes() as readonly string[]).includes(value);
  /**
   * The modalities the select offers: every one the form has a flow for, at all times and in the form's own order.
   * The modality is chosen first and the technologies follow from it, so the list never narrows with what is
   * ticked. A modality that the ticked technologies do not take says so in words (this only happens when the
   * modality was set by something other than the select, such as a saved challenge).
   */
  const practicalTypeOptions = computed<GenericSelectOption[]>(() => {
    i18n.lang();
    const taken: readonly string[] = creatableTypes();
    const hasPick = selection.selection().length > 0;
    return FORM_PRACTICAL_TYPES.filter(
      value => vpcrEnabled || value !== PracticalChallengeType.VirtualPeerCodeReview,
    ).map(value => {
      const label = i18n.t('contentPage.type.' + value);
      return {
        value,
        label:
          !hasPick || taken.includes(value)
            ? label
            : i18n.t('technologySelector.modalityUnavailable', { type: label }),
      };
    });
  });
  /**
   * The author picks a modality in the select: it becomes the modality and the ticked technologies are cleared,
   * because the technologies on offer depend on it. Choosing the modality already chosen changes nothing. Loading a
   * saved challenge or a route sets the modality directly and keeps its technologies, so it does not come here.
   *
   * @param value the modality the author chose
   */
  const chooseModality = (value: string): void => {
    if (value === practicalType()) return;
    practicalType.set(value);
    selection.replace([]);
    pendingType.set(null);
  };
  /** Name of a modality, as the selector shows it. */
  const typeLabel = (value: string): string => i18n.t('contentPage.type.' + value);
  /** What the chosen type asks of the professor beyond the general flow; empty when nothing. */
  const practicalTypeHint = computed(() => {
    i18n.lang();
    const chosen = practicalType();
    if (chosen === String(PracticalChallengeType.BugFixing)) {
      return i18n.t('challengeForm.practical.bugFixingHint');
    }
    if (chosen === String(PracticalChallengeType.Refactoring)) {
      return i18n.t('challengeForm.practical.refactoringHint');
    }
    return chosen === String(PracticalChallengeType.SqlQuery)
      ? i18n.t('challengeForm.practical.sqlHint')
      : '';
  });
  /** Whether the resolved technologies and the modality are a pair the service can prepare. */
  const practicalChoiceValid = computed(
    () =>
      selection.resolved() &&
      languageCatalog.languages().some(language => language.code === programmingLanguage()) &&
      isCreatableType(practicalType()),
  );
  /** The composition the backend resolved, sent back at creation; undefined while unresolved. */
  const composition = computed<ChallengeComposition | undefined>(() => {
    const answer = selection.result();
    if (!selection.resolved() || !answer) return undefined;
    return toChallengeComposition(answer, selection.chosenStackId());
  });

  /** Catalog technologies an imported language and frontend kind name; the resolver judges them. */
  const technologiesFor = (language: string, kind: string | null | undefined): string[] => {
    const options = selection.options();
    const base = options.find(option => option.language === language);
    const frontend =
      kind && kind !== 'none' ? options.find(option => option.id === kind) : undefined;
    return [base, frontend].flatMap(option => (option ? [option.id] : []));
  };

  /** Applies the modality the resolved technologies offer, after the author agreed to it. */
  const confirmTypeReplacement = (): void => {
    const next = pendingType();
    if (!next) return;
    practicalType.set(next);
    pendingType.set(null);
  };

  /** Keeps the current modality: the author changes the pick instead. */
  const cancelTypeReplacement = (): void => pendingType.set(null);

  /** Score scale of the form: the threshold has to stay inside it. */
  const maximumThreshold = computed(() => settings().maxScore);

  const typeOptions = computed<GenericSelectOption[]>(() => {
    i18n.lang();
    return ['PRACTICAL', 'THEORETICAL'].map(value => ({
      value,
      label: i18n.t('teacherCatalog.types.' + value),
    }));
  });

  /** Difficulty options matching the backend enum (BASIC, MEDIUM, ADVANCED). */
  const difficultyOptions = computed<GenericSelectOption[]>(() => {
    i18n.lang();
    return DIFFICULTIES.map(value => ({
      value,
      label: i18n.t('teacherCatalog.difficulties.' + value),
    }));
  });

  /** The engine's refusal of a field, while it still holds the value that was sent. */
  const refusal = (field: ChallengeFormField, current: string): string =>
    refused()[field] === current ? i18n.t('challengeForm.refused.' + field) : '';

  const titleError = computed(() => {
    i18n.lang();
    if (!hasSubmitted()) return '';
    const value = title().trim();
    if (!value) return i18n.t('challengeCreate.ui.validation.titleRequired');
    if (value.length > 100) return i18n.t('challengeForm.validation.titleTooLong');
    if (hasHtmlTags(value)) return i18n.t('challengeForm.validation.titleNoHtml');
    return refusal('title', title());
  });

  const descriptionError = computed(() => {
    i18n.lang();
    if (description().trim().length > DESCRIPTION_HTML_MAX_LENGTH) {
      return i18n.t('challengeCreate.ui.validation.descriptionHtmlTooLong');
    }
    return refusal('description', description());
  });

  const typeError = computed(() => {
    i18n.lang();
    if (!hasSubmitted()) return '';
    const value = type();
    if (value !== 'PRACTICAL' && value !== 'THEORETICAL') {
      return i18n.t('challengeForm.validation.typeRequired');
    }
    return refusal('type', value);
  });

  const difficultyError = computed(() => {
    i18n.lang();
    if (!hasSubmitted()) return '';
    const value = difficulty();
    if (!DIFFICULTIES.includes(value)) {
      return i18n.t('challengeForm.validation.difficultyRequired');
    }
    return refusal('difficulty', value);
  });

  /** Retries: a non-negative integer; the engine caps them with PAR-13. */
  const retriesError = computed(() => {
    i18n.lang();
    const raw = retries().trim();
    if (raw === '') {
      return hasSubmitted() ? i18n.t('challengeForm.validation.retriesRequired') : '';
    }
    const value = Number(raw);
    if (isNaN(value) || !Number.isInteger(value) || value < 0) {
      return i18n.t('challengeForm.validation.retriesInvalid');
    }
    const ceiling = authoringParameters.maxRetries();
    if (ceiling !== null && value > ceiling) {
      return i18n.t('challengeForm.validation.retriesAboveMax', { max: ceiling });
    }
    return refusal('retries', retries());
  });

  /** Approval threshold: inside the score scale. */
  const approvalThresholdError = computed(() => {
    i18n.lang();
    const raw = approvalThreshold().trim();
    if (raw === '') {
      return hasSubmitted() ? i18n.t('challengeForm.validation.thresholdRequired') : '';
    }
    const maximum = maximumThreshold();
    const value = Number(raw);
    if (isNaN(value) || !Number.isInteger(value) || value < 0 || value > maximum) {
      return i18n.t('challengeForm.validation.thresholdInvalid', { maximum });
    }
    return refusal('approvalThreshold', approvalThreshold());
  });

  /** Whether the title, description, type and difficulty hold values the engine accepts. */
  const definitionValid = computed(() => {
    const value = title().trim();
    return (
      !!value &&
      value.length <= 100 &&
      !hasHtmlTags(value) &&
      description().trim().length <= DESCRIPTION_HTML_MAX_LENGTH &&
      (type() === 'PRACTICAL' || type() === 'THEORETICAL') &&
      DIFFICULTIES.includes(difficulty())
    );
  });

  /** Whether the retries and the approval threshold hold values the engine accepts. */
  const rulesValid = computed(() => {
    const r = Number(retries().trim());
    if (retries().trim() === '' || isNaN(r) || !Number.isInteger(r) || r < 0) return false;
    const ceiling = authoringParameters.maxRetries();
    if (ceiling !== null && r > ceiling) return false;
    const a = Number(approvalThreshold().trim());
    return (
      approvalThreshold().trim() !== '' &&
      !isNaN(a) &&
      Number.isInteger(a) &&
      a >= 0 &&
      a <= maximumThreshold()
    );
  });

  /** Whether the basic information holds values the engine accepts. */
  const basicFieldsValid = computed(() => definitionValid() && rulesValid());

  const parameters = computed(() => authoringParameters.parameters()?.xpByDifficulty);
  const context = computed(() =>
    settingsContext(
      retries(),
      approvalThreshold(),
      baseXpFor(parameters(), difficulty()),
      xpRangeFor(parameters(), difficulty()),
    ),
  );

  const evaluatorAvailable = computed(
    () =>
      type() === 'PRACTICAL' &&
      isWorkspaceType(practicalType()) &&
      settings().gradingMode !== 'MANUAL',
  );

  const evaluatorReason = computed(() => {
    if (type() !== 'PRACTICAL') return 'challengeCreate.rules.aiEvaluatorReason.theoretical';
    if (!isWorkspaceType(practicalType())) {
      return 'challengeCreate.rules.aiEvaluatorReason.inlinePractical';
    }
    if (settings().gradingMode === 'MANUAL')
      return 'challengeCreate.rules.aiEvaluatorReason.manual';
    return '';
  });

  /** Form values as the refusal compares them: what each field showed when it was sent. */
  const sentValues = (): Partial<Record<ChallengeFormField, string>> => ({
    title: title(),
    description: description(),
    type: type(),
    difficulty: difficulty(),
    retries: retries(),
    approvalThreshold: approvalThreshold(),
  });

  /**
   * Puts the settings of a saved challenge (or of a kept draft) in the form. One saved before
   * `tutor_mode` loads its tutor from the deprecated ceiling, and the retired "no AI" one loads
   * with the AI off, which is what it meant.
   */
  const loadSettings = (loaded: ChallengeSettings | undefined): void => {
    settings.set(withoutRetiredAiCeiling(resolveChallengeSettings(loaded)));
  };

  /** The chosen settings with the AI decision applied; with one attempt, no retry-only options. */
  const settingsToSend = (llmAllowed: boolean): ChallengeSettings => {
    // The IDE tutorial never uses the AI, whatever the page decided: the student could spend it for nothing.
    const ai = llmAllowed && !ideTutorial();
    const current = settings();
    const chosen: ChallengeSettings = {
      ...current,
      // A time with no action chosen sends the one the rules step shows for this type.
      onTimeLimit:
        current.timeLimitMinutes === null
          ? current.onTimeLimit
          : (current.onTimeLimit ?? (type() === 'THEORETICAL' ? 'SUBMIT' : 'MARK_LATE')),
      llmAllowed: ai,
      // The tutor type only exists with the AI on; none chosen means the one the engine applies anyway.
      tutorMode: ai ? (settings().tutorMode ?? DEFAULT_TUTOR_MODE) : null,
    };
    if (ideTutorial()) return tutorialSettings(chosen);
    return allowsSingleAttempt(context()) ? withoutRetryOptions(chosen) : chosen;
  };

  /**
   * Whether the IDE tutorial can be offered: the guided mode opens the IDE, so only a practical workspace
   * challenge. Theoretical and inline modalities never offer it.
   */
  const offersIdeTutorial = computed(
    () => type() === 'PRACTICAL' && isWorkspaceType(practicalType()),
  );
  /** The tutorial mark that is really sent: chosen AND still offered (a type change drops it). */
  const ideTutorial = computed(() => ideTutorialChosen() && offersIdeTutorial());

  /**
   * Turns the IDE tutorial on or off. On, every rule the tutorial cannot use goes to its neutral value
   * (no AI evaluator, no attempts to count, no pass mark), so nothing the author set earlier travels with it.
   * Off, the author's values are not brought back: they set them again if they want them.
   */
  const chooseIdeTutorial = (on: boolean): void => {
    ideTutorialChosen.set(on);
    if (!on || !offersIdeTutorial()) return;
    settings.update(current => tutorialSettings(current));
    retries.set('0');
    approvalThreshold.set('0');
    aiEvaluator.set(false);
  };

  /** What the engine receives to create the challenge. */
  const createRequest = (llmAllowed: boolean): CreateChallengeRequest => ({
    title: title().trim(),
    description: description().trim(),
    type: type(),
    difficulty: difficulty(),
    // The tutorial has no attempts to count and no pass mark: the engine ignores them, so neutral ones go.
    retries: ideTutorial() ? 0 : Number(retries().trim()),
    approvalThreshold: ideTutorial() ? 0 : Number(approvalThreshold().trim()),
    settings: settingsToSend(llmAllowed),
    ...(ideTutorial() ? { ideTutorial: true } : {}),
  });

  /**
   * Language and frontend that travel with the practical hand-off. Java without a frontend keeps
   * the legacy request shape; a Java frontend keeps the optional language position empty. Any other
   * language sends its own language, and the frontend it resolved when the deployment publishes one
   * for it (C# next to Angular), so the hand-off never drops a choice the author made.
   */
  const creationArguments = (
    modality: PracticalChallengeType,
  ): [language: string | undefined, frontendKind: string | undefined] => {
    const language = fixedLanguageOf(modality) ?? programmingLanguage();
    // Refactoring is a single-project challenge: it never carries a frontend.
    if (modality === PracticalChallengeType.Refactoring) return [language, undefined];
    const frontend = frontendKind();
    const selected = frontend === 'none' ? undefined : frontend;
    if (language !== String(ProgrammingLanguage.Java)) return [language, selected];
    return [undefined, selected];
  };

  // The resolved technologies are the source of the language and the frontend; the backend judges
  // them for the chosen modality, so a modality change asks again.
  effect(() => {
    const answer = selection.result();
    if (!selection.resolved() || !answer) return;
    untracked(() => {
      programmingLanguage.set(answer.language ?? '');
      frontendKind.set((answer.frontendKind ?? 'none').toLowerCase());
    });
  });
  // An empty pick resolves nothing, so the last answer would keep narrowing the modalities (SQL
  // offers only the query): the language and frontend go back to what they were before any pick.
  effect(() => {
    if (selection.selection().length > 0) return;
    untracked(() => {
      programmingLanguage.set(DEFAULT_LANGUAGE);
      frontendKind.set(DEFAULT_FRONTEND_KIND);
    });
  });
  effect(() => {
    const chosen = practicalType();
    untracked(() => selection.challengeType.set(chosen));
  });
  // The modality is the author's: no pick, answer or untick writes it. `practicalType` is the only
  // owner and the store only reads it (effect above), so there is no second copy to fall out of step.
  // A resolved language that does not offer the chosen modality (a query technology only offers
  // the query) never swaps it silently: the author confirms the replacement or changes the pick.
  effect(() => {
    const creatable = creatableTypes();
    const chosen = practicalType();
    const resolved = selection.resolved();
    untracked(() => {
      pendingType.set(
        resolved && !(creatable as readonly string[]).includes(chosen)
          ? (creatable[0] ?? null)
          : null,
      );
    });
  });

  return {
    title,
    description,
    type,
    difficulty,
    retries,
    approvalThreshold,
    settings,
    practicalType,
    programmingLanguage,
    frontendKind,
    aiEvaluator,
    ideTutorialChosen,
    chooseIdeTutorial,
    offersIdeTutorial,
    ideTutorial,
    hasSubmitted,
    refused,
    languageCatalog,
    selection,
    pendingType,
    languageOptions,
    creatableTypes,
    isCreatableType,
    practicalTypeOptions,
    chooseModality,
    typeLabel,
    composition,
    technologiesFor,
    confirmTypeReplacement,
    cancelTypeReplacement,
    practicalTypeHint,
    practicalChoiceValid,
    maximumThreshold,
    typeOptions,
    difficultyOptions,
    titleError,
    descriptionError,
    typeError,
    difficultyError,
    retriesError,
    approvalThresholdError,
    definitionValid,
    rulesValid,
    basicFieldsValid,
    settingsContext: context,
    evaluatorAvailable,
    evaluatorReason,
    sentValues,
    loadSettings,
    settingsToSend,
    createRequest,
    creationArguments,
  };
}

/** The challenge draft of an authoring screen; see {@link createChallengeDraftForm}. */
export type ChallengeDraftForm = ReturnType<typeof createChallengeDraftForm>;
