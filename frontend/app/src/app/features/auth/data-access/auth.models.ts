/**
 * Represents a user in the system.
 */
export interface User {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  role: 'student' | 'teacher' | 'admin';
}

/**
 * Credentials required for login.
 */
export interface LoginCredentials {
  email: string;
  password?: string;
}

/**
 * Payload for user registration.
 */
export interface RegisterPayload {
  firstName: string;
  lastName: string;
  studentId: string;
  email: string;
  password?: string;
  invitationCode: string;
}

/**
 * Payload to verify an email address.
 */
export interface VerifyEmailPayload {
  token: string;
}
