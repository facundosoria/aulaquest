import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { eventLabel as eventLabelOf, sourceLabel as sourceLabelOf } from './ingestion-labels';

const spanish = spanishI18n();
const eventLabel = (type: string): string => eventLabelOf(type, spanish);
const sourceLabel = (team: string): string => sourceLabelOf(team, spanish);

describe('ingestion-labels', () => {
  it('sourceLabel_knownTeam_returnsTheSpanishName', () => {
    expect(sourceLabel('T03')).toBe('Desafíos');
  });

  it('sourceLabel_unknownTeam_keepsTheCode', () => {
    expect(sourceLabel('T99')).toBe('T99');
  });

  it('eventLabel_knownType_returnsTheSpanishName', () => {
    expect(eventLabel('CHALLENGE_COMPLETED')).toBe('Desafío completado');
    expect(eventLabel('COURSE_MATERIAL_PUBLISHED')).toBe('Material de curso publicado');
    expect(eventLabel('COURSE_MATERIAL_RETIRED')).toBe('Material de curso retirado');
    expect(eventLabel('COHORT_INVITATIONS_REQUESTED')).toBe('Invitaciones a curso solicitadas');
    expect(eventLabel('STUDENT_ENROLLED')).toBe('Alumno inscripto');
    expect(eventLabel('ATTEMPT_EXPIRED')).toBe('Intento expirado');
    expect(eventLabel('PROFESSOR_ASSIGNED')).toBe('Profesor asignado');
    expect(eventLabel('ATTEMPT_CANCELED')).toBe('Intento cancelado');
    expect(eventLabel('ATTEMPT_STARTED')).toBe('Intento iniciado');
  });

  it('eventLabel_unknownType_humanizesFallbackInsteadOfRawEnum', () => {
    expect(eventLabel('V2_EVENT__NEW')).toBe('V2 evento nuevo');
    expect(eventLabel('UNKNOWN_NEW_EVENT')).toBe('Desconocido nuevo evento');
  });

  it('labels_codeNamedLikeAPrototypeMember_handlesSafely', () => {
    expect(eventLabel('toString')).toBe('To string');
    expect(sourceLabel('constructor')).toBe('constructor');
  });

  it('eventLabel_andSourceLabel_followTheLanguage', () => {
    const english = englishI18n();

    expect(eventLabelOf('CHALLENGE_COMPLETED', english)).toBe('Challenge completed');
    expect(eventLabelOf('UNKNOWN_NEW_EVENT', english)).toBe('Unknown new event');
    expect(sourceLabelOf('T03', english)).toBe('Challenges');
  });

  it('sourceLabel_T07_usesTheNameTheReportBuilderUsesToo', () => {
    expect(sourceLabel('T07')).toBe('Evaluación con IA');
  });
});
