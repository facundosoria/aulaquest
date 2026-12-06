import { disclosureStates, disclosureToggle, isDisclosureOpen } from './disclosure.testing';

function disclosure(expanded: boolean): HTMLElement {
  const host = document.createElement('generic-disclosure');
  host.innerHTML = `<div class="shell"><h2><button class="toggle" aria-expanded="${expanded}">T</button></h2></div>`;
  return host;
}

describe('disclosure test helpers', () => {
  it('finds the title button and reads whether the disclosure is open', () => {
    const open = disclosure(true);
    const closed = disclosure(false);

    expect(disclosureToggle(open)?.textContent).toBe('T');
    expect(isDisclosureOpen(open)).toBe(true);
    expect(isDisclosureOpen(closed)).toBe(false);
  });

  it('says closed when there is no disclosure at all', () => {
    expect(disclosureToggle(null)).toBeNull();
    expect(isDisclosureOpen(document.createElement('div'))).toBe(false);
  });

  it('lists the state of every disclosure in order', () => {
    const page = document.createElement('div');
    page.append(disclosure(true), disclosure(false), disclosure(false));

    expect(disclosureStates(page)).toEqual([true, false, false]);
  });
});
