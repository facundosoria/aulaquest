import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  chatNotificationAuthorId,
  chatNotificationTitle as titleWith,
  normalizeChatTitle,
} from './chat-bell-title';

/** The title in Spanish, which is what most of these cases assert. */
function chatNotificationTitle(
  title: string,
  senderName: string | null,
  notificationType?: string | null,
): string {
  return titleWith(title, senderName, notificationType, spanishI18n());
}

const USER_ID = '123e4567-e89b-12d3-a456-426614174000';

describe('chat bell title', () => {
  it('extracts the sender id from encoded chat titles', () => {
    expect(chatNotificationAuthorId(`chat:direct:${USER_ID}`)).toBe(USER_ID);
  });

  it('formats direct chat titles with the sender name', () => {
    expect(chatNotificationTitle(`chat:direct:${USER_ID}`, 'Ana Paz')).toBe(
      'Ana Paz te envió un mensaje',
    );
  });

  it('formats group chat titles with the sender name', () => {
    expect(chatNotificationTitle(`chat:group:${USER_ID}`, 'Ana Paz')).toBe(
      'Ana Paz publicó en el canal grupal',
    );
  });

  it('uses a neutral fallback when the sender name is unknown', () => {
    expect(chatNotificationTitle(`chat:direct:${USER_ID}`, null)).toBe(
      'Alguien te envió un mensaje',
    );
  });

  it('renders a stored appeal alert as a generic chat notice', () => {
    expect(chatNotificationTitle(`chat:appeals:${USER_ID}`, 'Ana Paz')).toBe('Novedad en el chat');
    expect(chatNotificationTitle(`chat:appeals:${USER_ID}`, null)).not.toContain(USER_ID);
  });

  it('renders a stored verdict as a generic chat notice', () => {
    expect(chatNotificationTitle(`chat:direct:${USER_ID}`, 'Ana Paz', 'APPEAL_RESOLUTION')).toBe(
      'Novedad en el chat',
    );
  });

  it('removes the legacy hardcoded student prefix from chat prose titles only', () => {
    expect(normalizeChatTitle('Alumno: Ana Paz te envió un mensaje')).toBe(
      'Ana Paz te envió un mensaje',
    );
    expect(normalizeChatTitle('Alumno: regularizó inscripción')).toBe(
      'Alumno: regularizó inscripción',
    );
  });
});

describe('chat bell title in English', () => {
  const english = (title: string, name: string | null, type?: string | null): string =>
    titleWith(title, name, type, englishI18n());

  it('writes the sentence in the language of the app', () => {
    expect(english(`chat:direct:${USER_ID}`, 'Ana Paz')).toBe('Ana Paz sent you a message');
    expect(english(`chat:group:${USER_ID}`, 'Ana Paz')).toBe('Ana Paz posted in the group channel');
    expect(english(`chat:direct:${USER_ID}`, null)).toBe('Someone sent you a message');
    expect(english(`chat:appeals:${USER_ID}`, null)).toBe('Chat update');
  });
});
