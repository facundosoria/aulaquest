package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Representation of one user profile returned by the batch users lookup endpoint
 * (POST /api/users/by-emails).
 *
 * @param userId the user's UUID when registered, otherwise null
 * @param email normalized lowercase email, or raw input when INVALID
 * @param firstName the account holder's first names, or null
 * @param lastName the account holder's last names, or null
 * @param fullName composed full name when registered, otherwise null
 * @param role global platform role when registered, otherwise null
 * @param accountStatus lifecycle status when registered, otherwise null
 * @param lastConnectionDatetime latest completed login instant, or null
 * @param status classification of the email (REGISTERED, INVITED, NOT_FOUND, INVALID)
 */
public record UserBatchRosterResponseDto(
        @JsonProperty("user_id") @JsonAlias({"userId", "id"}) UUID userId,
        @JsonProperty("email") @JsonAlias({"institutional_email", "institutionalEmail"}) String email,
        @JsonProperty("first_name") @JsonAlias({"firstName", "first_names", "firstNames"}) String firstName,
        @JsonProperty("last_name") @JsonAlias({"lastName", "last_names", "lastNames"}) String lastName,
        @JsonProperty("full_name") @JsonAlias({"fullName", "full_names", "fullNames"}) String fullName,
        @JsonProperty("role") String role,
        @JsonProperty("account_status") @JsonAlias("accountStatus") String accountStatus,
        @JsonProperty("last_connection_datetime") @JsonAlias({"last_login_at", "lastConnectionDatetime", "lastLoginAt"}) Instant lastConnectionDatetime,
        @JsonProperty("status") String status) {
}
