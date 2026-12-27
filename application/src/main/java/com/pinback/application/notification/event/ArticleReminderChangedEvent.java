package com.pinback.application.notification.event;

import java.util.UUID;

public record ArticleReminderChangedEvent(long articleId, UUID userId) {
}
