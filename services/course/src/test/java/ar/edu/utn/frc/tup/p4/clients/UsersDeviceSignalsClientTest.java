package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class UsersDeviceSignalsClientTest {

    private static final String BASE_URL = "http://gateway";
    private static final String DEVICE_URL = BASE_URL + "/api/users/attendance/device-signals?organization_id="
            + TestOrganization.ID;

    @Mock
    private ServiceTokenProvider serviceTokens;

    private MockRestServiceServer server;
    private UsersDeviceSignalsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new UsersDeviceSignalsClient(builder.build(), serviceTokens);
    }

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void fetchReturnsNormalizedResponseWhenGatewayRespondsSuccessfully() {
        when(serviceTokens.token("users-service", List.of("users.attendance-device.read"), null,
                TestOrganization.ID)).thenReturn("jwt-token-123");

        server.expect(once(), requestTo(DEVICE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer jwt-token-123"))
                .andRespond(withSuccess(
                        "{\"known_devices_count\":2,\"device_known_for_student\":true,\"device_used_by_other_student_ids\":[\"11111111-1111-1111-1111-111111111111\"],\"device_shared_in_class_with\":[],\"device_used_by_cohort_student\":true}",
                        MediaType.APPLICATION_JSON));

        DeviceSignalsRequestDto request = new DeviceSignalsRequestDto(
                UUID.randomUUID(), "dev-1", "fp-1", List.of(), List.of());

        Optional<DeviceSignalsResponseDto> result = client.fetch(request, TestOrganization.ID);

        assertThat(result).isPresent();
        assertThat(result.get().knownDevicesCount()).isEqualTo(2);
        assertThat(result.get().deviceKnownForStudent()).isTrue();
        assertThat(result.get().deviceUsedByCohortStudent()).isTrue();
        assertThat(result.get().deviceUsedByOtherStudentIds()).hasSize(1);
    }

    @Test
    void fetchReturnsEmptyWhenResponseBodyIsNull() {
        when(serviceTokens.token("users-service", List.of("users.attendance-device.read"), null,
                TestOrganization.ID)).thenReturn("jwt-token-123");

        server.expect(once(), requestTo(DEVICE_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        DeviceSignalsRequestDto request = new DeviceSignalsRequestDto(
                UUID.randomUUID(), "dev-1", "fp-1", List.of(), List.of());

        Optional<DeviceSignalsResponseDto> result = client.fetch(request, TestOrganization.ID);

        assertThat(result).isEmpty();
    }

    @Test
    void fetchReturnsEmptyWithoutCallingUsersWhenOrganizationIsMissing() {
        DeviceSignalsRequestDto request = new DeviceSignalsRequestDto(
                UUID.randomUUID(), "dev-1", "fp-1", List.of(), List.of());

        Optional<DeviceSignalsResponseDto> result = client.fetch(request, null);

        assertThat(result).isEmpty();
    }

    @Test
    void fetchReturnsEmptyWhenServerErrorOccurs() {
        when(serviceTokens.token("users-service", List.of("users.attendance-device.read"), null,
                TestOrganization.ID)).thenReturn("jwt-token-123");

        server.expect(once(), requestTo(DEVICE_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        DeviceSignalsRequestDto request = new DeviceSignalsRequestDto(
                UUID.randomUUID(), "dev-1", "fp-1", List.of(), List.of());

        Optional<DeviceSignalsResponseDto> result = client.fetch(request, TestOrganization.ID);

        assertThat(result).isEmpty();
    }
}
