package dev.textterminal.launcher

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.textterminal.core.Badges
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Counts each app's notifications for the red numbers in the app list.
 *
 * Android binds this once the user allows notification access for the
 * launcher (`badges` opens that screen). Only counts are kept: titles and
 * text are never read or stored.
 */
class NotificationCounter : NotificationListenerService() {
    override fun onListenerConnected() = recount()
    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = recount()

    override fun onListenerDisconnected() {
        counts.value = emptyMap()
    }

    private fun recount() {
        val active = try {
            activeNotifications ?: return
        } catch (e: SecurityException) {
            return // not connected (yet)
        }
        val ranking = currentRanking
        val tmp = Ranking()
        counts.value = Badges.count(
            active.map { sbn ->
                val n = sbn.notification
                val flags = n.flags
                Badges.Posted(
                    packageName = sbn.packageName,
                    group = if (sbn.isGroup) sbn.groupKey else null,
                    isGroupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0,
                    ongoing = sbn.isOngoing || flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
                    number = n.number,
                    canShowBadge = ranking == null || !ranking.getRanking(sbn.key, tmp) || tmp.canShowBadge(),
                )
            },
        )
    }

    companion object {
        private val counts = MutableStateFlow<Map<String, Int>>(emptyMap())

        /** Package name to notification count; empty until access is allowed. */
        val badges: StateFlow<Map<String, Int>> = counts.asStateFlow()

        fun component(context: Context) = ComponentName(context, NotificationCounter::class.java)

        fun isAllowed(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))

        /** Asks Android to bind again, e.g. after the launcher was updated. */
        fun rebind(context: Context) {
            if (isAllowed(context)) NotificationListenerService.requestRebind(component(context))
        }
    }
}
