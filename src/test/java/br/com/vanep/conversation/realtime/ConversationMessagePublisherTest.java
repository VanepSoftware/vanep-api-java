package br.com.vanep.conversation.realtime;

import static org.mockito.Mockito.verify;

import br.com.vanep.conversation.dto.ConversationEventDTO;
import br.com.vanep.conversation.dto.ConversationMessageResponseDTO;
import br.com.vanep.conversation.enums.ConversationParticipant;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

@ExtendWith(MockitoExtension.class)
class ConversationMessagePublisherTest {

  @Mock private SimpMessagingTemplate messaging;

  @InjectMocks private ConversationMessagePublisher publisher;

  private final ConversationMessageResponseDTO message =
      new ConversationMessageResponseDTO(
          "message-1", "Oi", ConversationParticipant.CLIENT, Instant.now());

  private final ConversationMessageSentEvent event =
      new ConversationMessageSentEvent("abc123", message, "client-uid", "driver-uid");

  @Test
  void publishesTheMessageOnTheLegacyConversationTopic() {
    publisher.publishSentMessage(event);

    verify(messaging).convertAndSend("/topic/conversations/abc123", message);
  }

  @Test
  void publishesTheEventOnTheQueueOfBothParties() {
    publisher.publishSentMessage(event);

    ConversationEventDTO expected = new ConversationEventDTO("abc123", message);
    verify(messaging).convertAndSendToUser("client-uid", "/queue/conversation-events", expected);
    verify(messaging).convertAndSendToUser("driver-uid", "/queue/conversation-events", expected);
  }
}
