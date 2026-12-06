import { inject, Injectable } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';

/** The AI settings currently displayed inside a course page. */
export interface CourseAiLeaveConfirmable {
  canLeave(): boolean | Promise<boolean>;
}

/** Bridges the routed page and its nested AI settings component. */
@Injectable({ providedIn: 'root' })
export class CourseAiUnsavedChangesRegistry {
  private current: CourseAiLeaveConfirmable | null = null;

  register(component: CourseAiLeaveConfirmable): void {
    this.current = component;
  }

  unregister(component: CourseAiLeaveConfirmable): void {
    if (this.current === component) this.current = null;
  }

  canLeave(): boolean | Promise<boolean> {
    return this.current?.canLeave() ?? true;
  }
}

/** Holds navigation until the nested settings component permits leaving. */
export const courseAiUnsavedChangesGuard: CanDeactivateFn<unknown> = () =>
  inject(CourseAiUnsavedChangesRegistry).canLeave();
