import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericModal,
  GenericOptionCard,
  GenericOptionCards,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  GradingPlanTemplate,
  PLAN_TEMPLATE_NAME_MAX_LENGTH,
  normalizedTemplateName,
  planTemplateKey,
} from '../../data-access/grading-plan-templates.models';

/**
 * What the dialog is open for: saving the plan as a template, managing (deleting) the templates,
 * or choosing another starting point (a ready-made level or a template).
 */
export type TemplateDialogMode = 'save' | 'manage' | 'start';

/**
 * The professor's templates and the starting point of the plan, in one small modal.
 *
 * - `save` asks for the name under which the plan being edited is stored. A name the professor
 *   already uses is said before sending, and the main button then names what it does: replace
 *   that template. It cannot be dismissed while the request runs.
 * - `manage` lists the templates of the language; deleting one is confirmed inline, in the same
 *   dialog (never a second overlay on top of it).
 * - `start` offers the ready-made levels and the templates as the new starting point; replacing
 *   edited evaluations is confirmed inline too.
 */
@Component({
  selector: 'app-grading-plan-template-dialog',
  imports: [
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericModal,
    GenericOptionCards,
    GenericTabs,
    NgTemplateOutlet,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [size]="mode() === 'start' ? 'lg' : 'sm'"
      [open]="open()"
      [dismissable]="!busy() && removingId() === null"
      [title]="titleKey() | t"
      [subtitle]="subtitleKey() ? (subtitleKey() | t) : ''"
      [closeLabel]="'common.actions.close' | t"
      (closed)="closed.emit()"
    >
      <div class="dialog">
        @switch (mode()) {
          @case ('save') {
            <p class="description">
              {{ 'rubricAuthoring.gradingPlan.templates.dialog.description' | t }}
            </p>
            @if (invalid()) {
              <generic-callout tone="warning" density="compact">
                <p>{{ 'rubricAuthoring.gradingPlan.templates.invalidReason' | t }}</p>
              </generic-callout>
            }
            <generic-input
              autocomplete="off"
              [label]="'rubricAuthoring.gradingPlan.templates.dialog.name' | t"
              [required]="true"
              [maxlength]="maxLength"
              [disabled]="busy()"
              [error]="nameError() ? (nameError() | t: { language: clashLanguage() ?? '' }) : ''"
              [(value)]="name"
            />
            @if (capReached()) {
              <generic-callout tone="warning" density="compact">
                <p>{{ 'rubricAuthoring.gradingPlan.templates.dialog.capReached' | t }}</p>
              </generic-callout>
            }
            @if (overwriting()) {
              <generic-callout tone="warning" density="compact">
                <p>{{ 'rubricAuthoring.gradingPlan.templates.dialog.overwrite' | t }}</p>
              </generic-callout>
            }
            @if (failure(); as key) {
              <generic-callout tone="danger" density="compact">
                <p>{{ key | t }}</p>
              </generic-callout>
            }
          }
          @case ('manage') {
            <ng-container
              [ngTemplateOutlet]="templateList"
              [ngTemplateOutletContext]="{ use: false }"
            />
          }
          @case ('start') {
            <generic-tabs
              idPrefix="grading-plan-start"
              [tabs]="startTabs()"
              [(activeId)]="startTab"
            />
            @if (startTab() === 'levels') {
              @if (levels().length > 0) {
                <generic-option-cards
                  name="grading-plan-start-level"
                  [label]="'rubricAuthoring.gradingPlan.start.levels' | t"
                  [options]="levels()"
                  [value]="pickedLevel()"
                  (valueChange)="pickedLevel.set($event ?? '')"
                />
              } @else {
                <p class="description">
                  {{ 'rubricAuthoring.gradingPlan.firstRun.noLevels' | t }}
                </p>
              }
            } @else {
              <ng-container
                [ngTemplateOutlet]="templateList"
                [ngTemplateOutletContext]="{ use: true }"
              />
            }
            @if (pendingStart() !== null) {
              <generic-callout
                tone="warning"
                density="compact"
                [title]="'rubricAuthoring.preset.replaceConfirm.title' | t"
              >
                <p>{{ 'rubricAuthoring.preset.replaceConfirm.message' | t }}</p>
                <div action class="inline-actions">
                  <generic-button variant="ghost" size="sm" (click)="cancelStart.emit()">
                    {{ 'common.actions.cancel' | t }}
                  </generic-button>
                  <generic-button variant="danger" size="sm" (click)="confirmStart.emit()">
                    {{ 'rubricAuthoring.preset.replaceConfirm.confirm' | t }}
                  </generic-button>
                </div>
              </generic-callout>
            }
          }
        }
      </div>
      <div footer class="footer">
        @switch (mode()) {
          @case ('save') {
            <generic-button variant="ghost" [disabled]="busy()" (click)="closed.emit()">
              {{ 'common.actions.cancel' | t }}
            </generic-button>
            <generic-button
              [variant]="overwriting() ? 'danger' : 'primary'"
              [disabled]="busy() || blocked()"
              (click)="submit()"
            >
              {{ confirmLabel() | t }}
            </generic-button>
          }
          @case ('start') {
            <generic-button variant="ghost" (click)="closed.emit()">
              {{ 'common.actions.cancel' | t }}
            </generic-button>
            @if (startTab() === 'levels') {
              <generic-button
                variant="primary"
                [disabled]="pickedLevel() === '' || pendingStart() !== null"
                (click)="chooseStart.emit(pickedLevel())"
              >
                {{ 'rubricAuthoring.gradingPlan.start.useLevel' | t }}
              </generic-button>
            }
          }
          @default {
            <span></span>
            <generic-button
              variant="secondary"
              [disabled]="removingId() !== null"
              (click)="closed.emit()"
            >
              {{ 'common.actions.close' | t }}
            </generic-button>
          }
        }
      </div>
    </generic-modal>

    <ng-template #templateList let-use="use">
      @if (loadFailed()) {
        <generic-callout
          tone="warning"
          density="compact"
          [live]="false"
          [title]="'rubricAuthoring.gradingPlan.templates.loadError' | t"
        >
          <generic-button action variant="ghost" size="sm" (click)="retry.emit()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      <ul class="template-list">
        @for (template of templates(); track template.templateId) {
          <li class="template-row">
            <span class="template-name">{{ template.name }}</span>
            @if (use) {
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="pendingStart() !== null"
                (click)="chooseStart.emit(templateKey(template.templateId))"
              >
                {{ 'rubricAuthoring.gradingPlan.start.useTemplate' | t }}
              </generic-button>
            } @else {
              <generic-button
                variant="ghost"
                size="sm"
                destructive
                icon="trash"
                [ariaLabel]="
                  'rubricAuthoring.gradingPlan.templates.manage.delete' | t: { name: template.name }
                "
                [disabled]="removingId() !== null || deleteTarget() !== null"
                (click)="askDelete.emit(template)"
              >
                {{ 'common.actions.delete' | t }}
              </generic-button>
            }
          </li>
        } @empty {
          @if (!loadFailed()) {
            <li class="description">{{ 'rubricAuthoring.gradingPlan.start.noTemplates' | t }}</li>
          }
        }
      </ul>
      @if (!use && deleteTarget(); as target) {
        <generic-callout tone="danger" density="compact" [title]="deleteTitle()">
          <p>{{ 'rubricAuthoring.gradingPlan.templates.manage.deleteMessage' | t }}</p>
          <div action class="inline-actions">
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="removingId() !== null"
              (click)="cancelDelete.emit()"
            >
              {{ 'common.actions.cancel' | t }}
            </generic-button>
            <generic-button
              variant="danger"
              size="sm"
              [disabled]="removingId() !== null"
              (click)="confirmDelete.emit(target)"
            >
              {{
                (removingId() !== null ? 'common.actions.deleting' : 'common.actions.delete') | t
              }}
            </generic-button>
          </div>
        </generic-callout>
      }
    </ng-template>
  `,
  styleUrl: './grading-plan-template-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanTemplateDialogComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  readonly open = input(false);
  readonly mode = input<TemplateDialogMode>('save');
  /** A save is in flight: the dialog cannot be closed and nothing can be sent again. */
  readonly busy = input(false);
  /** The plan has problems: it cannot be stored as a template until they are fixed. */
  readonly invalid = input(false);
  /** The name is one the professor already uses, so sending replaces that template. */
  readonly overwriting = input(false);
  /** i18n key of the sentence that explains why the last save failed. */
  readonly failure = input<string | null>(null);
  /** Language of another template that already uses the typed name; null when none does. */
  readonly clashLanguage = input<string | null>(null);
  /** The professor has the most templates there can be and this name would add one more. */
  readonly capReached = input(false);
  /** What the professor typed. The parent keeps it, so it survives a failed save. */
  readonly name = model('');
  /** The professor's templates of this language. */
  readonly templates = input<readonly GradingPlanTemplate[]>([]);
  /** The list of templates could not be read. */
  readonly loadFailed = input(false);
  /** The template being deleted right now. */
  readonly removingId = input<string | null>(null);
  /** The template whose delete waits for the professor's answer. */
  readonly deleteTarget = input<GradingPlanTemplate | null>(null);
  /** One card per ready-made level (start mode). */
  readonly levels = input<GenericOptionCard[]>([]);
  /** The starting point that waits for the professor to accept losing their edits. */
  readonly pendingStart = input<string | null>(null);
  /** Tab of the start mode: the levels or the professor's templates. */
  readonly startTab = model<'levels' | 'mine'>('levels');

  /** The name to store (trimmed), once it passes the checks. */
  readonly save = output<string>();
  readonly closed = output<void>();
  readonly retry = output<void>();
  readonly askDelete = output<GradingPlanTemplate>();
  readonly confirmDelete = output<GradingPlanTemplate>();
  readonly cancelDelete = output<void>();
  /** A level id or a template key, picked as the new starting point. */
  readonly chooseStart = output<string>();
  readonly confirmStart = output<void>();
  readonly cancelStart = output<void>();

  protected readonly maxLength = PLAN_TEMPLATE_NAME_MAX_LENGTH;
  protected readonly templateKey = planTemplateKey;

  /** The level picked in the start mode; starts over each time the dialog opens. */
  protected readonly pickedLevel = linkedSignal<boolean, string>({
    source: this.open,
    computation: () => '',
  });

  /** The error appears on the first try to send, never while the professor is still typing. */
  private readonly attempted = linkedSignal<boolean, boolean>({
    source: this.open,
    computation: () => false,
  });

  protected readonly titleKey = computed(() => {
    switch (this.mode()) {
      case 'manage':
        return 'rubricAuthoring.gradingPlan.templates.manage.title';
      case 'start':
        return 'rubricAuthoring.gradingPlan.start.dialogTitle';
      default:
        return 'rubricAuthoring.gradingPlan.templates.dialog.title';
    }
  });
  protected readonly subtitleKey = computed(() =>
    this.mode() === 'start'
      ? 'rubricAuthoring.gradingPlan.start.dialogSubtitle'
      : this.mode() === 'manage'
        ? 'rubricAuthoring.gradingPlan.templates.manage.subtitle'
        : '',
  );

  protected readonly startTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'levels', label: this.i18n.t('rubricAuthoring.gradingPlan.start.levels') },
      { id: 'mine', label: this.i18n.t('rubricAuthoring.gradingPlan.start.mine') },
    ];
  });

  protected readonly deleteTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.gradingPlan.templates.manage.deleteTitle', {
      name: this.deleteTarget()?.name ?? '',
    });
  });

  /** A name that cannot be sent: used in another language, no room, or a plan with problems. */
  protected readonly blocked = computed(
    () => this.clashLanguage() !== null || this.capReached() || this.invalid(),
  );

  protected readonly nameError = computed(() => {
    if (this.clashLanguage() !== null) {
      return 'rubricAuthoring.gradingPlan.templates.dialog.clash';
    }
    const length = normalizedTemplateName(this.name()).length;
    if (!this.attempted() && length <= this.maxLength) return '';
    if (length === 0) return 'rubricAuthoring.gradingPlan.templates.dialog.required';
    return length > this.maxLength ? 'rubricAuthoring.gradingPlan.templates.dialog.tooLong' : '';
  });

  protected readonly confirmLabel = computed(() => {
    if (this.busy()) return 'common.actions.saving';
    return this.overwriting()
      ? 'rubricAuthoring.gradingPlan.templates.dialog.replace'
      : 'rubricAuthoring.gradingPlan.templates.dialog.save';
  });

  protected submit(): void {
    if (this.busy()) return;
    this.attempted.set(true);
    if (this.blocked()) {
      this.focusInvalidField();
      return;
    }
    const name = normalizedTemplateName(this.name());
    if (name.length === 0 || name.length > this.maxLength) {
      this.focusInvalidField();
      return;
    }
    this.save.emit(name);
  }

  /**
   * After a template was deleted its row is gone with the focus: hand it to the next delete
   * button, or to the close button when the list is empty.
   */
  focusAfterRemoval(): void {
    afterNextRender(
      () => {
        const dialog = this.host.nativeElement;
        (
          dialog.querySelector<HTMLButtonElement>('.template-row button:not([disabled])') ??
          dialog.querySelector<HTMLButtonElement>('.footer button:not([disabled])')
        )?.focus();
      },
      { injector: this.injector },
    );
  }

  /** The button holds the focus: hand it to the field the message is about. */
  private focusInvalidField(): void {
    afterNextRender(
      () => {
        const field = this.host.nativeElement;
        (
          field.querySelector<HTMLInputElement>('input[aria-invalid="true"]') ??
          field.querySelector<HTMLInputElement>('input')
        )?.focus();
      },
      { injector: this.injector },
    );
  }
}
