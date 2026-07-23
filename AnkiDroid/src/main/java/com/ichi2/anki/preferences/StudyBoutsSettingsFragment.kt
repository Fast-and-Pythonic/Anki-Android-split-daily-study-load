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
package com.ichi2.anki.preferences

import androidx.preference.SwitchPreferenceCompat
import com.ichi2.anki.R
import com.ichi2.anki.studybouts.BoutAlarm

/**
 * Settings for splitting the daily study load into several bouts within a day.
 *
 * @see com.ichi2.anki.studybouts.BoutState
 */
class StudyBoutsSettingsFragment : SettingsFragment() {
    override val preferenceResource: Int
        get() = R.xml.preferences_study_bouts

    override val analyticsScreenNameConstant: String
        get() = "prefs.study_bouts"

    override fun initSubscreen() {
        // Turning the feature off should not leave a reminder for a bout that will never come.
        requirePreference<SwitchPreferenceCompat>(R.string.study_bouts_enabled_key)
            .setOnPreferenceChangeListener { _, newValue ->
                if (newValue == false) {
                    BoutAlarm.cancel(requireContext())
                }
                true
            }
    }
}
