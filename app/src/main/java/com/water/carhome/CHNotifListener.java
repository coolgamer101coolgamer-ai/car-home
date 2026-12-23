package com.water.carhome;

import android.service.notification.NotificationListenerService;

/**
 * Minimal notification-listener. We don't read notifications here; enabling this
 * service is simply what unlocks MediaSessionManager.getActiveSessions() so the
 * dashboard can show and control whatever is playing on the unit. No data leaves
 * the app (the app has no INTERNET use for this path).
 */
public class CHNotifListener extends NotificationListenerService {
}
