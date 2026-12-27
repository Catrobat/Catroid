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

package org.catrobat.catroid.uiespresso.ui.fragment;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.preference.PreferenceManager;
import android.widget.EditText;

import org.catrobat.catroid.ProjectManager;
import org.catrobat.catroid.R;
import org.catrobat.catroid.common.Constants;
import org.catrobat.catroid.common.LookData;
import org.catrobat.catroid.common.ScreenModes;
import org.catrobat.catroid.common.SoundInfo;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Sprite;
import org.catrobat.catroid.content.bricks.Brick.BrickField;
import org.catrobat.catroid.content.bricks.OpenUrlBrick;
import org.catrobat.catroid.io.ResourceImporter;
import org.catrobat.catroid.io.StorageOperations;
import org.catrobat.catroid.io.XstreamSerializer;
import org.catrobat.catroid.io.asynctask.ProjectSaver;
import org.catrobat.catroid.test.utils.TestUtils;
import org.catrobat.catroid.ui.ProjectActivity;
import org.catrobat.catroid.ui.ProjectUploadTestActivity;
import org.catrobat.catroid.uiespresso.util.UiTestUtils;
import org.catrobat.catroid.uiespresso.util.actions.CustomActions;
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule;
import org.catrobat.catroid.utils.ProjectIdUtils;
import org.hamcrest.Matcher;
import org.hamcrest.core.AllOf;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.intent.Intents;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import static org.catrobat.catroid.R.id.tab_layout;
import static org.catrobat.catroid.common.Constants.CATROBAT_EXTENSION;
import static org.catrobat.catroid.common.Constants.DOWNLOAD_DIRECTORY;
import static org.catrobat.catroid.common.FlavoredConstants.DEFAULT_ROOT_DIRECTORY;
import static org.catrobat.catroid.ui.ProjectUploadActivityKt.NUMBER_OF_UPLOADED_PROJECTS;
import static org.catrobat.catroid.uiespresso.ui.fragment.rvutils.RecyclerViewInteractionWrapper.onRecyclerView;
import static org.catrobat.catroid.uiespresso.util.UiTestUtils.onToast;
import static org.catrobat.catroid.uiespresso.util.actions.TabActionsKt.selectTabAtPosition;
import static org.catrobat.catroid.uiespresso.util.matchers.BundleMatchers.bundleHasExtraIntent;
import static org.catrobat.catroid.uiespresso.util.matchers.BundleMatchers.bundleHasMatchingString;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.instanceOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.openContextualActionModeOverflowMenu;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intended;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasCategories;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasExtras;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasType;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isRoot;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

@RunWith(AndroidJUnit4.class)
public class ProjectOptionsTest {

	private static final String PROJECT_NAME = "projectName";
	private static final String NEW_PROJECT_NAME = "newProjectName";
	private static final String EXISTING_PROJECT_NAME = "existingProjectName";
	private static final String UPLOAD_ID = "8a87925d-8feb-4e71-8c6b-5b9ef6c685cb";
	private static final String DESCRIPTION = "myDescription";
	private static final String NOTES_AND_CREDITS = "myNotesAndCredits";
	private static final Integer DURATION_WAIT_FOR_ZIP_FILE_IN_MILLISECONDS = 3000;
	private static Project project = null;
	private static Context context = null;

	@Rule
	public FragmentActivityTestRule<ProjectActivity> baseActivityTestRule =
			new FragmentActivityTestRule<>(ProjectActivity.class, ProjectActivity.EXTRA_FRAGMENT_POSITION,
					ProjectActivity.FRAGMENT_SPRITES);

	@Rule
	public TemporaryFolder tmpFolder = new TemporaryFolder();

