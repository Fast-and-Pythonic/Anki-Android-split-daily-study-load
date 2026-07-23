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

import android.content.res.Resources
import com.github.ivanshafran.sharedpreferencesmock.SPMockBuilder
import com.ichi2.anki.common.time.Time
import com.ichi2.anki.settings.PrefsRepository
import io.mockk.every
import io.mockk.mockk
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.Test
import java.util.Calendar

class BoutStateTest {
    private val today = 1_700_000_000L
    private val tomorrow = today + 86_400L

    /** A [BoutState] backed by an in-memory preferences store. */
    private fun newState(size: Int = 3): BoutState {
        val resources =
            mockk<Resources> {
                every { getString(any()) } answers { (firstArg<Int>()).toString() }
            }
        return BoutState(PrefsRepository(SPMockBuilder().createSharedPreferences(), resources))
            .apply { this.size = size }
    }

    @Test
    fun `bout completes on the nth answer and not before`() {
        val state = newState(size = 3)

        assertThat("1st answer", state.recordAnswer(today), equalTo(false))
        assertThat("2nd answer", state.recordAnswer(today), equalTo(false))
        assertThat("3rd answer completes the bout", state.recordAnswer(today), equalTo(true))
    }

    @Test
    fun `the counter restarts after a bout completes`() {
        val state = newState(size = 2)
        state.recordAnswer(today)
        state.recordAnswer(today)

        assertThat("counter reset", state.answersInCurrentBout(today), equalTo(0))
        assertThat("next answer starts a fresh bout", state.recordAnswer(today), equalTo(false))
    }

    @Test
    fun `an interrupted bout resumes where it left off`() {
        val state = newState(size = 5)
        state.recordAnswer(today)
        state.recordAnswer(today)

        // leaving the reviewer and coming back must not lose progress
        assertThat(state.answersInCurrentBout(today), equalTo(2))
        assertThat(state.recordAnswer(today), equalTo(false))
        assertThat(state.answersInCurrentBout(today), equalTo(3))
    }

    @Test
    fun `a new day resets the counter`() {
        val state = newState(size = 5)
        state.recordAnswer(today)
        state.recordAnswer(today)
        state.markBoutFinished(nowMillis = 12345L)

        assertThat("counter reset by the day rollover", state.answersInCurrentBout(tomorrow), equalTo(0))
        assertThat("last bout time cleared too", state.lastBoutFinishedAt, equalTo(0L))
    }

    @Test
    fun `resetBout abandons the bout in progress`() {
        val state = newState(size = 5)
        state.recordAnswer(today)
        state.recordAnswer(today)

        state.resetBout(today)

        assertThat(state.answersInCurrentBout(today), equalTo(0))
    }

    @Test
    fun `shrinking the bout size completes an over-long bout on the next answer`() {
        val state = newState(size = 10)
        repeat(4) { state.recordAnswer(today) }

        state.size = 3

        assertThat(state.recordAnswer(today), equalTo(true))
    }

    // ***************************************** Quiet hours **************************************** //

    /** A fixed moment on 10 March 2026, so the tests do not depend on the wall clock. */
    private fun at(
        hour: Int,
        minute: Int = 30,
    ): Long =
        Time
            .gregorianCalendar(0L)
            .apply {
                set(2026, Calendar.MARCH, 10, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

    private fun hourOf(millis: Long): Int = Time.gregorianCalendar(millis).get(Calendar.HOUR_OF_DAY)

    private fun dayOf(millis: Long): Int = Time.gregorianCalendar(millis).get(Calendar.DAY_OF_MONTH)

    @Test
    fun `a bout due during the day is not deferred`() {
        val state = newState().apply { quietHoursEnabled = true }

        val dueAt = at(hour = 14)

        assertThat(state.applyQuietHours(dueAt), equalTo(dueAt))
    }

    @Test
    fun `a bout due late at night is deferred to the morning of the next day`() {
        val state =
            newState().apply {
                quietHoursEnabled = true
                quietHoursStart = 22
                quietHoursEnd = 8
            }

        val deferred = state.applyQuietHours(at(hour = 23))

        assertThat("deferred to the end of quiet hours", hourOf(deferred), equalTo(8))
        assertThat("on the following day", dayOf(deferred), equalTo(11))
    }

    @Test
    fun `a bout due in the small hours is deferred to the same morning`() {
        val state =
            newState().apply {
                quietHoursEnabled = true
                quietHoursStart = 22
                quietHoursEnd = 8
            }

        val deferred = state.applyQuietHours(at(hour = 3))

        assertThat(hourOf(deferred), equalTo(8))
        assertThat("still the same day", dayOf(deferred), equalTo(10))
    }

    @Test
    fun `quiet hours are ignored when disabled`() {
        val state = newState().apply { quietHoursEnabled = false }

        val dueAt = at(hour = 3)

        assertThat(state.applyQuietHours(dueAt), equalTo(dueAt))
    }

    @Test
    fun `boutsFor rounds up`() {
        val state = newState(size = 20)

        assertThat(state.boutsFor(0), equalTo(0))
        assertThat(state.boutsFor(1), equalTo(1))
        assertThat(state.boutsFor(20), equalTo(1))
        assertThat(state.boutsFor(21), equalTo(2))
        assertThat(state.boutsFor(45), equalTo(3))
    }
}
