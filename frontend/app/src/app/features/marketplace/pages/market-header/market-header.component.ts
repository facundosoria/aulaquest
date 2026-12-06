import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { pollEvery } from '../../../../core/utils/poll-every';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { MarketReturnService } from '../../data-access/market-return.service';
import { CourseMarketHeaderComponent } from '../../ui/course-market-header';

/** Milliseconds between silent wallet balance polls for students in the market. */
export const MARKET_BALANCE_POLL_MS = 15_000;

/** One data boundary for the header of every course market tab. */
@Component({
  selector: 'app-market-header',
  imports: [NgTemplateOutlet, CourseMarketHeaderComponent],
  template: `
    <ng-template #purchaseTracking><ng-content /></ng-template>
    <app-course-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
      [courses]="data.courses()"
      [coursesLoading]="data.assigned.isLoading()"
      [balance]="balance()"
      [reservedBalance]="reserved()"
      [returnTo]="returnTo()"
      [walletFailed]="data.accountErrorOf(courseId())"
      (retryWallet)="data.reloadAccount()"
    >
      <ng-container [ngTemplateOutlet]="purchaseTracking" />
    </app-course-market-header>
  `,
  styles: `
    :host {
      display: block;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketHeaderComponent {
  readonly courseId = input.required<string>();
  readonly courseName = input<string | null>(null);
  /** Personal money and purchase history are only available to students. */
  readonly showInventory = input(true);
  protected readonly data = inject(MarketHeaderDataService);
  private readonly wallet = computed(() => this.data.walletOf(this.courseId()));
  protected readonly balance = computed(() => this.wallet()?.available ?? null);
  protected readonly reserved = computed(() => this.wallet()?.reserved ?? null);
  private readonly marketReturn = inject(MarketReturnService);
  /** The 3D world unit the market was opened from (#1369). */
  protected readonly returnTo = computed(() => this.marketReturn.returnUrlFor(this.courseId()));

  constructor() {
    effect(() => {
      const courseId = this.showInventory() ? this.courseId() : undefined;
      if (courseId !== undefined && untracked(() => this.data.accountOf(courseId) !== undefined)) {
        this.data.refreshOpenAccount();
      }
      this.data.openAccount(courseId);
    });

    pollEvery(
      () => {
        if (this.showInventory()) {
          this.data.refreshOpenAccount();
        }
      },
      {
        intervalMs: MARKET_BALANCE_POLL_MS,
        isBusy: () => this.data.accountLoadingOf(this.courseId()),
      },
    );
  }
}
