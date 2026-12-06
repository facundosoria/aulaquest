import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStep, GenericStepper } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

/** Screens of an invitation flow, in the order a person goes through them. */
export type InvitationStep = 'invitation' | 'data' | 'photo' | 'verification' | 'course' | 'done';

/** Staff (admin, manager, professor) have no course code to enter. */
const STAFF_STEPS: readonly InvitationStep[] = [
  'invitation',
  'data',
  'photo',
  'verification',
  'done',
];
const STUDENT_STEPS: readonly InvitationStep[] = [
  'invitation',
  'data',
  'photo',
  'verification',
  'course',
  'done',
];

/**
 * Progress strip of the invitation flows. It only shows where the person is: the steps are
 * locked, because each one depends on the answer of the previous call to the backend.
 */
@Component({
  selector: 'app-auth-steps',
  imports: [GenericStepper],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { role: 'group', '[attr.aria-label]': 'label()' },
  template: `
    <generic-stepper [steps]="steps()" [currentIndex]="currentIndex()" />
  `,
  styles: `
    :host {
      display: block;
      margin-bottom: var(--space-4);
    }
  `,
})
export class AuthSteps {
  private readonly i18n = inject(I18nPort);

  readonly flow = input.required<'staff' | 'student'>();
  readonly current = input.required<InvitationStep>();

  private readonly order = computed(() => (this.flow() === 'staff' ? STAFF_STEPS : STUDENT_STEPS));

  protected readonly label = computed(() => {
    this.i18n.lang();
    return this.i18n.t('auth.invitationFlow.progress');
  });

  protected readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return this.order().map(id => ({
      id,
      label: this.i18n.t(`auth.invitationFlow.steps.${id}`),
      locked: true,
    }));
  });

  protected readonly currentIndex = computed(() => this.order().indexOf(this.current()));
}
