import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nParams, TPipe } from '../../../../core/i18n';
import {
  FORUM_DESCRIPTION_MAX_LENGTH,
  FORUM_TITLE_MAX_LENGTH,
  ForumFieldErrors,
  ForumFieldKey,
  ForumFormValue,
} from '../../data-access/community-forum-form.models';
import { Forum } from '../../data-access/community.models';

/** A validation problem of one field: an i18n key plus the values its text interpolates. */
interface FieldIssue {
  key: string;
  params?: I18nParams;
}

type FieldIssues = Partial<Record<ForumFieldKey, FieldIssue>>;

/** One line of the error summary: where the problem is and what to tell the user. */
interface SummaryItem {
  field: ForumFieldKey;
  labelKey: string;
  issue: FieldIssue;
}

/** Fields in the order they appear on screen, which is also the order focus goes to the first error. */
const FIELD_ORDER: readonly ForumFieldKey[] = ['title', 'description'];

const FIELD_LABEL_KEYS: Record<ForumFieldKey, string> = {
  title: 'community.forums.form.fields.title.label',
  description: 'community.forums.form.fields.description.label',
};

const ERROR_PREFIX = 'community.forums.form.errors';

/** The backend rejects NUL characters in text fields (they cannot be stored in PostgreSQL text). */
const NUL = '\u0000';

/** Mirrors the backend rules (FORUMS.md) so the user learns about a problem before sending. */
function validateForum(title: string, description: string): FieldIssues {
  const issues: FieldIssues = {};

  if (title.trim() === '') {
    issues.title = { key: `${ERROR_PREFIX}.title.required` };
  } else if (title.length > FORUM_TITLE_MAX_LENGTH) {
    issues.title = {
      key: `${ERROR_PREFIX}.title.tooLong`,
      params: { max: FORUM_TITLE_MAX_LENGTH },
    };
  } else if (title.includes(NUL)) {
    issues.title = { key: `${ERROR_PREFIX}.title.invalidCharacter` };
  }

  if (description.length > FORUM_DESCRIPTION_MAX_LENGTH) {
    issues.description = {
      key: `${ERROR_PREFIX}.description.tooLong`,
      params: { max: FORUM_DESCRIPTION_MAX_LENGTH },
    };
  } else if (description.includes(NUL)) {
    issues.description = { key: `${ERROR_PREFIX}.description.invalidCharacter` };
  }

  return issues;
}

/**
 * Presentational create/edit form of an official forum (HU-C2.1-T2), meant to live inside a
 * `GenericDrawer` hosted by the page. It validates on submit and keeps re-validating afterwards,
 * and shows the server's field errors on the matching field. It does not edit the position of the
 * forum: the order is set by dragging the forums in the selector.
 *
 * It never talks to the backend: it emits {@link submitted} with trimmed values and the page maps
 * the result (and any failure) back through `isSubmitting`, `fieldErrors` and `formError`.
 */
