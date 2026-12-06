import { HttpContext } from '@angular/common/http';
import { Injectable, computed, inject, signal, untracked } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { TemplateRefExpectation } from './challenge-authoring.models';
import {
  ComponentAddIntent,
  ExistingComponentRef,
  countHttpServices,
} from './component-add.models';
import {
  CAPABILITIES_ENDPOINT,
  CompositionCapabilitiesWire,
  CompositionReadWire,
  ScaffoldPreviewWire,
  toAddTechnologies,
  toCompositionWarnings,
  toExistingComponents,
  toHttpServicesLimit,
  toInitialPreviewRequest,
  toScaffoldPreviewRequest,
  toWebStacks,
} from './component-add.wire';
import { LanguageCatalogService } from './language-catalog.service';
import { challengeEndpoint } from './practical-challenges.service';
import { WebStackOption } from './technology-selection.models';

/** Why no component can be added right now; the screen turns each into its own sentence. */
export type ComponentAddBlock = 'loading' | 'loadFailed' | 'legacy' | 'invalid' | 'limit';

/**
 * What the "add component" flow knows: the capability model, the composition the backend reads
 * for the challenge, and the components added to the draft but not saved yet. Both reads start the
 * first time the dialog is opened, so a screen nobody adds a component on pays for nothing. It
 * only reads and previews: the files it proposes reach Git through the draft's own save.
 */
@Injectable({ providedIn: 'root' })
export class ComponentAddStore {
  private readonly http = inject(HttpGenericService);
  private readonly catalog = inject(LanguageCatalogService);

  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly started = signal(false);
  /** Whether the challenge row carries a composition version, so an absent file may be proposed. */
  private readonly adoptable = signal(false);
  private readonly pending = signal<readonly ExistingComponentRef[]>([]);

  readonly capabilities = this.http.resource<CompositionCapabilitiesWire>(() =>
    this.started()
      ? { url: CAPABILITIES_ENDPOINT, context: new HttpContext().set(SKIP_ERROR_TOAST, true) }
      : undefined,
  );