	@Before
	public void setUp() throws Exception {
		context = ApplicationProvider.getApplicationContext();
		project = UiTestUtils.createDefaultTestProject(EXISTING_PROJECT_NAME);
		new ProjectSaver(project, context).saveProjectAsync();
		project = UiTestUtils.createDefaultTestProject(PROJECT_NAME);
		new ProjectSaver(project, context).saveProjectAsync();
		baseActivityTestRule.launchActivity(null);

		openContextualActionModeOverflowMenu();
		onView(withText(R.string.project_options))
				.perform(click());
		onView(withText(R.string.project_options))
				.check(matches(isDisplayed()));
	}

	@After
	public void tearDown() {
		baseActivityTestRule.deleteAllProjects();
	}

	@Test
	public void saveAfterUploadKeepsShareUrlAndTags() throws Exception {
		uploadAndSaveInProjectOptions(PROJECT_NAME, false, false);
	}

	@Test
	public void saveAfterUploadRenameKeepsNewFolderAndMedia() throws Exception {
		uploadAndSaveInProjectOptions(NEW_PROJECT_NAME, false, false);
	}

	@Test
	public void saveAfterClosingAnInProgressUploadKeepsShareUrl() throws Exception {
		uploadAndSaveInProjectOptions(PROJECT_NAME, true, false);
	}

	@Test
	public void uploadRenameUsesTheProjectFromTheFormWhenAnotherProjectIsOpen() throws Exception {
		uploadAndSaveInProjectOptions(NEW_PROJECT_NAME, false, true);
	}

