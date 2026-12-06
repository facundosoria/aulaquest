import { computed, inject, linkedSignal, signal } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { I18nPort } from '../../../../../core/i18n/i18n.port';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';

import { languageDefinition } from '../../data-access/language-registry';
import {
  patchState,
  signalStore,
  withComputed,
  withFeature,
  withLinkedState,
  withMethods,
  withProps,
  withState,
} from '@ngrx/signals';

import {
  GradingProfile,
  GradingProfilesWire,
  SANDBOX_API_PATH,
  mapGradingProfiles,
} from './auto-grading.models';
import { countCardErrors } from './cards/card-validation';
import { withTestCards } from './cards/cards.store-slice';
import { readGradingSuites } from './cards/grading-yaml-to-cards';
import { compileGradingYaml } from './compile/compile-grading-yaml';
import { GradingYamlParseError, readGradingExecution } from './grading-yaml.util';
import { computeTotals, totalsLimitErrors, weightsSumError } from './totals/grading-totals';
import { withGradingValidation } from './validation/grading-validation.store-slice';

/** Why the grading configuration cannot be saved. */
type SaveBlocker = 'yamlInvalid' | 'needsProfile' | 'cardErrors' | 'sandboxInvalid';

/**
 * Endpoint for fetching auto-grading execution profiles.
 * @returns the grading profiles endpoint path
 */
export const gradingProfilesEndpoint = (): string => `${SANDBOX_API_PATH}/grading/profiles`;

/**
 * Status of the grading profiles query.
 */
export type AutoGradingProfilesStatus = 'idle' | 'loading' | 'loaded' | 'error';

/**
 * Filters numeric options up to a maximum upper bound.
 *
 * @param options list of option values
 * @param max maximum allowable value
 * @returns filtered options that do not exceed max
 */
export function validOptions(options: readonly number[], max: number, min = 1): number[] {
  return options.filter(option => option >= min && option <= max);
}

/**
 * Whether a custom limit is acceptable: a whole number from 1 up to the profile maximum.
 * The Sandbox accepts any value in that range, not only the preset options.
 *
 * @param value candidate limit
 * @param max maximum allowed by the selected profile
 * @returns true when the value can be used as a limit
 */
export function isLimitWithinMax(value: number | null, max: number, min = 1): value is number {
  return value !== null && Number.isInteger(value) && value >= Math.max(1, min) && value <= max;
}

/**
 * Picks the default value when it is a valid option, otherwise the first valid option.
 *
 * @param options valid options of the selected profile
 * @param defaultValue default declared by the profile
 * @returns the value to select, or null when there are no options
 */
function defaultOrFirst(options: readonly number[], defaultValue: number): number | null {
  return options.includes(defaultValue) ? defaultValue : (options[0] ?? null);
}

type ProfilesResourceOutcome =
  | { readonly status: 'idle' }
  | { readonly status: 'loading' }
  | { readonly status: 'error' }
  | { readonly status: 'loaded'; readonly profiles: GradingProfile[] };

interface AutoGradingSelectionState {
  readonly profiles: GradingProfile[];
  readonly selectedProfileId: string | null;
  readonly timeoutSec: number | null;
  readonly memoryMb: number | null;
  /** True when a saved limit was below the profile minimum and was replaced by the default. */
  readonly limitsRaised: boolean;
  readonly yamlInvalid: boolean;
  /** Line of the first `grading.yml` syntax error, or `null` when it has no position. */
  readonly yamlErrorLine: number | null;
}

const initialSelectionState: AutoGradingSelectionState = {
  profiles: [],
  selectedProfileId: null,
  timeoutSec: null,
  memoryMb: null,
  limitsRaised: false,
  yamlInvalid: false,
  yamlErrorLine: null,
};

function parseProfiles(wire: GradingProfilesWire | undefined): GradingProfile[] {
  if (!wire) {
    throw new Error('Missing execution limits in grading profile');
  }
  return mapGradingProfiles(wire);
}

type YamlValidity = Pick<AutoGradingSelectionState, 'yamlInvalid' | 'yamlErrorLine'>;

const VALID_YAML: YamlValidity = { yamlInvalid: false, yamlErrorLine: null };

/** Invalid state for a failed read, keeping the line of the first syntax error. */
function invalidYaml(error: unknown): YamlValidity {
  return {
    yamlInvalid: true,
    yamlErrorLine: error instanceof GradingYamlParseError ? error.line : null,
  };
}

function checkYamlValidity(gradingYaml?: string | null): YamlValidity {
  if (gradingYaml === undefined || gradingYaml === null || gradingYaml.trim() === '') {
    return VALID_YAML;
  }
  try {
    readGradingExecution(gradingYaml);
    return VALID_YAML;
  } catch (error) {
    return invalidYaml(error);
  }
}

