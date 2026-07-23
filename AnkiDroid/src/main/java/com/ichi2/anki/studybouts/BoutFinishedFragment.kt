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
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.Reviewer
import com.ichi2.anki.SingleFragmentActivity
import com.ichi2.anki.common.time.TimeManager
import com.ichi2.anki.databinding.FragmentBoutFinishedBinding
import dev.androidbroadcast.vbpd.viewBinding
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Shown when a study bout completes but cards are still due today.
 *
 * The normal "congratulations" screen is wrong here: the day is not over, only this bout is. This
 * screen reports what is left and when the next bout is due, and offers to start it right away.
 *
 * @see StudyBouts
 */
class BoutFinishedFragment : Fragment(R.layout.fragment_bout_finished) {
    private val binding by viewBinding(FragmentBoutFinishedBinding::bind)

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        val state = StudyBouts.state

        binding.boutFinishedTitle.setText(R.string.study_bouts_finished_title)
        binding.boutFinishedAnswers.text =
            resources.getQuantityString(R.plurals.study_bouts_finished_answers, state.size, state.size)
        binding.boutFinishedNextAt.text = getString(R.string.study_bouts_finished_next_at, nextBoutTimeText(state))

        binding.boutFinishedContinue.setOnClickListener {
            lifecycleScope.launch {
                StudyBouts.startNewBout(requireContext())
                startActivity(Reviewer.getIntent(requireContext()))
                requireActivity().finish()
            }
        }
        binding.boutFinishedDone.setOnClickListener { requireActivity().finish() }

        lifecycleScope.launch { showRemainingCards() }
    }

    private suspend fun showRemainingCards() {
        val state = StudyBouts.state
        val cardsDue = withCol { sched.counts().count() }
        binding.boutFinishedRemaining.text =
            if (cardsDue <= 0) {
                binding.boutFinishedContinue.visibility = View.GONE
                binding.boutFinishedNextAt.visibility = View.GONE
                getString(R.string.study_bouts_finished_nothing_left)
            } else {
                resources.getQuantityString(
                    R.plurals.study_bouts_finished_remaining,
                    cardsDue,
                    cardsDue,
                    state.boutsFor(cardsDue),
                )
            }
    }

    /** The time the reminder for the next bout is due, formatted for the user's locale. */
    private fun nextBoutTimeText(state: BoutState): String {
        val finishedAt = state.lastBoutFinishedAt.takeIf { it > 0 } ?: TimeManager.time.intTimeMS()
        val dueAt = state.applyQuietHours(finishedAt + state.breakMinutes * 60L * 1000L)
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(dueAt))
    }

    companion object {
        fun getIntent(context: Context): Intent = SingleFragmentActivity.getIntent(context, BoutFinishedFragment::class)
    }
}
