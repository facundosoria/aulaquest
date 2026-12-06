import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericDrawer,
  GenericSelect,
  GenericSwitch,
  GenericTabs,
  GenericTextarea,
  type GenericSelectOption,
  type GenericTabItem,
} from '@2026-p4-fe/ui';
import { PrerequisitePickerComponent } from '../../../roadmap/ui/prerequisite-picker/prerequisite-picker.component';
import type { PrerequisiteSection } from '../../../roadmap/domain/prerequisite-options';
import { isValidMinXp, parseMinXp } from '../../../roadmap/domain/rule-tree';
import type { Biome } from '../../../roadmap/data-access/roadmap/biomes';
import { BIOME_LABEL, SELECTABLE_BIOMES } from '../../../roadmap/ui/labels';

import { SectionResponse } from '../../data-access/section.models';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';

/** Editing mode for the section form modal. */
export type SectionFormMode = 'create' | 'edit';
export type SectionEntityKind = 'section' | 'subsection';

/** Normalized value emitted by the section form on submit. */
export interface SectionFormValue {
  title: string;
  description: string;
  isVisible: boolean;
  /** Units the student has to complete before this one; empty when none was picked. */
  prerequisiteIds?: string[];
  /** Optional minimum XP required to unlock the section or subsection. */
  minXp?: number;
  /** Look of the roadmap unit on the map; only when the form shows the map fields. */
  biome?: Biome;
}

type SectionFormTab = 'information' | 'prerequisites';

const TITLE_MAX_LENGTH = 200;
/** A roadmap unit's name, as the roadmap service accepts it. */
const MAP_TITLE_MIN_LENGTH = 3;
const MAP_TITLE_MAX_LENGTH = 80;
const DESCRIPTION_MAX_LENGTH = 1000;
const DEFAULT_BIOME: Biome = 'Forest';

/**
 * Presentational modal to create or edit a cohort section (US #2197 — T2).
 *
 * Validates the title locally (required, trimmed, up to 200 chars; 3 to 80 with the map fields,
 * which add the roadmap unit's biome), keeps the
 * entered data on server errors, and blocks the submit button while a request
 * is in flight. The parent owns the API call, submitting and requestError state.
 * Focus handling (first field on open, return to opener on close) is provided by
 * the UI Kit modal.
 */
