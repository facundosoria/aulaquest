import { Injectable } from '@angular/core';

/** One automatic presentation per course in this app session; manual replay is always available. */
@Injectable({ providedIn: 'root' })
export class PodiumPresentationSession {
  private readonly seen = new Set<string>();

  claim(courseId: string): boolean {
    if (this.seen.has(courseId)) return false;
    this.seen.add(courseId);
    return true;
  }
}
