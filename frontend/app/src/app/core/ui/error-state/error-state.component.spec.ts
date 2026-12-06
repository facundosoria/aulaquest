import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ErrorStateComponent } from './error-state.component';

@Component({
  imports: [ErrorStateComponent],
  template: `
    <app-error-state
      title="No pudimos cargar"
      description="Probá de nuevo en un momento."
      [retryLabel]="retryLabel"
      [retryDisabled]="retryDisabled"
      (retry)="retries = retries + 1"
    >
      <a stateAction href="/back">Volver</a>
      <p class="reference">Ref 123</p>
    </app-error-state>
  `,
})
class HostComponent {
  retryLabel: string | null = 'Reintentar';
  retryDisabled = false;
  retries = 0;
}

describe('ErrorStateComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HTMLElement;

  const retryButton = (): HTMLElement | null => host.querySelector<HTMLElement>('generic-button');

  beforeEach(() => {
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  it('is announced as an alert and shows title and description', () => {
    expect(host.querySelector('[role="alert"]')).not.toBeNull();
    expect(host.textContent).toContain('No pudimos cargar');
    expect(host.textContent).toContain('Probá de nuevo en un momento.');
  });

  it('emits retry when the retry button is pressed', () => {
    retryButton()?.querySelector('button')?.click();

    expect(fixture.componentInstance.retries).toBe(1);
  });

  it('offers no retry without a label, as in a 403 or a 404', () => {
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.retryLabel = null;
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    expect(retryButton()).toBeNull();
  });

  it('disables the retry while it is locked', () => {
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.retryDisabled = true;
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    expect(retryButton()?.querySelector('button')?.disabled).toBe(true);
  });

  it('does not emit retry when clicked while retry is disabled', () => {
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.retryDisabled = true;
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    retryButton()?.click();
    retryButton()?.querySelector('button')?.click();

    expect(fixture.componentInstance.retries).toBe(0);
  });

  it('projects the way out and the extra content', () => {
    expect(host.querySelector('a[href="/back"]')?.textContent).toContain('Volver');
    expect(host.querySelector('.reference')?.textContent).toContain('Ref 123');
  });
});
