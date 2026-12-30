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

package org.catrobat.catroid.ui

import android.content.Intent
import android.os.Bundle
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.ui.controller.ProjectUploadController
import org.catrobat.catroid.utils.ProjectIdUtils
import org.mockito.Mockito.spy
import java.io.File

class ProjectUploadTestActivity : ProjectUploadActivity() {
    private var pendingUploadCompletion: (() -> Unit)? = null

    override fun createProjectUploadController(): ProjectUploadController? {
        projectUploadController = spy(ProjectUploadController(this))
        return projectUploadController
    }

    override fun verifyUserIdentity() {
        onCreateView()
    }

    override fun loadTags(onLoaded: (List<String>) -> Unit) {
        if (intent.hasExtra(SIMULATED_UPLOAD_ID)) {
            onLoaded(listOf("Game"))
        } else {
            super.loadTags(onLoaded)
        }
    }

    override fun startUploadService(intent: Intent?) {
        val id = this.intent.getStringExtra(SIMULATED_UPLOAD_ID)
        if (id == null) {
            super.startUploadService(intent)
            return
        }

        val projectDirectory = File(requireNotNull(intent?.getStringExtra(Constants.EXTRA_PROJECT_PATH)))
        val directoryKey = checkNotNull(ProjectIdUtils.projectDirectoryKey(projectDirectory))
        showUploadDialog()
        pendingUploadCompletion = {
            check(ProjectIdUtils.saveServerProjectId(projectDirectory, id, directoryKey))
            if (!isFinishing && !isDestroyed) {
                val result = Bundle().apply { putString(Constants.EXTRA_PROJECT_ID, id) }
                onReceiveResult(Constants.UPLOAD_RESULT_RECEIVER_RESULT_CODE, result)
            }
        }
        if (!this.intent.getBooleanExtra(DEFER_SIMULATED_UPLOAD, false)) {
            completeSimulatedUpload()
        }
    }

    fun completeSimulatedUpload() {
        val completion = checkNotNull(pendingUploadCompletion)
        pendingUploadCompletion = null
        completion()
    }

    fun projectUploadController(): ProjectUploadController? = projectUploadController

    companion object {
        const val SIMULATED_UPLOAD_ID = "simulatedUploadId"
        const val DEFER_SIMULATED_UPLOAD = "deferSimulatedUpload"
    }
}
