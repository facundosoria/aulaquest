package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity;

/**
 * One field change of a lifecycle event. Values are display-name snapshots,
 * never secrets or raw identifiers of another tenant.
 *
 * @param field the changed field name
 * @param oldValue the previous value, or {@code null}
 * @param newValue the new value, or {@code null}
 */
public record TeacherGitActivityChange(String field, String oldValue, String newValue) {
}
