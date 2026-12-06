import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericOptionCard,
  GenericOptionCards,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  CredentialField,
  hasBaseUrl,
  functionName,
  keyDateText,
  NewProvider,
  ProviderCard,
  ProviderProtocol,
  SECRET_MAX_LENGTH,
} from '../../data-access/llm-provider.models';
import {
  FIXED_DESTINATIONS,
  OPENAI_COMPATIBLE,
  OPENAI_COMPATIBLE_PRESETS,
} from '../../data-access/llm-provider-presets';
import { ProviderTestState } from '../llm-provider-card/llm-provider-card.component';

/** Which drawer of the mockup: two-step add, edit name/URL, or rotate the key. */
export type ProviderDrawerMode = 'add' | 'edit' | 'rotate';

/** A problem shown at the bottom of the drawer (422, 503...). */
export interface DrawerError {
  readonly title: string;
  readonly body: string;
}

/** What "Editar" saves. */
export interface ProviderChanges {
  readonly displayName: string;
  readonly configuration: Readonly<Record<string, string>>;
}

const NAME = 'displayName';
/** Step 1 offers each OpenAI-compatible preset as its own card: `openai-compatible:groq`. */
const PRESET_SEPARATOR = ':';
/** An HTTPS URL with a host and no blanks anywhere (`https://host/path`). */
const HTTPS = /^https:\/\/[^\s/]+(\/\S*)?$/;

/**
 * The provider drawer of the approved mockup. It only collects and validates input; the panel
 * calls the API. Keys live in this component's signals only while it is open: closing destroys
 * them, and the panel closes it after a successful save.
 */
