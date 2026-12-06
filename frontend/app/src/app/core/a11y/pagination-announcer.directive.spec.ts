import { LiveAnnouncer } from '@angular/cdk/a11y';
import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericPagination } from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from './pagination-announcer.directive';

@Component({
  selector: 'app-pagination-host',
  imports: [GenericPagination, AnnouncePaginationDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-pagination
      appAnnouncePagination
      showingLabel="Mostrando"
      ofLabel="de"
      noun="desafíos"
      [total]="total()"
      [(page)]="page"
      [(pageSize)]="pageSize"
    />
  `,
})
class HostComponent {
  readonly total = signal(87);
  readonly page = signal(0);
  readonly pageSize = signal(12);
}

describe('AnnouncePaginationDirective', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HostComponent;
  let announce: ReturnType<typeof vi.fn>;

  /** The paginator the person clicks: `go` and `setPageSize` are what its buttons call. */
  const paginator = (): GenericPagination =>
    fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;

  async function flush(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function afterDelay(): Promise<void> {
    await vi.advanceTimersByTimeAsync(300);
  }

  beforeEach(async () => {
    vi.useFakeTimers();
    announce = vi.fn().mockResolvedValue(undefined);
    await TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [{ provide: LiveAnnouncer, useValue: { announce } }],
    }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.componentInstance;
    await flush();
  });

  afterEach(() => vi.useRealTimers());

  it('stays silent on the first render', async () => {
    await afterDelay();

    expect(announce).not.toHaveBeenCalled();
  });

  it('announces the range, once and politely, when the person changes the page', async () => {
    paginator().go(1);
    await flush();
    await afterDelay();

    expect(announce).toHaveBeenCalledTimes(1);
    expect(announce).toHaveBeenCalledWith('Mostrando 13–24 de 87 desafíos', 'polite');
  });

  it('announces the last, shorter page with its real end', async () => {
    paginator().go(7);
    await flush();
    await afterDelay();

    expect(announce).toHaveBeenCalledWith('Mostrando 85–87 de 87 desafíos', 'polite');
  });

  it('turns quick clicks into one announcement with the page they ended on', async () => {
    paginator().go(1);
    paginator().go(2);
    paginator().go(3);
    await flush();
    await afterDelay();

    expect(announce).toHaveBeenCalledTimes(1);
    expect(announce).toHaveBeenCalledWith('Mostrando 37–48 de 87 desafíos', 'polite');
  });

  it('announces once when the page size changes, even though the page resets', async () => {
    paginator().setPageSize('24');
    await flush();
    await afterDelay();

    expect(announce).toHaveBeenCalledTimes(1);
    expect(announce.mock.calls[0][0]).toContain('1–24');
  });

  it('does not speak when the parent changes the page (URL, stored view, filter reset)', async () => {
    host.page.set(3);
    host.pageSize.set(24);
    await flush();
    await afterDelay();

    expect(announce).not.toHaveBeenCalled();
  });

  it('does not speak when only the total changes (the data arriving)', async () => {
    host.total.set(200);
    await flush();
    await afterDelay();

    expect(announce).not.toHaveBeenCalled();
  });

  it('uses the total that arrived while it waited, not the one at the click', async () => {
    paginator().go(1);
    host.total.set(120);
    await flush();
    await afterDelay();

    expect(announce).toHaveBeenCalledWith('Mostrando 13–24 de 120 desafíos', 'polite');
  });

  it('does not speak after it is destroyed', async () => {
    paginator().go(1);
    fixture.destroy();
    await afterDelay();

    expect(announce).not.toHaveBeenCalled();
  });
});
