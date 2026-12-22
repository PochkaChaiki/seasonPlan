package com.seasonplan.notification.api;

/** Resolves an application recipient id to a verified delivery address or throws. */
public interface NotificationRecipientResolver {
  /** Returns the email address. */
  String emailAddress(String recipientId);
}
