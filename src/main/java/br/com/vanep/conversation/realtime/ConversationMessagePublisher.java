package br.com.vanep.conversation.realtime;

import br.com.vanep.conversation.dto.ConversationEventDTO;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ConversationMessagePublisher {

  public static final String EVENTS_QUEUE = "/queue/conversation-events";

  private final SimpMessagingTemplate messaging;

  public ConversationMessagePublisher(SimpMessagingTemplate messaging) {
    this.messaging = messaging;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishSentMessage(ConversationMessageSentEvent event) {
    ConversationEventDTO conversationEvent =
        new ConversationEventDTO(event.conversationToken(), event.message());
    messaging.convertAndSendToUser(event.clientUid(), EVENTS_QUEUE, conversationEvent);
    messaging.convertAndSendToUser(event.driverUid(), EVENTS_QUEUE, conversationEvent);
    messaging.convertAndSend("/topic/conversations/" + event.conversationToken(), event.message());
  }
}
