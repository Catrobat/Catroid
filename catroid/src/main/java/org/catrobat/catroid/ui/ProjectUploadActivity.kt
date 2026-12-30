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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.preference.PreferenceManager
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.common.io.Files
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.databinding.ActivityUploadBinding
import org.catrobat.catroid.databinding.DialogReplaceApiKeyBinding
import org.catrobat.catroid.databinding.DialogUploadUnchangedProjectBinding
import org.catrobat.catroid.exceptions.ProjectException
import org.catrobat.catroid.io.ProjectAndSceneScreenshotLoader
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.asynctask.ProjectLoader.ProjectLoadListener
import org.catrobat.catroid.retrofit.WebService
import org.catrobat.catroid.web.CatrobatWebClient
import org.catrobat.catroid.web.LoginRepository
import org.catrobat.catroid.transfers.project.UploadFailureText
import org.catrobat.catroid.transfers.project.ProjectUploadService
import org.catrobat.catroid.transfers.project.ResultReceiverWrapper
import org.catrobat.catroid.transfers.project.ResultReceiverWrapperInterface
import org.catrobat.catroid.ui.controller.ProjectUploadController
import org.catrobat.catroid.ui.controller.ProjectUploadController.ProjectUploadInterface
import org.catrobat.catroid.utils.DispatcherProvider
import org.catrobat.catroid.utils.FileMetaDataExtractor
import org.catrobat.catroid.utils.ToastUtil
import org.catrobat.catroid.utils.Utils
import org.koin.android.ext.android.inject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Objects
import java.util.regex.Matcher
import java.util.regex.Pattern

private const val WEB_REQUEST_BRICK = "WebRequestBrick"
private const val BACKGROUND_REQUEST_BRICK = "BackgroundRequestBrick"
private const val LOOK_REQUEST_BRICK = "LookRequestBrick"
private const val OPEN_URL_BRICK = "OpenUrlBrick"
private const val WIKI_URL =
    "<a href='https://catrobat.org/docs/brickdocumentation/data/send-web-request-to-and-store-answer-in/'>" + "https://catrobat.org/docs/brickdocumentation/data/send-web-request-to-and-store-answer-in/</a>"
private const val LICENSE_TO_PLAY_URL =
    "<a href='https://share.catrobat.org/app/licenseToPlay'>" + "https://share.catrobat.org/app/licenseToPlay</a>"
private val HEADER_REGEX = Regex("<header>.*?</header>", RegexOption.DOT_MATCHES_ALL)
private const val THUMBNAIL_SIZE = 100
private const val COMPLETE_PERCENT = 100
private const val BYTES_PER_MB = 1024 * 1024
private const val UPLOAD_RATING_THRESHOLD = 2
private val TAG = ProjectUploadActivity::class.java.simpleName

const val PROJECT_DIR = "projectDir"
const val SIGN_IN_CODE = 42
const val NUMBER_OF_UPLOADED_PROJECTS = "number_of_uploaded_projects"

/**
 * The scripts of [backupXml], whose API keys were blanked only for the upload, under the header of
 * [currentXml]. The header holds what the upload saved (name, description, notes, tags, share URL)
 * and never an API key: only brick values are checked for those.
 */
internal fun restoreScripts(backupXml: String, currentXml: String): String {
    val backupHeader = HEADER_REGEX.find(backupXml) ?: return currentXml
    val currentHeader = HEADER_REGEX.find(currentXml) ?: return currentXml
    return backupXml.replaceRange(backupHeader.range, currentHeader.value)
}

/** The tags of the last upload that the server still offers, so a re-upload starts with them checked. */
internal fun preselectedTags(savedTags: List<String>, availableTags: List<String>): List<String> =
    savedTags.filter { it in availableTags }.distinct().take(Constants.MAX_NUMBER_OF_CHECKED_TAGS)

