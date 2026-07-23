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

import com.ichi2.anki.common.time.Time
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.settings.PrefsRepository
import java.util.Calendar

/**
 * Splits the daily study load into several short *bouts* within the same day.
 *
 * This deliberately does not touch scheduling: the daily limits, the card order and FSRS are all
 * left to the backend. A bout is purely a counter over answers given in the reviewer. Once [size]
 * answers have been given, the reviewer closes itself and a reminder for the next bout is scheduled
 * [breakMinutes] later.
 *
 * The counter is reset lazily: the collection's `dayCutoff` at the time of writing is stored
 * alongside it, and a mismatch on read means a new day has started. This is self-healing and does
 * not depend on any alarm firing.
 *
 * Settings and counter live in [PrefsRepository]; this class holds the logic over them and takes the
 * repository as a parameter so it can be tested against an in-memory one.
 */
class BoutState(
    private val prefs: PrefsRepository = Prefs,
) {
    // ****************************************** Settings ***************************************** //

    var isEnabled: Boolean
        get() = prefs.studyBoutsEnabled
        set(value) {
            prefs.studyBoutsEnabled = value
        }

    /** Number of answers that make up a single bout. */
    var size: Int
        get() = prefs.studyBoutSize
        set(value) {
            prefs.studyBoutSize = value
        }

    /** Minutes between the end of a bout and the reminder for the next one. */
    var breakMinutes: Int
        get() = prefs.studyBoutBreakMinutes
        set(value) {
            prefs.studyBoutBreakMinutes = value
        }

    var notificationsEnabled: Boolean
        get() = prefs.studyBoutNotificationsEnabled
        set(value) {
            prefs.studyBoutNotificationsEnabled = value
        }

    var quietHoursEnabled: Boolean
        get() = prefs.studyBoutQuietHoursEnabled
        set(value) {
            prefs.studyBoutQuietHoursEnabled = value
        }

    /** Hour of day at which the quiet period starts. */
    var quietHoursStart: Int
        get() = prefs.studyBoutQuietHoursStart
        set(value) {
            prefs.studyBoutQuietHoursStart = value
        }

    /** Hour of day at which the quiet period ends. */
    var quietHoursEnd: Int
        get() = prefs.studyBoutQuietHoursEnd
        set(value) {
            prefs.studyBoutQuietHoursEnd = value
        }

    /** Epoch millis at which the last bout completed, or 0 if none completed today. */
    var lastBoutFinishedAt: Long
        get() = prefs.studyBoutFinishedAt
        set(value) {
            prefs.studyBoutFinishedAt = value
        }

    // ******************************************* Counter ***************************************** //

    /**
     * Answers given in the bout currently in progress.
     *
     * Leaving the reviewer mid-bout does not reset this: the bout is merely interrupted and resumes
     * where it left off.
     *
     * @param dayCutoff the collection's current `sched.dayCutoff`, in epoch seconds
     */
    fun answersInCurrentBout(dayCutoff: Long): Int {
        if (prefs.studyBoutDayCutoff != dayCutoff) {
            prefs.studyBoutDayCutoff = dayCutoff
            prefs.studyBoutAnswerCount = 0
            prefs.studyBoutFinishedAt = 0L
        }
        return prefs.studyBoutAnswerCount
    }

    /**
     * Records a single answer against the bout in progress.
     *
     * @param dayCutoff the collection's current `sched.dayCutoff`, in epoch seconds
     * @return true if this answer completed the bout. The counter is reset, so the next answer
     * starts a fresh bout.
     */
    fun recordAnswer(dayCutoff: Long): Boolean {
        val count = answersInCurrentBout(dayCutoff) + 1
        if (count < size) {
            prefs.studyBoutAnswerCount = count
            return false
        }
        prefs.studyBoutAnswerCount = 0
        return true
    }

    /** Abandons the bout in progress, so the next answer starts a fresh one. */
    fun resetBout(dayCutoff: Long) {
        prefs.studyBoutDayCutoff = dayCutoff
        prefs.studyBoutAnswerCount = 0
    }

    fun markBoutFinished(nowMillis: Long) {
        lastBoutFinishedAt = nowMillis
    }

    /** How many bouts [cardCount] cards work out to, rounded up. */
    fun boutsFor(cardCount: Int): Int {
        if (cardCount <= 0) return 0
        return (cardCount + size - 1) / size
    }

    /**
     * Moves [dueAt] forwards to [quietHoursEnd] if it falls within quiet hours, so a bout due in the
     * middle of the night is not announced until the morning.
     *
     * @param dueAt when the next bout would be due, in epoch milliseconds
     * @return when the reminder should actually fire, in epoch milliseconds
     */
    fun applyQuietHours(dueAt: Long): Long {
        if (!quietHoursEnabled) return dueAt
        val start = quietHoursStart
        val end = quietHoursEnd
        if (start == end) return dueAt

        val calendar = Time.gregorianCalendar(dueAt)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val wrapsMidnight = start > end
        val isQuiet =
            if (wrapsMidnight) {
                hour >= start || hour < end
            } else {
                hour in start until end
            }
        if (!isQuiet) return dueAt

        // Defer to the next occurrence of the hour quiet hours end at.
        if (wrapsMidnight && hour >= start) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        calendar.set(Calendar.HOUR_OF_DAY, end)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    companion object {
        /** The app-wide instance. Bout settings and the counter are global, not per-deck. */
        val instance: BoutState by lazy { BoutState() }
    }
}