@Component({
  selector: 'app-section-form-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericDrawer,
    GenericSelect,
    GenericSwitch,
    GenericTabs,
    GenericTextarea,
    NgTemplateOutlet,
    PrerequisitePickerComponent,
    TPipe,
  ],
  template: `
    @if (presentation() === 'drawer') {
      <generic-drawer
        [closeLabel]="'common.actions.close' | t"
        [open]="true"
        [title]="modalTitle()"
        [subtitle]="modalSubtitle()"
        size="lg"
        [dismissable]="!submitting()"
        (closed)="cancelled.emit()"
      >
        <ng-container [ngTemplateOutlet]="formBody" />
      </generic-drawer>
    } @else {
      <ng-container [ngTemplateOutlet]="formBody" />
    }

    <ng-template #formBody>
      <!-- On a page the steps are drawn beside its title, so the tabs only live in the drawer. -->
      @if (showPrerequisites() && presentation() === 'drawer') {
        <generic-tabs idPrefix="section-form" [tabs]="tabs()" [(activeId)]="activeTab" />
      }

      <form class="form" (submit)="submit($event)" novalidate>
        @if (requestError()) {
          <generic-callout tone="danger" [title]="errorTitle()">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        @if (activeTab() === 'prerequisites') {
          <section
            class="prerequisites"
            role="tabpanel"
            id="section-form-panel-prerequisites"
            aria-labelledby="section-form-tab-prerequisites"
          >
            <p class="hint">{{ 'courses.sectionForm.prerequisitesHint' | t }}</p>
            <generic-input
              class="xp-field"
              type="number"
              [stepper]="false"
              inputmode="numeric"
              [min]="0"
              [label]="'graphEditor.unlock.xpAria' | t"
              [placeholder]="'graphEditor.unlock.xpPlaceholder' | t"
              [hint]="'requirementsPicker.xpHint' | t"
              [error]="minXpError()"
              [value]="minXpText()"
              [disabled]="submitting()"
              (valueChange)="minXpText.set($event)"
            />
            <app-prerequisite-picker
              [label]="'courses.sectionForm.prerequisitesLabel' | t"
              [sections]="prerequisiteOptions()"
              [selected]="prerequisiteIds()"
              [selecting]="true"
              [startCollapsed]="true"
              (toggled)="togglePrerequisite($event)"
            />
          </section>
        } @else {
          <!-- The title is what the form asks for first: focus starts there. -->
          <generic-input
            cdkFocusInitial
            [label]="'courses.sectionForm.title' | t"
            [placeholder]="'courses.sectionForm.titlePlaceholder' | t"
            [maxlength]="titleMaxLength()"
            [hint]="titleHint()"
            [error]="titleError()"
            [disabled]="submitting()"
            [(value)]="title"
          />

          @if (showDescription()) {
            <generic-textarea
              [label]="'courses.sectionForm.description' | t"
              [placeholder]="'courses.sectionForm.descriptionPlaceholder' | t"
              [rows]="5"
              [showCount]="true"
              [maxLength]="descriptionMaxLength"
              [error]="descriptionError()"
              [disabled]="submitting()"
              [(value)]="description"
            />
          }

          @if (showMapFields()) {
            <generic-select
              [label]="'nodeWizard.sectionBiome' | t"
              [options]="biomeOptions()"
              [disabled]="submitting()"
              [(value)]="biomeValue"
            />
          }

          <generic-switch
            [label]="'courses.sectionForm.visible' | t"
            [disabled]="submitting()"
            [(checked)]="isVisible"
          />

          @if (presentation() === 'drawer') {
            <div class="actions">
              <generic-button
                type="button"
                variant="ghost"
                [disabled]="submitting()"
                (click)="cancelled.emit()"
              >
                {{ 'courses.common.cancel' | t }}
              </generic-button>
              <generic-button type="submit" variant="primary" [disabled]="submitting()">
                {{ submitLabel() }}
              </generic-button>
            </div>
          }
        }
      </form>
    </ng-template>
  `,
  styles: `
    /*
     * Text fields keep their height: dragging the corner made the drawer grow and hid the buttons.
     * TODO(ui-kit#303): expose a \`resize\` input on \`GenericTextarea\` instead of reaching into it.
     */
    generic-textarea ::ng-deep textarea {
      resize: none;
    }

    .form {
      display: grid;
      gap: 1rem;
    }

    .form p {
      margin: 0;
    }

    .prerequisites {
      display: grid;
      gap: 1rem;
    }

    .xp-field {
      max-width: 16rem;
    }

    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
      padding-top: 0.5rem;
    }

    @media (max-width: 32rem) {
      .actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionFormModalComponent {
  readonly mode = input<SectionFormMode>('create');
  /**
   * `drawer` is the side sheet with its own tabs and buttons; `inline` leaves the form inside a
   * page that draws the steps and the buttons itself and drives it through `goToStep` / `submit`.
   */
  readonly presentation = input<'drawer' | 'inline'>('drawer');
  readonly entityKind = input<SectionEntityKind>('section');
  /** Existing section to prefill the form when editing. */
  readonly section = input<SectionResponse | null>(null);
  readonly submitting = input(false);
  /** Whether to show the description field; false for roadmap-only units that store no description. */
  readonly showDescription = input(true);
  /** Offers the prerequisites tab: units the student completes before this one. */
  readonly showPrerequisites = input(false);
  /** Units that can be required, as the picker lists them. */
  readonly prerequisiteOptions = input<readonly PrerequisiteSection[]>([]);
  /** Initial minimum XP to prefill when editing with prerequisites enabled. */
  readonly initialMinXp = input<number | undefined>(undefined);
  /**
   * Adds the roadmap unit's map field (biome) and asks for the name the roadmap accepts (3 to 80
   * characters). Creating a section from the roadmap map turns it on; the Courses views do not.
   */
  readonly showMapFields = input(false);
  readonly biome = signal<Biome>(DEFAULT_BIOME);

  /** Biomes a unit can have (the ones the backend stores), by their translated name. */
  readonly biomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SELECTABLE_BIOMES.map(biome => ({
      value: biome,
      label: this.i18n.t(BIOME_LABEL[biome].label),
    }));
  });

  /** String bridge of the biome selector with the union. */
  get biomeValue(): string {
    return this.biome();
  }
  set biomeValue(value: string | undefined) {
    if (value && (SELECTABLE_BIOMES as readonly string[]).includes(value)) {
      this.biome.set(value as Biome);
    }
  }

  readonly activeTab = signal<SectionFormTab>('information');
  /** Units picked as prerequisites, in course order. */
  readonly prerequisiteIds = signal<readonly string[]>([]);
  /** Minimum XP as typed in the prerequisites step; blank means no minimum. */
  readonly minXpText = linkedSignal(() => {
    const initial = this.initialMinXp();
    return initial !== undefined ? String(initial) : '';
  });
  readonly parsedMinXp = computed(() => parseMinXp(this.minXpText()));
  readonly invalidMinXp = computed(() => {
    const parsed = this.parsedMinXp();
    return parsed !== undefined && !isValidMinXp(parsed);
  });
  readonly minXpError = computed(() => {
    this.i18n.lang();
    return this.invalidMinXp() ? this.i18n.t('requirementsPicker.xpInvalid') : '';
  });

  /** Tabs of the form; the rule only exists where the roadmap owns the section. */
  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const tabs: GenericTabItem[] = [
      { id: 'information', label: this.i18n.t('courses.sectionForm.tabs.information') },
    ];
    if (this.showPrerequisites()) {
      const xpCount = this.parsedMinXp() !== undefined && !this.invalidMinXp() ? 1 : 0;
      tabs.push({
        id: 'prerequisites',
        label: this.i18n.t('courses.sectionForm.tabs.prerequisites'),
        count: this.prerequisiteIds().length + xpCount,
      });
    }
    return tabs;
  });

  /** Adds or drops one unit of the rule. */
  togglePrerequisite(id: string): void {
    this.prerequisiteIds.update(ids =>
      ids.includes(id) ? ids.filter(x => x !== id) : [...ids, id],
    );
  }
  readonly requestError = input('');
  /** Starting value of «Visible para estudiantes» when creating; the roadmap editor starts it on. */
  readonly defaultVisible = input(false);

  readonly submitted = output<SectionFormValue>();
  readonly cancelled = output<void>();

  private readonly i18n = inject(I18nPort);

  // linkedSignal seeds from the section input (edit mode) and stays writable;
  // it only recomputes when section() changes, so user edits are never overwritten.
  readonly title = linkedSignal(() => this.section()?.title ?? '');
  readonly description = linkedSignal(() => this.section()?.description ?? '');
  readonly isVisible = linkedSignal(() => this.section()?.isVisible ?? this.defaultVisible());
  readonly hasSubmitted = signal(false);

  readonly titleMinLength = computed(() => (this.showMapFields() ? MAP_TITLE_MIN_LENGTH : 1));
  readonly titleMaxLength = computed(() =>
    this.showMapFields() ? MAP_TITLE_MAX_LENGTH : TITLE_MAX_LENGTH,
  );
  readonly titleHint = computed(() => `${this.title().length} / ${this.titleMaxLength()}`);
  protected readonly descriptionMaxLength = DESCRIPTION_MAX_LENGTH;

  readonly modalTitle = computed(() => {
    this.i18n.lang();
    const subsection = this.entityKind() === 'subsection';
    if (this.mode() === 'edit') {
      return this.i18n.t(
        subsection
          ? 'courses.sectionForm.titles.editSubsection'
          : 'courses.sectionForm.titles.editSection',
      );
    }
    return this.i18n.t(
      subsection
        ? 'courses.sectionForm.titles.newSubsection'
        : 'courses.sectionForm.titles.newSection',
    );
  });

  readonly modalSubtitle = computed(() => {
    this.i18n.lang();
    if (this.mode() === 'edit') return this.i18n.t('courses.sectionForm.subtitles.edit');
    if (this.entityKind() === 'section' && this.defaultVisible())
      return this.i18n.t('courses.sectionForm.subtitles.sectionVisible');
    return this.i18n.t(
      this.entityKind() === 'subsection'
        ? 'courses.sectionForm.subtitles.subsection'
        : 'courses.sectionForm.subtitles.section',
    );
  });

  readonly errorTitle = computed(() => {
    this.i18n.lang();
    const action = this.mode() === 'edit' ? 'errorEdit' : 'errorCreate';
    return this.i18n.t(`courses.sectionForm.${action}.${this.entityKind()}`);
  });

  readonly submitLabel = computed(() => {
    this.i18n.lang();
    if (this.submitting()) {
      return this.i18n.t(
        this.mode() === 'edit' ? 'courses.common.saving' : 'courses.sectionForm.creating',
      );
    }
    if (this.mode() === 'edit') return this.i18n.t('courses.sectionForm.saveChanges');
    return this.i18n.t(
      this.entityKind() === 'subsection'
        ? 'courses.sectionForm.createSubsection'
        : 'courses.sectionForm.createSection',
    );
  });

  readonly titleError = computed(() => {
    if (!this.hasSubmitted()) return '';
    this.i18n.lang();
    const title = this.title().trim();
    if (!title) return this.i18n.t('courses.sectionForm.errors.titleRequired');
    const min = this.titleMinLength();
    const max = this.titleMaxLength();
    if (this.showMapFields()) {
      return title.length >= min && title.length <= max
        ? ''
        : this.i18n.t('nodeWizard.nameRange', { min, max });
    }
    return title.length <= max
      ? ''
      : this.i18n.t('courses.sectionForm.errors.titleLength', { max });
  });

  readonly descriptionError = computed(() => {
    if (
      !this.showDescription() ||
      !this.hasSubmitted() ||
      this.description().length <= DESCRIPTION_MAX_LENGTH
    )
      return '';
    this.i18n.lang();
    return this.i18n.t('courses.sectionForm.errors.descriptionLength', {
      max: DESCRIPTION_MAX_LENGTH,
    });
  });

  /**
   * Whether the first step is complete, so the next one may be opened: a name that fits and a
   * description that fits. The strip of steps shows the later ones locked until then.
   */
  readonly canAdvance = computed(() => {
    const title = this.title().trim();
    return (
      title.length >= this.titleMinLength() &&
      title.length <= this.titleMaxLength() &&
      this.description().length <= DESCRIPTION_MAX_LENGTH
    );
  });

  /** Position of the step on screen among the tabs. */
  readonly stepIndex = computed(() => this.tabs().findIndex(tab => tab.id === this.activeTab()));
  readonly isLastStep = computed(() => this.stepIndex() === this.tabs().length - 1);

  /**
   * Goes to a step of the form. Going forward asks for what the first step needs (the title), as
   * the submit does: it shows what is missing and stays.
   */
  goToStep(id: string): void {
    const target = this.tabs().findIndex(tab => tab.id === id);
    if (target < 0) return;
    if (target > this.stepIndex()) {
      this.hasSubmitted.set(true);
      if (this.titleError() || this.descriptionError()) return;
    }
    this.activeTab.set(id as SectionFormTab);
  }

  next(): void {
    const next = this.tabs()[this.stepIndex() + 1];
    if (next) this.goToStep(next.id);
  }

  previous(): void {
    const previous = this.tabs()[this.stepIndex() - 1];
    if (previous) this.goToStep(previous.id);
  }

  submit(event?: Event): void {
    event?.preventDefault();
    this.hasSubmitted.set(true);
    if (this.titleError() || this.descriptionError()) {
      this.activeTab.set('information');
      return;
    }
    if (this.showPrerequisites() && this.invalidMinXp()) {
      this.activeTab.set('prerequisites');
      return;
    }

    const minXp = this.showPrerequisites() ? this.parsedMinXp() : undefined;
    this.submitted.emit({
      title: this.title().trim(),
      description: this.showDescription() ? this.description().trim() : '',
      isVisible: this.isVisible(),
      ...(this.prerequisiteIds().length > 0
        ? { prerequisiteIds: [...this.prerequisiteIds()] }
        : {}),
      ...(minXp !== undefined ? { minXp } : {}),
      ...(this.showMapFields() ? { biome: this.biome() } : {}),
    });
  }
}
