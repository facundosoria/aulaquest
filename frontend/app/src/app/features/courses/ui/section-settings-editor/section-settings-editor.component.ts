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
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';

import { EditorComponent, TINYMCE_SCRIPT_SRC } from '@tinymce/tinymce-angular';

import {
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericDropdown,
  GenericInput,
  GenericMenuItem,
  GenericSelect,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelectOption,
  GenericSwitch,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CONTENT_TITLE_MAX_LENGTH } from '../../data-access/course-content.models';
import {
  DEFAULT_SECTION_SETTINGS,
  SectionContentFormat,
  SectionDisplayStyle,
  SectionPresentationSettings,
  SectionResponse,
  SectionSettingsRequest,
} from '../../data-access/section.models';
import { CohortColorPickerComponent } from '../cohort-color-picker/cohort-color-picker.component';
import { contentActionItems } from '../section-content-actions/section-content-actions';
import { findTinyMceOverlayHost } from './tinymce-overlay-host';

/** Longest `description` the backend accepts (`@Size(max = 1000)`); rich HTML goes in `settings.content.html`. */
export const SECTION_DESCRIPTION_MAX_LENGTH = 1000;

/**
 * Plain-text summary for the 1000-char `description`. Sections saved before the split carry
 * their whole rich HTML there, so the tags are dropped and the text cut to the limit.
 */
function toPlainSummary(value: string): string {
  if (!/<[a-z!/]/i.test(value)) return value;
  // Block tags become spaces first, or textContent glues «<h2>A</h2><p>B</p>» into «AB».
  const spaced = value.replace(/<\/?(p|div|h[1-6]|li|br|tr|td|th|blockquote|pre)\b[^>]*>/gi, ' ');
  const text = new DOMParser().parseFromString(spaced, 'text/html').body.textContent ?? '';
  return text.replace(/\s+/g, ' ').trim().slice(0, SECTION_DESCRIPTION_MAX_LENGTH);
}

/** Complete editable value coordinated and persisted by the container page. */
export interface SectionEditorValue {
  title: string;
  description: string;
  isVisible: boolean;
  settings: SectionSettingsRequest;
}

/** Configuration options for the embedded TinyMCE rich text editor. */
export interface TinyMceEditorConfig {
  base_url: string;
  suffix: string;
  skin: string;
  content_css: string;
  height: number;
  min_height: number;
  menubar: string;
  plugins: string[];
  toolbar: string;
  toolbar_mode?: 'floating' | 'sliding' | 'scrolling' | 'wrap';
  browser_spellcheck?: boolean;
  contextmenu?: string;
  link_default_target?: string;
  paste_data_images?: boolean;
  promotion: boolean;
  branding: boolean;
  content_style: string;
  setup?: (editor: unknown) => void;
  [key: string]: unknown;
}

