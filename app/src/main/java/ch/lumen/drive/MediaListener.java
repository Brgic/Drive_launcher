package ch.lumen.drive;

import android.service.notification.NotificationListenerService;

/**
 * Leerer Benachrichtigungs-Dienst. Android verlangt ihn, damit der Launcher die aktive
 * Musikwiedergabe (Titel, Cover, Steuerung) anderer Apps lesen darf.
 * Freischalten: Einstellungen > Benachrichtigungszugriff, oder per ADB:
 * adb shell cmd notification allow_listener ch.lumen.drive/ch.lumen.drive.MediaListener
 */
public final class MediaListener extends NotificationListenerService {
}