  readonly composition = this.http.resource<CompositionReadWire>(() => {
    const id = this.challengeId();
    return this.started() && id
      ? {
          url: `${challengeEndpoint(id)}/composition`,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  readonly technologies = computed(() => {
    const names = new Map(this.catalog.options().map(option => [option.id, option.name]));
    return this.capabilities.hasValue() ? toAddTechnologies(this.capabilities.value(), names) : [];
  });

  /**
   * Web stacks the platform offers, read from the same capability model: the dialog offers the ones
   * of the technology it is adding, and each card already names the persistence it carries.
   */
  readonly stackOptions = computed<readonly WebStackOption[]>(() => {
    const names = new Map(this.catalog.options().map(option => [option.id, option.name]));
    return toWebStacks(this.capabilities.hasValue() ? this.capabilities.value() : undefined, names);
  });

  /** Components added to the draft and not saved yet. */
  readonly addedComponents = this.pending.asReadonly();

  /** Components of the composition plus those added to the draft and not saved yet. */
  readonly existing = computed(() =>
    toExistingComponents(
      this.composition.hasValue() ? this.composition.value() : undefined,
      this.pending(),
    ),
  );

  /** Most components a composition may hold, or null while the capability model was not read. */
  readonly maxComponents = computed(() =>
    this.capabilities.hasValue() ? this.capabilities.value().maxComponents : null,
  );

  /** Most HTTP services a composition may hold; null when the backend does not publish a limit. */
  readonly maxHttpServices = computed(() =>
    toHttpServicesLimit(this.capabilities.hasValue() ? this.capabilities.value() : undefined),
  );

  /** HTTP services the composition holds, counting the components added and not saved yet. */
  readonly httpServiceCount = computed(() => countHttpServices(this.existing()));

  /**
   * What the composition read warns about before the save that publishes it, with the component
   * each warning is about. Empty until the read answers, and when it warned about nothing.
   */
  readonly warnings = computed(() =>
    toCompositionWarnings(this.composition.hasValue() ? this.composition.value() : undefined),
  );

  /**
   * A new draft of the composition-aware flow whose repository has no `.tpi/composition.json`
   * yet: the backend proposes the first one before a component can be added.
   */
  readonly needsInitial = computed(
    () =>
      this.adoptable() &&
      this.composition.hasValue() &&
      this.composition.value().status === 'ABSENT',
  );

  readonly block = computed<ComponentAddBlock | null>(() => {
    if (this.capabilities.error() || this.composition.error()) return 'loadFailed';
    if (!this.capabilities.hasValue() || !this.composition.hasValue()) return 'loading';
    const status = this.composition.value().status;
    if (status === 'ABSENT') return this.adoptable() ? null : 'legacy';
    if (status === 'INVALID') return 'invalid';
    return this.existing().length >= this.capabilities.value().maxComponents ? 'limit' : null;
  });

  /**
   * Starts reading for a challenge, or reads again when a previous read failed.
   * @param challengeId challenge being authored
   * @param compositionVersion composition version of the challenge row; absent for a legacy one
   */
  open(challengeId: string, compositionVersion?: number | null): void {
    this.adoptable.set(compositionVersion != null);
    if (this.challengeId() !== challengeId) this.pending.set([]);
    this.challengeId.set(challengeId);
    this.started.set(true);
    if (this.capabilities.error()) this.capabilities.reload();
    if (this.composition.error()) this.composition.reload();
  }

  /** Reads the composition again, after a save or a rebase moved the baseline. */
  refresh(): void {
    if (this.started()) this.composition.reload();
  }

  /**
   * Reads the composition status again when the dialog opens, so whether the first composition is
   * still needed follows the repository instead of the read the page made on arrival. A read that
   * is still under way (the first one, right after {@link open}) already is that fresh read.
   */
  refreshStatus(): void {
    if (!this.started()) return;
    untracked(() => {
      if (!this.composition.isLoading()) this.composition.reload();
    });
  }

  /**
   * Starts reading the capability model the stack choice needs, or asks again when the last read
   * failed. The dialog calls it when it opens, and usually the same read is already under way.
   *
   * The caller is an `effect` that tracks what its dialog offers, so the failure is read untracked:
   * a failed read is not a reason for that effect to run again, and asking from inside it would
   * reload, fail and loop.
   */
  openStacks(): void {
    this.started.set(true);
    untracked(() => {
      if (this.capabilities.error()) this.capabilities.reload();
    });
  }

  /**
   * Asks the backend which files adding the component would create. Nothing is stored.
   * @param intent what the author asked for
   * @param refs refs of the baseline the editor holds
   * @param draftFiles every file of the draft
   * @returns the raw preview answer
   */
  preview(
    intent: ComponentAddIntent,
    refs: readonly TemplateRefExpectation[],
    draftFiles: readonly { readonly path: string; readonly content: string }[],
  ): Observable<ScaffoldPreviewWire> {
    const id = this.challengeId();
    if (!id) throw new Error('No challenge selected: call open() first');
    return this.http.post<ScaffoldPreviewWire>(
      `${challengeEndpoint(id)}/composition/scaffold-preview`,
      toScaffoldPreviewRequest(intent, refs, draftFiles),
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Asks the backend for the first composition document of a new draft. Nothing is stored.
   * @param refs refs of the baseline the editor holds
   * @param draftFiles every file of the draft
   * @returns the raw preview answer
   */
  initialPreview(
    refs: readonly TemplateRefExpectation[],
    draftFiles: readonly { readonly path: string; readonly content: string }[],
  ): Observable<ScaffoldPreviewWire> {
    const id = this.challengeId();
    if (!id) throw new Error('No challenge selected: call open() first');
    return this.http.post<ScaffoldPreviewWire>(
      `${challengeEndpoint(id)}/composition/initial-preview`,
      toInitialPreviewRequest(refs, draftFiles),
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Remembers a component whose files were merged into the draft, so the next one keeps clear of it
   * until the save makes the backend read it.
   * @param component id and root of the component
   */
  markAdded(component: ExistingComponentRef): void {
    this.pending.update(list => [...list, component]);
  }

  /** Forgets the unsaved components: the draft was saved, discarded or replaced. */
  clearAdded(): void {
    this.pending.set([]);
  }

  /**
   * Puts back the unsaved components a snapshot held, when an addition is undone.
   * @param list components that were pending before the addition
   */
  restoreAdded(list: readonly ExistingComponentRef[]): void {
    this.pending.set([...list]);
  }
}
