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

package org.catrobat.catroid.io

import android.util.Log
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.io.asynctask.ProjectLoader
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectUndoManager
import java.io.File
import java.io.IOException

class LookFileGarbageCollector {
    fun cleanUpUnusedLookFiles(project: Project) {
        synchronized(LOCK) {
            val fileNamesInUndoHistory = getFileNamesReferencedByUndoHistory(project.directory)
            if (fileNamesInUndoHistory == null) {
                Log.w(ProjectLoader.TAG, "Undo history unreadable, skipping look file cleanup")
                return
            }
            project.sceneList.forEach { scene ->
                deleteUnusedLookFiles(scene, (getAllFileNamesToKeep(scene) + fileNamesInUndoHistory).toSet())
            }
        }
    }

    private fun getAllFileNamesToKeep(scene: Scene): List<String> = getLookDataFileNames(scene) + getOtherFileNamesToKeep()

    private fun getLookDataFileNames(scene: Scene): List<String> {
        return scene.spriteList.flatMap { sprite ->
            sprite.lookList.flatMap { lookData ->
                listOf(lookData.file.name)
            }
        }
    }

    private fun getOtherFileNamesToKeep(): List<String> = listOf(".nomedia")

    private fun deleteUnusedLookFiles(scene: Scene, fileNamesToKeep: Collection<String>) {
        val imageDirectory = File(scene.directory, Constants.IMAGE_DIRECTORY_NAME)
        val imageDirectoryFileList = imageDirectory.listFiles() ?: return
        imageDirectoryFileList.filter { file -> !fileNamesToKeep.contains(file.name) }
            .forEach { file -> tryDeleteLookFile(file) }
    }

    private fun tryDeleteLookFile(file: File) {
        try {
            StorageOperations.deleteFile(file)
        } catch (e: IOException) {
            Log.e(
                ProjectLoader.TAG, "Error while deleting file ${file.name} during " +
                    "cleanup of unused LookFile", e
            )
        }
    }

    companion object {
        val LOCK = Object()
        private val FILE_NAME_ATTRIBUTE = Regex("\\bfileName\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        private val XML_REFERENCE = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")
        private val NAMED_REFERENCES =
            mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")
        private const val HEX_RADIX = 16

        // Looks referenced only by an undo/redo snapshot keep their files until it is dropped.
        // Returns null if a snapshot cannot be read, so no file is deleted on incomplete information.
        private fun getFileNamesReferencedByUndoHistory(projectDirectory: File?): Set<String>? {
            projectDirectory ?: return emptySet()
            val fileNames = mutableSetOf<String>()
            ProjectUndoManager.snapshotFilesFor(projectDirectory).forEach { snapshot ->
                fileNames += readReferencedFileNames(snapshot) ?: return null
            }
            return fileNames
        }

        /**
         * Lists the images kept only for undo: referenced by an undo or redo snapshot but not by
         * code.xml. Archives leave those out and store [ArchiveSelection.codeXml], read once, so
         * the archived code.xml matches the selected images even if code.xml changes meanwhile.
         * Any other image is archived as before.
         */
        @JvmStatic
        fun selectForArchive(projectDirectory: File): ArchiveSelection {
            val keptForUndo = getFileNamesReferencedByUndoHistory(projectDirectory)
            if (keptForUndo.isNullOrEmpty()) {
                return ArchiveSelection(null, emptySet())
            }
            val imageFiles = projectDirectory.listFiles()
                ?.filter { it.isDirectory }
                ?.flatMap { File(it, Constants.IMAGE_DIRECTORY_NAME).listFiles()?.toList().orEmpty() }
                ?.filter { it.isFile && it.name in keptForUndo }
            if (imageFiles.isNullOrEmpty()) {
                return ArchiveSelection(null, emptySet())
            }
            val codeFile = File(projectDirectory, Constants.CODE_XML_FILE_NAME)
            val codeXml = try {
                codeFile.readBytes()
            } catch (e: IOException) {
                Log.e(ProjectLoader.TAG, "Cannot read ${codeFile.absolutePath}", e)
                return ArchiveSelection(null, emptySet())
            }
            val referenced = referencedFileNames(String(codeXml, Charsets.UTF_8))
            return ArchiveSelection(codeFile to codeXml, imageFiles.filter { it.name !in referenced }.toSet())
        }

        private fun referencedFileNames(xml: String): Set<String> =
            FILE_NAME_ATTRIBUTE.findAll(xml)
                .map { unescapeXml(it.groupValues[1].ifEmpty { it.groupValues[2] }) }.toSet()

        /** True if an undo or redo snapshot of the project owning [lookFile] still references it. */
        @JvmStatic
        fun isKeptForUndo(lookFile: File): Boolean {
            val projectDirectory = lookFile.parentFile?.parentFile?.parentFile ?: return false
            val snapshots = ProjectUndoManager.snapshotFilesFor(projectDirectory)
            return snapshots.any { snapshot ->
                readReferencedFileNames(snapshot)?.contains(lookFile.name) ?: true
            }
        }

        private fun readReferencedFileNames(xmlFile: File): Set<String>? = try {
            referencedFileNames(xmlFile.readText())
        } catch (e: IOException) {
            Log.e(ProjectLoader.TAG, "Cannot read ${xmlFile.absolutePath}", e)
            null
        }

        // Decodes in one pass, so "&amp;#xd;" stays the literal text "&#xd;".
        private fun unescapeXml(value: String): String = XML_REFERENCE.replace(value) { match ->
            val reference = match.groupValues[1]
            when {
                reference.startsWith("#x") -> codePointToString(reference.substring(2).toIntOrNull(HEX_RADIX))
                reference.startsWith("#") -> codePointToString(reference.substring(1).toIntOrNull())
                else -> NAMED_REFERENCES[reference]
            } ?: match.value
        }

        private fun codePointToString(codePoint: Int?): String? =
            codePoint?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) }
    }
}

data class ArchiveSelection(val codeXml: Pair<File, ByteArray>?, val excludedFiles: Set<File>) {
    val hasExclusions: Boolean
        get() = codeXml != null && excludedFiles.isNotEmpty()
}
