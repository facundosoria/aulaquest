import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  untracked,
} from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';
import { Router } from '@angular/router';

import { GenericPageLoading } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import {
  AttemptDetail,
  ChallengeType,
  PracticalChallengeDetail,
} from '../../data-access/practical-challenges.models';
import { LaunchWizardProgressService } from '../../data-access/launch-wizard-progress.service';
import { PracticalChallengesService } from '../../data-access/practical-challenges.service';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { AttemptLaunchPageComponent } from '../attempt-launch-page/attempt-launch-page.component';

/** What the entry shows: the lookup in progress, the browser game or the desktop app launch. */
export type AttemptEntryTarget = 'resolving' | 'sokoban' | 'launch';

/** Same shape the launch page accepts for an attempt id. */
const ATTEMPT_ID = /^[A-Za-z0-9-]{1,64}$/;

/**
 * Entry of an attempt that is not solved inline. Every such attempt used to go straight to the
 * desktop app launch page; the Sokoban code-gates minigame is the exception, because it is
 * played in the browser on its own screen.
 *
 * This is the only place where that decision is taken. It receives the attempt the page already
 * read, reads its challenge once, and only a `SOKOBAN_CODE_GATES` challenge is sent on (replacing
 * the entry in the history, so Back does not return here). Anything else, and any failure to find
 * the type out, keeps the launch page exactly as it was. The launch page is not created until the
 * decision is made, so a Sokoban attempt never asks for a pairing code nor reads the desktop session.
 */
@Component({
  selector: 'app-attempt-entry',
  imports: [AttemptLaunchPageComponent, GenericPageLoading, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex: 1;
      flex-direction: column;
      min-height: 0;
    }
  `,
  template: `
    @if (target() === 'launch') {
      <app-attempt-launch-page
        [attemptId]="attemptId()"
        [attemptResource]="attemptResource()"
        [challengeResource]="resolvedChallengeResource()"
        [starting]="starting()"
        [automaticStart]="keepLaunch()"
      />
    } @else {
      <generic-page-loading [title]="'inlineAttempt.loading' | t" [loading]="true" />
    }
  `,
})
export class AttemptEntryComponent {
  /** Attempt id from the route. */
  readonly attemptId = input<string>();
  /**
   * Attempt detail the parent page already read. The entry and the launch page receive it, so
   * opening an attempt reads it once instead of once per component.
   */
  readonly attemptResource = input.required<HttpResourceRef<AttemptDetail | undefined>>();
  readonly starting = input(false);
  readonly keepLaunch = input(false);

  private readonly challenges = inject(PracticalChallengesService);
  private readonly router = inject(Router);

  private readonly validId = computed(() => ATTEMPT_ID.test(this.attemptId() ?? ''));
  private readonly launchHandoff = inject(PracticalLaunchHandoff);
  private readonly wizardProgress = inject(LaunchWizardProgressService);
  /** The attempt comes from the preparing screen of a challenge not known to be solved elsewhere. */
  private readonly launchedHere = computed(() =>
    this.wizardProgress.showsWizardAtOnce(this.launchHandoff.launchedChallengeOf(this.attemptId())),
  );

  private readonly attempt = computed(() => {
    const resource = this.attemptResource();
    const value = resource.hasValue() ? resource.value() : undefined;
    return value?.id === this.attemptId() ? value : undefined;
  });
  /**
   * Challenge detail read by the opening page and handed over, so an attempt never reads it
   * twice. Without it the entry reads the challenge itself, as it did on its own.
   */
  readonly challengeResource = input<HttpResourceRef<PracticalChallengeDetail | undefined>>();
  /** Challenge detail read here only when nobody handed one over. */
  private readonly ownChallengeResource = this.challenges.challengeContextResource(() =>
    this.challengeResource() ? undefined : this.attempt()?.practicalChallengeId,
  );
  /** Challenge detail of the attempt, whichever side of the page owns the read. */
  private readonly resolvedChallengeResource = computed(
    () => this.challengeResource() ?? this.ownChallengeResource,
  );
  private readonly challenge = computed(() => {
    const resource = this.resolvedChallengeResource();
    const value = resource.hasValue() ? resource.value() : undefined;
    return value?.id === this.attempt()?.practicalChallengeId ? value : undefined;
  });

  /** Set when the redirect did not happen, so the launch page is shown as before. */
  private readonly redirectFailed = linkedSignal<string | undefined, boolean>({
    source: () => this.attemptId(),
    computation: () => false,
  });

  readonly target = computed<AttemptEntryTarget>(() => {
    // A Sokoban challenge still leaves for its game once read; anything else started from the
    // preparing screen shows the launch wizard without waiting for the reads.
    if (this.launchedHere() && this.challenge()?.type !== ChallengeType.SokobanCodeGates) {
      return 'launch';
    }
    if (
      this.starting() ||
      !this.validId() ||
      this.redirectFailed() ||
      this.attemptResource().error()
    )
      return 'launch';
    const attempt = this.attempt();
    if (!attempt) return this.keepLaunch() ? 'launch' : 'resolving';
    if (!attempt.practicalChallengeId || this.resolvedChallengeResource().error()) return 'launch';
    const challenge = this.challenge();
    if (!challenge) return this.keepLaunch() ? 'launch' : 'resolving';
    return challenge.type === ChallengeType.SokobanCodeGates ? 'sokoban' : 'launch';
  });

  constructor() {
    effect(() => {
      const challengeId = this.target() === 'sokoban' ? this.challenge()?.id : undefined;
      if (!challengeId) return;
      untracked(() => {
        const failed = (): void => this.redirectFailed.set(true);
        this.router
          .navigate(['/challenges/practical/sokoban', challengeId], { replaceUrl: true })
          .then(navigated => {
            if (!navigated) failed();
          })
          .catch(failed);
      });
    });
  }
}
