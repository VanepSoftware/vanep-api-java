package br.com.vanep.notification.enums;

import java.util.Locale;

public enum NotificationType {
  CHAT_MESSAGE,
  PROPOSAL_RECEIVED,
  PROPOSAL_ACCEPTED,
  PROPOSAL_DECLINED,
  CONTRACT_DOCUMENT_READY,
  CONTRACT_AWAITING_DRIVER_SIGNATURE,
  CONTRACT_SIGNED,
  CONTRACT_CANCELLED,
  DRIVER_APPROVED,
  DRIVER_REJECTED,
  GUARDIAN_INVITE_ACCEPTED,
  GUARDIAN_APPROVED,
  GUARDIAN_REMOVED,
  GUARDIAN_LEFT,
  GUARDIAN_PERMISSIONS_CHANGED;

  public String titleKey() {
    return "notification." + name().toLowerCase(Locale.ROOT) + ".title";
  }

  public String bodyKey() {
    return "notification." + name().toLowerCase(Locale.ROOT) + ".body";
  }
}
