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

import android.content.Context
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.common.time.TimeManager
import timber.log.Timber

/**
 * Entry point used by the reviewers to drive study bouts.
 *
 * Both reviewers call [recordAnswer] after every answer, and [onBoutFinished] when they close
 * because a bout completed.
 *
 * @see BoutState
 */
object StudyBouts {
    val state: BoutState get() = BoutState.instance

    val isEnabled: Boolean get() = state.isEnabled

    /**
     * Records an answer against the bout in progress.
     *
     * @return true if this answer completed the bout, meaning the reviewer should close. Always
     * false when the feature is disabled.
     */
    suspend fun recordAnswer(): Boolean {
        if (!state.isEnabled) return false
        val finished = state.recordAnswer(currentDayCutoff())
        if (finished) {
            Timber.i("study bout of %d answers completed", state.size)
        }
        return finished
    }

    /** Answers given so far in the bout in progress, and the bout size. */
    suspend fun progress(): Pair<Int, Int> = state.answersInCurrentBout(currentDayCutoff()) to state.size

    /**
     * Called once the reviewer has closed because a bout completed: remembers when it happened and
     * arms the reminder for the next one.
     */
    fun onBoutFinished(context: Context) {
        state.markBoutFinished(TimeManager.time.intTimeMS())
        BoutAlarm.scheduleNextBout(context)
    }

    /**
     * Starts a fresh bout immediately, cancelling any pending reminder. Used by "continue now".
     */
    suspend fun startNewBout(context: Context) {
        state.resetBout(currentDayCutoff())
        BoutAlarm.cancel(context)
    }

    private suspend fun currentDayCutoff(): Long = withCol { sched.dayCutoff }
}
