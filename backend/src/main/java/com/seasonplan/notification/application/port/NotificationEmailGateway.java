package com.seasonplan.notification.application.port;

import com.seasonplan.notification.api.NotificationOutbox;

public interface NotificationEmailGateway {
    void send(NotificationOutbox.Event event, String recipientId);
}
