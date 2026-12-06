import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  afterRenderEffect,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Short bio of the profile owner with in-place editing, as in the redesign mock.
 *
 * Presentational: the container saves the text and closes the editor through the
 * `editing` model once the save succeeds. Focus moves into the field when editing
 * starts and back to the edit button when it ends.
 */
@Component({
  selector: 'app-profile-bio',
  standalone: true,
  imports: [GenericButton, GenericIcon, GenericTextarea, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:resize)': 'remeasure()' },
  template: `
    @if (editing()) {
      <form class="bio-form" (submit)="submit($event)">
        <generic-textarea
          [label]="'profile.bio.label' | t"
          [placeholder]="'profile.bio.placeholder' | t"
          [hint]="'profile.bio.hint' | t"
          [maxLength]="maxLength()"
          [showCount]="true"
          [rows]="3"
          [disabled]="saving()"
          [error]="error() ?? ''"
          [(value)]="draft"
        />
        <div class="bio-actions">
          <generic-button variant="quiet" size="sm" [disabled]="saving()" (click)="cancel()">
            {{ 'profile.bio.cancel' | t }}
          </generic-button>
          <generic-button variant="primary" size="sm" type="submit" [disabled]="saving()">
            {{ (saving() ? 'profile.bio.saving' : 'profile.bio.save') | t }}
          </generic-button>
        </div>
      </form>
    } @else {
      <div class="bio-row">
        <div class="bio-body">
          @if (description(); as text) {
            <p #bioText class="bio-text" [class.clamped]="!expanded()">
              {{ text }}
            </p>
            @if (overflowing() || expanded()) {
              <!-- The clamp is visual only: screen readers always get the whole text. -->
              <generic-button variant="link" size="sm" (click)="expanded.set(!expanded())">
                {{ (expanded() ? 'profile.bio.less' : 'profile.bio.more') | t }}
              </generic-button>
            }
          } @else {
            <p class="bio-empty">{{ 'profile.bio.empty' | t }}</p>
          }
        </div>
        <generic-button class="bio-edit" variant="ghost" size="sm" (click)="startEdit()">
          <generic-icon name="edit" [size]="14" />
          {{ (description() ? 'profile.bio.edit' : 'profile.bio.add') | t }}
        </generic-button>
      </div>
    }
  `,
  styleUrl: './profile-bio.component.css',
})
export class ProfileBioComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Saved bio, or null when the user never wrote one. */
  readonly description = input<string | null>(null);
  readonly maxLength = input(250);
  readonly saving = input(false);
  /** Message to show under the field after a failed save. */
  readonly error = input<string | null>(null);
  /** Whether the editor is open; the container closes it after a successful save. */
  readonly editing = model(false);

  /** Emits the trimmed text to save; an empty string clears the bio. */
  readonly save = output<string>();

  protected readonly draft = signal('');
  protected readonly expanded = signal(false);
  /** True when the two-line clamp hides part of the bio, measured after each render. */
  protected readonly overflowing = signal(false);
  private readonly bioText = viewChild<ElementRef<HTMLElement>>('bioText');

  constructor() {
    afterRenderEffect(() => {
      this.description();
      const text = this.bioText()?.nativeElement;
      if (!text || this.expanded()) return;
      this.overflowing.set(text.scrollHeight > text.clientHeight + 1);
    });

    // Focus follows the editor: into the field when it opens, back to its trigger when it closes.
    let wasEditing = false;
    effect(() => {
      const editing = this.editing();
      if (editing === wasEditing) return;
      wasEditing = editing;
      afterNextRender(() => this.focus(editing ? 'textarea' : '.bio-edit button'), {
        injector: this.injector,
      });
    });
  }

  /** The clamp depends on the width, so a resize can hide or reveal the rest of the text. */
  protected remeasure(): void {
    const text = this.bioText()?.nativeElement;
    if (text && !this.expanded()) this.overflowing.set(text.scrollHeight > text.clientHeight + 1);
  }

  protected startEdit(): void {
    this.draft.set(this.description() ?? '');
    this.editing.set(true);
  }

  protected cancel(): void {
    this.editing.set(false);
  }

  protected submit(event: Event): void {
    event.preventDefault();
    if (this.saving()) return;
    this.save.emit(this.draft().trim());
  }

  private focus(selector: string): void {
    this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus();
  }
}
