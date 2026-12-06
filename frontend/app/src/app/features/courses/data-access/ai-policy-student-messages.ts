/**
 * Neutral student messages of the per-function policy codes (ADR-032). They arrive as 409, 429 or
 * 503, but the code says what happened; nothing about the teacher or the key reaches the student.
 */
export const STUDENT_POLICY_MESSAGE_KEYS: Readonly<Record<string, string>> = {
  LLM_FUNCTION_OFF: 'courses.aiPolicy.student.off',
  LLM_FUNCTION_REQUIRES_TEACHER_KEY: 'courses.aiPolicy.student.requiresTeacherKey',
  LLM_FUNCTION_DEPENDENCY_UNAVAILABLE: 'courses.aiPolicy.student.dependencyUnavailable',
  LLM_TEACHER_KEY_UNAVAILABLE: 'courses.aiPolicy.student.unavailable',
  LLM_TEACHER_KEY_STUDENT_CAP_REACHED: 'courses.aiPolicy.student.studentCapReached',
  LLM_FALLBACK_CAP_REACHED: 'courses.aiPolicy.student.fallbackCapReached',
};
