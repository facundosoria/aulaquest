import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChallengeResolutionLinkComponent } from './challenge-resolution-link.component';

const CHALLENGE_ID = '123e4567-e89b-12d3-a456-426614174000';

describe('ChallengeResolutionLinkComponent', () => {
  let fixture: ComponentFixture<ChallengeResolutionLinkComponent>;
  let host: HTMLElement;

  const render = (inputs: {
    title: string | null;
    challengeId: string | null;
    canLink: boolean;
  }): void => {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChallengeResolutionLinkComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(ChallengeResolutionLinkComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('names the challenge the post resolves', () => {
    render({ title: 'Grafos: BFS', challengeId: CHALLENGE_ID, canLink: false });

    expect(host.textContent?.replace(/\s+/g, ' ').trim()).toBe('Resolución de: Grafos: BFS');
  });

  it('links staff to the read-only preview of the challenge', () => {
    render({ title: 'Grafos: BFS', challengeId: CHALLENGE_ID, canLink: true });

    const link = host.querySelector('a');
    expect(link?.getAttribute('href')).toBe(`/challenges/${CHALLENGE_ID}/preview`);
    expect(link?.textContent?.trim()).toBe('Grafos: BFS');
  });

  it('shows the same text without a link to anyone who cannot open the challenge', () => {
    render({ title: 'Grafos: BFS', challengeId: CHALLENGE_ID, canLink: false });

    expect(host.querySelector('a')).toBeNull();
  });

  it('does not link a post that has no challenge', () => {
    render({ title: null, challengeId: null, canLink: true });

    expect(host.querySelector('a')).toBeNull();
  });

  it('uses a neutral text, never the identifier, when the title is unknown', () => {
    render({ title: null, challengeId: CHALLENGE_ID, canLink: true });

    expect(host.textContent).toContain('Desafío sin título');
    expect(host.textContent).not.toContain(CHALLENGE_ID);
    expect(host.querySelector('a')?.textContent).not.toContain(CHALLENGE_ID);
  });
});