@Component({
  selector: 'app-community-forum-form',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './community-forum-form.component.html',
  styleUrl: './community-forum-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityForumFormComponent {
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);

  /** Forum being edited, or `null` to create a new one. */
  readonly forum = input<Forum | null>(null);
  /** True while the page is sending the request: fields and buttons are disabled. */
  readonly isSubmitting = input(false);
  /** Per-field errors from the server, as i18n keys. A field's error clears when its value changes. */
  readonly fieldErrors = input<ForumFieldErrors>({});
  /** i18n key of a server error that belongs to no field (shown in a danger callout). */
  readonly formError = input<string | null>(null);
  /** Values `formError` interpolates, when its text has any (like the limit of forums). */
  readonly formErrorParams = input<I18nParams>({});

  /** The user submitted a valid form. */
  readonly submitted = output<ForumFormValue>();
  /** The user gave up. */
  readonly cancelled = output<void>();

  protected readonly titleMaxLength = FORUM_TITLE_MAX_LENGTH;
  protected readonly descriptionMaxLength = FORUM_DESCRIPTION_MAX_LENGTH;

  // Each draft value restarts from the forum (or empty) whenever the `forum` input changes.
  protected readonly title = linkedSignal(() => this.forum()?.title ?? '');
  protected readonly description = linkedSignal(() => this.forum()?.description ?? '');
  protected readonly submitAttempted = linkedSignal<Forum | null, boolean>({
    source: this.forum,
    computation: () => false,
  });

  /**
   * Whether the draft differs from the forum being edited (or from the empty form), so the host can
   * ask before closing and losing it.
   */
  readonly dirty = computed(() => {
    const forum = this.forum();
    return (
      this.title() !== (forum?.title ?? '') || this.description() !== (forum?.description ?? '')
    );
  });

  /** Server errors still on screen: a new `fieldErrors` replaces them, editing a field drops its own. */
  private readonly activeServerErrors = linkedSignal(() => this.fieldErrors());

  private readonly titleField = viewChild<GenericInput>('titleField');
  private readonly descriptionField = viewChild<GenericTextarea>('descriptionField');
  private readonly submitButton = viewChild<GenericButton>('submitButton');

  /** Problems of the current values, whether or not they are shown yet. */
  private readonly clientIssues = computed(() => validateForum(this.title(), this.description()));

  /** What each field shows: the server's error if it has one, else the client's after a first submit. */
  protected readonly visibleIssues = computed<FieldIssues>(() => {
    const server = this.activeServerErrors();
    const client = this.submitAttempted() ? this.clientIssues() : {};
    const issues: FieldIssues = {};
    for (const field of FIELD_ORDER) {
      const serverKey = server[field];
      const issue = serverKey ? { key: serverKey } : client[field];
      if (issue) {
        issues[field] = issue;
      }
    }
    return issues;
  });

  /** Lines of the banner; empty (banner hidden) as soon as no field has an error. */
  protected readonly summaryItems = computed<SummaryItem[]>(() => {
    const issues = this.visibleIssues();
    return FIELD_ORDER.flatMap(field => {
      const issue = issues[field];
      return issue ? [{ field, labelKey: FIELD_LABEL_KEYS[field], issue }] : [];
    });
  });

  /** Submit label: create or save, swapped while sending because the kit button has no loading input. */
  protected readonly submitLabelKey = computed(() => {
    const action = this.forum() === null ? ['create', 'creating'] : ['save', 'saving'];
    return `community.forums.form.actions.${action[this.isSubmitting() ? 1 : 0]}`;
  });

  constructor() {
    // After a server rejection the page re-enables the form; send the user to the first field to fix.
    effect(() => {
      const errors = this.fieldErrors();
      const first = FIELD_ORDER.find(field => errors[field]);
      if (first && !this.isSubmitting()) {
        afterNextRender(() => this.focusField(first), { injector: this.injector });
      }
    });
    // A non-field error has no field to point at; keep the user at the action they just tried.
    effect(() => {
      if (this.formError() && !this.isSubmitting()) {
        afterNextRender(() => this.submitButton()?.focus(), { injector: this.injector });
      }
    });
  }

  protected onTitleChange(value: string): void {
    this.title.set(value);
    this.dropServerError('title');
  }

  protected onDescriptionChange(value: string): void {
    this.description.set(value);
    this.dropServerError('description');
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (this.isSubmitting()) {
      return;
    }
    this.submitAttempted.set(true);
    const issues = this.clientIssues();
    const firstInvalid = FIELD_ORDER.find(field => issues[field]);
    if (firstInvalid) {
      // Wait for the errors to render so the screen reader reads them with the field.
      afterNextRender(() => this.focusField(firstInvalid), { injector: this.injector });
      return;
    }
    this.submitted.emit({
      title: this.title().trim(),
      description: this.description().trim(),
    });
  }

  /** Moves focus to the native control of a field (used by the summary links and after errors). */
  protected focusField(field: ForumFieldKey): void {
    const id = this.controlId(field);
    if (id) {
      this.document.getElementById(id)?.focus();
    }
  }

  private controlId(field: ForumFieldKey): string | undefined {
    switch (field) {
      case 'title':
        return this.titleField()?.inputId;
      case 'description':
        return this.descriptionField()?.textareaId;
    }
  }

  private dropServerError(field: ForumFieldKey): void {
    const current = this.activeServerErrors();
    if (current[field]) {
      const next = { ...current };
      delete next[field];
      this.activeServerErrors.set(next);
    }
  }
}
