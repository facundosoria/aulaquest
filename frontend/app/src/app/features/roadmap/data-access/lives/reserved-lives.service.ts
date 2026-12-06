import { computed, inject, Injectable, signal } from '@angular/core';

import { firstValueFrom } from 'rxjs';

import { LoggerService } from '../../../../core/logger/logger.service';
import { MyAttemptsService } from '../../../challenges/data-access/my-attempts.service';

/** An open attempt that is holding one of the student's lives. */
export interface ReservedLifeHolder {
  readonly challengeId: string;
  /** Title of the challenge, as the attempt list names it. */
  readonly title: string;
}

/**
 * Which attempts are holding the student's reserved lives.
 *
 * The counts come from the progress read (`current_lives`, `reserved_lives`, `free_lives`); what
 * progress does not say is *which* attempt holds each life, and that is what this service adds. The
 * screen counts a life the gate already refuses unless it can name the attempt that took it.
 *
 * The attempt read is best effort: a failure leaves the count alone and never blocks the screen.
 */
@Injectable({ providedIn: 'root' })
export class ReservedLivesService {
  private readonly attempts = inject(MyAttemptsService);
  private readonly logger = inject(LoggerService);

  private readonly _reserved = signal(0);
  private readonly _free = signal(0);
  private readonly _holders = signal<readonly ReservedLifeHolder[]>([]);
  /** Course the names in `_holders` belong to: two courses can hold the same number of lives. */
  private readonly _courseId = signal('');

  /** Lives held by open attempts, as the progress read reports them. */
  readonly reserved = this._reserved.asReadonly();
  /** Lives the student can still put in play; the reservation blocks only when this is 0. */
  readonly free = this._free.asReadonly();
  /** Open attempts holding them, as far as the attempt list can name them. */
  readonly holders = this._holders.asReadonly();
  /** True when a life is held and the challenges holding it are known. */
  readonly named = computed(() => this._holders().length > 0);

  /** Forgets the last course: another one may have different open attempts. */
  reset(): void {
    this._reserved.set(0);
    this._free.set(0);
    this._holders.set([]);
    this._courseId.set('');
  }

  /**
   * Keeps the reservation of the student in a course and names the attempts holding it.
   * @param courseId course cohort to read; nothing happens while it is empty
   * @param reservedLives lives held by open attempts, from the progress read
   * @param freeLives lives the student can still put in play
   */
  async load(courseId: string, reservedLives: number, freeLives = 0): Promise<void> {
    if (!courseId) return;
    this._free.set(Math.max(0, freeLives));
    if (reservedLives <= 0) {
      this._reserved.set(0);
      this._holders.set([]);
      this._courseId.set('');
      return;
    }
    // Another course holds its own attempts: never show the names of the one before.
    if (this._courseId() !== courseId) {
      this._reserved.set(0);
      this._holders.set([]);
      this._courseId.set(courseId);
    }
    // The same reservation of this course already named: nothing to read again.
    if (this._reserved() === reservedLives && this._holders().length > 0) return;
    this._reserved.set(reservedLives);
    const holders = await this.readHolders(courseId, reservedLives);
    // Another course was asked for while this read was in flight: its names win.
    if (this._courseId() !== courseId || this._reserved() !== reservedLives) return;
    this._holders.set(holders);
  }

  /** Open attempts of the course, up to the number of lives they hold. */
  private async readHolders(
    courseId: string,
    reservedLives: number,
  ): Promise<readonly ReservedLifeHolder[]> {
    try {
      const all = await firstValueFrom(
        this.attempts.listAll({ size: 20, search: '', status: '', type: '' }),
      );
      return all
        .filter(attempt => attempt.courseId === courseId && isOpen(attempt.detail.status))
        .slice(0, reservedLives)
        .map(attempt => ({
          challengeId: attempt.challengeId,
          title: attempt.title?.trim() ?? '',
        }));
    } catch (error) {
      // The count is still true; only the names are missing.
      this.logger.warn('Could not name the attempts holding the lives', error);
      return [];
    }
  }
}

/** Attempts that still hold a life: a counted or failed one released it. */
function isOpen(status: string): boolean {
  return status !== 'COMPLETED' && status !== 'FAILED';
}
