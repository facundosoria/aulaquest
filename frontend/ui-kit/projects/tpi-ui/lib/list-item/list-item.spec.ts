import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';
import { AppearanceService } from '../theme/appearance.service';
import { GenericListItem } from './list-item';

@Component({
  imports: [GenericListItem],
  template: `
    <div role="list">
      <generic-list-item title="Apunte" meta="PDF · 2 MB" icon="pdf" href="/apunte.pdf">
        <button trailing type="button">Descargar</button>
      </generic-list-item>
      <generic-list-item title="Abrir" clickable (itemClick)="clicks = clicks + 1" />
      <generic-list-item title="Solo texto" />
      <generic-list-item title="Unidad 1" [link]="['/unidades', 1]" href="/ignorado" />
    </div>
  `,
})
class Host {
  clicks = 0;
}

function setup() {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  const items = fixture.nativeElement.querySelectorAll(
    'generic-list-item',
  ) as NodeListOf<HTMLElement>;
  return { fixture, items };
}

describe('GenericListItem', () => {
  it('renders a link with title, meta and icon when it has an href', () => {
    const { items } = setup();
    const link = items[0].querySelector('a')!;
    expect(items[0].getAttribute('role')).toBe('listitem');
    expect(link.getAttribute('href')).toBe('/apunte.pdf');
    expect(link.textContent).toContain('Apunte');
    expect(link.textContent).toContain('PDF · 2 MB');
    expect(link.querySelector('generic-icon')).not.toBeNull();
  });

  it('keeps trailing controls outside the link', () => {
    const { items } = setup();
    const trailing = items[0].querySelector('button')!;
    expect(trailing.textContent).toContain('Descargar');
    expect(trailing.closest('a')).toBeNull();
  });

  it('stretches the link over the row but keeps trailing controls above it', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <generic-list-item title="Moderación" href="/moderacion">
          <span trailing class="badge">2</span>
          <button trailing type="button">Menú</button>
        </generic-list-item>
      `,
    })
    class TrailingHost {}

    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(TrailingHost);
    fixture.detectChanges();
    const item = fixture.nativeElement.querySelector('generic-list-item') as HTMLElement;
    expect(getComputedStyle(item).position).toBe('relative');
    const control = getComputedStyle(item.querySelector('button[trailing]')!);
    expect(control.position).toBe('relative');
    expect(control.zIndex).toBe('1');
    expect(getComputedStyle(item.querySelector('.badge')!).position).not.toBe('relative');
  });

  it('renders a button that emits itemClick when clickable', () => {
    const { fixture, items } = setup();
    items[1].querySelector('button')!.click();
    expect(fixture.componentInstance.clicks).toBe(1);
  });

  it('renders plain text without link or button otherwise', () => {
    const { items } = setup();
    expect(items[2].querySelector('a, button')).toBeNull();
    expect(items[2].textContent).toContain('Solo texto');
  });

  describe('active', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <generic-list-item title="A" href="/a" [active]="on()" />
        <generic-list-item title="B" clickable [active]="on()" />
        <generic-list-item title="C" link="/c" [active]="on()" />
        <generic-list-item title="D" [active]="on()" />
        <generic-list-item title="E" href="/e" />
      `,
    })
    class ActiveHost {
      on = signal(true);
    }

    function setupActive() {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(ActiveHost);
      fixture.detectChanges();
      const items = Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item'),
      ) as HTMLElement[];
      return { fixture, items };
    }

    it('sets aria-current="page" on the link or button, never on the host', () => {
      const { items } = setupActive();
      expect(items[0].querySelector('a')!.getAttribute('aria-current')).toBe('page');
      expect(items[1].querySelector('button')!.getAttribute('aria-current')).toBe('page');
      expect(items[2].querySelector('a')!.getAttribute('aria-current')).toBe('page');
      items.forEach(item => expect(item.hasAttribute('aria-current')).toBe(false));
    });

    it('renders no aria-current on a non-interactive row', () => {
      const { items } = setupActive();
      expect(items[3].querySelector('[aria-current]')).toBeNull();
    });

    it('removes aria-current when inactive and by default', () => {
      const { fixture, items } = setupActive();
      expect(items[4].querySelector('[aria-current]')).toBeNull();
      fixture.componentInstance.on.set(false);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('[aria-current]')).toBeNull();
      expect(fixture.nativeElement.querySelector('.active')).toBeNull();
    });
  });

  describe('current', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <generic-list-item title="A" href="/a" active current="true" />
        <generic-list-item title="B" clickable active current="true" />
        <generic-list-item title="C" link="/c" active current="true" />
        <generic-list-item title="D" href="/d" current="true" />
        <generic-list-item title="E" href="/e" active />
      `,
    })
    class CurrentHost {}

    function setupCurrent() {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(CurrentHost);
      fixture.detectChanges();
      const items = Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item'),
      ) as HTMLElement[];
      return { items };
    }

    it('uses the chosen value of aria-current on the link or button of an active row', () => {
      const { items } = setupCurrent();
      expect(items[0].querySelector('a')!.getAttribute('aria-current')).toBe('true');
      expect(items[1].querySelector('button')!.getAttribute('aria-current')).toBe('true');
      expect(items[2].querySelector('a')!.getAttribute('aria-current')).toBe('true');
    });

    it('keeps aria-current="page" when the value is not chosen', () => {
      const { items } = setupCurrent();
      expect(items[4].querySelector('a')!.getAttribute('aria-current')).toBe('page');
    });

    it('renders no aria-current on a row that is not active, whatever its value', () => {
      const { items } = setupCurrent();
      expect(items[3].querySelector('[aria-current]')).toBeNull();
    });
  });

  describe('icon rendering', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <generic-list-item title="Default" icon="scroll" clickable />
        <generic-list-item title="Line" icon="scroll" iconRendering="line" clickable />
        <generic-list-item title="Plain" icon="folder" clickable />
      `,
    })
    class IconRenderingHost {}

    function setupIcons(appearance: 'sober' | 'arcade') {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      TestBed.inject(AppearanceService).set(appearance);
      const fixture = TestBed.createComponent(IconRenderingHost);
      fixture.detectChanges();
      const icons = Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item generic-icon'),
      ) as HTMLElement[];
      return { icons };
    }

    it('hides a decorative icon in the sober appearance by default', () => {
      const { icons } = setupIcons('sober');
      expect(icons[0].querySelector('svg')).toBeNull();
    });

    it('draws the line icon in the sober appearance when asked to', () => {
      const { icons } = setupIcons('sober');
      expect(icons[1].querySelector('svg')).not.toBeNull();
      expect(icons[1].querySelector('.line-set')).not.toBeNull();
    });

    it('draws a non-decorative icon in the sober appearance without being asked', () => {
      const { icons } = setupIcons('sober');
      expect(icons[2].querySelector('svg')).not.toBeNull();
    });

    it('draws the icon in the arcade appearance whatever the rendering', () => {
      const { icons } = setupIcons('arcade');
      expect(icons[0].querySelector('svg')).not.toBeNull();
    });
  });

  describe('icon slot', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <generic-list-item title="Slot" icon="pdf" clickable>
          <span icon class="custom">★</span>
        </generic-list-item>
        <generic-list-item title="Input" icon="pdf" clickable />
        <generic-list-item title="None" clickable />
      `,
    })
    class SlotHost {}

    function setupSlot() {
      const fixture = TestBed.createComponent(SlotHost);
      fixture.detectChanges();
      return Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item'),
      ) as HTMLElement[];
    }

    it('projects the [icon] content into the row, ahead of the icon input', () => {
      const [slot] = setupSlot();
      const projected = slot.querySelector('button .lead-slot .custom');
      expect(projected?.textContent).toBe('★');
      // The input icon stays in the DOM; the hiding is a CSS rule (see the next test).
      expect(slot.querySelector('.lead-slot:has(*) + .lead')).not.toBeNull();
    });

    it('hides the icon input behind a filled slot through the component styles', () => {
      const [slot, input] = setupSlot();
      const lead = (el: HTMLElement) => el.querySelector('generic-icon.lead') as HTMLElement;
      expect(getComputedStyle(lead(slot)).display).toBe('none');
      expect(getComputedStyle(lead(input)).display).not.toBe('none');
    });

    it('projects the [leading] content into the row ahead of the icon input', () => {
      @Component({
        imports: [GenericListItem],
        template: `
          <generic-list-item title="User row" icon="pdf" clickable>
            <span leading class="avatar">Profile</span>
          </generic-list-item>
        `,
      })
      class LeadingSlotHost {}

      const fixture = TestBed.createComponent(LeadingSlotHost);
      fixture.detectChanges();
      const item = fixture.nativeElement.querySelector('generic-list-item') as HTMLElement;
      const avatar = item.querySelector('.lead-slot .avatar');
      expect(avatar?.textContent).toBe('Profile');
      const lead = item.querySelector('generic-icon.lead') as HTMLElement;
      expect(getComputedStyle(lead).display).toBe('none');
    });

    it('draws the icon input when the slot is empty', () => {
      const [, input, none] = setupSlot();
      expect(input.querySelector('.lead-slot:has(*)')).toBeNull();
      expect(input.querySelector('generic-icon.lead')).not.toBeNull();
      expect(none.querySelector('generic-icon')).toBeNull();
    });
  });

  describe('selected', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <div role="radiogroup" aria-label="Tipo">
          <generic-list-item title="A" clickable [selected]="pick() === 'a'" />
          <generic-list-item title="B" clickable [selected]="pick() === 'b'" />
          <generic-list-item title="C" clickable selected />
          <generic-list-item title="D" href="/d" [selected]="false" />
          <generic-list-item title="E" [selected]="false" />
        </div>
        <generic-list-item title="F" clickable />
      `,
    })
    class SelectedHost {
      pick = signal('a');
    }

    function setupSelected() {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(SelectedHost);
      fixture.detectChanges();
      const items = Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item'),
      ) as HTMLElement[];
      return { fixture, items };
    }

    it('makes each row a radio and reflects the choice in aria-checked', () => {
      const { fixture, items } = setupSelected();
      const radio = (i: number) => items[i].querySelector('[role="radio"]')!;
      expect(radio(0).getAttribute('aria-checked')).toBe('true');
      expect(radio(1).getAttribute('aria-checked')).toBe('false');
      fixture.componentInstance.pick.set('b');
      fixture.detectChanges();
      expect(radio(0).getAttribute('aria-checked')).toBe('false');
      expect(radio(1).getAttribute('aria-checked')).toBe('true');
    });

    it('accepts the bare attribute', () => {
      const { items } = setupSelected();
      expect(items[2].querySelector('button')!.getAttribute('aria-checked')).toBe('true');
    });

    it('does not make a link or a plain row a radio', () => {
      const { items } = setupSelected();
      for (const i of [3, 4]) {
        expect(items[i].querySelector('[role="radio"]')).toBeNull();
        expect(items[i].getAttribute('role')).toBe('listitem');
      }
    });

    it('marks only the chosen row with the accent bar', () => {
      const { items } = setupSelected();
      expect(items[0].querySelector('.row.selected')).not.toBeNull();
      expect(items[1].querySelector('.row.selected')).toBeNull();
    });

    it('drops the listitem role on the host of a radio row', () => {
      const { items } = setupSelected();
      expect(items[0].getAttribute('role')).toBe('none');
    });

    it('leaves a row without selected as a normal list item', () => {
      const { items } = setupSelected();
      expect(items[5].getAttribute('role')).toBe('listitem');
      expect(items[5].querySelector('button')!.hasAttribute('role')).toBe(false);
      expect(items[5].querySelector('[aria-checked]')).toBeNull();
    });
  });

  describe('ariaLabel and focus()', () => {
    @Component({
      imports: [GenericListItem],
      template: `
        <div role="radiogroup" aria-label="Tipo">
          <generic-list-item title="A" clickable [selected]="true" ariaLabel="Option A" />
        </div>
        <generic-list-item title="B" clickable ariaLabel="Open B" />
        <generic-list-item title="C" href="/c" ariaLabel="Go to C" />
        <generic-list-item title="D" [link]="['/d']" ariaLabel="Go to D" />
        <generic-list-item title="E" clickable />
        <generic-list-item title="F" ariaLabel="Ignored" />
        <generic-list-item title="G" clickable ariaLabel="" />
      `,
    })
    class LabelHost {}

    let attached: HTMLElement | null = null;

    afterEach(() => {
      attached?.remove();
      attached = null;
    });

    function setupLabel() {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(LabelHost);
      attached = fixture.nativeElement as HTMLElement;
      document.body.appendChild(attached);
      fixture.detectChanges();
      const items = Array.from(
        fixture.nativeElement.querySelectorAll('generic-list-item'),
      ) as HTMLElement[];
      const refs = fixture.debugElement
        .queryAll(By.directive(GenericListItem))
        .map(d => d.componentInstance as GenericListItem);
      return { fixture, items, refs };
    }

    it('puts aria-label on the radio, button and links, never on the host', () => {
      const { items } = setupLabel();
      expect(items[0].querySelector('[role="radio"]')!.getAttribute('aria-label')).toBe('Option A');
      expect(items[1].querySelector('button')!.getAttribute('aria-label')).toBe('Open B');
      expect(items[2].querySelector('a')!.getAttribute('aria-label')).toBe('Go to C');
      expect(items[3].querySelector('a')!.getAttribute('aria-label')).toBe('Go to D');
      items.forEach(item => expect(item.hasAttribute('aria-label')).toBe(false));
    });

    it('renders no aria-label by default or on a plain row', () => {
      const { items } = setupLabel();
      expect(items[4].querySelector('[aria-label]')).toBeNull();
      expect(items[5].querySelector('[aria-label]')).toBeNull();
    });

    it('renders no aria-label when it is empty, so the title stays the name', () => {
      const { items } = setupLabel();
      const button = items[6].querySelector('button')!;
      expect(button.hasAttribute('aria-label')).toBe(false);
      expect(button.textContent).toContain('G');
    });

    it('focus() lands on the radio, button, href link and router link', () => {
      const { items, refs } = setupLabel();
      for (const [i, sel] of [
        [0, '[role="radio"]'],
        [1, 'button'],
        [2, 'a'],
        [3, 'a'],
      ] as const) {
        refs[i].focus();
        expect(document.activeElement).toBe(items[i].querySelector(sel));
      }
    });

    it('focus() on a plain row does nothing', () => {
      const { refs } = setupLabel();
      const before = document.activeElement;
      refs[5].focus();
      expect(document.activeElement).toBe(before);
    });
  });

  describe('titleLines', () => {
    const longTitle = 'Foro con un título muy largo';

    function setupClamp(inputs: Record<string, unknown>) {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(GenericListItem);
      fixture.componentRef.setInput('title', longTitle);
      for (const [name, value] of Object.entries(inputs)) {
        fixture.componentRef.setInput(name, value);
      }
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('does not clamp by default', () => {
      const el = setupClamp({});
      expect(el.querySelector('.title.clamped')).toBeNull();
      expect(el.querySelector('.row')!.hasAttribute('title')).toBe(false);
    });

    it('clamps the title to the requested lines and keeps the whole text', () => {
      const el = setupClamp({ titleLines: 2 });
      const title = el.querySelector('.title') as HTMLElement;
      expect(title.classList).toContain('clamped');
      expect(title.style.getPropertyValue('--title-lines')).toBe('2');
      expect(getComputedStyle(title).overflow).toBe('hidden');
      expect(title.textContent).toBe(longTitle);
    });

    it.each([
      ['link', { href: '/foro' }, 'a'],
      ['button', { clickable: true }, 'button'],
      ['plain row', {}, 'div'],
    ])('exposes the full title as a tooltip on a %s', (_, inputs, tag) => {
      const el = setupClamp({ titleLines: 1, ...inputs });
      const row = el.querySelector('.row')!;
      expect(row.tagName.toLowerCase()).toBe(tag);
      expect(row.getAttribute('title')).toBe(longTitle);
    });
  });

  it('navigates in-app with link, ahead of href', () => {
    const { items } = setup();
    expect(items[3].querySelector('a')!.getAttribute('href')).toBe('/unidades/1');
  });
});
