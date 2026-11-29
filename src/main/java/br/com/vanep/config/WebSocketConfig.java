package br.com.vanep.config;

import br.com.vanep.conversation.realtime.ConversationSubscriptionInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

// The endpoint lives under /api so the existing resource-server chain authenticates the
// handshake with the same bearer JWT as every other API route.
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private static final long HEARTBEAT_MILLIS = 10_000;

  private final ConversationSubscriptionInterceptor subscriptionInterceptor;
  private final UidHandshakeHandler handshakeHandler;

  public WebSocketConfig(
      ConversationSubscriptionInterceptor subscriptionInterceptor,
      UidHandshakeHandler handshakeHandler) {
    this.subscriptionInterceptor = subscriptionInterceptor;
    this.handshakeHandler = handshakeHandler;
  }

  @Bean
  public ThreadPoolTaskScheduler webSocketHeartbeatScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("ws-heartbeat-");
    return scheduler;
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/api/ws").setHandshakeHandler(handshakeHandler);
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry
        .enableSimpleBroker("/topic", "/queue")
        .setHeartbeatValue(new long[] {HEARTBEAT_MILLIS, HEARTBEAT_MILLIS})
        .setTaskScheduler(webSocketHeartbeatScheduler());
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(subscriptionInterceptor);
  }
}
