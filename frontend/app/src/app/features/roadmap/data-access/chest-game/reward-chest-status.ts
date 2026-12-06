import { signal } from '@angular/core';
import type { StudentChestStatus } from '../../domain/chest-game';

/** Same-course refreshes retain the last resolved value; course changes invalidate pending reads. */
export class RewardChestStatus {
  readonly status = signal<StudentChestStatus | null>(null);
  private courseId: string | null = null;
  private generation = 0;

  availableAt(now: number): boolean {
    const status = this.status();
    return Boolean(
      status?.enabled &&
      status.available &&
      (!status.expiresAt || Date.parse(status.expiresAt) > now),
    );
  }

  invalidate(): void {
    this.generation++;
    this.status.update(status => (status ? { ...status, available: false } : null));
  }

  select(courseId: string | null): void {
    if (courseId === this.courseId) return;
    this.courseId = courseId;
    this.generation++;
    this.status.set(null);
  }

  async refresh(
    courseId: string,
    fetchStatus: () => Promise<StudentChestStatus>,
  ): Promise<StudentChestStatus | null> {
    this.select(courseId);
    const generation = ++this.generation;
    try {
      const status = await fetchStatus();
      if (generation !== this.generation || courseId !== this.courseId) return null;
      this.status.set(status);
      return status;
    } catch {
      return null;
    }
  }
}
