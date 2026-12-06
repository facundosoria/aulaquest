import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { contentActionItems } from './section-content-actions';

const i18n = spanishI18n();
const translate = (key: string): string => i18n.t(key);

describe('contentActionItems', () => {
  it('offers activities, repositories and subsections on a root section', () => {
    expect(contentActionItems(true, translate).map(item => item.id)).toEqual([
      'add-resource',
      'add-repository',
      'add-subsection',
    ]);
  });

  it('offers one challenge entry, after the resource, only where the roadmap is edited', () => {
    expect(contentActionItems(true, translate, true)).toEqual([
      { id: 'add-resource', label: 'Recurso' },
      { id: 'add-repository', label: 'Repositorio de GitHub' },
      { id: 'add-challenge', label: 'Desafío' },
      { id: 'add-subsection', label: 'Subsección' },
    ]);
    expect(contentActionItems(true, translate).some(item => item.id === 'add-challenge')).toBe(
      false,
    );
  });

  it('offers the challenge entry inside a subsection, without another subsection', () => {
    expect(contentActionItems(false, translate, true).map(item => item.id)).toEqual([
      'add-resource',
      'add-repository',
      'add-challenge',
    ]);
  });

  it('never offers a subsection inside a subsection', () => {
    expect(contentActionItems(false, translate)).toEqual([
      { id: 'add-resource', label: 'Recurso' },
      { id: 'add-repository', label: 'Repositorio de GitHub' },
    ]);
  });
});
