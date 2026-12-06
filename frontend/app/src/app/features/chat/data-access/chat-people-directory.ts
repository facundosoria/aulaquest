import { Injectable, signal } from '@angular/core';

/** Name and role remembered while the chat desk is open. */
export interface RememberedPerson {
  readonly name: string;
  readonly role: string;
}

const COURSE_COLORS = ['#38bdf8', '#f59e0b', '#a78bfa', '#34d399', '#fb7185', '#facc15'];

/** Stable accent for one course, used to mark that course's teacher messages. */
export function courseAccent(courseId: string): string {
  let hash = 0;
  for (const char of courseId) {
    hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  }
  return COURSE_COLORS[hash % COURSE_COLORS.length];
}

/** Names collected from the course roster so a bubble can say who wrote it. */
@Injectable({ providedIn: 'root' })
export class ChatPeopleDirectory {
  private readonly people = signal<ReadonlyMap<string, RememberedPerson>>(new Map());

  remember(rows: readonly { userId: string; name: string; role: string }[]): void {
    this.people.update(current => {
      const next = new Map(current);
      for (const row of rows) {
        if (row.userId && row.name.trim()) {
          next.set(row.userId, { name: row.name.trim(), role: row.role });
        }
      }
      return next;
    });
  }

  nameOf(userId: string): string | null {
    return this.people().get(userId)?.name ?? null;
  }

  roleOf(userId: string): string | null {
    return this.people().get(userId)?.role ?? null;
  }
}
