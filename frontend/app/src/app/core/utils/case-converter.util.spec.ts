import { camelToSnake, snakeToCamel, transformKeys } from './case-converter.util';

describe('CaseConverter Utilities', () => {
  it('camelToSnake should convert camelCase to snake_case', () => {
    expect(camelToSnake('studentId')).toBe('student_id');
    expect(camelToSnake('courseCohorteId')).toBe('course_cohorte_id');
    expect(camelToSnake('alreadySnake')).toBe('already_snake');
    expect(camelToSnake('simple')).toBe('simple');
  });

  it('snakeToCamel should convert snake_case to camelCase', () => {
    expect(snakeToCamel('student_id')).toBe('studentId');
    expect(snakeToCamel('course_cohorte_id')).toBe('courseCohorteId');
    expect(snakeToCamel('simple')).toBe('simple');
  });

  it('transformKeys should recursively transform object keys', () => {
    const input = {
      courseName: 'Programación IV',
      maxStudents: 50,
      teacherInfo: {
        firstName: 'Fabio',
        contactEmail: 'fabio@example.com',
      },
      tagsList: [{ tagId: 1, tagName: 'Angular' }],
    };

    const snakeResult = transformKeys(input, camelToSnake);
    expect(snakeResult).toEqual({
      course_name: 'Programación IV',
      max_students: 50,
      teacher_info: {
        first_name: 'Fabio',
        contact_email: 'fabio@example.com',
      },
      tags_list: [{ tag_id: 1, tag_name: 'Angular' }],
    });

    const camelResult = transformKeys(snakeResult, snakeToCamel);
    expect(camelResult).toEqual(input);
  });

  it('transformKeys should leave non-plain object instances untouched by reference', () => {
    const parseError = new SyntaxError('Unexpected token in JSON');
    const input = { parseError, rawText: 'not json' };

    const result = transformKeys(input, snakeToCamel) as { parseError: unknown };

    expect(result.parseError).toBe(parseError);
    expect(result.parseError).toBeInstanceOf(SyntaxError);
    expect((result.parseError as SyntaxError).message).toBe('Unexpected token in JSON');
  });
});
