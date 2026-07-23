/*
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation; either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.ichi2.anki.studybouts

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.getSystemService
import com.ichi2.anki.Channel
import com.ichi2.anki.CollectionManager.withOpenColOrNull
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.common.android.AnkiBroadcastReceiver
import com.ichi2.anki.common.coroutines.applicationScope
import com.ichi2.anki.common.time.TimeManager
import com.ichi2.anki.common.utils.ext.allDecksCounts
import com.ichi2.anki.notifications.NotificationId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Date
import kotlin.time.Duration.Companion.minutes
import com.ichi2.anki.common.android.R as CommonR

/**
 * Reminds the user that the next study bout is due.
 *
 * A single alarm is live at a time — the one for the next bout — so it uses a fixed request code
 * and simply overwrites itself. It is armed when a bout completes and counts from that moment,
 * rather than from a fixed grid of times, so "every 4 hours" tracks when the user actually studied.
 *
 * Manifest-declared so it survives normal process death.
 *
 * @see BoutState
 */
class BoutAlarm : AnkiBroadcastReceiver() {
    override fun onReceiveBroadcast(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            ACTION_BOUT_DUE -> {
                Timber.i("BoutAlarm: next bout is due")
                applicationScope.launch(Dispatchers.IO) { notifyBoutDue(context) }
            }
            ACTION_SNOOZE -> {
                val minutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
                Timber.i("BoutAlarm: snoozing for %d minutes", minutes)
                context.getSystemService<NotificationManager>()?.cancel(NOTIFICATION_TAG, NotificationId.STUDY_BOUT)
                scheduleIn(context, minutes)
            }
        }
    }

    companion object {
        const val ACTION_BOUT_DUE = "com.ichi2.anki.studybouts.ACTION_BOUT_DUE"
        const val ACTION_SNOOZE = "com.ichi2.anki.studybouts.ACTION_SNOOZE_BOUT"

        private const val EXTRA_SNOOZE_MINUTES = "study_bouts_snooze_minutes"
        private const val DEFAULT_SNOOZE_MINUTES = 15

        private const val NOTIFICATION_TAG = "studyBoutReminder"

        /**
         * How long the OS may delay the reminder by. 10 minutes is the minimum
         * [AlarmManager.setWindow] accepts without an exact-alarm permission.
         */
        private val WINDOW_LENGTH_MS = 10.minutes.inWholeMilliseconds

        /**
         * Arms the reminder for the next bout, [BoutState.breakMinutes] from now.
         * Deferred past [BoutState.quietHoursStart] if quiet hours are enabled.
         */
        fun scheduleNextBout(context: Context) {
            val state = BoutState.instance
            if (!state.isEnabled || !state.notificationsEnabled) {
                Timber.d("BoutAlarm: reminders disabled, not scheduling")
                return
            }
            scheduleIn(context, state.breakMinutes)
        }

        private fun scheduleIn(
            context: Context,
            minutes: Int,
        ) {
            val state = BoutState.instance
            val now = TimeManager.time.intTimeMS()
            val dueAt = state.applyQuietHours(now + minutes * 60L * 1000L)
            val pendingIntent = boutDuePendingIntent(context) ?: return
            val alarmManager = context.getSystemService<AlarmManager>() ?: return
            try {
                alarmManager.setWindow(
                    AlarmManager.RTC_WAKEUP,
                    dueAt,
                    WINDOW_LENGTH_MS,
                    pendingIntent,
                )
                Timber.i("BoutAlarm: next bout reminder at %s", Date(dueAt))
            } catch (e: SecurityException) {
                // #6332 - Too Many Alarms on Samsung Devices
                Timber.w(e, "too many alarms — could not schedule bout reminder")
            } catch (e: Exception) {
                Timber.w(e, "failed to schedule bout reminder")
            }
        }

        /** Cancels any pending bout reminder and dismisses a reminder already on screen. */
        fun cancel(context: Context) {
            boutDuePendingIntent(context)?.let { pendingIntent ->
                context.getSystemService<AlarmManager>()?.cancel(pendingIntent)
            }
            context.getSystemService<NotificationManager>()?.cancel(NOTIFICATION_TAG, NotificationId.STUDY_BOUT)
            Timber.i("BoutAlarm: cancelled")
        }

        private suspend fun notifyBoutDue(context: Context) {
            val state = BoutState.instance
            if (!state.isEnabled || !state.notificationsEnabled) return

            val counts = withOpenColOrNull { sched.allDecksCounts() } ?: return
            val cardsDue = counts.count()
            if (cardsDue <= 0) {
                Timber.i("BoutAlarm: nothing due, skipping reminder")
                return
            }

            val onClickIntent =
                Intent(context, DeckPicker::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            val contentIntent =
                PendingIntentCompat.getActivity(
                    context,
                    NotificationId.STUDY_BOUT,
                    onClickIntent,
                    PendingIntent.FLAG_CANCEL_CURRENT,
                    false,
                )

            val bouts = state.boutsFor(cardsDue)
            val description =
                context.resources.getQuantityString(
                    R.plurals.study_bouts_notification_text,
                    cardsDue,
                    cardsDue,
                    bouts,
                )
            val title = context.getString(R.string.study_bouts_notification_title)

            val notification =
                NotificationCompat
                    .Builder(context, Channel.REVIEW_REMINDERS.id)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setSmallIcon(R.drawable.ic_star_notify)
                    .setColor(context.getColor(CommonR.color.material_light_blue_700))
                    .setContentTitle(title)
                    .setContentText(description)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .setTicker(title) // Accessibility
                    .addAction(
                        R.drawable.ic_fast_forward,
                        context.getString(R.string.study_bouts_snooze_action, DEFAULT_SNOOZE_MINUTES),
                        snoozePendingIntent(context, DEFAULT_SNOOZE_MINUTES),
                    )
                    // Vibration and priority are set here for backwards compatibility; they are set via channel for API 33+
                    .setVibrate(longArrayOf(0, 500))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()

            val manager = context.getSystemService<NotificationManager>()
            if (manager == null) {
                Timber.w("Failed to get NotificationManager, aborting bout reminder")
                return
            }
            manager.notify(NOTIFICATION_TAG, NotificationId.STUDY_BOUT, notification)
        }

        private fun boutDuePendingIntent(context: Context): PendingIntent? =
            PendingIntentCompat.getBroadcast(
                context,
                NotificationId.STUDY_BOUT,
                Intent(context, BoutAlarm::class.java).apply { action = ACTION_BOUT_DUE },
                PendingIntent.FLAG_UPDATE_CURRENT,
                false,
            )

        private fun snoozePendingIntent(
            context: Context,
            minutes: Int,
        ): PendingIntent? =
            PendingIntentCompat.getBroadcast(
                context,
                NotificationId.STUDY_BOUT + minutes,
                Intent(context, BoutAlarm::class.java).apply {
                    action = ACTION_SNOOZE
                    putExtra(EXTRA_SNOOZE_MINUTES, minutes)
                },
                PendingIntent.FLAG_UPDATE_CURRENT,
                false,
            )
    }
}
