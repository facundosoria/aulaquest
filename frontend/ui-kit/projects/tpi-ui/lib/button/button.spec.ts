import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericButton } from './button';

describe('GenericButton', () => {
  let component: GenericButton;
  let fixture: ComponentFixture<GenericButton>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericButton],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericButton);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  describe('busy and pressed', () => {
    const native = () => fixture.nativeElement.querySelector('button') as HTMLButtonElement;

    it('leaves aria-busy, aria-pressed and the spinner out by default', () => {
      expect(native().getAttribute('aria-busy')).toBeNull();
      expect(native().getAttribute('aria-pressed')).toBeNull();
      expect(fixture.nativeElement.querySelector('generic-spinner')).toBeNull();
    });

    it('shows a decorative spinner and aria-busy while busy, keeping the button focusable', () => {
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();
      expect(native().getAttribute('aria-busy')).toBe('true');
      expect(native().disabled).toBe(false);
      expect(native().classList).toContain('tpi-is-loading');
      expect(native().querySelector('.tpi-btn-spinner')!.getAttribute('aria-hidden')).toBe('true');
    });

    it('blocks activation while busy and restores it afterwards', () => {
      const parent = document.createElement('div');
      parent.appendChild(fixture.nativeElement);
      let clicks = 0;
      parent.addEventListener('click', () => clicks++);
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();
      native().click();
      expect(clicks).toBe(0);
      fixture.componentRef.setInput('busy', false);
      fixture.detectChanges();
      native().click();
      expect(clicks).toBe(1);
    });

    it('renders aria-pressed for true and false and styles the pressed state', () => {
      fixture.componentRef.setInput('pressed', true);
      fixture.detectChanges();
      expect(native().getAttribute('aria-pressed')).toBe('true');
      expect(native().classList).toContain('tpi-is-pressed');
      fixture.componentRef.setInput('pressed', false);
      fixture.detectChanges();
      expect(native().getAttribute('aria-pressed')).toBe('false');
      expect(native().classList).not.toContain('tpi-is-pressed');
    });

    it('applies busy and pressed to the link variant too', () => {
      fixture.componentRef.setInput('variant', 'link');
      fixture.componentRef.setInput('busy', true);
      fixture.componentRef.setInput('pressed', true);
      fixture.detectChanges();
      expect(native().getAttribute('aria-busy')).toBe('true');
      expect(native().getAttribute('aria-pressed')).toBe('true');
    });
  });

  it('should create the button component', () => {
    expect(component).toBeTruthy();
  });

  it('should default to the primary variant at medium size', () => {
    expect(component.variant()).toBe('primary');
    expect(component.size()).toBe('md');
    expect(component.disabled()).toBe(false);
  });

  it('should render the kit button classes', () => {
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(button.classList.contains('tpi-btn')).toBe(true);
    expect(button.classList.contains('tpi-btn-primary')).toBe(true);
    expect(button.classList.contains('tpi-btn-sm')).toBe(false);
  });

  it.each(['scene', 'scene-success', 'scene-danger'] as const)(
    'should render the %s arcade scene variant',
    variant => {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();
      const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
      expect(button.classList.contains(`tpi-btn-${variant}`)).toBe(true);
    },
  );

  it('should apply the small size class', () => {
    fixture.componentRef.setInput('size', 'sm');
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(button.classList.contains('tpi-btn-sm')).toBe(true);
  });

  it('should treat bare boolean attributes as true', () => {
    fixture.componentRef.setInput('block', '');
    fixture.componentRef.setInput('iconOnly', '');
    fixture.componentRef.setInput('destructive', '');
    fixture.componentRef.setInput('disabled', '');
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(button.classList.contains('tpi-btn-block')).toBe(true);
    expect(button.classList.contains('tpi-btn-icon')).toBe(true);
    expect(button.classList.contains('tpi-danger')).toBe(true);
    expect(button.disabled).toBe(true);
  });

  it('should leave aria-expanded and aria-controls out by default', () => {
    for (const variant of ['primary', 'link']) {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();
      const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
      expect(button.hasAttribute('aria-expanded'), variant).toBe(false);
      expect(button.hasAttribute('aria-controls'), variant).toBe(false);
    }
  });

  it('should expose aria-expanded and aria-controls on both render variants', () => {
    fixture.componentRef.setInput('ariaControls', 'detail-1');
    for (const variant of ['primary', 'link']) {
      fixture.componentRef.setInput('variant', variant);
      fixture.componentRef.setInput('ariaExpanded', false);
      fixture.detectChanges();
      const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
      expect(button.getAttribute('aria-expanded'), variant).toBe('false');
      expect(button.getAttribute('aria-controls'), variant).toBe('detail-1');

      fixture.componentRef.setInput('ariaExpanded', true);
      fixture.detectChanges();
      expect(button.getAttribute('aria-expanded'), variant).toBe('true');
    }
  });

  it('should leave aria-describedby out by default', () => {
    for (const variant of ['primary', 'link']) {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();
      const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
      expect(button.hasAttribute('aria-describedby'), variant).toBe(false);
    }
  });

  it('should point a disabled button at the element that explains why', () => {
    fixture.componentRef.setInput('ariaDescribedBy', 'save-hint');
    fixture.componentRef.setInput('disabled', true);
    for (const variant of ['primary', 'link']) {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();
      const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
      expect(button.getAttribute('aria-describedby'), variant).toBe('save-hint');
      expect(button.disabled, variant).toBe(true);
    }
  });

  it('focuses the native button of every variant', () => {
    document.body.appendChild(fixture.nativeElement);
    for (const variant of ['primary', 'link']) {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();

      component.focus();

      expect(document.activeElement, variant).toBe(fixture.nativeElement.querySelector('button'));
    }
    fixture.nativeElement.remove();
  });

  it('renders outline-success as a kit button class', () => {
    fixture.componentRef.setInput('variant', 'outline-success');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button').className).toContain(
      'tpi-btn-outline-success',
    );
  });

  it('renders a decorative icon on the chosen side without changing the accessible name', () => {
    fixture.componentRef.setInput('icon', 'check');
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    const glyph = button.querySelector('generic-icon') as HTMLElement;
    expect(glyph).not.toBeNull();
    expect(glyph.getAttribute('aria-hidden')).toBe('true');
    expect(button.firstElementChild).toBe(glyph);

    fixture.componentRef.setInput('iconPosition', 'end');
    fixture.detectChanges();
    expect(button.lastElementChild).toBe(button.querySelector('generic-icon'));
    expect(button.querySelectorAll('generic-icon').length).toBe(1);
  });

  it('renders no icon by default', () => {
    expect(fixture.nativeElement.querySelector('generic-icon')).toBeNull();
  });
});