open class ProjectUploadActivity : BaseActivity(),
    ProjectLoadListener,
    ResultReceiverWrapperInterface,
    ProjectUploadInterface {

    private val loginRepository: LoginRepository by inject()
    private val webService: WebService by inject()
    private val dispatcherProvider: DispatcherProvider by inject()

    private lateinit var project: Project
    private lateinit var xmlFile: File
    private lateinit var xml: String
    private lateinit var backUpXml: String
    private var secretsReplaced = false
    private lateinit var apiMatcher: Matcher

    private var uploadProgressDialog: AlertDialog? = null
    private var verifyTokenJob: Job? = null
    private val uploadResultReceiver = ResultReceiverWrapper(this, Handler())

    private val nameInputTextWatcher = NameInputTextWatcher()
    private var enableNextButton = true
    private var notesAndCreditsScreen = false

    private val projectManager: ProjectManager by inject()

    private lateinit var binding: ActivityUploadBinding
    private lateinit var dialogUploadUnchangedProjectBinding: DialogUploadUnchangedProjectBinding
    private lateinit var dialogReplaceApiKeyBinding: DialogReplaceApiKeyBinding
    private var tags: List<String> = ArrayList()

    @JvmField
    protected var projectUploadController: ProjectUploadController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUploadBinding.inflate(layoutInflater)
        val view = binding.root
        setContentView(view)

        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setTitle(R.string.upload_project_dialog_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        notesAndCreditsScreen = false
        setShowProgressBar(true)

        val requestedDirectory = intent.getStringExtra(PROJECT_DIR)?.let(::File)
        if (requestedDirectory != null && requestedDirectory != projectManager.currentProject?.directory) {
            try {
                projectManager.loadProject(requestedDirectory)
            } catch (exception: ProjectException) {
                Log.e(TAG, "Cannot load the project selected for upload", exception)
                onLoadFinished(false)
                return
            }
        }
        loadProjectActivity()
    }

    protected open fun createProjectUploadController(): ProjectUploadController? =
        ProjectUploadController(this)

    override fun onLoadFinished(success: Boolean) {
        if (success) {
            loadProjectActivity()
        } else {
            ToastUtil.showError(this, R.string.error_load_project)
            setShowProgressBar(false)
            finish()
        }
    }

    private fun loadProjectActivity() {
        val requestedDirectory = intent.getStringExtra(PROJECT_DIR)?.let(::File)
        val selectedProject = projectManager.currentProject
        if (selectedProject == null ||
            (requestedDirectory != null && selectedProject.directory != requestedDirectory)
        ) {
            onLoadFinished(false)
            return
        }
        loadTags { tags = it }
        project = selectedProject
        projectUploadController = createProjectUploadController()
        verifyUserIdentity()
    }

    protected open fun onCreateView() {
        val thumbnailSize = THUMBNAIL_SIZE
        val screenshotLoader = ProjectAndSceneScreenshotLoader(
            thumbnailSize,
            thumbnailSize
        )

        screenshotLoader.loadAndShowScreenshot(
            project.directory.name,
            screenshotLoader.getScreenshotSceneName(project.directory),
            false,
            findViewById(R.id.project_image_view)
        )

        val projectSizeBytes = FileMetaDataExtractor.getSizeOfFileOrDirectoryInByte(project.directory)
        binding.projectSizeView.text =
            FileMetaDataExtractor.getSizeAsString(project.directory, this)

        if (projectSizeBytes > Constants.UPLOAD_MAX_SIZE_BYTES) {
            val maxSizeMb = Constants.UPLOAD_MAX_SIZE_BYTES / BYTES_PER_MB
            binding.projectSizeView.text = getString(
                R.string.error_project_too_large_for_upload,
                FileMetaDataExtractor.getSizeAsString(project.directory, this),
                maxSizeMb.toString()
            )
            binding.projectSizeView.setTextColor(getColor(android.R.color.holo_red_dark))
            setShowProgressBar(false)
            setNextButtonEnabled(false)
            return
        }

        if (!projectManager.isChangedProject(project)) {
            showUploadIsUnchangedDialog()
        }

        // Catroweb shows uploads from a debug build only to their owner; say so before they wonder.
        binding.uploadDebugBuildHint.visibility =
            if (CatrobatWebClient.USER_AGENT.endsWith("BuildType/debug")) View.VISIBLE else View.GONE
        binding.inputProjectName.editText?.setText(project.name)
        binding.inputProjectDescription.editText?.setText(project.description)
        binding.inputProjectNotesAndCredits.editText?.setText(project.notesAndCredits)
        binding.inputProjectName.editText?.addTextChangedListener(nameInputTextWatcher)

        checkCodeForApiKey()
        setShowProgressBar(false)
        setNextButtonEnabled(true)
    }

    private fun showUploadIsUnchangedDialog() {
        dialogUploadUnchangedProjectBinding =
            DialogUploadUnchangedProjectBinding.inflate(layoutInflater)
        dialogUploadUnchangedProjectBinding.unchangedUploadUrl.movementMethod =
            LinkMovementMethod.getInstance()

        val warningURL = getString(
            R.string.unchanged_upload_url,
            LICENSE_TO_PLAY_URL

        )
        dialogUploadUnchangedProjectBinding.unchangedUploadUrl.text = Html.fromHtml(warningURL)

        val alertDialog = AlertDialog.Builder(this)
            .setTitle(R.string.warning)
            .setView(dialogUploadUnchangedProjectBinding.root)
            .setPositiveButton(getString(R.string.ok)) { _: DialogInterface?, _: Int -> finish() }
            .setCancelable(false)
            .create()

        alertDialog.show()
    }

    override fun onDestroy() {
        verifyTokenJob?.cancel()
        if (uploadProgressDialog?.isShowing == true) {
            uploadProgressDialog?.dismiss()
        }
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_next, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.next).isEnabled = enableNextButton
        return true
    }

    override fun onBackPressed() {
        if (notesAndCreditsScreen) {
            setScreen(notesAndCreditsScreen)
            notesAndCreditsScreen = false
        } else {
            loadBackup()
            super.onBackPressed()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.next -> onNextButtonClick()
            android.R.id.home -> {
                if (notesAndCreditsScreen) {
                    setScreen(notesAndCreditsScreen)
                    notesAndCreditsScreen = false
                }
                return super.onOptionsItemSelected(item)
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    fun setShowProgressBar(show: Boolean) {
        findViewById<View>(R.id.progress_bar).visibility = if (show) View.VISIBLE else View.GONE
        binding.uploadLayout.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun setNextButtonEnabled(enabled: Boolean) {
        enableNextButton = enabled
        invalidateOptionsMenu()
    }

    private fun onNextButtonClick() {
        Utils.hideStandardSystemKeyboard(this)

        if (!notesAndCreditsScreen) {
            val name = binding.inputProjectName.editText?.text.toString().trim()
            val error = nameInputTextWatcher.validateName(name)

            error?.let {
                binding.inputProjectName.error = it
                return
            }

            setScreen(notesAndCreditsScreen)
            notesAndCreditsScreen = true
        } else {
            setNextButtonEnabled(false)
            setShowProgressBar(true)
            showSelectTagsDialog()
        }
    }

    private fun checkCodeForApiKey() {
        xmlFile = File(project.directory, Constants.CODE_XML_FILE_NAME)

        try {
            xml = Files.asCharSource(xmlFile, StandardCharsets.UTF_8).read()
            backUpXml = xml
        } catch (exception: IOException) {
            Log.e(TAG, Log.getStackTraceString(exception))
        }

        xml.findAnyOf(
            listOf(
                WEB_REQUEST_BRICK, BACKGROUND_REQUEST_BRICK,
                LOOK_REQUEST_BRICK, OPEN_URL_BRICK
            )
        )?.let {
            checkApiPattern()
        }
    }

    private fun checkApiPattern() {
        val regex = "<value>.*?((?=[A-Za-z]+[0-9]|[0-9]+[A-Za-z])[A-Za-z0-9]{24,45})"
        val apiPattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE)
        apiMatcher = apiPattern.matcher(xml)
        if (apiMatcher.find()) {
            showApiReplacementDialog(Objects.requireNonNull(apiMatcher.group(1)))
        }
    }

    private fun apiKeyFound() {
        if (apiMatcher.find(apiMatcher.end())) {
            showApiReplacementDialog(Objects.requireNonNull(apiMatcher.group(1)))
        }
    }

    private fun replaceSecret(secret: String) {
        secretsReplaced = true
        xml = xml.replace(secret.toRegex(), getString(R.string.api_replacement))
        try {
            val stream = FileOutputStream(xmlFile)
            stream.write(xml.toByteArray(StandardCharsets.UTF_8))
            stream.close()
        } catch (exception: IOException) {
            Log.e(TAG, Log.getStackTraceString(exception))
        }
        reloadProject()
        apiKeyFound()
    }

    private fun reloadProject() {
        try {
            projectManager.loadProject(project.directory)
            project = projectManager.currentProject
        } catch (exception: ProjectException) {
            Log.e(TAG, Log.getStackTraceString(exception))
        }
    }

    /**
     * Puts back the API keys the user blanked for the upload. Everything else in code.xml stays as
     * the upload left it: restoring the whole old file used to drop the share URL, the server id
     * link, the tags, the description and the notes.
     */
    private fun loadBackup() {
        synchronized(XstreamSerializer.getSaveLock()) {
            if (secretsReplaced) {
                val codeXml = File(project.directory, Constants.CODE_XML_FILE_NAME)
                try {
                    codeXml.writeText(restoreScripts(backUpXml, codeXml.readText()))
                } catch (exception: IOException) {
                    Log.e(TAG, Log.getStackTraceString(exception))
                }
            }
            reloadProject()
        }
    }

    private fun showApiReplacementDialog(secret: String) {
        dialogReplaceApiKeyBinding = DialogReplaceApiKeyBinding.inflate(layoutInflater)
        dialogReplaceApiKeyBinding.replaceApiKeyWarning.movementMethod =
            LinkMovementMethod.getInstance()

        val warningURL = getString(
            R.string.api_replacement_dialog_warning,
            WIKI_URL
        )
        dialogReplaceApiKeyBinding.replaceApiKeyWarning.text = Html.fromHtml(warningURL)

        val alertDialog = AlertDialog.Builder(this)
            .setTitle(R.string.warning)
            .setView(dialogReplaceApiKeyBinding.root)
            .setPositiveButton(getString(R.string.api_replacement_dialog_accept)) { _, _ ->
                replaceSecret(
                    secret
                )
            }
            .setNegativeButton(getText(R.string.api_replacement_dialog_neutral)) { _, _ -> apiKeyFound() }
            .setNeutralButton(getText(R.string.cancel)) { _, _ ->
                loadBackup()
                finish()
            }
            .setCancelable(false)
            .create()

        alertDialog.show()
        dialogReplaceApiKeyBinding.replaceApiKey.text = secret
    }

    private fun showSelectTagsDialog() {
        val availableTags = tags.toTypedArray()
        val checkedTags = preselectedTags(project.tags, tags).toMutableList()

        AlertDialog.Builder(this)
            .setTitle(R.string.upload_tag_dialog_title)
            .setMultiChoiceItems(
                availableTags,
                availableTags.map { it in checkedTags }.toBooleanArray()
            ) { dialog: DialogInterface, indexSelected: Int, isChecked: Boolean ->
                if (isChecked) {
                    if (checkedTags.size >= Constants.MAX_NUMBER_OF_CHECKED_TAGS) {
                        ToastUtil.showError(getContext(), R.string.upload_tags_maximum_error)
                        (dialog as AlertDialog).listView.setItemChecked(indexSelected, false)
                    } else {
                        checkedTags.add(availableTags[indexSelected])
                    }
                } else {
                    checkedTags.remove(availableTags[indexSelected])
                }
            }
            .setPositiveButton(getText(R.string.next)) { _, _ ->
                startUpload(checkedTags)
            }
            .setNegativeButton(getText(R.string.cancel)) { dialog, which ->
                Utils.invalidateLoginTokenIfUserRestricted(this)
                setShowProgressBar(false)
                setNextButtonEnabled(true)
            }
            .setCancelable(false)
            .show()
    }

    private fun setScreen(screen: Boolean) {
        if (screen) setVisibility(View.VISIBLE) else setVisibility(View.GONE)
        binding.projectNotesAndCreditsExplanation.visibility =
            if (screen) View.GONE else View.VISIBLE
        binding.inputProjectNotesAndCredits.visibility = if (screen) View.GONE else View.VISIBLE
    }

    private fun setVisibility(visibility: Int) {
        binding.projectImageView.visibility = visibility
        binding.projectSize.visibility = visibility
        binding.projectSizeView.visibility = visibility
        binding.inputProjectName.visibility = visibility
        binding.inputProjectDescription.visibility = visibility
    }

    private fun startUpload(checkedTags: List<String>) {
        val name = binding.inputProjectName.editText?.text.toString().trim()
        if (project.name != name) {
            val renamedDirectory = ProjectRenameHelper.renameProject(
                this, project.directory, project.name, name, projectToOpen = project
            )
            val renamedProject = renamedDirectory?.let { directory ->
                projectManager.currentProject?.takeIf { it.directory == directory }
            }
            if (renamedProject == null) {
                ToastUtil.showError(this, R.string.error_rename_project)
                setShowProgressBar(false)
                setNextButtonEnabled(true)
                return
            }
            project = renamedProject
        }

        project.tags = checkedTags
        projectUploadController?.startUpload(name, projectDescription, notesAndCredits, project)
    }

    private val projectDescription: String
        get() = binding.inputProjectDescription.editText?.text.toString().trim { it <= ' ' }

    private val notesAndCredits: String
        get() = binding.inputProjectNotesAndCredits.editText?.text.toString().trim { it <= ' ' }

    fun showUploadDialog() {
        if (MainMenuActivity.surveyCampaign != null) {
            MainMenuActivity.surveyCampaign?.uploadFlag = true
        }

        uploadProgressDialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.upload_project_dialog_title))
            .setView(R.layout.dialog_upload_project_progress)
            .setPositiveButton(R.string.progress_upload_dialog_show_program) { _, _ ->
                loadBackup()
                projectManager.resetChangedFlag(project)
            }
            // The upload carries on in the background service, so this only closes the screen.
            .setNegativeButton(R.string.done) { _, _ ->
                loadBackup()
                projectManager.resetChangedFlag(project)
                finish()
            }
            .setCancelable(false)
            .create()
        uploadProgressDialog?.show()
        uploadProgressDialog?.findViewById<TextView>(R.id.dialog_upload_progress_percent)
            ?.text = getString(R.string.upload_progress_percent, 0)
        uploadProgressDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
    }

    override fun getResultReceiverWrapper() = uploadResultReceiver

    override fun getContext() = this@ProjectUploadActivity

    override fun startUploadService(intent: Intent?) {
        showUploadDialog()
        startService(intent)
    }

    private fun handleUploadProgress(progress: Int) {
        val dialog = uploadProgressDialog ?: return
        val progressBar = dialog.findViewById<android.widget.ProgressBar>(R.id.dialog_upload_progress_progressbar)
        val percentView = dialog.findViewById<TextView>(R.id.dialog_upload_progress_percent)
        progressBar?.isIndeterminate = false
        progressBar?.progress = progress
        percentView?.text = getString(R.string.upload_progress_percent, progress)
        if (progress >= COMPLETE_PERCENT) {
            progressBar?.visibility = View.GONE
            percentView?.visibility = View.GONE
            dialog.findViewById<View>(R.id.dialog_upload_processing_container)?.visibility = View.VISIBLE
        }
    }

    private fun handleUploadFailure(errorCode: Int, errorMessage: String?) {
        val dialog = uploadProgressDialog ?: return
        dialog.findViewById<View>(R.id.dialog_upload_progress_progressbar)?.visibility = View.GONE
        dialog.findViewById<View>(R.id.dialog_upload_progress_percent)?.visibility = View.GONE
        dialog.findViewById<View>(R.id.dialog_upload_processing_container)?.visibility = View.GONE
        val failedMessage = dialog.findViewById<TextView>(R.id.dialog_upload_message_failed)
        failedMessage?.visibility = View.VISIBLE
        failedMessage?.text = UploadFailureText.of(this, errorCode, errorMessage)
        val image = dialog.findViewById<ImageView>(R.id.dialog_upload_progress_image)
        image?.setImageResource(R.drawable.ic_upload_failed)
        image?.visibility = View.VISIBLE
    }

    override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
        if (resultCode == Constants.UPLOAD_PROGRESS_RESULT_CODE && resultData != null) {
            handleUploadProgress(resultData.getInt(Constants.EXTRA_UPLOAD_PROGRESS, 0))
            return
        }

        if (resultCode != Constants.UPLOAD_RESULT_RECEIVER_RESULT_CODE || resultData == null || uploadProgressDialog?.isShowing == false) {
            handleUploadFailure(
                resultData?.getInt(ProjectUploadService.EXTRA_ERROR_CODE, 0) ?: 0,
                resultData?.getString(ProjectUploadService.EXTRA_ERROR_MESSAGE)
            )
            return
        }

        uploadProgressDialog?.findViewById<View>(R.id.dialog_upload_processing_container)?.visibility = View.GONE

        val projectId = resultData.getString(Constants.EXTRA_PROJECT_ID)
        val positiveButton = uploadProgressDialog?.getButton(DialogInterface.BUTTON_POSITIVE)

        positiveButton?.setOnClickListener {
            val projectUrl = Constants.SHARE_PROJECT_URL + projectId
            val intent = Intent(this, WebViewActivity::class.java)
            intent.putExtra(WebViewActivity.INTENT_PARAMETER_URL, projectUrl)
            startActivity(intent)
            loadBackup()
            projectManager.resetChangedFlag(project)
            finish()
        }

        positiveButton?.isEnabled = true

        val negativeButton = uploadProgressDialog?.getButton(DialogInterface.BUTTON_NEGATIVE)
        negativeButton?.setText(R.string.done)
        negativeButton?.setOnClickListener {
            loadBackup()
            projectManager.resetChangedFlag(project)
            MainMenuActivity.surveyCampaign?.showSurvey(this)
            finish()
        }

        uploadProgressDialog?.findViewById<View>(R.id.dialog_upload_progress_progressbar)?.visibility =
            View.GONE

        val image = uploadProgressDialog?.findViewById<ImageView>(R.id.dialog_upload_progress_image)
        image?.setImageResource(R.drawable.ic_upload_success)
        image?.visibility = View.VISIBLE

        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        val numberOfUploadedProjects = sharedPreferences.getInt(NUMBER_OF_UPLOADED_PROJECTS, 0) + 1
        sharedPreferences.edit()
            .putInt(NUMBER_OF_UPLOADED_PROJECTS, numberOfUploadedProjects)
            .apply()

        if (numberOfUploadedProjects != UPLOAD_RATING_THRESHOLD) {
            return
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.rating_dialog_title))
            .setView(R.layout.dialog_rate_pocketcode)
            .setPositiveButton(R.string.rating_dialog_rate_now) { _, _ ->
                try {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("market://details?id=$packageName")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: ActivityNotFoundException) {
                    Log.e(TAG, "onReceiveResult: ", e)
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(Constants.PLAY_STORE_PAGE_LINK + packageName)
                        )
                    )
                }
            }
            .setNeutralButton(getString(R.string.rating_dialog_rate_later)) { _, _ ->
                sharedPreferences
                    .edit()
                    .putInt(NUMBER_OF_UPLOADED_PROJECTS, 0)
                    .apply()
            }
            .setNegativeButton(getString(R.string.rating_dialog_rate_never), null)
            .setCancelable(false)
            .show()
    }

    protected open fun verifyUserIdentity() {
        if (!loginRepository.isLoggedIn()) {
            startSignInWorkflow()
            return
        }
        verifyTokenJob = CoroutineScope(dispatcherProvider.io).launch {
            val isValid = loginRepository.validateToken()
            withContext(dispatcherProvider.main) {
                when (isValid) {
                    true -> onCreateView()
                    false -> {
                        loginRepository.clearLocalSession()
                        startSignInWorkflow()
                    }
                    null -> {
                        ToastUtil.showError(this@ProjectUploadActivity, R.string.error_internet_connection)
                        finish()
                    }
                }
            }
        }
    }

    fun startSignInWorkflow() {
        startActivityForResult(Intent(this, SignInActivity::class.java), SIGN_IN_CODE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == SIGN_IN_CODE) {
            if (resultCode == RESULT_OK) {
                onCreateView()
            } else {
                finish()
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    protected open fun loadTags(onLoaded: (List<String>) -> Unit) {
        CoroutineScope(dispatcherProvider.io).launch {
            try {
                val response = webService.getProjectTags().execute()
                if (response.isSuccessful) {
                    val tagNames = response.body()?.data?.map { it.text } ?: emptyList()
                    withContext(dispatcherProvider.main) { onLoaded(tagNames) }
                }
            } catch (_: Exception) {
                // Tags are optional
            }
        }
    }

    inner class NameInputTextWatcher : TextWatcher {
        fun validateName(name: String): String? {
            var name = name
            if (name.isEmpty()) {
                return getString(R.string.name_empty)
            }
            name = name.trim { it <= ' ' }
            if (name.isEmpty()) {
                return getString(R.string.name_consists_of_spaces_only)
            }
            if (name == getString(R.string.default_project_name)) {
                return getString(R.string.error_upload_project_with_default_name, name)
            }
            return if (name != project.name &&
                FileMetaDataExtractor.getProjectNames(FlavoredConstants.DEFAULT_ROOT_DIRECTORY)
                    .contains(name)
            ) {
                getString(R.string.name_already_exists)
            } else {
                null
            }
        }

        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable) {
            val error = validateName(s.toString())
            binding.inputProjectName.error = error
            setNextButtonEnabled(error == null)
        }
    }
}