/**
 * Resolves the next timeout and memory limits for a given profile.
 * Keeps the current value when still valid, otherwise falls back to the profile's
 * default if valid, or the first valid option.
 *
 * @param profile grading profile with limits configuration
 * @param currentTimeout current timeout in seconds (or null)
 * @param currentMemory current memory in megabytes (or null)
 * @returns object containing the resolved timeoutSec and memoryMb
 */
export function resolveProfileLimits(
  profile: GradingProfile,
  currentTimeout: number | null,
  currentMemory: number | null,
): { timeoutSec: number | null; memoryMb: number | null } {
  const { maxTimeoutSec, minTimeoutSec, maxMemoryMb, minMemoryMb } = profile.limits;
  const validTimeouts = validOptions(
    profile.limits.timeoutOptionsSec,
    maxTimeoutSec,
    minTimeoutSec,
  );
  const validMemories = validOptions(profile.limits.memoryOptionsMb, maxMemoryMb, minMemoryMb);

  const timeoutSec = isLimitWithinMax(currentTimeout, maxTimeoutSec, minTimeoutSec)
    ? currentTimeout
    : defaultOrFirst(validTimeouts, profile.limits.defaultTimeoutSec);

  const memoryMb = isLimitWithinMax(currentMemory, maxMemoryMb, minMemoryMb)
    ? currentMemory
    : defaultOrFirst(validMemories, profile.limits.defaultMemoryMb);

  return { timeoutSec, memoryMb };
}

/** True when a saved limit exists and is under the profile minimum (no minimum never raises). */
function isBelowMinimum(saved: number | null, min: number | undefined): boolean {
  return saved !== null && min !== undefined && saved < min;
}

function resolveSelectionOnLoad(
  profiles: GradingProfile[],
  previous: AutoGradingSelectionState,
  gradingYaml?: string | null,
): AutoGradingSelectionState {
  if (profiles.length === 0) {
    return {
      ...initialSelectionState,
      ...checkYamlValidity(gradingYaml),
    };
  }

  let yamlValidity = VALID_YAML;

  if (gradingYaml !== undefined && gradingYaml !== null && gradingYaml.trim() !== '') {
    try {
      const config = readGradingExecution(gradingYaml);
      if (config.profile) {
        const targetProfile = profiles.find(profile => profile.id === config.profile);
        if (targetProfile) {
          const { timeoutSec, memoryMb } = resolveProfileLimits(
            targetProfile,
            config.timeoutSec,
            config.memoryMb,
          );

          return {
            profiles,
            selectedProfileId: targetProfile.id,
            timeoutSec,
            memoryMb,
            limitsRaised:
              isBelowMinimum(config.timeoutSec, targetProfile.limits.minTimeoutSec) ||
              isBelowMinimum(config.memoryMb, targetProfile.limits.minMemoryMb),
            ...VALID_YAML,
          };
        }
      }
    } catch (error) {
      yamlValidity = invalidYaml(error);
    }
  }

  if (gradingYaml === undefined) {
    const currentId = previous.selectedProfileId;
    const existingSelectedProfile = currentId
      ? profiles.find(profile => profile.id === currentId)
      : null;

    if (existingSelectedProfile) {
      const { timeoutSec, memoryMb } = resolveProfileLimits(
        existingSelectedProfile,
        previous.timeoutSec,
        previous.memoryMb,
      );

      return {
        profiles,
        selectedProfileId: existingSelectedProfile.id,
        timeoutSec,
        memoryMb,
        limitsRaised: false,
        ...VALID_YAML,
      };
    }
  }

  const firstProfile = profiles[0];
  const { timeoutSec, memoryMb } = resolveProfileLimits(firstProfile, null, null);

  return {
    profiles,
    selectedProfileId: firstProfile.id,
    timeoutSec,
    memoryMb,
    limitsRaised: false,
    ...yamlValidity,
  };
}

/**
 * NgRx SignalStore governing the state of the auto-grading profile-and-limits form.
 */
