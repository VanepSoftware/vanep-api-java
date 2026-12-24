package br.com.vanep.notification.enums;

import java.util.Locale;

public enum NotificationType {
  CHAT_MESSAGE,
  PROPOSAL_RECEIVED,
  PROPOSAL_ACCEPTED,
  PROPOSAL_DECLINED,
  PROPOSAL_KEPT,
  SERVICE_REQUEST_WITHDRAWN,
  CONTRACT_DOCUMENT_READY,
  CONTRACT_AWAITING_DRIVER_SIGNATURE,
  CONTRACT_SIGNED,
  CONTRACT_STARTED,
  CONTRACT_CANCELLED,
  DRIVER_APPROVED,
  DRIVER_REJECTED;

  public String titleKey() {
    return "notification." + name().toLowerCase(Locale.ROOT) + ".title";
  }

  public String bodyKey() {
    return "notification." + name().toLowerCase(Locale.ROOT) + ".body";
  }
}
