import { Observable, firstValueFrom, of, throwError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { findMaterialSection, materialSectionOrder } from './notebook-material';

const sections = [
  { id: 's1', title: 'Unidad 1' },
  { id: 's2', title: 'Unidad 2' },
  { id: 's3', title: 'unidad 1 ' },
];

describe('materialSectionOrder', () => {
  it('reads first the sections titled as the unit, whatever the case and spaces, then the rest', () => {
    expect(materialSectionOrder(sections, 'Unidad 1')).toEqual(['s1', 's3', 's2']);
  });

  it('reads every section when the unit was renamed', () => {
    expect(materialSectionOrder(sections, 'Unidad vieja')).toEqual(['s1', 's2', 's3']);
  });

  it('reads none for the material of the course itself', () => {
    expect(materialSectionOrder(sections, null)).toEqual([]);
  });
});

describe('findMaterialSection', () => {
  const holding: Record<string, { id: string }[]> = {
    s1: [{ id: 'a' }],
    s2: [{ id: 'b' }, { id: 'c' }],
    s3: [{ id: 'd' }],
  };

  function reader(): { read: (id: string) => Observable<{ id: string }[]>; reads: string[] } {
    const reads: string[] = [];
    return {
      reads,
      read: (id): Observable<{ id: string }[]> => {
        reads.push(id);
        return of(holding[id] ?? []);
      },
    };
  }

  it('reads the first section alone, as it nearly always holds the content', async () => {
    const { read, reads } = reader();
    const order = ['s1', 's2', 's3', 's4', 's5'];
    expect(await firstValueFrom(findMaterialSection(order, read, 'a'))).toBe('s1');
    expect(reads).toEqual(['s1']);
  });

  it('then reads three at a time and stops at the batch that holds the content', async () => {
    const { read, reads } = reader();
    const order = ['s1', 's2', 's3', 's4', 's5'];
    expect(await firstValueFrom(findMaterialSection(order, read, 'c'))).toBe('s2');
    expect(reads).toEqual(['s1', 's2', 's3', 's4']);
  });

  it('tries the other sections when the one titled as the unit does not hold it', async () => {
    const { read } = reader();
    expect(await firstValueFrom(findMaterialSection(['s1', 's3', 's2'], read, 'b'))).toBe('s2');
  });

  it('says none when no section holds it, or there is none to read', async () => {
    const { read, reads } = reader();
    expect(
      await firstValueFrom(findMaterialSection(['s1', 's3', 's2', 's4'], read, 'z')),
    ).toBeNull();
    expect(reads).toEqual(['s1', 's3', 's2', 's4']);
    expect(await firstValueFrom(findMaterialSection([], read, 'a'))).toBeNull();
  });

  it('fails when a read fails', async () => {
    const failing = (): Observable<{ id: string }[]> => throwError(() => new Error('down'));
    await expect(firstValueFrom(findMaterialSection(['s1'], failing, 'a'))).rejects.toThrow('down');
  });
});
