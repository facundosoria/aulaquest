import { type DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Subject } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceWizardComponent } from './resource-wizard.component';
import { MAX_BATCH_RESOURCES, type ResourceUploadPort } from './resource-wizard.batch';
import type { WizardPanelRow } from './resource-wizard.state';
import type { ResourceUploadEvent } from './resource-wizard.upload';

function el(debug: DebugElement): HTMLElement {
  return debug.nativeElement as HTMLElement;
}

function pdf(): File {
  return new File(['contenido'], 'apunte-unidad-2.pdf', { type: 'application/pdf' });
}

describe('ResourceWizardComponent: the batch', () => {
  async function create(
    port: ResourceUploadPort | null = null,
  ): Promise<ComponentFixture<ResourceWizardComponent>> {
    await TestBed.configureTestingModule({
      imports: [ResourceWizardComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ResourceWizardComponent);
    fixture.componentRef.setInput('uploadPort', port);
    fixture.detectChanges();
    return fixture;
  }

  function listItems(fixture: ComponentFixture<ResourceWizardComponent>): DebugElement[] {
    return fixture.debugElement.queryAll(By.css('.items > li'));
  }

  function footerButton(
    fixture: ComponentFixture<ResourceWizardComponent>,
    key: string,
  ): DebugElement | undefined {
    return fixture.debugElement
      .queryAll(By.css('.footer generic-button'))
      .find(button => el(button).textContent.trim() === key);
  }

  it('previews each resource with its own requirement and availability', async () => {
    const fixture = await create();
    const batch = fixture.componentInstance.batch;
    batch.add();
    const [first, second] = batch.items();
    first.state.patch({ title: 'Guía' });
    second.state.patch({ title: 'Video' });
    first.state.setRequirementKind('none');
    second.state.availability.set({ kind: 'from', from: '2026-11-24', to: '' });

    // The one in the editor must not paint the others, whichever it is.
    for (const active of [first, second]) {
      batch.select(active.id);
      const rows = (
        fixture.componentInstance as unknown as { newPanelRows: () => WizardPanelRow[] }
      ).newPanelRows();

      expect(rows[0].requirement).toContain('roadmapNodes.requirement.none');
      expect(rows[1].requirement).toContain('roadmapNodes.requirement.after');
      expect(rows[0].availability).toContain('roadmapNodes.availability.always');
      expect(rows[1].availability).toContain('roadmapNodes.availability.from');
    }
  });

  it('lists every resource with its state: missing parts, then ready', async () => {
    const fixture = await create();
    const batch = fixture.componentInstance.batch;
    batch.add();
    const first = batch.items()[0];
    first.state.pickKind('link');
    first.state.patch({ title: 'Guía', linkUrl: 'https://example.com/guia' });
    fixture.detectChanges();

    const items = listItems(fixture);
    expect(items).toHaveLength(2);
    expect(el(items[0]).textContent).toContain('resourceWizard.batch.ready');
    expect(el(items[1]).textContent).toContain('resourceWizard.batch.missing');
  });

  it('shows the state of a resource after the teacher tried to continue', async () => {
    const fixture = await create();
    fixture.componentInstance.batch.state.showErrors(1);
    fixture.detectChanges();

    expect(el(listItems(fixture)[0]).querySelector('.item-status')?.classList).toContain('bad');
  });

  it('adds up to eight resources and then says the batch is full', async () => {
    const fixture = await create();
    const batch = fixture.componentInstance.batch;
    for (let i = 1; i < MAX_BATCH_RESOURCES; i++) batch.add();
    fixture.detectChanges();

    expect(listItems(fixture)).toHaveLength(MAX_BATCH_RESOURCES);
    const addButton = el(fixture.debugElement.query(By.css('.addtab'))) as HTMLButtonElement;
    expect(addButton.disabled).toBe(true);
    expect(el(fixture.debugElement).textContent).toContain('resourceWizard.list.full');
  });

  it('removes a resource from the row menu, but the last one has no menu', async () => {
    const fixture = await create();
    expect(fixture.debugElement.query(By.css('.item-actions'))).toBeNull();

    fixture.componentInstance.batch.add();
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.css('.item-actions'))).toHaveLength(2);
  });

  it('opens the phone list from its toggle, and closes it after a pick', async () => {
    const fixture = await create();
    fixture.componentInstance.batch.add();
    fixture.detectChanges();
    const list = el(fixture.debugElement.query(By.css('.resource-list')));
    // aria-expanded lives on the native control inside the kit button; a click there bubbles to the host.
    const toggle = el(fixture.debugElement.query(By.css('.list-toggle button')));

    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    toggle.click();
    fixture.detectChanges();
    expect(list.classList).toContain('open');
    expect(toggle.getAttribute('aria-expanded')).toBe('true');

    el(listItems(fixture)[0].query(By.css('.item-pick'))).click();
    fixture.detectChanges();
    expect(list.classList).not.toContain('open');
  });

  it('waits for the upload of a file before the final button, and enables it when it ends', async () => {
    const events = new Subject<ResourceUploadEvent>();
    const port: ResourceUploadPort = {
      start: () => events.asObservable(),
      discard: () => undefined,
      describe: () => 'sin detalle',
    };
    const fixture = await create(port);
    const component = fixture.componentInstance;
    // The file picker lives inside the file type, so the teacher picks the type first.
    component.batch.state.pickKind('file');
    component.batch.attachFile(component.batch.active().id, pdf());
    component.batch.goTo(2);
    component.batch.goTo(3);
    fixture.detectChanges();

    const waiting = footerButton(fixture, 'resourceWizard.actions.waitingOne');
    expect(waiting).toBeDefined();
    expect(el(waiting!).querySelector<HTMLButtonElement>('button')!.disabled).toBe(true);
    expect(component.batch.pendingUploads()).toBe(1);

    events.next({ kind: 'created', contentId: 'c1' });
    events.next({ kind: 'done', contentId: 'c1', rowVersion: 1 });
    fixture.detectChanges();

    expect(footerButton(fixture, 'resourceWizard.actions.waitingOne')).toBeUndefined();
    const finish = footerButton(fixture, 'resourceWizard.actions.finishOne');
    expect(finish).toBeDefined();
    expect(el(finish!).querySelector<HTMLButtonElement>('button')!.disabled).toBe(false);
  });

  it('asks before continuing when a resource keeps content of another kind', async () => {
    const fixture = await create();
    const state = fixture.componentInstance.state;
    state.patch({ title: 'Texto' });
    state.pickKind('text');
    state.patch({ markdown: '# Hola' });
    state.pickKind('link');
    state.patch({ linkUrl: 'https://example.com/guia' });
    fixture.detectChanges();

    footerButton(fixture, 'resourceWizard.actions.next')?.triggerEventHandler('click', null);
    fixture.detectChanges();

    expect(state.step()).toBe(1);
    expect(fixture.debugElement.query(By.css('generic-confirm-modal'))).not.toBeNull();
  });
});

