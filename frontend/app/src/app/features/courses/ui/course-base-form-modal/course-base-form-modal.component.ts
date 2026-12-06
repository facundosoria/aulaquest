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
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  COURSE_BASE_NAME_MAX_LENGTH,
  COURSE_BASE_SHORT_NAME_MAX_LENGTH,
  CourseBaseResponse,
  CreateCourseBaseRequest,
  UpdateCourseBaseRequest,
} from '../../data-access/course-base.models';
import {
  LONG_DESCRIPTION_MAX_LENGTH,
  SHORT_DESCRIPTION_MAX_LENGTH,
} from '../../data-access/cohort-settings.models';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Form of a subject (Course Base) in a drawer. Without `courseBase` it creates one and emits
 * `submitted`; with it, the fields start from that subject and it emits `updated` with every field,
 * so an emptied optional text is cleared instead of kept.
 */
@Component({
  selector: 'app-course-base-form-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericDrawer,
    GenericTextarea,
    TPipe,
  ],
  template: `
    <generic-drawer
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="(editing() ? 'courses.baseForm.editTitle' : 'courses.baseForm.title') | t"
      [subtitle]="subtitle()"
      size="lg"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="form" (submit)="submit($event)" novalidate>
        @if (requestError()) {
          <generic-callout
            tone="danger"
            [title]="
              (editing() ? 'courses.baseForm.editErrorTitle' : 'courses.baseForm.errorTitle') | t
            "
          >
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <generic-input
          [label]="'courses.baseForm.shortName' | t"
          [placeholder]="'courses.baseForm.shortNamePlaceholder' | t"
          [hint]="shortNameHint()"
          [maxlength]="shortNameMaxLength"
          [error]="shortNameError() || shortNameTakenError()"
          [disabled]="submitting()"
          [(value)]="shortName"
        />

        <generic-input
          [label]="'courses.baseForm.name' | t"
          [placeholder]="'courses.baseForm.namePlaceholder' | t"
          [hint]="nameHint()"
          [maxlength]="nameMaxLength"
          [required]="true"
          [error]="nameError() || nameTakenError()"
          [disabled]="submitting()"
          [(value)]="name"
        />

        <generic-textarea
          [label]="'courses.baseForm.shortDescription' | t"
          [placeholder]="'courses.baseForm.shortDescriptionPlaceholder' | t"
          [rows]="2"
          [showCount]="true"
          [maxLength]="shortDescriptionMaxLength"
          [disabled]="submitting()"
          [(value)]="shortDescription"
        />

        <generic-textarea
          [label]="'courses.baseForm.longDescription' | t"
          [placeholder]="'courses.baseForm.longDescriptionPlaceholder' | t"
          [rows]="5"
          [showCount]="true"
          [maxLength]="longDescriptionMaxLength"
          [disabled]="submitting()"
          [(value)]="longDescription"
        />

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
            {{ submitLabel() | t }}
          </generic-button>
        </div>
      </form>
    </generic-drawer>
  `,
  styles: `
    .form {
      display: grid;
      gap: 1rem;
    }

    .form p {
      margin: 0;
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
export class CourseBaseFormModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly institutionId = input.required<string>();
  /** Subject being edited; `null` creates a new one. */
  readonly courseBase = input<CourseBaseResponse | null>(null);
  readonly submitting = input(false);
  readonly requestError = input('');
  /** The server refused the name as taken: shown under its field, not above the form. */
  readonly nameTakenError = input('');
  /** The server refused the short name as taken: shown under its field. */
  readonly shortNameTakenError = input('');
  readonly submitted = output<CreateCourseBaseRequest>();
  readonly updated = output<UpdateCourseBaseRequest>();
  readonly cancelled = output<void>();

  readonly shortNameMaxLength = COURSE_BASE_SHORT_NAME_MAX_LENGTH;
  readonly nameMaxLength = COURSE_BASE_NAME_MAX_LENGTH;
  readonly shortDescriptionMaxLength = SHORT_DESCRIPTION_MAX_LENGTH;
  readonly longDescriptionMaxLength = LONG_DESCRIPTION_MAX_LENGTH;

  readonly editing = computed(() => this.courseBase() !== null);

  readonly shortName = linkedSignal(() => this.courseBase()?.shortName ?? '');
  readonly name = linkedSignal(() => this.courseBase()?.name ?? '');
  readonly shortDescription = linkedSignal(() => this.courseBase()?.shortDescription ?? '');
  readonly longDescription = linkedSignal(() => this.courseBase()?.longDescription ?? '');
  readonly hasSubmitted = signal(false);

  readonly shortNameHint = computed(
    () => `${this.shortName().length} / ${this.shortNameMaxLength}`,
  );
  readonly nameHint = computed(() => `${this.name().length} / ${this.nameMaxLength}`);

  readonly subtitle = computed(() => {
    this.i18n.lang();
    const courseBase = this.courseBase();
    return courseBase
      ? this.i18n.t('courses.baseForm.editSubtitle', { name: courseBase.name })
      : this.i18n.t('courses.baseForm.subtitle');
  });

  readonly submitLabel = computed(() => {
    if (this.editing()) {
      return this.submitting() ? 'courses.baseForm.saving' : 'courses.baseForm.save';
    }
    return this.submitting() ? 'courses.baseForm.creating' : 'courses.baseForm.submit';
  });

  readonly shortNameError = computed(() => {
    if (!this.hasSubmitted()) return '';
    this.i18n.lang();
    const sName = this.shortName().trim();
    return sName.length <= this.shortNameMaxLength
      ? ''
      : this.i18n.t('courses.baseForm.errors.shortNameLength');
  });

  readonly nameError = computed(() => {
    if (!this.hasSubmitted()) return '';
    this.i18n.lang();
    const name = this.name().trim();
    if (!name) return this.i18n.t('courses.baseForm.errors.nameRequired');
    return name.length <= this.nameMaxLength
      ? ''
      : this.i18n.t('courses.baseForm.errors.nameLength');
  });

  submit(event: SubmitEvent): void {
    event.preventDefault();
    this.hasSubmitted.set(true);
    if (this.shortNameError() || this.nameError()) return;

    const sName = this.shortName().trim();
    const shortDesc = this.shortDescription().trim();
    const longDesc = this.longDescription().trim();

    if (this.editing()) {
      this.updated.emit({
        shortName: sName,
        name: this.name().trim(),
        shortDescription: shortDesc,
        longDescription: longDesc,
      });
      return;
    }

    this.submitted.emit({
      institutionId: this.institutionId(),
      ...(sName ? { shortName: sName } : {}),
      name: this.name().trim(),
      ...(shortDesc ? { shortDescription: shortDesc } : {}),
      ...(longDesc ? { longDescription: longDesc } : {}),
    });
  }
}
