package ar.edu.utn.frc.tup.p4.reporting.configs.names;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.springframework.web.client.RestClient;

/**
 * Clients of the export names adapter, and how to sign each call.
 * @param users client of users-service
 * @param usersAudience audience of its token
 * @param courses client of course-service
 * @param coursesAudience audience of its token
 * @param tokens provider of the per-organization tokens
 */
public record ExportNameClients(RestClient users, String usersAudience, RestClient courses,
                                String coursesAudience, ServiceTokenProvider tokens) {
}
