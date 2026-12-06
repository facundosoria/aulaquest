import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericSwitch } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

/** Shows the course AI preferences and reports what the teacher does with them. */
@Component({
  selector: 'app-course-ai-settings-form',
  imports: [GenericButton, GenericCallout, GenericSwitch, HelpHintComponent, TPipe],
  templateUrl: './course-ai-settings-form.component.html',
  styleUrl: './course-ai-settings-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiSettingsFormComponent {
  readonly aiEnabled = model.required<boolean>();
  readonly authoringEnabled = model.required<boolean>();
  readonly dirty = input.required<boolean>();
  readonly locked = input.required<boolean>();
  readonly saving = input(false);
  readonly saved = input(false);
  readonly error = input('');
  /** Why the course cannot be edited; empty when it can. */
  readonly readOnlyReason = input('');
  readonly calibrationHint = input('');
  readonly authoringHint = input('');
  readonly discard = output();
  readonly save = output();

  /** @param on the new state of "Usar IA": a switch is a decision, so it is saved right away */
  setAi(on: boolean): void {
    this.aiEnabled.set(on);
    // Authoring needs AI: turning AI off takes authoring with it, in the same save (like the bar).
    if (!on) this.authoringEnabled.set(false);
    this.save.emit();
  }

  /** @param on the new state of "Permitir autoría": saved right away like the other switch */
  setAuthoring(on: boolean): void {
    this.authoringEnabled.set(on);
    this.save.emit();
  }
}