export const AutoGradingStore = signalStore(
  { providedIn: 'root' },
  withProps((_store, httpService = inject(HttpGenericService)) => {
    const _enabled = signal(false);
    const _language = signal('JAVA');
    const _gradingYaml = signal<string | null>(null);
    // The page shows a failure in its own callout with Retry, so the toast is skipped.
    const _profilesResource = httpService.resource<GradingProfilesWire>(() =>
      _enabled()
        ? {
            url: gradingProfilesEndpoint(),
            // SKIP_CASE_CONVERSION: profiles wire keys are snake_case and mapped by mapGradingProfiles
            context: skipErrorToast(skipCaseConversion()),
          }
        : undefined,
    );
    const _resourceOutcome = computed<ProfilesResourceOutcome>(() => {
      if (_profilesResource.isLoading()) {
        return { status: 'loading' };
      }
      if (_profilesResource.error()) {
        return { status: 'error' };
      }
      if (!_enabled() || !_profilesResource.hasValue()) {
        return { status: 'idle' };
      }
      try {
        return {
          status: 'loaded',
          profiles: parseProfiles(_profilesResource.value()).filter(
            profile =>
              _language() === 'JAVA' ||
              profile.id === languageDefinition(_language()).gradingProfile,
          ),
        };
      } catch {
        return { status: 'error' };
      }
    });

    return {
      _enabled,
      _language,
      _gradingYaml,
      _profilesResource,
      _resourceOutcome,
    };
  }),
  withLinkedState(({ _resourceOutcome, _gradingYaml }) => ({
    _selection: linkedSignal<ProfilesResourceOutcome, AutoGradingSelectionState>({
      source: _resourceOutcome,
      computation: (outcome, previous): AutoGradingSelectionState => {
        const prev = previous?.value ?? initialSelectionState;
        switch (outcome.status) {
          case 'idle':
            return {
              ...initialSelectionState,
              ...checkYamlValidity(_gradingYaml()),
            };
          case 'loading':
          case 'error':
            return prev;
          case 'loaded':
            return resolveSelectionOnLoad(outcome.profiles, prev, _gradingYaml());
        }
      },
    }),
  })),
  withComputed(store => {
    const profiles = computed((): GradingProfile[] => store._selection().profiles);
    const profilesStatus = computed<AutoGradingProfilesStatus>(
      () => store._resourceOutcome().status,
    );
    const selectedProfileId = computed((): string | null => store._selection().selectedProfileId);
    const timeoutSec = computed((): number | null => store._selection().timeoutSec);
    const memoryMb = computed((): number | null => store._selection().memoryMb);
    const limitsRaised = computed((): boolean => store._selection().limitsRaised);
    const yamlInvalid = computed((): boolean => store._selection().yamlInvalid);
    const yamlErrorLine = computed((): number | null => store._selection().yamlErrorLine);

    const selectedProfile = computed(
      (): GradingProfile | null =>
        profiles().find(profile => profile.id === selectedProfileId()) ?? null,
    );

    const timeoutOptions = computed((): number[] => {
      const profile = selectedProfile();
      if (!profile) {
        return [];
      }
      return validOptions(
        profile.limits.timeoutOptionsSec,
        profile.limits.maxTimeoutSec,
        profile.limits.minTimeoutSec,
      );
    });

    const memoryOptions = computed((): number[] => {
      const profile = selectedProfile();
      if (!profile) {
        return [];
      }
      return validOptions(
        profile.limits.memoryOptionsMb,
        profile.limits.maxMemoryMb,
        profile.limits.minMemoryMb,
      );
    });

    return {
      profiles,
      profilesStatus,
      selectedProfileId,
      timeoutSec,
      memoryMb,
      limitsRaised,
      yamlInvalid,
      yamlErrorLine,
      selectedProfile,
      timeoutOptions,
      memoryOptions,
    };
  }),
  withFeature(store => withTestCards(store.selectedProfile)),
  // True when the suites of `grading.yml` cannot be edited as cards: the form leaves them untouched.
  withState({ suitesUnsupported: false, allTouched: false }),
  // Sandbox validation (HU-8.3-T9): automatic validation waits while the form has local errors.
  withFeature(store =>
    withGradingValidation({
      cards: store.cards,
      hasLocalErrors: computed(
        () =>
          store.yamlInvalid() ||
          Object.values(store.cardErrors()).some(errors => countCardErrors(errors) > 0) ||
          totalsLimitErrors(computeTotals(store.cards())).length > 0 ||
          weightsSumError(store.cards()) !== null,
      ),
    }),
  ),
  withComputed((store, i18n = inject(I18nPort, { optional: true })) => {
    // The profile and the card types can only be checked once the profiles are loaded: while they
    // load or fail, the page shows that state, and the other checks still keep an invalid
    // grading.yml from saving.
    const profilesKnown = computed(() => store.profilesStatus() === 'loaded');
    const missingProfile = computed(() => profilesKnown() && store.selectedProfileId() === null);
    const hasLocalErrors = computed(
      () =>
        Object.values(store.cardErrors()).some(errors => {
          const { typeId, ...rest } = errors;
          return countCardErrors(profilesKnown() && typeId ? errors : rest) > 0;
        }) ||
        totalsLimitErrors(computeTotals(store.cards())).length > 0 ||
        weightsSumError(store.cards()) !== null ||
        store.cards().some(c => !c.className || (c.typeId === 'methods' && c.methods.length === 0)),
    );

    // The first rule that stops the save; the reason text and the boolean both derive from it.
    const saveBlocker = computed<SaveBlocker | null>(() => {
      if (store.yamlInvalid()) {
        return 'yamlInvalid';
      }
      // Suites the cards cannot represent are left untouched, so only the file and the Sandbox count.
      if (!store.suitesUnsupported()) {
        if (missingProfile()) {
          return 'needsProfile';
        }
        if (hasLocalErrors()) {
          return 'cardErrors';
        }
      }
      return store.validation().status === 'invalid' ? 'sandboxInvalid' : null;
    });

    const canSaveGradingConfig = computed<boolean>(() => saveBlocker() === null);

    const saveDisabledReason = computed<string | null>(() => {
      i18n?.lang();
      const blocker = saveBlocker();
      switch (blocker) {
        case null:
          return null;
        case 'yamlInvalid':
          return i18n?.t('autoGrading.saveDisabled.yamlInvalid') ?? 'El archivo YAML no es válido.';
        case 'needsProfile':
          return (
            i18n?.t('autoGrading.saveDisabled.needsProfile') ?? 'Elegí un perfil de ejecución.'
          );
        case 'cardErrors':
          return (
            i18n?.t('autoGrading.saveDisabled.cardErrors') ??
            'Hay errores en las pruebas configuradas.'
          );
        case 'sandboxInvalid':
          return (
            i18n?.t('autoGrading.saveDisabled.sandboxInvalid') ??
            'La configuración contiene errores según la validación del Sandbox.'
          );
      }
    });

    return {
      canSaveGradingConfig,
      saveDisabledReason,
    };
  }),
  withComputed(store => ({
    /**
     * YAML of the working copy, as it would be sent to the Sandbox: the selected profile, its
     * limits and the test cards. Compiled from the same form the screen edits, so it always
     * matches what publishing (HU-9.3-T5) would send.
     */
    compiledYaml: computed((): string =>
      compileGradingYaml({
        profileId: store.selectedProfileId() ?? '',
        timeoutSec: store.timeoutSec(),
        memoryMb: store.memoryMb(),
        cards: store.cards(),
        retiredIds: store.retiredIds(),
      }),
    ),
  })),
  withMethods(store => ({
    setLanguage(code: string): void {
      store._language.set(code);
    },

    markAllTouched(): void {
      patchState(store, { allTouched: true });
    },

    loadProfiles(yaml?: string | null): void {
      if (yaml !== undefined) {
        store._gradingYaml.set(yaml);
      }
      if (!store._enabled()) {
        store._enabled.set(true);
      } else {
        store._profilesResource.reload();
      }
    },

    applyGradingYaml(yaml: string | null): void {
      store._gradingYaml.set(yaml);
      const outcome = store._resourceOutcome();
      const profiles = outcome.status === 'loaded' ? outcome.profiles : store._selection().profiles;
      const next = resolveSelectionOnLoad(profiles, store._selection(), yaml);
      const suites = readGradingSuites(yaml);
      store.loadCards(suites.cards, suites.retiredIds ?? []);
      patchState(store, {
        _selection: next,
        suitesUnsupported: suites.unsupported,
        allTouched: false,
      });
      // The cards were replaced: earlier Sandbox errors point at cards that no longer exist.
      store.resetValidation(yaml);
    },

    selectProfile(id: string): void {
      const current = store._selection();
      const targetProfile = current.profiles.find(profile => profile.id === id);
      if (!targetProfile) {
        return;
      }

      const { timeoutSec, memoryMb } = resolveProfileLimits(
        targetProfile,
        current.timeoutSec,
        current.memoryMb,
      );

      patchState(store, {
        _selection: {
          ...current,
          selectedProfileId: id,
          timeoutSec,
          memoryMb,
          limitsRaised: false,
        },
      });
    },

    setTimeoutSec(n: number): void {
      const profile = store.selectedProfile();
      if (
        profile &&
        isLimitWithinMax(n, profile.limits.maxTimeoutSec, profile.limits.minTimeoutSec)
      ) {
        const current = store._selection();
        patchState(store, {
          _selection: {
            ...current,
            timeoutSec: n,
            limitsRaised: false,
          },
        });
      }
    },

    setMemoryMb(n: number): void {
      const profile = store.selectedProfile();
      if (profile && isLimitWithinMax(n, profile.limits.maxMemoryMb, profile.limits.minMemoryMb)) {
        const current = store._selection();
        patchState(store, {
          _selection: {
            ...current,
            memoryMb: n,
            limitsRaised: false,
          },
        });
      }
    },

    reset(): void {
      store._enabled.set(false);
      store._gradingYaml.set(null);
      patchState(store, {
        _selection: initialSelectionState,
        cards: [],
        retiredIds: [],
        savedCardIds: [],
        revision: store.revision() + 1,
        suitesUnsupported: false,
        allTouched: false,
      });
      store.resetValidation();
    },
  })),
);

/**
 * Type representing the store instance.
 */
export type AutoGradingStore = InstanceType<typeof AutoGradingStore>;
