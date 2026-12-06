package ar.edu.utn.frc.tup.p4.usersservice.users;

import ar.edu.utn.frc.tup.p4.usersservice.shared.web.ApiException;
import ar.edu.utn.frc.tup.p4.usersservice.shared.web.UsersErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A backup or Google address may be on any domain; only a blank one or the main address is refused. */
class SecondaryEmailDomainPolicyTest {
    private final SecondaryEmailDomainPolicy policy = new SecondaryEmailDomainPolicy();

    @Test
    void an_institutional_domain_is_accepted_as_backup() {
        assertThatCode(() -> policy.reject("usuario25@example.com", "usuario281@example.com")).doesNotThrowAnyException();
    }

    @Test
    void a_gmail_address_is_accepted_as_backup() {
        assertThatCode(() -> policy.reject("usuario112@example.com", "usuario1@example.com")).doesNotThrowAnyException();
    }

    @Test
    void the_main_email_is_rejected_ignoring_case_and_spaces() {
        assertThatThrownBy(() -> policy.reject(" usuario112@example.com ", "usuario112@example.com"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getCode()).isEqualTo(UsersErrorCode.USERS_SAME_AS_MAIN_EMAIL));
    }

    @Test
    void a_missing_or_blank_backup_is_rejected() {
        assertThatThrownBy(() -> policy.reject(null, "usuario112@example.com")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.reject("  ", "usuario112@example.com")).isInstanceOf(ApiException.class);
    }

    @Test
    void google_accepts_gmail_and_institutional_addresses() {
        assertThatCode(() -> policy.rejectForGoogle("usuario112@example.com")).doesNotThrowAnyException();
        assertThatCode(() -> policy.rejectForGoogle("usuario25@example.com")).doesNotThrowAnyException();
    }

    @Test
    void google_rejects_a_missing_address() {
        assertThatThrownBy(() -> policy.rejectForGoogle(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.rejectForGoogle(" ")).isInstanceOf(ApiException.class);
    }
}
