import {
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  computed,
  createComponent,
  EnvironmentInjector,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { Observable } from 'rxjs';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { FunctionMode, LlmFunction } from '../../data-access/function-models.models';
import {
  FunctionPolicyImpactComponent,
  needsDependentsAcknowledge,
} from '../function-policy-impact/function-policy-impact.component';

/** What the dialog is asked about: the function and the mode it would move to. */
export interface FunctionPolicyImpactDialogData {
  readonly function: LlmFunction;
  readonly mode: FunctionMode;
  readonly courseId?: string;
  readonly courseIds?: readonly string[];
}

/** How the dialog closed. `acknowledgeDependents` goes straight into `FunctionPolicyChange`. */
export interface FunctionPolicyImpactDialogResult {
  readonly confirmed: boolean;
  readonly acknowledgeDependents: boolean;
}

const CANCELLED: FunctionPolicyImpactDialogResult = {
  confirmed: false,
  acknowledgeDependents: false,
};

/**
 * Confirmation of a function-mode change, for the drawer and the bulk dialog: the impact itself
 * (courses, tutors/agents, teacher keys and the acknowledgement) lives in
 * `FunctionPolicyImpactComponent`, which the function screen embeds in its own review dialog.
 */
@Component({
  selector: 'app-function-policy-impact-dialog',
  imports: [FunctionPolicyImpactComponent, GenericConfirmModal, TPipe],
  templateUrl: './function-policy-impact-dialog.component.html',
  styleUrl: './function-policy-impact-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FunctionPolicyImpactDialogComponent {
  readonly function = input.required<LlmFunction>();
  readonly mode = input.required<FunctionMode>();
  readonly courseId = input<string>();
  readonly courseIds = input<readonly string[]>();

  /** Emits once, when the admin confirms or cancels. */
  readonly resolved = output<FunctionPolicyImpactDialogResult>();

  private readonly impact = viewChild(FunctionPolicyImpactComponent);

  protected readonly needsAcknowledge = computed(() =>
    needsDependentsAcknowledge(this.function(), this.mode()),
  );

  protected readonly canConfirm = computed(() => this.impact()?.canConfirm() ?? false);

  protected confirm(): void {
    if (!this.canConfirm()) return;
    this.resolved.emit({
      confirmed: true,
      acknowledgeDependents: this.impact()?.needsAcknowledge() ?? false,
    });
  }

  protected cancel(): void {
    this.resolved.emit(CANCELLED);
  }
}

/**
 * Opens the dialog on the page and emits its result once (then completes and removes it).
 * Unsubscribing closes it without a result. Call it from an injection context (the injector and
 * the application ref default to the ambient ones), or pass them in.
 */
export function openFunctionPolicyImpactDialog(
  data: FunctionPolicyImpactDialogData,
  injector: EnvironmentInjector = inject(EnvironmentInjector),
  appRef: ApplicationRef = inject(ApplicationRef),
): Observable<FunctionPolicyImpactDialogResult> {
  return new Observable<FunctionPolicyImpactDialogResult>(subscriber => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    const ref = createComponent(FunctionPolicyImpactDialogComponent, {
      environmentInjector: injector,
      hostElement: host,
    });
    ref.setInput('function', data.function);
    ref.setInput('mode', data.mode);
    if (data.courseId) ref.setInput('courseId', data.courseId);
    if (data.courseIds?.length) ref.setInput('courseIds', data.courseIds);
    appRef.attachView(ref.hostView);
    const sub = ref.instance.resolved.subscribe(result => {
      subscriber.next(result);
      subscriber.complete();
    });
    return () => {
      sub.unsubscribe();
      appRef.detachView(ref.hostView);
      ref.destroy();
      host.remove();
    };
  });
}
