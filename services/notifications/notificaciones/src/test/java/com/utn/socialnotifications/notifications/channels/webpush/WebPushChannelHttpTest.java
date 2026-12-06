package com.utn.socialnotifications.notifications.channels.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Delivery to real browser endpoints: what counts as delivered and when a subscription is dropped. */
class WebPushChannelHttpTest {

    private static final String ENDPOINT = "https://push.example.test/device-1";

    private WebPushSubscriptionService subscriptions;
    private MockRestServiceServer server;
    private WebPushChannel channel;
    private final UUID user = UUID.randomUUID();
    private final WebPushMessage message = WebPushMessage.of("Hola", "Tenés un aviso", "/x");

    @BeforeEach
    void setUp() {
        subscriptions = new WebPushSubscriptionService(new WebPushProperties(),
                InMemoryWebPushSubscriptionRepository.create());
        final RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        channel = new WebPushChannel(subscriptions, new ObjectMapper(), builder.build());
        subscriptions.subscribe(user, new WebPushSubscriptionRequest(ENDPOINT, new WebPushKeys("k", "a"), "Agent"));
    }

    @Test
    void aBrowserThatAcceptsThePushCountsAsDelivered() {
        server.expect(requestTo(ENDPOINT)).andExpect(method(HttpMethod.POST)).andExpect(header("TTL", "86400"))
                .andRespond(withSuccess());

        assertThat(channel.send(user, message)).isEqualTo(ChannelPost.delivered());
        server.verify();
    }

    @Test
    void anExpiredEndpointIsUnsubscribed() {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.GONE));

        assertThat(channel.send(user, message)).isEqualTo(ChannelPost.failed());
        assertThat(subscriptions.getSubscriptions(user)).isEmpty();
    }

    @Test
    void anEndpointThatIsNotFoundIsUnsubscribedToo() {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(channel.send(user, message)).isEqualTo(ChannelPost.failed());
        assertThat(subscriptions.getSubscriptions(user)).isEmpty();
    }

    @Test
    void anyOtherErrorKeepsTheSubscription() {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThat(channel.send(user, message)).isEqualTo(ChannelPost.failed());
        assertThat(subscriptions.getSubscriptions(user)).hasSize(1);
    }
}
