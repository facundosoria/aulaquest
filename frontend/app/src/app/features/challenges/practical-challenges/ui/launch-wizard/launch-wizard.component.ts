import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';

import {
  AppearanceService,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCodeBlock,
  GenericCountdownTimer,
  GenericDisclosure,
  GenericDrawer,
  GenericIcon,
  GenericProgress,
  GenericSegmented,
  GenericSkeleton,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { WorkspaceStatus, PairingCode } from '../../data-access/assessment-pairing.models';
import { DockerRunTrouble } from '../../data-access/docker-run-help';
import { LaunchState } from '../../data-access/launch-state';
import { MandatoryConditionKind } from '../../data-access/mandatory-conditions';
import { LAUNCH_OS_GUIDE } from '../../data-access/launch-os-guide';
import { LaunchSoundsService } from '../../data-access/launch-sounds.service';
import {
  FORGE_PHRASE_COUNT,
  FORGE_PHRASE_MS,
  FORGE_READY_VISIBLE_MS,
  forgeProgress,
  nextPhraseIndex,
} from '../../data-access/launch-forge';
import { RunCommandResult, RunCommandShell } from '../../data-access/run-command';
import { hasOwnBackground } from '../../../utils/challenge-html.util';
import { ChallengeDescriptionComponent } from '../../../ui/challenge-description/challenge-description.component';
import { AttemptLaunchBriefComponent } from '../attempt-launch-brief/attempt-launch-brief.component';
import { IntroFact } from '../../../../courses/data-access/challenge-intro-facts';
import { LaunchBriefChip, LaunchShellOption } from '../../data-access/launch-brief';
import { LaunchConnectedComponent } from '../launch-connected/launch-connected.component';
import { LaunchHelpComponent } from '../launch-help/launch-help.component';
import { LaunchPixelsComponent } from '../launch-pixels/launch-pixels.component';
import { LaunchStepperComponent } from '../launch-stepper/launch-stepper.component';
import { BugGuardComponent } from '../bug-guard/bug-guard.component';
import { LaunchOs } from '../launch-short-command/launch-short-command.component';

const LEVELS = [1, 2] as const;
const LAST_STAGE = 2;
const OS_IDS: readonly LaunchOs[] = ['windows', 'macos', 'linux'];
const TICK_MS = 250;
const SLOW_MS = 25_000;
const SPIN_MS = 900;
const COPY_FEEDBACK_MS = 1_500;

/**
 * Presentational 2-stage wizard of the practical challenge:
 * - Stage 1 ("Plan de batalla"): the challenge statement.
 * - Stage 2 ("Entrar en acción"): full-width command and instructions, with the pairing code and
 *   Bug Guard side by side. Computer requirements and verification live in a
 *   slide-over drawer opened next to the OS switcher; the full Docker command lives in Help.
 * It owns no data: the container decides the state, and code requests go up as an output.
 */
@Component({
  selector: 'app-launch-wizard',
  imports: [
    AttemptLaunchBriefComponent,
    BugGuardComponent,
    ChallengeDescriptionComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCodeBlock,
    GenericCountdownTimer,
    GenericDisclosure,
    GenericDrawer,
    GenericIcon,
    GenericProgress,
    GenericSegmented,
    GenericSkeleton,
    GenericSpinner,
    LaunchConnectedComponent,
    LaunchHelpComponent,
    LaunchPixelsComponent,
    LaunchStepperComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <section
      class="wz"
      [class.opening]="opening()"
      [attr.data-step]="stage()"
      [attr.data-os]="os()"
      [attr.aria-label]="'attemptLaunch.wizard.label' | t"
    >
      <header class="wz-head">
        <div class="wz-titles">
          <p class="eyebrow">{{ 'attemptLaunch.eyebrow' | t }}</p>
          <div class="wz-titlerow">
            <h1 class="wz-h1">
              @if (titleLoading()) {
                <span class="tpi-sr-only">{{ 'attemptLaunch.title' | t }}</span>
                <generic-skeleton variant="title" />
              } @else {
                {{ heading() }}
              }
            </h1>
            @if (chips().length > 0) {
              <ul class="chips" [attr.aria-label]="'attemptLaunch.briefChipsLabel' | t">
                @for (chip of chips(); track chip.label) {
                  <li>
                    <generic-badge
                      [tone]="chip.tone"
                      [appearance]="chip.tone === 'neutral' ? 'outline' : 'soft'"
                    >
                      {{ chip.label }}
                    </generic-badge>
                  </li>
                }
              </ul>
            }
          </div>
        </div>
        <div class="wz-head-btns" [class.has-sound]="showSoundToggle()">
          <generic-button variant="ghost" size="sm" block (click)="openDrawer('readme')">
            <generic-icon name="book" [size]="16" />
            {{ 'attemptLaunch.wizard.readme' | t }}
          </generic-button>
          <generic-button
            variant="ghost"
            size="sm"
            block
            (click)="openDrawer('help')"
            data-testid="wizard-help"
          >
            <generic-icon name="chat" [size]="16" />
            {{ 'attemptLaunch.wizard.help' | t }}
          </generic-button>
          @if (showSoundToggle()) {
            <generic-button
              variant="ghost"
              size="sm"
              iconOnly
              [destructive]="!sounds.enabled()"
              [class.sound-muted]="!sounds.enabled()"
              [ariaLabel]="
                (sounds.enabled()
                  ? 'attemptLaunch.wizard.soundMute'
                  : 'attemptLaunch.wizard.soundUnmute'
                ) | t
              "
              [attr.title]="
                (sounds.enabled()
                  ? 'attemptLaunch.wizard.soundMute'
                  : 'attemptLaunch.wizard.soundUnmute'
                ) | t
              "
              [pressed]="!sounds.enabled()"
              (click)="toggleSound()"
              data-testid="wizard-sound"
            >
              <generic-icon [name]="sounds.enabled() ? 'volume-high' : 'volume-off'" [size]="16" />
            </generic-button>
          }
        </div>
      </header>

      <generic-card class="wz-main" padding="none" fill>
        <div class="wz-inner">
          <app-launch-stepper
            [stage]="stage()"
            [levels]="levels"
            [spinning]="spinning()"
            (levelPick)="goTo($event)"
          />
          @if (forgeVisible()) {
            <generic-progress
              class="forge"
              [class.done]="repoReady()"
              size="sm"
              [tone]="repoReady() ? 'success' : 'gold'"
              [value]="forgeValue()"
              [max]="100"
              [ariaLabel]="'attemptLaunch.wizard.repoState.bar' | t"
              data-testid="forge-bar"
            />
          }

          <div class="wp" [class.framed]="framedStatement()">
            <header class="wp-head">
              <h2 id="wizard-title" class="wp-title" tabindex="-1">
                {{ 'attemptLaunch.wizard.titles.' + stage() | t }}
              </h2>
              @if (stage() === lastStage) {
                <span class="wp-kicker">
                  {{ 'attemptLaunch.wizard.level' | t: { n: stage() } }} ·
                  {{ 'attemptLaunch.wizard.computer.os.' + os() | t }}
                </span>
                <div class="wp-head-right">
                  <generic-button
                    variant="ghost"
                    size="sm"
                    (click)="openDrawer('requirements')"
                    data-testid="wizard-requirements"
                  >
                    <generic-icon name="check" [size]="14" />
                    {{ 'attemptLaunch.wizard.requirementsBtn' | t }}
                  </generic-button>
                  <generic-segmented
                    size="sm"
                    [options]="osOptions()"
                    [value]="os()"
                    (valueChange)="onOs($event)"
                    [label]="'attemptLaunch.wizard.computer.osLabel' | t"
                    data-testid="wizard-os"
                  />
                </div>
              }
            </header>

            <div
              class="wp-body"
              [class.s2]="stage() === lastStage"
              [class.framed]="framedStatement()"
            >
              @if (stage() === 1) {
                @if (introStatement(); as assignment) {
                  <div
                    class="assignment"
                    data-testid="wizard-assignment"
                    [class.framed]="framedStatement()"
                  >
                    <app-challenge-description [description]="assignment" />
                  </div>
                } @else if (loading()) {
                  <div class="statement-loading" role="status" data-testid="wizard-loading">
                    <generic-spinner size="sm" label="" />
                    <span>{{ 'attemptPreparing.statusTitle' | t }}</span>
                  </div>
                } @else if (failed()) {
                  <generic-callout tone="danger" data-testid="wizard-detail-failed">
                    <p>{{ 'attemptLaunch.wizard.detailUnavailable' | t }}</p>
                  </generic-callout>
                } @else {
                  <ng-content select="[wizardStatement]">
                    <app-attempt-launch-brief
                      [deadlineText]="null"
                      [statement]="statement()"
                      [markdown]="markdown()"
                      [loading]="statementLoading()"
                      [failed]="statementFailed()"
                      [mandatoryKind]="mandatoryKind()"
                    />
                  </ng-content>
                }
              } @else {
                @if (phase() === 'preparing') {
                  <div class="s3-pending">
                    @if (pendingFailed()) {
                      <ng-content select="[wizardPending]" />
                    } @else {
                      <div class="waiting" role="status" data-testid="link-pending">
                        <app-launch-pixels />
                        <p class="retro">{{ 'attemptPreparing.statusTitle' | t }}</p>
                        <p class="small">{{ 'attemptPreparing.statusBody' | t }}</p>
                      </div>
                    }
                  </div>
                } @else if (state() === 'closed') {
                  <generic-callout
                    tone="danger"
                    [title]="'attemptLaunch.closedTitle' | t"
                    data-testid="launch-closed"
                  >
                    <p>{{ 'attemptLaunch.closedBody' | t }}</p>
                  </generic-callout>
                } @else if (state() === 'connected') {
                  <app-launch-connected
                    data-testid="app-linked"
                    [canRequest]="canRequest()"
                    (requestAnother)="request()"
                  />
                } @else {
                  <!-- Band 1: Full-width single-line command strip (fixed height across OSes) -->
                  <div class="cmd-band">
                    @if (guide().launch === 'app') {
                      @if (macosInstallCommand(); as installCmd) {
                        <generic-code-block
                          class="cmd-single-line"
                          appearance="terminal"
                          [code]="installCmd"
                          [filename]="'attemptLaunch.wizard.link.cmdTitle.macos' | t"
                          [showCopyButton]="true"
                          data-testid="pull-command"
                        />
                      } @else {
                        <generic-callout tone="info" density="compact" data-testid="no-download">
                          <p>{{ 'attemptLaunch.wizard.download.unavailable' | t }}</p>
                        </generic-callout>
                      }
                    } @else if (liveCode()) {
                      @if (shortCommand(); as command) {
                        <generic-code-block
                          class="cmd-single-line"
                          appearance="terminal"
                          data-sound="ready"
                          [code]="command"
                          [filename]="'attemptLaunch.wizard.link.cmdTitle.' + os() | t"
                          [showCopyButton]="true"
                          data-testid="launch-command"
                        />
                        @if (shortCommandIsFallback()) {
                          <p class="small" data-testid="short-fallback-note">
                            {{ 'attemptLaunch.shortCommand.shown' | t: { os: fallbackOsLabel() } }}
                          </p>
                        }
                      } @else if (runCommand(); as command) {
                        @if (command.ok) {
                          <generic-code-block
                            class="cmd-single-line"
                            appearance="terminal"
                            data-sound="ready"
                            [code]="command.value"
                            [filename]="shellLabel()"
                            [showCopyButton]="true"
                            data-testid="run-command"
                          />
                        } @else {
                          <generic-callout
                            tone="danger"
                            density="compact"
                            [title]="'attemptLaunch.commandErrorTitle' | t"
                          >
                            <p>
                              {{ 'attemptLaunch.commandError.' + command.error.code | t }}
                              {{ 'attemptLaunch.contactTeacher' | t }}
                            </p>
                          </generic-callout>
                        }
                      } @else {
                        <generic-callout
                          tone="warning"
                          density="compact"
                          [title]="'attemptLaunch.imageMissingTitle' | t"
                        >
                          <p>{{ 'attemptLaunch.imageMissingBody' | t }}</p>
                        </generic-callout>
                      }
                    } @else {
                      <div class="cmd-pending" data-testid="download-later">
                        <span class="cmd-pending-title">
                          {{ 'attemptLaunch.wizard.link.cmdTitle.' + os() | t }}
                        </span>
                        <p class="small">{{ 'attemptLaunch.wizard.link.cmdPending' | t }}</p>
                      </div>
                    }
                  </div>

                  <div class="pair-layout">
                    <div class="sym-card instructions-card">
                      @if (liveCode(); as code) {
                        <p class="small gen-only">
                          <generic-icon name="check" [size]="14" />
                          {{ 'attemptLaunch.wizard.link.generated.' + guide().launch | t }}
                        </p>
                        <ol class="s3-steps">
                          <li>
                            <span class="n" aria-hidden="true">1</span>
                            @if (guide().launch === 'app') {
                              {{ 'attemptLaunch.wizard.link.steps.0' | t }}
                            } @else {
                              {{
                                'attemptLaunch.wizard.link.stepCommand'
                                  | t: { terminal: guide().terminal }
                              }}
                            }
                          </li>
                          <li>
                            <span class="n" aria-hidden="true">2</span>
                            {{ 'attemptLaunch.wizard.link.steps.1' | t }}
                          </li>
                        </ol>
                        <div class="card-foot">
                          @if (guide().launch === 'app') {
                            <generic-button
                              variant="primary"
                              size="sm"
                              data-sound="ready"
                              (click)="openApp(code.launchUri)"
                              data-testid="open-app"
                            >
                              <generic-icon name="arrow-right" [size]="14" />
                              {{ 'attemptLaunch.wizard.link.openApp' | t }}
                            </generic-button>
                          } @else {
                            <generic-button
                              variant="primary"
                              size="sm"
                              data-sound="ready"
                              [disabled]="!primaryCommand()"
                              (click)="copyText(primaryCommand()!, 'command')"
                              data-testid="copy-launch-command"
                            >
                              {{
                                (copiedTarget() === 'command'
                                  ? 'attemptLaunch.wizard.link.copied'
                                  : 'attemptLaunch.wizard.link.copyCommand'
                                ) | t
                              }}
                            </generic-button>
                          }
                          <generic-button
                            variant="link"
                            size="sm"
                            (click)="openDrawer('help')"
                            data-testid="cant-open-help"
                          >
                            {{ 'attemptLaunch.wizard.link.cantOpen' | t }}
                          </generic-button>
                        </div>
                      } @else {
                        @if (creating()) {
                          <p class="small gen-wait">
                            <generic-icon name="clock" [size]="14" />
                            {{ 'attemptLaunch.wizard.link.waitRepo' | t }}
                          </p>
                        } @else if (state() === 'expired') {
                          <generic-callout
                            tone="warning"
                            density="compact"
                            [title]="'attemptLaunch.codeExpiredTitle' | t"
                          >
                            <p>{{ 'attemptLaunch.codeExpiredBody' | t }}</p>
                          </generic-callout>
                        } @else {
                          <p class="small pre-gen">
                            {{ 'attemptLaunch.wizard.link.preGen' | t }}
                          </p>
                        }
                        <ol class="s3-steps">
                          @for (index of [0, 1]; track index) {
                            <li>
                              <span class="n" aria-hidden="true">{{ index + 1 }}</span>
                              {{ 'attemptLaunch.wizard.link.steps.' + index | t }}
                            </li>
                          }
                        </ol>
                        <div class="card-foot">
                          <generic-button
                            variant="primary"
                            size="sm"
                            [disabled]="!canGenerate()"
                            (click)="request()"
                            data-testid="request-command"
                            [attr.data-focus-target]="state() === 'expired' ? 'expired' : null"
                          >
                            {{
                              (state() === 'expired' || codeForOtherSystem()
                                ? 'attemptLaunch.requestAnother'
                                : 'attemptLaunch.wizard.link.generate'
                              ) | t
                            }}
                            <generic-icon name="arrow-right" [size]="14" />
                          </generic-button>
                          @if (waitingForActivation()) {
                            <p class="small" data-testid="wait-activation">
                              {{ 'attemptLaunch.wizard.link.waitActivation' | t }}
                            </p>
                          }
                        </div>
                      }
                    </div>

                    <div class="sym-card code-accent" [class.code-accent-empty]="!liveCode()">
                      @if (liveCode(); as code) {
                        <div class="codebox-inner" data-testid="pairing-code">
                          <div class="cb-row">
                            <span
                              class="cb-code"
                              [attr.title]="'attemptLaunch.wizard.link.codeLabel' | t"
                            >
                              {{ code.code }}
                            </span>
                            <generic-countdown-timer
                              [endsAt]="code.expiresAt"
                              format="clock"
                              [label]="'attemptLaunch.wizard.link.validity' | t"
                              (expired)="codeExpired.emit()"
                            />
                          </div>
                          <p class="small">
                            {{
                              (guide().launch === 'app'
                                ? 'attemptLaunch.wizard.link.openAppHint'
                                : 'attemptLaunch.wizard.link.commandHint'
                              ) | t
                            }}
                          </p>
                          <div class="card-foot">
                            <generic-button
                              variant="ghost"
                              size="sm"
                              (click)="copyText(code.code, 'code')"
                              data-testid="copy-code"
                            >
                              {{
                                (copiedTarget() === 'code'
                                  ? 'attemptLaunch.wizard.link.copied'
                                  : 'attemptLaunch.wizard.link.copyCode'
                                ) | t
                              }}
                            </generic-button>
                            <generic-button
                              variant="ghost"
                              size="sm"
                              [disabled]="!canGenerate()"
                              (click)="request()"
                              data-testid="request-another"
                            >
                              {{ 'attemptLaunch.requestAnother' | t }}
                            </generic-button>
                          </div>
                        </div>
                      } @else {
                        <div class="codebox-inner">
                          <div class="cb-row">
                            <span class="cb-code cb-code-empty">---- - ----</span>
                            <span class="small">
                              {{ 'attemptLaunch.wizard.link.validityShort' | t }}
                            </span>
                          </div>
                          <p class="small">{{ 'attemptLaunch.wizard.link.emptyCode' | t }}</p>
                        </div>
                      }
                    </div>
                    @if (state() === 'empty' || state() === 'live' || state() === 'preparing') {
                      <div class="waiting waiting-game" data-testid="waiting">
                        <div
                          class="waiting-head"
                          role="status"
                          aria-describedby="waiting-game-foot"
                        >
                          <app-launch-pixels />
                          <p class="retro">{{ 'attemptLaunch.wizard.link.waiting' | t }}</p>
                        </div>
                        <app-bug-guard class="bug-guard" ratio="1 / 1" [fill]="true" />
                        <p id="waiting-game-foot" class="tpi-sr-only">
                          {{ 'attemptLaunch.wizard.link.waitingBody.' + guide().launch | t }}
                        </p>
                      </div>
                    }
                  </div>
                }
              }
            </div>
          </div>
        </div>
      </generic-card>

      <generic-card class="wz-side" padding="none" fill>
        <aside class="side" aria-labelledby="wizard-summary-title">
          <div class="side-head">
            <h2 id="wizard-summary-title" class="eyebrow">
              {{ 'attemptLaunch.wizard.summary' | t }}
            </h2>
            @if (deadlineLeft(); as left) {
              <div class="dl-mini" [attr.title]="'attemptLaunch.wizard.deadlineHint' | t">
                <span class="dl-row">
                  <generic-icon name="clock" [size]="14" />
                  <b data-testid="deadline">{{ left }}</b>
                </span>
                @if (deadlineClose(); as close) {
                  <small data-testid="deadline-close">
                    {{ 'attemptLaunch.wizard.closes' | t: { date: close } }}
                  </small>
                }
              </div>
            }
          </div>
          @if (opening()) {
            <!-- Waiting messages go in the summary: the stages never give way to a loading screen. -->
            <div class="side-wait" role="status" data-testid="wizard-waiting">
              <ng-content select="[wizardOpening]" />
            </div>
          }
          <dl class="facts">
            @if (phase() === 'attempt') {
              <div>
                <dt>{{ 'attemptLaunch.wizard.app' | t }}</dt>
                <dd><ng-content select="[launchStatus]" /></dd>
              </div>
            }
            @if (repoReady() || creating()) {
              <div>
                <dt>{{ 'attemptLaunch.wizard.repo' | t }}</dt>
                <dd>
                  <generic-badge [tone]="repoReady() ? 'success' : 'gold'" data-testid="repo-chip">
                    {{
                      (repoReady()
                        ? 'attemptLaunch.wizard.repoState.ready'
                        : 'attemptLaunch.wizard.repoState.creating'
                      ) | t
                    }}
                  </generic-badge>
                </dd>
              </div>
            }
          </dl>
          @if (phraseVisible()) {
            <p
              class="repo-phrase"
              [class.slow]="forgeSlow()"
              [class.done]="repoReady()"
              role="status"
              aria-live="polite"
              data-testid="forge-phrase"
            >
              {{ forgeText() }}
            </p>
          }
          <hr class="sep" />
          <div
            class="side-scroll"
            tabindex="0"
            [attr.aria-label]="'attemptLaunch.wizard.details' | t"
          >
            <dl class="facts">
              @if (language(); as value) {
                <div data-fact="language">
                  <dt>{{ 'attemptLaunch.wizard.language' | t }}</dt>
                  <dd>
                    <generic-badge appearance="outline">{{ value }}</generic-badge>
                  </dd>
                </div>
              }
              @if (modality(); as value) {
                <div data-fact="modality">
                  <dt>{{ 'attemptLaunch.wizard.modality' | t }}</dt>
                  <dd>{{ value }}</dd>
                </div>
              }
              @for (fact of facts(); track fact.key) {
                <div [attr.data-fact]="fact.key">
                  <dt>{{ fact.label }}</dt>
                  <dd>{{ fact.value }}</dd>
                </div>
              }
            </dl>
            @if (helpers().length > 0) {
              <ul class="helpers">
                @for (helper of helpers(); track helper) {
                  <li>{{ helper }}</li>
                }
              </ul>
            }
          </div>
          <div class="side-foot">
            <div class="wz-nav">
              <generic-button
                variant="ghost"
                [disabled]="stage() === 1"
                (click)="back()"
                data-testid="wizard-back"
              >
                <generic-icon name="arrow-left" [size]="16" />
                {{ 'attemptLaunch.wizard.back' | t }}
              </generic-button>
              <generic-button
                variant="primary"
                [disabled]="stage() === lastStage"
                (click)="next()"
                data-testid="wizard-next"
              >
                {{
                  (stage() === 1 ? 'attemptLaunch.wizard.start' : 'attemptLaunch.wizard.next') | t
                }}
                <generic-icon name="arrow-right" [size]="16" />
              </generic-button>
            </div>
          </div>
        </aside>
      </generic-card>

      <generic-drawer
        [(open)]="drawerOpen"
        side="right"
        size="lg"
        [title]="drawerTitle() | t"
        [closeLabel]="'attemptLaunch.wizard.drawerClose' | t"
      >
        @if (drawer() === 'requirements') {
          <div
            class="drawer-reqs"
            data-testid="requirements-drawer"
            data-drawer-focus
            tabindex="-1"
          >
            <generic-segmented
              size="sm"
              [options]="osOptions()"
              [value]="os()"
              (valueChange)="onOs($event)"
              [label]="'attemptLaunch.wizard.computer.osLabel' | t"
            />
            @if (guide().note) {
              <generic-callout tone="warning" density="compact">
                <p>{{ osText('note') }}</p>
              </generic-callout>
            }
            <section class="s2-sec">
              <h3>{{ 'attemptLaunch.wizard.computer.need' | t }}</h3>
              <ul class="req">
                @for (req of guide().requirements; track req.key) {
                  <li>
                    <generic-icon [name]="req.icon" [size]="16" />
                    <span>{{ 'attemptLaunch.' + req.key | t }}</span>
                  </li>
                }
              </ul>
            </section>
            <section class="s2-sec">
              <h3>{{ 'attemptLaunch.wizard.computer.verify' | t }}</h3>
              <p class="small">{{ 'attemptLaunch.wizard.computer.verifyIntro' | t }}</p>
              <generic-code-block
                appearance="terminal"
                [code]="guide().diagnostics"
                [filename]="guide().terminal"
                [showCopyButton]="true"
                data-testid="diagnostics"
              />
            </section>
            <section class="s2-sec">
              <h3>{{ 'attemptLaunch.wizard.requirementsUrls' | t }}</h3>
              <ul class="req-links">
                @for (link of guide().links; track link.href) {
                  <li>
                    <a [href]="link.href" target="_blank" rel="noopener noreferrer">
                      {{ 'attemptLaunch.' + link.labelKey | t }}
                    </a>
                  </li>
                }
              </ul>
            </section>
            <generic-disclosure
              density="compact"
              [title]="'attemptLaunch.wizard.computer.recordTitle' | t"
            >
              <p class="small">{{ 'attemptLaunch.wizard.computer.recordBody' | t }}</p>
            </generic-disclosure>
          </div>
        } @else if (drawer() === 'help') {
          <div class="drawer-help" data-drawer-focus tabindex="-1">
            <app-launch-help
              [troubles]="troubles()"
              [diagnostics]="diagnostics()"
              [showPairing]="showPairing()"
              [pairingCode]="pairingCode()"
            />
            @if (
              guide().launch === 'command' &&
                state() !== 'connected' &&
                state() !== 'expired' &&
                runCommand();
              as full
            ) {
              @if (full.ok) {
                <generic-disclosure
                  [title]="'attemptLaunch.fullCommand.title' | t"
                  [summary]="'attemptLaunch.fullCommand.hint' | t"
                  data-testid="full-command"
                >
                  <p class="small">{{ 'attemptLaunch.fullCommand.intro' | t }}</p>
                  @if (shells().length > 1) {
                    <generic-segmented
                      size="sm"
                      [options]="shellOptions()"
                      [value]="shell()"
                      (valueChange)="onShell($event)"
                      [label]="'attemptLaunch.terminalLabel' | t"
                      data-testid="shell-picker"
                    />
                  }
                  <generic-code-block
                    appearance="terminal"
                    [code]="full.value"
                    [filename]="shellLabel()"
                    [showCopyButton]="true"
                    data-testid="run-command"
                  />
                </generic-disclosure>
              }
            }
            <generic-callout tone="info" density="compact">
              <p>
                {{ 'attemptLaunch.wizard.helpComputer' | t }}
                <generic-button variant="link" size="sm" (click)="openDrawer('requirements')">
                  {{ 'attemptLaunch.wizard.helpComputerLink' | t }}
                </generic-button>
              </p>
            </generic-callout>
          </div>
        } @else {
          <app-attempt-launch-brief
            [deadlineText]="null"
            [statement]="statement()"
            [markdown]="markdown()"
            [loading]="statementLoading()"
            [failed]="statementFailed()"
          />
        }
      </generic-drawer>
    </section>
  `,
  styleUrl: './launch-wizard.component.css',
  // Every button pressed inside the wizard clicks: a delegated listener, so no button forgets it.
  host: { '(click)': 'onClick($event)', 'data-editor-viewport': '' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchWizardComponent {
  protected readonly i18n = inject(I18nPort);
  protected readonly sounds = inject(LaunchSoundsService);
  private readonly appearance = inject(AppearanceService, { optional: true });
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  /**
   * Screen the wizard is on. `preparing`: the attempt is being created; `attempt`: the attempt
   * exists and Stage 2 generates the code.
   */
  readonly phase = input<'preparing' | 'attempt'>('attempt');
  /** The attempt is being created and the kind of challenge is still unknown. */
  readonly opening = input(false);
  /** Title of the challenge, as the heading of the screen. */
  readonly heading = input('');
  readonly titleLoading = input(false);
  /** Stage to open on when coming from an earlier screen of the same flow. */
  readonly resumeStage = input<number | null>(null);
  /** While preparing: the attempt was refused, so Stage 2 shows the container's failure. */
  readonly pendingFailed = input(false);
  /** Statement of the challenge (README). */
  readonly statement = input<string | null>(null);
  /** Styled HTML statement from the introduction, shown on Stage 1 when available. */
  readonly introStatement = input<string | null>(null);
  protected readonly framedStatement = computed(
    () => this.stage() === 1 && hasOwnBackground(this.introStatement()),
  );
  readonly markdown = input(false);
  readonly statementLoading = input(false);
  readonly statementFailed = input(false);
  readonly loading = input(false);
  readonly failed = input(false);
  readonly waitingForActivation = input(false);
  readonly mandatoryKind = input<MandatoryConditionKind | null>(null);
  readonly deadlineLeft = input<string | null>(null);
  readonly deadlineClose = input<string | null>(null);
  readonly chips = input<readonly LaunchBriefChip[]>([]);
  readonly facts = input<readonly IntroFact[]>([]);
  readonly helpers = input<readonly string[]>([]);
  readonly repoStatus = input<WorkspaceStatus | null>(null);

  /** Moment of Stage 2, decided by the container. */
  readonly state = input.required<LaunchState>();
  /** Command that installs the macOS app, or null while none is published. */
  readonly macosInstallCommand = input<string | null>(null);
  /** Long `docker run` with the code, shown in Help (or as fallback if no short command). */
  readonly runCommand = input<RunCommandResult<string> | null>(null);
  readonly shell = input<RunCommandShell>('powershell');
  readonly shells = input<readonly LaunchShellOption[]>([]);
  readonly code = input<PairingCode | null>(null);
  readonly canRequest = input(false);
  readonly codeForOtherSystem = input(false);
  readonly troubles = input<readonly DockerRunTrouble[]>([]);
  readonly diagnostics = input('');
  readonly showPairing = input(false);
  readonly pairingCode = input<string | null>(null);

  readonly requestCode = output<void>();
  readonly codeExpired = output<void>();
  readonly shellChange = output<RunCommandShell>();
  readonly selectedOs = input<LaunchOs>('linux');
  readonly osChange = output<LaunchOs>();
  readonly stageChange = output<number>();

  protected readonly showSoundToggle = computed(() => this.appearance?.appearance() !== 'sober');
  protected readonly language = computed(
    () => this.chips().find(chip => chip.kind === 'language')?.label ?? null,
  );
  protected readonly modality = computed(
    () => this.chips().find(chip => chip.kind === 'modality')?.label ?? null,
  );
  protected readonly levels = LEVELS;
  protected readonly lastStage = LAST_STAGE;
  /** Stage shown: 1 is the statement, 2 is install & connect. */
  protected readonly stage = signal(1);
  protected readonly spinning = signal<number | null>(null);
  protected readonly drawer = signal<'readme' | 'help' | 'requirements'>('help');
  protected readonly drawerOpen = signal(false);
  protected readonly copiedTarget = signal<'command' | 'code' | null>(null);
  protected readonly os = this.selectedOs;
  protected readonly guide = computed(() => LAUNCH_OS_GUIDE[this.os()]);
  protected readonly osOptions = computed(() => {
    this.i18n.lang();
    return OS_IDS.map(id => ({
      value: id,
      label: this.i18n.t(`attemptLaunch.wizard.computer.os.${id}`),
    }));
  });
  protected readonly drawerTitle = computed(() => {
    const kind = this.drawer();
    if (kind === 'requirements') return 'attemptLaunch.wizard.requirementsTitle';
    return kind === 'help' ? 'attemptLaunch.helpTitle' : 'attemptLaunch.wizard.readme';
  });

  protected readonly liveCode = computed(() => (this.state() === 'live' ? this.code() : null));
  protected readonly shortCommand = computed(() => {
    const code = this.code();
    if (this.os() === 'windows') {
      return code?.windowsLaunchCommand ?? this.unixFallback();
    }
    return code?.unixLaunchCommand ?? null;
  });
  private readonly unixFallback = computed(() => {
    const code = this.code();
    return this.os() === 'windows' && this.guide().launch !== 'app' && !code?.windowsLaunchCommand
      ? (code?.unixLaunchCommand ?? null)
      : null;
  });
  protected readonly shortCommandIsFallback = computed(() => this.unixFallback() !== null);
  protected readonly fallbackOsLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('attemptLaunch.shortCommand.os.linux');
  });
  protected readonly primaryCommand = computed(() => {
    const short = this.shortCommand();
    if (short) return short;
    const full = this.runCommand();
    return full?.ok ? full.value : null;
  });
  protected readonly shellOptions = computed(() =>
    this.shells().map(option => ({ value: option.id, label: option.label })),
  );
  protected readonly shellLabel = computed(
    () => this.shells().find(option => option.id === this.shell())?.label ?? this.guide().terminal,
  );

  private moved = false;
  private focusPending = false;
  private spinTimer: ReturnType<typeof setTimeout> | undefined;
  private copyTimer: ReturnType<typeof setTimeout> | undefined;

  // ---- Repository creation: a bar and rotating phrases while it lasts --------------------------
  private readonly elapsedMs = signal(0);
  private readonly phraseIndex = signal(0);
  private readonly readyShown = signal(false);
  protected readonly creating = computed(() => this.repoStatus() === 'PROVISIONING');
  protected readonly repoReady = computed(() => this.repoStatus() === 'READY');
  protected readonly phraseVisible = computed(() => this.creating() || this.readyShown());
  protected readonly forgeVisible = computed(() => this.phraseVisible());
  protected readonly canGenerate = computed(
    () => this.canRequest() && !this.waitingForActivation(),
  );
  protected readonly forgeValue = computed(() =>
    this.repoReady() ? 100 : forgeProgress(this.elapsedMs()),
  );
  protected readonly forgeSlow = computed(() => this.creating() && this.elapsedMs() > SLOW_MS);
  protected readonly forgeText = computed(() => {
    this.i18n.lang();
    if (this.repoReady()) {
      return this.i18n.t('attemptLaunch.wizard.repoState.done');
    }
    if (this.forgeSlow()) {
      return this.i18n.t('attemptLaunch.wizard.repoState.slow');
    }
    return this.i18n.t(`attemptLaunch.wizard.phrases.${this.phraseIndex()}`);
  });

  constructor() {
    effect(onCleanup => {
      if (!this.creating()) {
        return;
      }
      untracked(() => this.elapsedMs.set(0));
      const startedAt = Date.now();
      const tick = setInterval(() => this.elapsedMs.set(Date.now() - startedAt), TICK_MS);
      const rotate = setInterval(
        () => this.phraseIndex.update(index => nextPhraseIndex(index, FORGE_PHRASE_COUNT)),
        FORGE_PHRASE_MS,
      );
      onCleanup(() => {
        clearInterval(tick);
        clearInterval(rotate);
      });
    });

    let wasCreating = false;
    effect(onCleanup => {
      const creating = this.creating();
      if (wasCreating && this.repoReady()) {
        untracked(() => this.readyShown.set(true));
        const timer = setTimeout(() => this.readyShown.set(false), FORGE_READY_VISIBLE_MS);
        onCleanup(() => clearTimeout(timer));
      }
      wasCreating = creating;
    });

    effect(() => {
      const state = this.state();
      const resume = this.resumeStage();
      untracked(() => {
        if (this.moved) {
          return;
        }
        if (this.phase() === 'attempt' && state !== 'preparing' && state !== 'empty') {
          this.stage.set(LAST_STAGE);
        } else if (resume !== null) {
          const normalized = Math.max(1, Math.min(LAST_STAGE, resume));
          this.stage.set(normalized);
        }
      });
    });

    effect(() => {
      if (this.pendingFailed()) {
        untracked(() => this.stage.set(LAST_STAGE));
      }
    });

    this.destroyRef.onDestroy(() => {
      clearTimeout(this.spinTimer);
      clearTimeout(this.copyTimer);
    });

    let previous: { state: LaunchState; code: string | null } | undefined;
    afterRenderEffect(() => {
      const state = this.state();
      const code = this.code()?.code ?? null;
      const before = previous;
      previous = { state, code };
      if (before === undefined || this.stage() !== LAST_STAGE) {
        return;
      }
      if (state === 'expired' && before.state !== 'expired') {
        this.focusInside('[data-focus-target="expired"] button');
      } else if (state === 'live' && (before.state !== 'live' || before.code !== code)) {
        this.focusInside('#wizard-title');
      }
    });

    afterRenderEffect(() => {
      this.stage();
      if (this.focusPending) {
        this.focusPending = false;
        this.host.nativeElement.querySelector<HTMLElement>('#wizard-title')?.focus();
      }
    });
  }

  protected osText(part: string): string {
    return this.i18n.t(`attemptLaunch.wizard.os.${this.os()}.${part}`);
  }

  protected goTo(index: number): void {
    if (index < 1 || index > LAST_STAGE || index === this.stage()) {
      return;
    }
    if (index > this.stage()) {
      this.spinning.set(index);
      clearTimeout(this.spinTimer);
      this.spinTimer = setTimeout(() => this.spinning.set(null), SPIN_MS);
    }
    this.moved = true;
    this.focusPending = true;
    this.stage.set(index);
    this.stageChange.emit(index);
  }

  protected next(): void {
    this.goTo(this.stage() + 1);
  }

  protected back(): void {
    this.goTo(this.stage() - 1);
  }

  protected onShell(value: string): void {
    const picked = this.shells().find(option => option.id === value);
    if (picked) {
      this.shellChange.emit(picked.id);
    }
  }

  protected onOs(value: string): void {
    const picked = OS_IDS.find(id => id === value);
    if (picked) {
      this.osChange.emit(picked);
    }
  }

  protected openDrawer(kind: 'readme' | 'help' | 'requirements'): void {
    const switching = this.drawerOpen() && this.drawer() !== kind;
    this.drawer.set(kind);
    this.drawerOpen.set(true);
    if (switching) {
      // The button that was pressed lives in the content that just went away: move the focus to
      // the new content instead of letting it fall on <body>.
      afterNextRender(
        () => this.host.nativeElement.querySelector<HTMLElement>('[data-drawer-focus]')?.focus(),
        { injector: this.injector },
      );
    }
  }

  protected request(): void {
    clearTimeout(this.copyTimer);
    this.copiedTarget.set(null);
    this.requestCode.emit();
  }

  protected toggleSound(): void {
    this.sounds.setEnabled(!this.sounds.enabled());
  }

  protected copyText(value: string, target: 'command' | 'code'): void {
    const clipboard = this.document.defaultView?.navigator.clipboard;
    if (!clipboard) {
      return;
    }
    // Only a copy that went through says "Copied": a rejected write leaves the label alone.
    void clipboard.writeText(value).then(
      () => {
        this.copiedTarget.set(target);
        clearTimeout(this.copyTimer);
        this.copyTimer = setTimeout(() => this.copiedTarget.set(null), COPY_FEEDBACK_MS);
      },
      () => undefined,
    );
  }

  private focusInside(selector: string): void {
    const host = this.host.nativeElement;
    const focused = this.document.activeElement;
    if (focused && focused !== this.document.body && !host.contains(focused)) {
      return;
    }
    host.querySelector<HTMLElement>(selector)?.focus();
  }

  protected openApp(uri: string): void {
    this.document.defaultView?.location.assign(uri);
  }

  protected onClick(event: MouseEvent): void {
    const target = event.target instanceof Element ? event.target : null;
    const button = target?.closest('button');
    if (
      !button ||
      button.disabled ||
      button.closest('app-bug-guard') ||
      button.closest('[data-testid="wizard-sound"]')
    ) {
      return;
    }
    this.sounds.play(button.closest('[data-sound="ready"]') ? 'ready' : 'tab');
  }
}
