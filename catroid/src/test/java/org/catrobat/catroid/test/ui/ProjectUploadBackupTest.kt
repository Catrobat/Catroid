/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026 The Catrobat Team
 * (<http://developer.catrobat.org/credits>)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * An additional term exception under section 7 of the GNU Affero
 * General Public License, version 3, is available at
 * http://developer.catrobat.org/license_additional_term
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.catrobat.catroid.test.ui

import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.ui.preselectedTags
import org.catrobat.catroid.ui.restoreScripts
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectUploadBackupTest {
    private val shareUrl = "https://share.catrobat.org/app/project/0f8fad5b-d9cb-469f-a165-70867728950e"

    @Test
    fun `restoring the api keys keeps what the upload saved in the header`() {
        val beforeUpload = "<program><header><programName>Game</programName><url></url>" +
            "<tags></tags></header><scenes><value>key123456789012345678901234</value></scenes></program>"
        val afterUpload = "<program><header><programName>Game 2</programName><url>$shareUrl</url>" +
            "<description>new</description><tags>Game,Art</tags></header>" +
            "<scenes><value>API_KEY_REMOVED</value></scenes></program>"

        assertEquals(
            "<program><header><programName>Game 2</programName><url>$shareUrl</url>" +
                "<description>new</description><tags>Game,Art</tags></header>" +
                "<scenes><value>key123456789012345678901234</value></scenes></program>",
            restoreScripts(beforeUpload, afterUpload)
        )
    }

    @Test
    fun `a header spanning lines with a dollar sign is copied as it is`() {
        val backup = "<program>\n<header>\n<url></url>\n</header>\n<scenes>A</scenes>\n</program>"
        val current = "<program>\n<header>\n<description>costs \$1</description>\n</header>\n" +
            "<scenes>B</scenes>\n</program>"

        assertEquals(
            "<program>\n<header>\n<description>costs \$1</description>\n</header>\n<scenes>A</scenes>\n</program>",
            restoreScripts(backup, current)
        )
    }

    @Test
    fun `an unreadable backup never replaces the project`() {
        val current = "<program><header><url>$shareUrl</url></header><scenes/></program>"

        assertEquals(current, restoreScripts("", current))
    }

    @Test
    fun `a re-upload starts with the tags of the last upload that still exist`() {
        assertEquals(
            listOf("Game", "Art"),
            preselectedTags(listOf("", "Game", "Retired", "Art", "Game"), listOf("Art", "Game", "Music"))
        )
    }

    @Test
    fun `never more tags than the server accepts`() {
        val many = (1..10).map { "t$it" }

        assertEquals(Constants.MAX_NUMBER_OF_CHECKED_TAGS, preselectedTags(many, many).size)
    }
}