@Component({
  selector: 'app-llm-provider-drawer',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericInput,
    GenericOptionCards,
    GenericSpinner,
    HelpHintComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './llm-provider-drawer.component.html',
  styleUrl: './llm-provider-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmProviderDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  readonly mode = input.required<ProviderDrawerMode>();
  /** Installed protocols (add) or the card's own protocol (edit/rotate). */
  readonly protocols = input<readonly ProviderProtocol[]>([]);
  /** Protocol keys of built-in providers already present: they cannot be added twice. */
  readonly present = input<readonly string[]>([]);
  /** The provider being edited or rotated. */
  readonly card = input<ProviderCard | null>(null);
  /** Functions that use the provider, for "Qué se mantiene". */
  readonly usedBy = input<readonly string[]>([]);
  /** The functions that keep working while the key rotates, translated ("Tutor, Evaluador"). */
  readonly usedByNames = computed(() =>
    this.usedBy()
      .map(fn => functionName(fn, this.i18n))
      .join(', '),
  );
  readonly busy = input(false);
  readonly test = input<ProviderTestState | null>(null);
  readonly error = input<DrawerError | null>(null);
  /** Errors the back attributes to a field (409 `credential_duplicated`), by field key. */
  readonly fieldErrors = input<Readonly<Record<string, string>>>({});

  readonly closed = output<void>();
  readonly testRequested = output<Omit<NewProvider, 'displayName'>>();
  readonly added = output<NewProvider>();
  readonly edited = output<ProviderChanges>();
  readonly rotated = output<Readonly<Record<string, string>>>();

  /** Add step 1 picks the protocol; null while on step 1. */
  readonly protocolKey = signal<string | undefined>(undefined);
  readonly pickedProtocol = signal<string | undefined>(undefined);
  readonly preset = signal<string>(OPENAI_COMPATIBLE_PRESETS[0].key);
  /** Typed values by field key, including the name and the secrets. */
  readonly values = linkedSignal<Record<string, string>>(() => {
    const card = this.card();
    return card && this.mode() === 'edit'
      ? { [NAME]: card.displayName, ...card.configuration }
      : {};
  });
  /** Fields the admin left wrong, after trying to save. */
  readonly invalid = signal<Readonly<Record<string, string>>>({});

  readonly protocol = computed<ProviderProtocol | undefined>(() => {
    const key = this.mode() === 'add' ? this.protocolKey() : this.card()?.providerKey;
    return this.protocols().find(protocol => protocol.key === key);
  });

  readonly protocolOptions = computed<GenericOptionCard[]>(() =>
    // Own-protocol providers (Anthropic, Gemini) first: they are the ones people look for.
    [...this.protocols()]
      .filter(protocol => !this.present().includes(protocol.key))
      .sort((a, b) => Number(a.key === OPENAI_COMPATIBLE) - Number(b.key === OPENAI_COMPATIBLE))
      .flatMap<GenericOptionCard>(protocol =>
        protocol.key === OPENAI_COMPATIBLE
          ? OPENAI_COMPATIBLE_PRESETS.map(preset => ({
              value: `${OPENAI_COMPATIBLE}${PRESET_SEPARATOR}${preset.key}`,
              title: preset.name || protocol.displayName,
              description: this.i18n.t(`admin.llm.providers.presets.${preset.key}`),
              tag: preset.name ? protocol.displayName : undefined,
            }))
          : [
              {
                value: protocol.key,
                title: protocol.displayName,
                description: this.describe(protocol.key),
              },
            ],
      ),
  );

  readonly isOpenAiCompatible = computed(() => this.protocol()?.key === OPENAI_COMPATIBLE);

  /** Non-secret fields (configuration) and secret fields (the key), as the protocol declares. */
  readonly configFields = computed(() =>
    (this.protocol()?.credentialFields ?? []).filter(field => {
      if (field.secret) return false;
      if (field.key !== 'sessionHeader') return true;
      const saved = this.mode() === 'edit' && !!this.card()?.configuration['sessionHeader'];
      const selected = this.mode() === 'add' && this.preset() === 'opencode';
      try {
        return (
          saved ||
          selected ||
          new URL(this.value('baseUrl')).hostname.toLowerCase() === 'opencode.ai'
        );
      } catch {
        return saved || selected;
      }
    }),
  );
  readonly secretFields = computed(() =>
    (this.protocol()?.credentialFields ?? []).filter(field => field.secret),
  );

  readonly fixedUrl = computed(() => {
    const key = this.protocol()?.key;
    if (!key || hasBaseUrl(this.protocol()!)) {
      return null;
    }
    return FIXED_DESTINATIONS[key] ?? this.i18n.t('admin.llm.providers.insideService');
  });

  readonly keyPlaceholder = computed(() => {
    if (this.isOpenAiCompatible()) {
      return (
        OPENAI_COMPATIBLE_PRESETS.find(preset => preset.key === this.preset())?.keyPlaceholder ?? ''
      );
    }
    return '';
  });

  readonly title = computed(() => {
    const card = this.card();
    switch (this.mode()) {
      case 'edit':
        return this.i18n.t('admin.llm.providers.drawer.editTitle', {
          name: card?.displayName ?? '',
        });
      case 'rotate':
        return this.i18n.t('admin.llm.providers.drawer.rotateTitle', {
          name: card?.displayName ?? '',
        });
      default: {
        const protocol = this.protocol();
        if (!protocol) {
          return this.i18n.t('admin.llm.providers.drawer.addTitle');
        }
        return this.isOpenAiCompatible()
          ? this.i18n.t('admin.llm.providers.drawer.addOpenAiTitle')
          : this.i18n.t('admin.llm.providers.drawer.addNamedTitle', { name: protocol.displayName });
      }
    }
  });

  readonly subtitle = computed(() => {
    if (this.mode() === 'add') {
      return this.i18n.t(
        this.protocol() ? 'admin.llm.providers.drawer.step2' : 'admin.llm.providers.drawer.step1',
      );
    }
    return this.protocol()?.displayName ?? this.card()?.providerKey ?? '';
  });

  /** "Rotada el …" or "Cargada el …" of the key being rotated. */
  readonly keyDate = computed(() => {
    const card = this.card();
    return card ? keyDateText(card, this.i18n, value => this.regional.date(value)) : '';
  });

  /** Text of the test badge: latency, or what the provider said. */
  readonly testText = computed(() => {
    const result = this.test();
    if (result?.status === 'ok') {
      return this.i18n.t('admin.llm.providers.drawer.testOk', { ms: result.latencyMs });
    }
    return result?.status === 'error' ? result.message : '';
  });

  readonly submitLabel = computed(() => {
    const busy = this.busy();
    switch (this.mode()) {
      case 'edit':
        return this.i18n.t(
          busy ? 'admin.llm.providers.drawer.saving' : 'admin.llm.providers.drawer.saveEdit',
        );
      case 'rotate':
        return this.i18n.t(
          busy ? 'admin.llm.providers.drawer.rotating' : 'admin.llm.providers.drawer.saveRotate',
        );
      default:
        return this.i18n.t(busy ? 'admin.llm.providers.drawer.adding' : 'admin.llm.providers.add');
    }
  });

  /** @param key protocol key */
  describe(key: string): string {
    const textKey = `admin.llm.providers.protocols.${key}`;
    return this.i18n.has(textKey) ? this.i18n.t(textKey) : '';
  }

  private readonly protocolCards = viewChild<unknown, ElementRef<HTMLElement>>('protocolCards', {
    read: ElementRef,
  });

  private readonly captureProtocolKeys = effect(onCleanup => {
    const cards: HTMLElement | undefined = this.protocolCards()?.nativeElement;
    if (!cards) {
      return;
    }
    // The kit emits valueChange synchronously inside the radio keydown handler.
    // Capture must run before that handler, not when the event bubbles to the host.
    const keydown = (event: KeyboardEvent): void => this.onCardsKeydown(event);
    cards.addEventListener('keydown', keydown, true);
    onCleanup(() => {
      cards.removeEventListener('keydown', keydown, true);
      this.keyboardSelecting = false;
    });
  });

  /** True while an arrow or the space bar is moving the selection of the cards with the keyboard. */
  private keyboardSelecting = false;

  /**
   * Clicking a card is what moves to step 2, but the arrows and the space bar only move the
   * selection: a keyboard user reads the options first and goes on with Enter.
   *
   * @param value the card picked in step 1
   */
  pickProtocol(value: string | undefined): void {
    this.pickedProtocol.set(value);
    if (!this.keyboardSelecting) {
      this.continueWithProtocol();
    }
  }

  /** @param event key pressed on the cards of step 1 */
  onCardsKeydown(event: KeyboardEvent): void {
    this.keyboardSelecting = event.key.startsWith('Arrow') || event.key === ' ';
  }

  onCardsKeyup(): void {
    this.keyboardSelecting = false;
  }

  /** @param event Enter on the cards of step 1: goes on with the card that is selected */
  onCardsEnter(event: Event): void {
    event.preventDefault();
    this.continueWithProtocol();
  }

  /** Step 1 → step 2. */
  continueWithProtocol(): void {
    const picked = this.pickedProtocol();
    if (!picked) {
      return;
    }
    const [key, presetKey] = picked.split(PRESET_SEPARATOR);
    this.protocolKey.set(key);
    if (key === OPENAI_COMPATIBLE) {
      this.applyPreset(presetKey ?? this.preset());
    } else {
      const protocol = this.protocols().find(item => item.key === key);
      this.values.set({ [NAME]: protocol?.displayName ?? '' });
    }
  }

  /** Step 2 → step 1; nothing typed is kept. */
  back(): void {
    this.protocolKey.set(undefined);
    // Nothing stays picked, so the same card can be chosen again.
    this.pickedProtocol.set(undefined);
    this.values.set({});
    this.invalid.set({});
  }

  /** @param key preset picked: fills the name and the base URL, which stay editable */
  applyPreset(key: string): void {
    this.preset.set(key);
    const preset = OPENAI_COMPATIBLE_PRESETS.find(item => item.key === key);
    this.values.update(current => ({
      ...current,
      [NAME]: preset?.name ?? '',
      baseUrl: preset?.baseUrl ?? '',
      sessionHeader: preset?.sessionHeader ?? '',
    }));
  }

  /**
   * @param key field key
   * @returns what the admin typed
   */
  value(key: string): string {
    return this.values()[key] ?? '';
  }

  /**
   * @param key field key
   * @param value new value
   */
  setValue(key: string, value: string): void {
    this.values.update(current => ({ ...current, [key]: value }));
    if (this.invalid()[key]) {
      this.invalid.update(({ [key]: _removed, ...rest }) => rest);
    }
  }

  /**
   * @param key field key
   * @returns the local validation error, else the back's, else empty
   */
  fieldError(key: string): string {
    return this.invalid()[key] ?? this.fieldErrors()[key] ?? '';
  }

  /** @param field a protocol field */
  fieldHint(field: CredentialField): string {
    if (field.secret) {
      return this.i18n.t('admin.llm.providers.drawer.keyHint');
    }
    if (field.key === 'baseUrl') {
      return this.mode() === 'edit'
        ? this.i18n.t('admin.llm.providers.drawer.baseUrlEditHint')
        : this.i18n.t('admin.llm.providers.drawer.baseUrlHint');
    }
    return field.hint ?? '';
  }

  /**
   * @param field a protocol field; only the base URL has an example
   * @returns the example the protocol sends as the field hint (the toxicity service sends a bare
   *   host), else the generic `https://…/v1`; {@link fieldHint} shows its own text, so the example
   *   is not repeated
   */
  fieldPlaceholder(field: CredentialField): string {
    if (field.key !== 'baseUrl') {
      return '';
    }
    return field.hint?.trim().length ? field.hint : 'https://…/v1';
  }

  /** "Probar conexión" in step 2. */
  requestTest(): void {
    if (this.validate(false)) {
      this.testRequested.emit(this.connection());
    }
  }

  /** The drawer's primary button. */
  submit(): void {
    switch (this.mode()) {
      case 'add':
        if (this.validate(true)) {
          this.added.emit({ ...this.connection(), displayName: this.value(NAME).trim() });
        }
        return;
      case 'edit':
        if (this.validate(true)) {
          this.edited.emit({
            displayName: this.value(NAME).trim(),
            configuration: this.connection().configuration,
          });
        }
        return;
      default:
        if (this.validate(false)) {
          this.rotated.emit(this.connection().secrets);
        }
    }
  }

  private connection(): Omit<NewProvider, 'displayName'> {
    const pick = (fields: readonly CredentialField[]): Record<string, string> =>
      Object.fromEntries(
        fields
          .map(field => [field.key, this.value(field.key).trim()] as const)
          .filter(([, value]) => value !== ''),
      );
    return {
      providerKey: this.protocol()?.key ?? '',
      configuration: pick(this.configFields()),
      secrets: pick(this.secretFields()),
    };
  }

  /**
   * @param withName whether the name is part of what is checked
   * @returns whether everything is valid; marks the wrong fields otherwise
   */
  private validate(withName: boolean): boolean {
    const errors: Record<string, string> = {};
    const required = this.i18n.t('admin.llm.providers.drawer.required');
    if (withName && !this.value(NAME).trim()) {
      errors[NAME] = required;
    }
    const fields =
      this.mode() === 'rotate'
        ? this.secretFields()
        : [...this.configFields(), ...(this.mode() === 'edit' ? [] : this.secretFields())];
    const secretKeys = new Set(this.secretFields().map(secret => secret.key));
    for (const field of fields) {
      const value = this.value(field.key).trim();
      if (field.required && !value) {
        errors[field.key] = required;
      } else if (field.key === 'baseUrl' && value && !HTTPS.test(value)) {
        errors[field.key] = this.i18n.t('admin.llm.providers.drawer.httpsOnly');
      } else if (secretKeys.has(field.key) && value.length > SECRET_MAX_LENGTH) {
        // Refused, not cut: a truncated paste would be a corrupted key that passes "required".
        errors[field.key] = this.i18n.t('admin.llm.providers.drawer.secretTooLong', {
          max: SECRET_MAX_LENGTH,
        });
      }
    }
    this.invalid.set(errors);
    return Object.keys(errors).length === 0;
  }
}