describe('ResourceWizardComponent: the order of the list', () => {
  async function createThree(): Promise<ComponentFixture<ResourceWizardComponent>> {
    await TestBed.configureTestingModule({
      imports: [ResourceWizardComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ResourceWizardComponent);
    fixture.detectChanges();
    const batch = fixture.componentInstance.batch;
    batch.add();
    batch.add();
    batch.items().forEach((entry, index) => {
      entry.state.pickKind('link');
      entry.state.patch({ title: `Recurso ${index + 1}`, linkUrl: 'https://example.com/a' });
    });
    fixture.detectChanges();
    return fixture;
  }

  interface Internals {
    dropResource(event: { previousIndex: number; currentIndex: number }): void;
    rowMenu(entry: unknown): { id: string; disabled?: boolean }[];
    onRowAction(entry: unknown, item: { id: string }): void;
    activePosition(): number;
  }

  const internals = (fixture: ComponentFixture<ResourceWizardComponent>): Internals =>
    fixture.componentInstance as unknown as Internals;

  const names = (fixture: ComponentFixture<ResourceWizardComponent>): string[] =>
    fixture.debugElement
      .queryAll(By.css('.items > li .item-name'))
      .map(name => el(name).textContent.trim());

  it('drops a row in its new place and keeps the selected resource selected', async () => {
    const fixture = await createThree();
    const batch = fixture.componentInstance.batch;
    batch.select(batch.items()[0].id);

    internals(fixture).dropResource({ previousIndex: 0, currentIndex: 2 });
    fixture.detectChanges();

    expect(names(fixture)).toEqual(['Recurso 2', 'Recurso 3', 'Recurso 1']);
    expect(batch.active().state.draft().title).toBe('Recurso 1');
    expect(el(fixture.debugElement.query(By.css('.item.selected'))).textContent).toContain(
      'Recurso 1',
    );
    expect(el(fixture.debugElement.query(By.css('.live'))).textContent).toContain(
      'resourceWizard.list.moved',
    );
  });

  it('offers Subir and Bajar in the menu, disabled at the ends', async () => {
    const fixture = await createThree();
    const [first, , last] = fixture.componentInstance.batch.items();

    const firstMenu = internals(fixture).rowMenu(first);
    const lastMenu = internals(fixture).rowMenu(last);

    expect(firstMenu.find(item => item.id === 'up')?.disabled).toBe(true);
    expect(firstMenu.find(item => item.id === 'down')?.disabled).toBe(false);
    expect(lastMenu.find(item => item.id === 'up')?.disabled).toBe(false);
    expect(lastMenu.find(item => item.id === 'down')?.disabled).toBe(true);
  });

  it('moves a resource with the menu and keeps the editor on the same one', async () => {
    const fixture = await createThree();
    const batch = fixture.componentInstance.batch;
    const second = batch.items()[1];
    batch.select(second.id);

    internals(fixture).onRowAction(second, { id: 'down' });
    fixture.detectChanges();

    expect(names(fixture)).toEqual(['Recurso 1', 'Recurso 3', 'Recurso 2']);
    expect(batch.active().id).toBe(second.id);
    expect(internals(fixture).activePosition()).toBe(3);

    internals(fixture).onRowAction(second, { id: 'up' });
    fixture.detectChanges();
    expect(names(fixture)).toEqual(['Recurso 1', 'Recurso 2', 'Recurso 3']);
  });

  it('draws the notice about kept content on the label row, not above the form', async () => {
    const fixture = await createThree();
    const state = fixture.componentInstance.state;
    state.pickKind('text');
    state.patch({ markdown: '# Hola' });
    state.pickKind('link');
    fixture.detectChanges();

    expect(fixture.debugElement.query(By.css('.label-row .kept'))).not.toBeNull();
    expect(fixture.debugElement.queryAll(By.css('p.kept'))).toHaveLength(1);
  });
});
