/**
 * Authoring-side verification against Motor (Tema 03), the real owner of the
 * challenge decisions this service only echoes locally. Parallel to
 * {@code enginestub}, not a replacement for it: {@code enginestub}'s
 * {@code ChallengeEngineClient.registerReceivedChallenge} keeps storing the
 * local echo of what Motor already decided, and this package only adds a
 * best-effort check that the echo still matches what Motor holds.
 */
package ar.edu.utn.frc.tup.p4.motor;