/** Presentational Moodle-inspired editor for core data and versioned section settings. */
@Component({
  selector: 'app-section-settings-editor',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericDropdown,
    GenericInput,
    GenericSegmented,
    GenericSelect,
    GenericSwitch,
    GenericTextarea,
    FormsModule,
    NgTemplateOutlet,
    EditorComponent,
    CohortColorPickerComponent,
    TPipe,
  ],
  providers: [{ provide: TINYMCE_SCRIPT_SRC, useValue: '/tinymce/tinymce.min.js' }],
  template: `
    <ng-template #titleField let-label>
      <generic-input
        [label]="label"
        [required]="true"
        [value]="title()"
        [maxlength]="titleMaxLength"
        [hint]="titleHint()"
        [error]="titleError()"
        [disabled]="saving()"
        (valueChange)="updateTitle($event)"
      />
    </ng-template>
    <ng-template #descriptionField let-label let-rows="rows">
      <generic-textarea
        [label]="label"
        [hint]="'courses.sectionEditor.summaryHelp' | t"
        [rows]="rows"
        [showCount]="true"
        [maxLength]="descriptionMaxLength"
        [disabled]="saving()"
        [value]="description()"
        [error]="descriptionError()"
        (valueChange)="setDescription($event)"
      />
    </ng-template>

    <section
      class="settings-editor"
      [class.embedded]="embedded()"
      [class.is-empty]="parts() === 'none'"
      [attr.aria-label]="'courses.sectionEditor.aria' | t"
    >
      @if (!embedded()) {
        <div class="editor-navigation" [attr.aria-label]="'courses.sectionEditor.aria' | t">
          <generic-dropdown
            [label]="'courses.contentActions.add' | t"
            [items]="addContentItems()"
            (itemSelect)="addContent.emit($event)"
          />
          <generic-dropdown
            [label]="'courses.sectionEditor.more' | t"
            [items]="moreItems()"
            align="right"
          />
        </div>
      }

      <form class="editor-form" (submit)="submit($event)" novalidate>
        @if (requestError()) {
          <generic-callout tone="danger" [title]="'courses.sectionEditor.saveErrorTitle' | t">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        @if (embedded()) {
          <!-- In the drawer: flat groups, as in the design; the host fills the access group. -->
          <div
            class="part"
            [hidden]="!shows('general')"
            [attr.role]="panelPrefix() ? 'tabpanel' : null"
            [attr.id]="panelPrefix() ? panelPrefix() + '-panel-general' : null"
            [attr.aria-labelledby]="panelPrefix() ? panelPrefix() + '-tab-general' : null"
          >
            <section class="group" [attr.aria-labelledby]="uid + '-data'">
              <h3 [id]="uid + '-data'" class="group-title">
                {{ 'courses.sectionEditor.dataGroup' | t }}
              </h3>
              <ng-container
                *ngTemplateOutlet="
                  titleField;
                  context: { $implicit: 'courses.sectionEditor.nameLabel' | t }
                "
              />
              <ng-container
                *ngTemplateOutlet="
                  descriptionField;
                  context: { $implicit: 'courses.sectionEditor.descriptionLabel' | t, rows: 5 }
                "
              />
            </section>

            <section class="group" [attr.aria-labelledby]="uid + '-access'">
              <h3 [id]="uid + '-access'" class="group-title">
                {{ 'courses.sectionEditor.accessGroup' | t }}
              </h3>
              <generic-select
                [label]="'courses.sectionEditor.visibilityLabel' | t"
                [options]="visibilityOptions()"
                [value]="isVisible() ? 'visible' : 'hidden'"
                [disabled]="saving()"
                (valueChange)="isVisible.set($event === 'visible')"
              />
              <ng-content select="[sectionAccess]" />
            </section>
          </div>
        } @else {
          <generic-disclosure
            [title]="'courses.sectionEditor.identification' | t"
            [summary]="'courses.sectionEditor.identificationHint' | t"
            [open]="true"
          >
            <div class="group-content">
              <ng-container
                *ngTemplateOutlet="
                  titleField;
                  context: { $implicit: 'courses.sectionForm.title' | t }
                "
              />
              <generic-switch
                [label]="'courses.sectionForm.visible' | t"
                [disabled]="saving()"
                [checked]="isVisible()"
                (checkedChange)="isVisible.set($event)"
              />
            </div>
          </generic-disclosure>

          <generic-disclosure
            [title]="'courses.sectionEditor.descriptionSection' | t"
            [summary]="'courses.sectionEditor.descriptionSectionHint' | t"
          >
            <div class="group-content">
              <ng-container
                *ngTemplateOutlet="
                  descriptionField;
                  context: { $implicit: 'courses.sectionEditor.summary' | t, rows: 3 }
                "
              />
            </div>
          </generic-disclosure>
        }

        <div
          class="part"
          [hidden]="!shows('content')"
          [attr.role]="panelPrefix() ? 'tabpanel' : null"
          [attr.id]="panelPrefix() ? panelPrefix() + '-panel-content' : null"
          [attr.aria-labelledby]="panelPrefix() ? panelPrefix() + '-tab-content' : null"
        >
          @if (contentMounted()) {
            <generic-disclosure
              [flush]="embedded()"
              [density]="embedded() ? 'compact' : 'comfortable'"
              [title]="'courses.sectionEditor.contentSection' | t"
              [summary]="'courses.sectionEditor.contentSectionHint' | t"
            >
              <div class="group-content">
                <generic-select
                  [label]="'courses.sectionEditor.format' | t"
                  [options]="formatOptions()"
                  [value]="contentFormat()"
                  [disabled]="saving()"
                  (valueChange)="setContentFormat($event)"
                />
                @if (contentFormat() === 'HTML') {
                  <div class="editor-mode-toolbar">
                    <label class="rich-text-label" for="section-content-editor">
                      {{ 'courses.sectionEditor.content' | t }}
                    </label>
                    <generic-segmented
                      size="sm"
                      [label]="'courses.sectionEditor.editorMode' | t"
                      [options]="editorModeOptions()"
                      [value]="editorMode()"
                      (valueChange)="setEditorMode($event)"
                    />
                  </div>
                  @if (editorMode() === 'code') {
                    <generic-textarea
                      id="section-content-code-editor"
                      [label]="'courses.sectionEditor.htmlCode' | t"
                      [disabled]="saving()"
                      [value]="contentHtml()"
                      (valueChange)="contentHtml.set($event)"
                      [rows]="14"
                    />
                  } @else {
                    <editor
                      id="section-content-editor"
                      licenseKey="gpl"
                      [disabled]="saving()"
                      [init]="editorConfig"
                      [ngModel]="contentHtml()"
                      [ngModelOptions]="{ standalone: true }"
                      (ngModelChange)="contentHtml.set($event)"
                    />
                  }
                  <p class="field-help">
                    {{
                      (editorMode() === 'code'
                        ? 'courses.sectionEditor.codeHelp'
                        : 'courses.sectionEditor.descriptionHelp'
                      ) | t
                    }}
                  </p>
                } @else {
                  <generic-textarea
                    id="section-content-editor"
                    [label]="'courses.sectionEditor.content' | t"
                    [disabled]="saving()"
                    [value]="contentHtml()"
                    (valueChange)="contentHtml.set($event)"
                    [rows]="12"
                  />
                  <p class="field-help">
                    {{
                      (contentFormat() === 'MARKDOWN'
                        ? 'courses.sectionEditor.markdownHelp'
                        : 'courses.sectionEditor.plainTextHelp'
                      ) | t
                    }}
                  </p>
                }
              </div>
            </generic-disclosure>

            <generic-disclosure
              [flush]="embedded()"
              [density]="embedded() ? 'compact' : 'comfortable'"
              [title]="'courses.sectionEditor.presentation' | t"
              [summary]="'courses.sectionEditor.presentationHint' | t"
            >
              <div class="group-content">
                <generic-select
                  class="design-field"
                  [label]="'courses.sectionEditor.design' | t"
                  [options]="displayOptions()"
                  [value]="displayStyle()"
                  [disabled]="saving()"
                  (valueChange)="setDisplayStyle($event)"
                />

                <div class="color-field">
                  <div class="color-header">
                    <span class="rich-text-label">
                      {{ 'courses.sectionEditor.accentColor' | t }}
                    </span>
                  </div>
                  <app-cohort-color-picker
                    [showPreview]="false"
                    [disabled]="saving()"
                    [(color)]="accentColor"
                  />
                </div>
                <div class="switch-grid">
                  <generic-switch
                    [label]="'courses.sectionEditor.collapsible' | t"
                    [disabled]="saving()"
                    [checked]="collapsible()"
                    (checkedChange)="setCollapsible($event)"
                  />
                  <generic-switch
                    [label]="'courses.sectionEditor.collapsedByDefault' | t"
                    [disabled]="saving() || !collapsible()"
                    [checked]="collapsedByDefault()"
                    (checkedChange)="collapsedByDefault.set($event)"
                  />
                  <generic-switch
                    [label]="'courses.sectionEditor.showDescription' | t"
                    [disabled]="saving()"
                    [checked]="showDescription()"
                    (checkedChange)="showDescription.set($event)"
                  />
                  <generic-switch
                    [label]="'courses.sectionEditor.showActivityCount' | t"
                    [disabled]="saving()"
                    [checked]="showActivityCount()"
                    (checkedChange)="showActivityCount.set($event)"
                  />
                </div>
                <div class="inherit-row">
                  <generic-button
                    type="button"
                    variant="secondary"
                    size="sm"
                    [disabled]="saving() || inheriting() || subsectionCount() === 0"
                    (click)="inheritPresentation.emit(currentSettings().presentation)"
                  >
                    {{ 'courses.sectionEditor.inheritPresentation' | t }}
                  </generic-button>
                  <p class="field-help" aria-live="polite">
                    @if (inheritFeedback(); as feedback) {
                      <span [class.inherit-error]="feedback.error">{{ feedback.text }}</span>
                    } @else {
                      {{
                        (subsectionCount() === 0
                          ? 'courses.sectionEditor.inheritPresentationNoChildren'
                          : 'courses.sectionEditor.inheritPresentationHint'
                        ) | t
                      }}
                    }
                  </p>
                </div>
              </div>
            </generic-disclosure>
            <ng-content select="[sectionExtra]" />
          }
        </div>

        @if (!embedded()) {
          <div class="actions">
            <generic-button
              type="button"
              variant="ghost"
              [disabled]="saving()"
              (click)="cancelled.emit()"
            >
              {{ 'courses.common.cancel' | t }}
            </generic-button>
            <generic-button type="submit" variant="primary" [disabled]="saving()">
              {{ (saving() ? 'courses.common.saving' : 'courses.sectionForm.saveChanges') | t }}
            </generic-button>
          </div>
        }
      </form>
    </section>
  `,
  styles: `
    :host {
      display: block;
    }
    .settings-editor {
      padding: 1.25rem;
      border: 1px solid var(--tpi-border);
      border-radius: 12px;
      background: var(--tpi-surface);
    }
    /* In a drawer the drawer is the container: no card of its own. */
    .settings-editor.embedded {
      padding: 0;
      border: 0;
      border-radius: 0;
      background: none;
    }
    /* The flush head of the kit keeps 8px on each side, so its title sat inside the edge the fields
       start at. Relies on the kit's inner markup; TODO: ask the kit for a flush disclosure without
       side padding (no ui-kit issue yet) and drop this rule. */
    .settings-editor.embedded ::ng-deep generic-disclosure .shell.flush > .head {
      padding-inline: 0;
    }
    .settings-editor.embedded .inherit-row {
      justify-items: end;
    }
    .settings-editor.embedded .inherit-row .field-help {
      text-align: right;
    }
    .settings-editor.is-empty {
      display: none;
    }
    .editor-navigation {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 0.5rem;
      margin: -0.35rem 0 1.25rem;
      padding-bottom: 0.75rem;
      border-bottom: 2px solid var(--tpi-border);
    }
    .editor-form {
      display: grid;
      gap: 1rem;
    }
    .editor-form > generic-callout p,
    .field-help {
      margin: 0;
    }
    .rich-text-label {
      display: block;
      margin-bottom: -0.5rem;
      color: var(--tpi-text);
      font-size: 0.85rem;
      font-weight: 600;
    }
    .editor-mode-toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      margin-top: 0.25rem;
      margin-bottom: -0.25rem;
    }
    .field-help {
      margin-top: 0.25rem;
      color: var(--tpi-text-secondary);
      font-size: 0.78rem;
      line-height: 1.45;
    }
    .group-content {
      display: grid;
      gap: 1rem;
    }
    .group,
    .part {
      display: grid;
      gap: 1rem;
    }
    .part[hidden] {
      display: none;
    }
    .group-title {
      margin: 0;
      color: var(--tpi-text);
      font-size: var(--fs-body);
      font-weight: 700;
    }
    .switch-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 1rem;
    }
    .design-field {
      width: 100%;
    }
    .color-field {
      display: grid;
      gap: 0.75rem;
      width: 100%;
    }
    .color-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }
    .inherit-row {
      display: grid;
      justify-items: start;
      gap: 0.35rem;
    }
    .inherit-error {
      color: var(--tpi-danger);
    }
    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
    }
    @media (max-width: 720px) {
      .editor-navigation,
      .switch-grid {
        grid-template-columns: 1fr;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionSettingsEditorComponent {
  readonly section = input.required<SectionResponse>();
  readonly saving = input(false);
  readonly requestError = input('');
  /** Inside a drawer: it keeps the form only, and the host draws the single save/cancel footer. */
  readonly embedded = input(false);
  /**
   * Which part of the form a drawer shows now, one per tab. The rest stays in the DOM, hidden, so
   * what was typed (and the rich text editor) survives a tab change.
   */
  readonly parts = input<'all' | 'general' | 'content' | 'none'>('all');
  /** Id prefix of the host's tab bar: the parts then are its tab panels. */
  readonly panelPrefix = input<string | null>(null);
  private static nextId = 0;
  /** Distinguishes the ids of one editor from another's. */
  protected readonly uid = `section-editor-${SectionSettingsEditorComponent.nextId++}`;
  /**
   * The content part (rich text editor included) is built the first time it is shown and kept after
   * that, so TinyMCE never starts inside a hidden container and still keeps its state afterwards.
   */
  protected readonly contentMounted = linkedSignal<boolean, boolean>({
    source: () => this.shows('content'),
    computation: (shown, previous) => shown || (previous?.value ?? false),
  });
  protected shows(part: 'general' | 'content'): boolean {
    return this.parts() === 'all' || this.parts() === part;
  }
  /** Subsections inside this one, at any depth: the presentation button needs at least one. */
  readonly subsectionCount = input(0);
  /** While the host copies the presentation to the subsections. */
  readonly inheriting = input(false);
  /** Result of the last copy, shown under its button in place of the hint. */
  readonly inheritFeedback = input<{ text: string; error: boolean } | null>(null);
  /** The presentation as the form has it now, for the host to copy to every subsection. */
  readonly inheritPresentation = output<SectionPresentationSettings>();
  readonly saved = output<SectionEditorValue>();
  readonly cancelled = output<void>();
  readonly addContent = output<GenericMenuItem>();

  private readonly i18n = inject(I18nPort);

  readonly title = linkedSignal(() => this.section().title);
  readonly description = linkedSignal(() => toPlainSummary(this.section().description ?? ''));
  /** Rich HTML body, including content migrated from legacy HTML descriptions. */
  readonly contentHtml = linkedSignal(() => {
    const savedHtml = this.section().settings.content.html || '';
    if (savedHtml) return savedHtml;
    const description = this.section().description ?? '';
    return /<[a-z!/]/i.test(description) ? description : '';
  });
  readonly contentFormat = linkedSignal<SectionContentFormat>(
    () => this.section().settings.content.format ?? 'HTML',
  );
  readonly editorMode = signal<'visual' | 'code'>('visual');
  readonly editorModeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'visual', label: this.i18n.t('courses.sectionEditor.modeVisual') },
      { value: 'code', label: this.i18n.t('courses.sectionEditor.modeCode') },
    ];
  });
  setEditorMode(value: string): void {
    if (value === 'visual' || value === 'code') {
      this.editorMode.set(value);
    }
  }
  readonly isVisible = linkedSignal(() => this.section().isVisible);
  readonly titleMaxLength = CONTENT_TITLE_MAX_LENGTH;
  readonly titleHint = computed(() => `${this.title().length} / ${this.titleMaxLength}`);
  readonly titleError = signal('');
  readonly descriptionError = signal('');
  readonly descriptionMaxLength = SECTION_DESCRIPTION_MAX_LENGTH;
  readonly displayStyle = linkedSignal<SectionDisplayStyle>(
    () => this.section().settings.presentation.displayStyle,
  );
  readonly accentColor = linkedSignal(() => {
    const raw = this.section().settings.presentation.accentColor;
    return !raw ||
      raw.toLowerCase() === DEFAULT_SECTION_SETTINGS.presentation.accentColor.toLowerCase()
      ? ''
      : raw;
  });
  readonly collapsedByDefault = linkedSignal(
    () => this.section().settings.presentation.collapsedByDefault,
  );
  readonly collapsible = linkedSignal(() => this.section().settings.presentation.collapsible);
  readonly showDescription = linkedSignal(
    () => this.section().settings.presentation.showDescription,
  );
  readonly showActivityCount = linkedSignal(
    () => this.section().settings.presentation.showActivityCount,
  );

  readonly addContentItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return contentActionItems(true, key => this.i18n.t(key), true);
  });
  readonly moreItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const items: [string, string][] = [
      ['permissions', 'permissions'],
      ['cohorts', 'cohorts'],
      ['filters', 'filters'],
      ['restore', 'restore'],
      ['learning-plans', 'learningPlans'],
      ['competencies', 'competencies'],
      ['content-bank', 'contentBank'],
    ];
    return items.map(([id, key]) => ({
      id,
      label: this.i18n.t(`courses.sectionEditor.moreItems.${key}`),
      disabled: true,
    }));
  });
  readonly visibilityOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'visible', label: this.i18n.t('courses.sectionEditor.visibilityVisible') },
      { value: 'hidden', label: this.i18n.t('courses.sectionEditor.visibilityHidden') },
    ];
  });
  readonly formatOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    // PLAIN_TEXT is not offered for new content, but a section that already has it must keep a
    // matching option instead of handing the select a value it does not list.
    const formats: SectionContentFormat[] = ['HTML', 'MARKDOWN'];
    if (this.section().settings.content.format === 'PLAIN_TEXT') formats.push('PLAIN_TEXT');
    return formats.map(value => ({
      value,
      label: this.i18n.t(`courses.sectionEditor.formatOptions.${value}`),
    }));
  });
  readonly displayOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return (['CARD', 'BANNER', 'COMPACT', 'PAINTED'] as const).map(value => ({
      value,
      label: this.i18n.t(`courses.sectionEditor.displayOptions.${value}`),
    }));
  });
  readonly editorConfig: TinyMceEditorConfig = {
    base_url: '/tinymce',
    suffix: '.min',
    skin: 'oxide-dark',
    content_css: 'dark',
    height: 380,
    min_height: 300,
    menubar: 'edit view insert format tools table help',
    setup: (editor: unknown) => {
      const ed = editor as {
        on: (event: string, callback: () => void) => void;
        getElement: () => HTMLElement;
      };
      let observer: MutationObserver | null = null;
      const resolveContainer = (): HTMLElement | null => {
        const elm = ed.getElement();
        return elm ? findTinyMceOverlayHost(elm) : null;
      };
      const moveAuxToDialog = (): void => {
        const container = resolveContainer();
        if (!container) return;
        document.querySelectorAll<HTMLElement>('.tox-tinymce-aux').forEach(aux => {
          if (!container.contains(aux)) {
            container.appendChild(aux);
          }
        });
      };
      ed.on('init', () => {
        moveAuxToDialog();
        observer = new MutationObserver(() => moveAuxToDialog());
        observer.observe(document.body, { childList: true });
      });
      ed.on('OpenWindow', moveAuxToDialog);
      ed.on('remove', () => {
        if (observer) {
          observer.disconnect();
          observer = null;
        }
      });
    },
    plugins: [
      'advlist',
      'anchor',
      'autolink',
      'charmap',
      'code',
      'codesample',
      'directionality',
      'emoticons',
      'fullscreen',
      'help',
      'insertdatetime',
      'link',
      'lists',
      'nonbreaking',
      'pagebreak',
      'preview',
      'searchreplace',
      'table',
      'visualblocks',
      'visualchars',
      'wordcount',
    ],
    toolbar:
      'undo redo | blocks | bold italic underline strikethrough | forecolor backcolor | ' +
      'alignleft aligncenter alignright alignjustify | bullist numlist outdent indent | ' +
      'link table codesample charmap emoticons | removeformat preview code fullscreen help',
    toolbar_mode: 'sliding',
    browser_spellcheck: true,
    contextmenu: 'link table',
    link_default_target: '_blank',
    paste_data_images: false,
    promotion: false,
    branding: false,
    extended_valid_elements: 'button[type|class|id|name|value|disabled],span[*],div[*]',
    custom_elements: 'button',
    content_style:
      'html { background: #121316; } ' +
      'body { background: #121316; color: #f4f4f5; font-family: var(--font-body, system-ui, sans-serif); ' +
      'font-size: 16px; line-height: 1.6; min-height: 100%; padding: 12px; } ' +
      'a { color: #00e5ff; } ' +
      'blockquote { border-left: 3px solid #00e5ff; color: #c5c7ce; margin-left: 0; padding-left: 16px; } ' +
      'pre { background: #0b0c0e; border: 1px solid #34373d; border-radius: 6px; color: #f4f4f5; padding: 12px; } ' +
      'code { background: #0b0c0e; color: #ffb020; padding: 2px 4px; } ' +
      'table, th, td { border-color: #4a4e57; } th { background: #24262b; } ' +
      'hr { border-color: #34373d; }',
  };

  setDescription(value: string): void {
    this.description.set(value);
    this.descriptionError.set(
      value.length > SECTION_DESCRIPTION_MAX_LENGTH
        ? this.i18n.t('courses.sectionForm.errors.descriptionLength', {
            max: SECTION_DESCRIPTION_MAX_LENGTH,
          })
        : '',
    );
  }

  updateTitle(value: string): void {
    this.title.set(value);
    this.titleError.set(
      value.length > this.titleMaxLength
        ? this.i18n.t('courses.sectionForm.errors.titleLength', { max: this.titleMaxLength })
        : '',
    );
  }

  setDisplayStyle(value: string): void {
    if (value === 'CARD' || value === 'BANNER' || value === 'COMPACT' || value === 'PAINTED') {
      this.displayStyle.set(value);
    }
  }

  setContentFormat(value: string): void {
    if (value === 'HTML' || value === 'MARKDOWN' || value === 'PLAIN_TEXT') {
      this.contentFormat.set(value);
    }
  }

  setCollapsible(value: boolean): void {
    this.collapsible.set(value);
    if (!value) this.collapsedByDefault.set(false);
  }

  /**
   * Whether the form differs from the saved section, so leaving would lose work. The rich body is
   * compared without the whitespace between tags, which the editor may reformat on load.
   */
  readonly hasChanges = computed(() => {
    const saved = this.section();
    const presentation = saved.settings.presentation;
    const savedHtml = saved.settings.content.html || '';
    const savedBody =
      savedHtml || (/<[a-z!/]/i.test(saved.description ?? '') ? (saved.description ?? '') : '');
    return (
      this.title() !== saved.title ||
      this.description() !== toPlainSummary(saved.description ?? '') ||
      comparableHtml(this.contentHtml()) !== comparableHtml(savedBody) ||
      this.contentFormat() !== (saved.settings.content.format ?? 'HTML') ||
      this.isVisible() !== saved.isVisible ||
      this.displayStyle() !== presentation.displayStyle ||
      this.accentColor().trim().toLowerCase() !==
        (presentation.accentColor?.toLowerCase() ===
        DEFAULT_SECTION_SETTINGS.presentation.accentColor.toLowerCase()
          ? ''
          : (presentation.accentColor?.trim().toLowerCase() ?? '')) ||
      this.collapsedByDefault() !== presentation.collapsedByDefault ||
      this.collapsible() !== presentation.collapsible ||
      this.showDescription() !== presentation.showDescription ||
      this.showActivityCount() !== presentation.showActivityCount
    );
  });

  submit(event: SubmitEvent): void {
    event.preventDefault();
    const value = this.collect();
    if (value) this.saved.emit(value);
  }

  /**
   * Current form value, or `null` while the title or the description is invalid. The drawer that
   * embeds the form uses it for its single save button.
   */
  collect(): SectionEditorValue | null {
    const title = this.title().trim();
    if (!title) {
      this.titleError.set(this.i18n.t('courses.sectionForm.errors.titleRequired'));
      return null;
    }
    if (title.length > this.titleMaxLength) {
      this.titleError.set(
        this.i18n.t('courses.sectionForm.errors.titleLength', { max: this.titleMaxLength }),
      );
      return null;
    }
    this.titleError.set('');
    const description = this.description().trim();
    if (description.length > SECTION_DESCRIPTION_MAX_LENGTH) {
      this.descriptionError.set(
        this.i18n.t('courses.sectionForm.errors.descriptionLength', {
          max: SECTION_DESCRIPTION_MAX_LENGTH,
        }),
      );
      return null;
    }
    this.descriptionError.set('');
    return {
      title,
      description,
      isVisible: this.isVisible(),
      settings: this.currentSettings(),
    };
  }

  protected currentSettings(): SectionSettingsRequest {
    return {
      schemaVersion: 1,
      content: {
        format: this.contentFormat(),
        // Backend accepts empty string for sections without introductory body text (DEFAULT_SECTION_SETTINGS.content.html = '').
        html: this.contentHtml().trim(),
      },
      presentation: {
        displayStyle: this.displayStyle(),
        accentColor: this.accentColor() || DEFAULT_SECTION_SETTINGS.presentation.accentColor,
        // Not editable: no screen shows it, but the request still requires it.
        icon: this.section().settings.presentation.icon || 'book',
        collapsedByDefault: this.collapsedByDefault(),
        collapsible: this.collapsible(),
        showDescription: this.showDescription(),
        showActivityCount: this.showActivityCount(),
      },
      navigation: this.section().settings.navigation,
      studentExperience: this.section().settings.studentExperience,
    };
  }
}

/** HTML without the whitespace around and between tags, to compare two bodies by their content. */
function comparableHtml(html: string): string {
  return html.replace(/>\s+</g, '><').trim();
}
