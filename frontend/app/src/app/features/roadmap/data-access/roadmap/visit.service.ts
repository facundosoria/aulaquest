import { Injectable, signal } from '@angular/core';

interface Progress {
  /**
   * ponytail: per-browser localStorage, upgrade to a backend field later.
   * Challenge nodes the student has opened/entered without an attempt.
   */
  o: string[];
}

/**
 * Reads what a browser saved. Older versions also kept the chests read (`v`, or a bare array) and
 * the towers passed by the removed local quiz (`p`); both are left out, since only the backend
 * says what was read or passed, so the next write drops them.
 */
function migrate(raw: string | null): Progress {
  if (!raw) return { o: [] };
  try {
    const j = JSON.parse(raw) as Partial<Progress> | string[];
    return { o: Array.isArray(j) ? [] : (j.o ?? []) };
  } catch {
    return { o: [] };
  }
}

@Injectable({ providedIn: 'root' })
export class VisitService {
  // Storage keys frozen (phase 5): renaming them would orphan saved progress.
  private k = (courseId: string): string => `educa.visited.${courseId}`;
  private readonly _change = signal(0);

  private read(courseId: string): Progress {
    try {
      return migrate(localStorage.getItem(this.k(courseId)));
    } catch {
      return { o: [] };
    }
  }

  private write(courseId: string, p: Progress): void {
    try {
      localStorage.setItem(this.k(courseId), JSON.stringify(p));
      this._change.update(n => n + 1);
    } catch {
      /* ignore */
    }
  }

  /**
   * ponytail: per-browser localStorage, upgrade to a backend field later.
   * Returns whether a challenge node has been opened/entered by the student.
   */
  isChallengeOpened(courseId: string, nodeId: string): boolean {
    this._change();
    return this.read(courseId).o.includes(nodeId);
  }

  /**
   * ponytail: per-browser localStorage, upgrade to a backend field later.
   * Marks a challenge node as opened/entered by the student.
   */
  openChallenge(courseId: string, nodeId: string): string[] {
    const p = this.read(courseId);
    const opened = p.o;
    if (opened.includes(nodeId)) return opened;
    p.o = [...opened, nodeId];
    this.write(courseId, p);
    return p.o;
  }
}
