import { Injectable, signal } from '@angular/core';

/**
 * Shared state between the Admin Home overview and the topbar so the course picker renders
 * in the shell header (to the left of the notification bell) while the Admin Home is active.
 */
@Injectable({ providedIn: 'root' })
export class AdminHomeCourseScopeService {
  readonly active = signal(false);
  readonly allowAll = signal(true);
  readonly value = signal('');
  readonly extraIds = signal<readonly string[]>([]);
  readonly extraNames = signal<ReadonlyMap<string, string>>(new Map());

  private handler: ((courseId: string) => void) | null = null;

  register(onSelect: (courseId: string) => void): void {
    this.handler = onSelect;
    this.active.set(true);
  }

  unregister(): void {
    this.active.set(false);
    this.handler = null;
  }

  select(courseId: string): void {
    this.value.set(courseId);
    this.handler?.(courseId);
  }
}
