import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import { categoryLabel } from './notification-category-label';

describe('categoryLabel', () => {
  it('uses the dictionary when the category has a translation', () => {
    const i18n = new FakeI18nPort({ 'notifications.categories.CHAT': 'Chat' });

    expect(categoryLabel(i18n, 'CHAT', 'Mensajes')).toBe('Chat');
  });

  it('falls back to the backend label for a category created at runtime', () => {
    const i18n = new FakeI18nPort({});

    expect(categoryLabel(i18n, 'EXAMENES_FINALES', 'Exámenes finales')).toBe('Exámenes finales');
  });
});