	@Test
	public void projectOptionsKeepsEditingItsProjectAfterAnUnrelatedLoad() throws Exception {
		ProjectUploadTestActivity coveringActivity = launchSimulatedUpload(UPLOAD_ID, false);
		File otherDirectory = new File(DEFAULT_ROOT_DIRECTORY, EXISTING_PROJECT_NAME);
		Project otherProject = XstreamSerializer.getInstance().loadProject(otherDirectory, context);
		String otherDescription = otherProject.getDescription();
		InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
			ProjectManager.getInstance().setCurrentProject(otherProject);
			coveringActivity.finish();
		});

		onView(withId(R.id.project_options_name)).check(matches(withText(PROJECT_NAME)));
		onView(withId(R.id.project_options_description)).perform(replaceText(DESCRIPTION));
		closeSoftKeyboard();
		pressBack();

		File editingDirectory = new File(DEFAULT_ROOT_DIRECTORY, PROJECT_NAME);
		assertEquals(DESCRIPTION, XstreamSerializer.getInstance().loadProject(editingDirectory, context).getDescription());
		assertEquals(otherDescription, XstreamSerializer.getInstance().loadProject(otherDirectory, context).getDescription());
	}

	@Test
	public void saveAfterApiKeyReplacementAndUploadRenameKeepsProjectAndMedia() throws Exception {
		String url = "https://example.test/?key=TestToken12345678901234567890";
		Sprite sprite = project.getDefaultScene().getSprite(TestUtils.DEFAULT_TEST_SPRITE_NAME);
		sprite.getScript(0).addBrick(new OpenUrlBrick(url));
		addMedia(project);

		SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
		int originalUploadCount = preferences.getInt(NUMBER_OF_UPLOADED_PROJECTS, 0);
		preferences.edit().putInt(NUMBER_OF_UPLOADED_PROJECTS, 0).apply();
		try {
			launchSimulatedUpload(UPLOAD_ID, false);
			onView(withText(R.string.api_replacement_dialog_accept)).inRoot(isDialog()).perform(click());
			onView(withId(R.id.project_upload_name)).perform(replaceText(NEW_PROJECT_NAME));
			closeSoftKeyboard();
			selectUploadTag();
			onView(withText(R.string.next)).inRoot(isDialog()).perform(click());
			onView(withText(R.string.done)).inRoot(isDialog()).perform(click());

			onView(withId(R.id.project_options_name)).check(matches(withText(NEW_PROJECT_NAME)));
			saveDescriptionInProjectOptions();
			Project saved = assertSavedUpload(NEW_PROJECT_NAME);
			Sprite savedSprite = saved.getDefaultScene().getSprite(TestUtils.DEFAULT_TEST_SPRITE_NAME);
			OpenUrlBrick savedBrick = (OpenUrlBrick) savedSprite.getScript(0).getBrick(0);
			assertEquals(url, savedBrick.getFormulaWithBrickField(BrickField.OPEN_URL).getRoot().getValue());
		} finally {
			preferences.edit().putInt(NUMBER_OF_UPLOADED_PROJECTS, originalUploadCount).apply();
		}
	}

	@Test
	public void uploadCompletingAfterRenameInProjectOptionsKeepsShareUrl() throws Exception {
		addMedia(project);
		ProjectUploadTestActivity uploadActivity = launchSimulatedUpload(UPLOAD_ID, true);
		selectUploadTag();
		onView(withText(R.string.next)).inRoot(isDialog()).perform(click());
		onView(withText(R.string.done)).inRoot(isDialog()).perform(click());

		onView(withId(R.id.project_options_name)).perform(replaceText(NEW_PROJECT_NAME));
		closeSoftKeyboard();
		pressBack();

		File renamedDirectory = new File(DEFAULT_ROOT_DIRECTORY, NEW_PROJECT_NAME);
		assertTrue(renamedDirectory.isDirectory());
		assertNull(ProjectIdUtils.INSTANCE.readServerProjectId(renamedDirectory));
		uploadActivity.completeSimulatedUpload();

		openContextualActionModeOverflowMenu();
		onView(withText(R.string.project_options)).perform(click());
		saveDescriptionInProjectOptions();
		assertSavedUpload(NEW_PROJECT_NAME);
	}

	private void uploadAndSaveInProjectOptions(String uploadName, boolean finishUploadAfterDone,
			boolean switchProjectsBeforeRename) throws Exception {
		ProjectManager projectManager = ProjectManager.getInstance();
		Project originalProject = projectManager.getCurrentProject();
		addMedia(originalProject);

		Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
		SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
		int originalUploadCount = preferences.getInt(NUMBER_OF_UPLOADED_PROJECTS, 0);
		preferences.edit().putInt(NUMBER_OF_UPLOADED_PROJECTS, 0).apply();
		try {
			ProjectUploadTestActivity uploadActivity = launchSimulatedUpload(UPLOAD_ID, finishUploadAfterDone);

			if (!PROJECT_NAME.equals(uploadName)) {
				onView(withId(R.id.project_upload_name)).perform(replaceText(uploadName));
				closeSoftKeyboard();
			}
			selectUploadTag();
			File otherDirectory = new File(DEFAULT_ROOT_DIRECTORY, EXISTING_PROJECT_NAME);
			Project otherProject = switchProjectsBeforeRename
					? XstreamSerializer.getInstance().loadProject(otherDirectory, context) : null;
			String otherDescription = otherProject == null ? null : otherProject.getDescription();
			List<String> otherTags = otherProject == null ? null : otherProject.getTags();
			String otherServerId = otherProject == null ? null
					: ProjectIdUtils.INSTANCE.readServerProjectId(otherDirectory);
			if (otherProject != null) {
				instrumentation.runOnMainSync(() -> projectManager.setCurrentProject(otherProject));
			}
			onView(withText(R.string.next)).inRoot(isDialog()).perform(click());
			onView(withText(R.string.done)).inRoot(isDialog()).perform(click());

			onView(withId(R.id.project_options_name)).check(matches(withText(uploadName)));
			onView(withText("Game")).check(matches(isDisplayed()));
			if (finishUploadAfterDone) {
				assertFalse((Constants.SHARE_PROJECT_URL + UPLOAD_ID).equals(
						projectManager.getCurrentProject().getXmlHeader().getRemixParentsUrlString()));
				uploadActivity.completeSimulatedUpload();
			}
			saveDescriptionInProjectOptions();
			assertSavedUpload(uploadName);
			if (otherProject != null) {
				Project untouched = XstreamSerializer.getInstance().loadProject(otherDirectory, context);
				assertEquals(EXISTING_PROJECT_NAME, untouched.getName());
				assertEquals(otherDescription, untouched.getDescription());
				assertEquals(otherTags, untouched.getTags());
				assertEquals(otherServerId, ProjectIdUtils.INSTANCE.readServerProjectId(otherDirectory));
			}
		} finally {
			preferences.edit().putInt(NUMBER_OF_UPLOADED_PROJECTS, originalUploadCount).apply();
		}
	}

	private void selectUploadTag() {
		onView(withId(R.id.next)).perform(click());
		onView(withId(R.id.next)).perform(click());
		onView(withText("Game")).inRoot(isDialog()).perform(click());
	}

	private void saveDescriptionInProjectOptions() {
		onView(withId(R.id.project_options_description)).perform(replaceText(DESCRIPTION));
		closeSoftKeyboard();
		pressBack();
	}

	private Project assertSavedUpload(String uploadName) throws Exception {
		File uploadDirectory = new File(DEFAULT_ROOT_DIRECTORY, uploadName);
		assertEquals(PROJECT_NAME.equals(uploadName), new File(DEFAULT_ROOT_DIRECTORY, PROJECT_NAME).exists());
		Project saved = XstreamSerializer.getInstance().loadProject(uploadDirectory, context);
		assertEquals(uploadName, saved.getName());
		assertEquals(DESCRIPTION, saved.getDescription());
		assertEquals(Collections.singletonList("Game"), saved.getTags());
		assertEquals(Constants.SHARE_PROJECT_URL + UPLOAD_ID, saved.getXmlHeader().getRemixParentsUrlString());
		assertEquals(UPLOAD_ID, ProjectIdUtils.INSTANCE.readServerProjectId(uploadDirectory));
		Sprite sprite = saved.getDefaultScene().getSprite(TestUtils.DEFAULT_TEST_SPRITE_NAME);
		assertTrue(sprite.getLookList().get(0).getFile().isFile());
		assertTrue(sprite.getSoundList().get(0).getFile().isFile());
		return saved;
	}

	private ProjectUploadTestActivity launchSimulatedUpload(String uploadId, boolean deferCompletion) {
		Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
		Instrumentation.ActivityMonitor monitor =
				instrumentation.addMonitor(ProjectUploadTestActivity.class.getName(), null, false);
		try {
			ProjectActivity activity = baseActivityTestRule.getActivity();
			Intent intent = new Intent(activity, ProjectUploadTestActivity.class);
			intent.putExtra(ProjectUploadTestActivity.SIMULATED_UPLOAD_ID, uploadId);
			intent.putExtra(ProjectUploadTestActivity.DEFER_SIMULATED_UPLOAD, deferCompletion);
			instrumentation.runOnMainSync(() -> activity.startActivity(intent));
			ProjectUploadTestActivity uploadActivity =
					(ProjectUploadTestActivity) monitor.waitForActivityWithTimeout(5000);
			assertNotNull(uploadActivity);
			return uploadActivity;
		} finally {
			instrumentation.removeMonitor(monitor);
		}
	}

	private void addMedia(Project target) throws IOException {
		Sprite sprite = target.getDefaultScene().getSprite(TestUtils.DEFAULT_TEST_SPRITE_NAME);
		File scene = target.getDefaultScene().getDirectory();
		Context testContext = InstrumentationRegistry.getInstrumentation().getContext();

		File image = ResourceImporter.createImageFileFromResourcesInDirectory(testContext.getResources(),
				org.catrobat.catroid.test.R.drawable.catroid_banzai, new File(scene, Constants.IMAGE_DIRECTORY_NAME),
				"look.png", 1);
		LookData look = new LookData();
		look.setName("Look");
		look.setFile(image);
		sprite.getLookList().add(look);

		File audio = ResourceImporter.createSoundFileFromResourcesInDirectory(testContext.getResources(),
				org.catrobat.catroid.test.R.raw.longsound,
				new File(scene, Constants.SOUND_DIRECTORY_NAME), "sound.mp3");
		SoundInfo sound = new SoundInfo();
		sound.setName("Sound");
		sound.setFile(audio);
		sprite.getSoundList().add(sound);
		XstreamSerializer.getInstance().saveProject(target);
	}

	@Test
	public void changeProjectName() throws IOException {
		onView(allOf(withText(PROJECT_NAME), isDisplayed(), instanceOf(EditText.class)))
				.perform(replaceText(EXISTING_PROJECT_NAME));

		onView(withText(R.string.name_already_exists))
				.check(matches(isDisplayed()));

		onView(allOf(withText(EXISTING_PROJECT_NAME), isDisplayed(), instanceOf(EditText.class)))
				.perform(replaceText(NEW_PROJECT_NAME));

		closeSoftKeyboard();

		File projectFile = new File(DEFAULT_ROOT_DIRECTORY, PROJECT_NAME);
		assertTrue(projectFile.exists());

		pressBack();

		assertFalse(projectFile.exists());

		project = ProjectManager.getInstance().getCurrentProject();
		onView(withText(NEW_PROJECT_NAME))
				.check(matches(isDisplayed()));
		assertEquals(NEW_PROJECT_NAME, project.getName());

		onView(withText(R.string.default_project_background_name))
				.perform(click());

		onView(withId(tab_layout)).perform(selectTabAtPosition(1));

		onView(withId(R.id.button_add))
				.perform(click());

		Matcher<Intent> expectedPaintNewLookIntent = createLookFromPaintroid();

		onView(withId(R.id.dialog_new_look_paintroid))
				.perform(click());

		intended(expectedPaintNewLookIntent);

		onRecyclerView().atPosition(0).onChildView(R.id.title_view)
				.check(matches(withText(R.string.default_project_background_name)));
	}

	private Matcher<Intent> createLookFromPaintroid() throws IOException {
		String lookFileName = "catroid_sunglasses.png";

		Intents.init();

		Matcher<Intent> expectedGetContentIntent = AllOf.allOf(
				hasAction("android.intent.action.GET_CONTENT"),
				hasType("image/*"));

		String chooserTitle = UiTestUtils.getResourcesString(R.string.select_look_from_gallery);
		Matcher<Intent> expectedChooserIntent = AllOf.allOf(
				hasAction("android.intent.action.CHOOSER"),
				hasExtras(bundleHasMatchingString("android.intent.extra.TITLE", chooserTitle)),
				hasExtras(bundleHasExtraIntent(expectedGetContentIntent)));

		File imageFile = ResourceImporter.createImageFileFromResourcesInDirectory(
				InstrumentationRegistry.getInstrumentation().getContext().getResources(),
				org.catrobat.catroid.test.R.drawable.catroid_banzai,
				tmpFolder.getRoot(),
				lookFileName,
				1);

		Intent resultData = new Intent();
		resultData.setData(Uri.fromFile(imageFile));

		Instrumentation.ActivityResult result =
				new Instrumentation.ActivityResult(Activity.RESULT_OK, resultData);

		intending(expectedChooserIntent).respondWith(result);

		Matcher<Intent> expectedPaintNewLookIntent = AllOf.allOf(
				hasComponent(Constants.POCKET_PAINT_INTENT_ACTIVITY_NAME),
				hasAction("android.intent.action.MAIN"),
				hasCategories(hasItem(equalTo("android.intent.category.LAUNCHER"))));

		Instrumentation.ActivityResult resultPaintroid = new Instrumentation.ActivityResult(Activity.RESULT_OK, null);

		intending(expectedPaintNewLookIntent).respondWith(resultPaintroid);

		return expectedPaintNewLookIntent;
	}

	@Test
	public void changeProjectDescription() {
		onView(allOf(withId(R.id.project_options_description), isDisplayed(), instanceOf(EditText.class)))
				.perform(replaceText(DESCRIPTION));

		closeSoftKeyboard();

		pressBack();

		project = ProjectManager.getInstance().getCurrentProject();
		assertEquals(DESCRIPTION, project.getDescription());
	}

	@Test
	public void changeProjectNotesAndCredits() {
		onView(allOf(withId(R.id.project_options_notes_and_credits), isDisplayed(), instanceOf(EditText.class)))
				.perform(replaceText(NOTES_AND_CREDITS));

		closeSoftKeyboard();

		pressBack();

		project = ProjectManager.getInstance().getCurrentProject();
		assertEquals(NOTES_AND_CREDITS, project.getNotesAndCredits());
	}

	@Test
	public void checkTags() {
		onView(withText(R.string.project_options_tags))
				.check(doesNotExist());

		pressBack();

		List<String> tagsList =
				new ArrayList<>(Arrays.asList("Game", "Animation", "Tutorial"));

		project = ProjectManager.getInstance().getCurrentProject();
		project.setTags(tagsList);

		openContextualActionModeOverflowMenu();
		onView(withText(R.string.project_options))
				.perform(click());

		onView(withText("Game"))
				.check(matches(isDisplayed()));

		onView(withText("Animation"))
				.check(matches(isDisplayed()));

		onView(withText("Tutorial"))
				.check(matches(isDisplayed()));
	}

	@Test
	public void changeAspectRatio() {
		assertEquals(ScreenModes.STRETCH, project.getScreenMode());

		onView(withId(R.id.project_options_aspect_ratio))
				.perform(click());

		onView(withId(R.id.project_options_aspect_ratio))
				.check(matches(isChecked()));

		pressBack();

		assertEquals(ScreenModes.MAXIMIZE, project.getScreenMode());
	}

	@Test
	public void saveExternal() throws IOException {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {

			String pendingToastText =
					context.getString(R.string.notification_save_project_to_external_storage_pending);
			File externalProjectZip = new File(DOWNLOAD_DIRECTORY,
					project.getDirectory().getName() + CATROBAT_EXTENSION);
			if (externalProjectZip.exists()) {
				StorageOperations.deleteFile(externalProjectZip);
			}
			assertFalse(externalProjectZip.exists());

			onView(withId(R.id.project_options_save_external))
					.perform(ViewActions.scrollTo())
					.perform(click());

			onToast(withText(pendingToastText))
					.check(matches(isDisplayed()));
			onView(isRoot()).perform(CustomActions
					.wait(DURATION_WAIT_FOR_ZIP_FILE_IN_MILLISECONDS));

			assertTrue(externalProjectZip.exists());
		}
	}

	@Test
	public void moreDetails() {
		onView(withId(R.id.project_options_more_details))
				.perform(ViewActions.scrollTo())
				.perform(click());

		onView(withId(R.id.more_details_layout))
				.check(matches(isDisplayed()));
	}

	@Test
	public void deleteProject() {
		onView(withId(R.id.project_options_delete))
				.perform(ViewActions.scrollTo())
				.perform(click());

		onView(withText(UiTestUtils.getResources().getQuantityString(R.plurals.delete_projects, 1)))
				.inRoot(isDialog())
				.check(matches(isDisplayed()));

		onView(withText(R.string.dialog_confirm_delete)).inRoot(isDialog())
				.check(matches(isDisplayed()));

		onView(allOf(withId(android.R.id.button2), withText(R.string.no)))
				.check(matches(isDisplayed()));

		File projectFile = new File(DEFAULT_ROOT_DIRECTORY, PROJECT_NAME);
		assertTrue(projectFile.exists());

		onView(allOf(withId(android.R.id.button1), withText(R.string.yes)))
				.perform(click());

		assertFalse(projectFile.exists());
	}
}
