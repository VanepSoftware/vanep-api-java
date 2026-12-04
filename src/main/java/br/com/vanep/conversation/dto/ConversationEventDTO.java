package br.com.vanep.conversation.dto;

public record ConversationEventDTO(
    String conversationToken, ConversationMessageResponseDTO message) {}
