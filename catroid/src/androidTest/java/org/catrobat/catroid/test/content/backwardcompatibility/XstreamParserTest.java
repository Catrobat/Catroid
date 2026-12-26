/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025 The Catrobat Team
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

package org.catrobat.catroid.test.content.backwardcompatibility;

import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction;

import org.catrobat.catroid.R;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Scene;
import org.catrobat.catroid.content.Scope;
import org.catrobat.catroid.content.bricks.Brick;
import org.catrobat.catroid.content.bricks.Brick.BrickField;
import org.catrobat.catroid.content.bricks.ChangeTransparencyByNBrick;
import org.catrobat.catroid.content.bricks.FormulaBrick;
import org.catrobat.catroid.content.bricks.SetParticleColorBrick;
import org.catrobat.catroid.content.bricks.SetTransparencyBrick;
import org.catrobat.catroid.exceptions.LoadingProjectException;
import org.catrobat.catroid.formulaeditor.UserDataWrapper;
import org.catrobat.catroid.io.StorageOperations;
import org.catrobat.catroid.io.XstreamSerializer;
import org.catrobat.catroid.io.ZipArchiver;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertNull;

import static org.catrobat.catroid.common.Constants.CURRENT_CATROBAT_LANGUAGE_VERSION;
import static org.catrobat.catroid.common.FlavoredConstants.DEFAULT_ROOT_DIRECTORY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

public class XstreamParserTest {

	private File projectDir;

	@After
	public void tearDown() throws IOException {
		if (projectDir != null && projectDir.isDirectory()) {
			StorageOperations.deleteDir(projectDir);
		}
	}

	private void copyProjectFromAssets(String assetName, String projectName) throws IOException {
		InputStream inputStream = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(assetName);
		new ZipArchiver().unzip(inputStream, new File(DEFAULT_ROOT_DIRECTORY, projectName));
	}

	private Project testLoadProjectWithoutScenes(String projectName, String assetName) throws IOException, LoadingProjectException {
		copyProjectFromAssets(assetName, projectName);
		projectDir = new File(DEFAULT_ROOT_DIRECTORY, projectName);

		Project project = XstreamSerializer.getInstance()
				.loadProject(projectDir, ApplicationProvider.getApplicationContext());

		assertNotNull(project);

		assertEquals(projectName, project.getName());

		assertEquals(1, project.getSceneList().size());

		assertEquals(ApplicationProvider.getApplicationContext().getString(R.string.default_scene_name),
				project.getSceneList().get(0).getName());
		return project;
	}

	@Test
	public void testLoadProjectWithLanguageVersion08() throws IOException, LoadingProjectException {
		String projectName = "Falling balls";
		String assetName = "Falling_balls.catrobat";

		testLoadProjectWithoutScenes(projectName, assetName);
	}

	@Test
	public void testLoadProjectLanguageVersion091() throws IOException, LoadingProjectException {
		String projectName = "Air fight 0.5";
		String assetName = "Air_fight_0.5.catrobat";

		testLoadProjectWithoutScenes(projectName, assetName);
	}

	@Test
	public void testLoadProjectLanguageVersion092() throws IOException, LoadingProjectException {
		String projectName = "NoteAndSpeakBrick";
		String assetName = "Note_And_Speak_Brick.catrobat";

		testLoadProjectWithoutScenes(projectName, assetName);
	}

	@Test
	public void testLoadProjectLanguageVersion095() throws IOException, LoadingProjectException {
		String projectName = "GhostEffectBricks";
		String assetName = "Ghost_Effect_Bricks.catrobat";

		Project project = testLoadProjectWithoutScenes(projectName, assetName);
		assertGhostEffects(firstScript(project));
	}

	@Test
	public void testGhostEffectsResavedAsParticleColorBy142() throws IOException, LoadingProjectException {
		Project project = testLoadProjectWithoutScenes("GhostEffectBricks", "Ghost_Effect_Bricks.catrobat");
		List<Brick> bricks = firstScript(project);
		for (int i = 0; i < 2; i++) {
			SetParticleColorBrick legacy = new SetParticleColorBrick();
			legacy.getFormulaMap().clear();
			legacy.getFormulaMap().putAll(((FormulaBrick) bricks.get(i)).getFormulaMap());
			legacy.setCommentedOut(true);
			bricks.set(i, legacy);
		}
		bricks.add(new SetParticleColorBrick("#123456"));
		project.setCatrobatLanguageVersion(CURRENT_CATROBAT_LANGUAGE_VERSION);
		XstreamSerializer serializer = XstreamSerializer.getInstance();
		assertEquals(XstreamSerializer.SaveResult.SAVED, serializer.saveProjectWithResult(project));

		List<Brick> loaded = firstScript(serializer.loadProject(projectDir, ApplicationProvider.getApplicationContext()));
		assertGhostEffects(loaded);
		assertEquals(bricks.get(0).getBrickID(), loaded.get(0).getBrickID());
		assertEquals(bricks.get(1).isCommentedOut(), loaded.get(1).isCommentedOut());
		assertEquals(SetParticleColorBrick.class, loaded.get(2).getClass());
	}

	private List<Brick> firstScript(Project project) {
		return project.getSceneList().get(0).getSpriteList().get(0).getScriptList().get(0).getBrickList();
	}

	private void assertGhostEffects(List<Brick> bricks) {
		assertEquals(SetTransparencyBrick.class, bricks.get(0).getClass());
		assertEquals(ChangeTransparencyByNBrick.class, bricks.get(1).getClass());
		String value = ((FormulaBrick) bricks.get(0))
				.getFormulaWithBrickField(BrickField.TRANSPARENCY).getRoot().getValue();
		String change = ((FormulaBrick) bricks.get(1))
				.getFormulaWithBrickField(BrickField.TRANSPARENCY_CHANGE).getRoot().getValue();
		assertEquals(50.0, Double.parseDouble(value), 0.0);
		assertEquals(25.0, Double.parseDouble(change), 0.0);
	}

	@Test
	public void testLoadProjectLanguageVersion0999() throws IOException, LoadingProjectException {
		String projectName = "TestUserDataConversion0999To09991";
		String assetName = "TestUserDataConversion0999To09991.catrobat";

		copyProjectFromAssets(assetName, projectName);
		projectDir = new File(DEFAULT_ROOT_DIRECTORY, projectName);

		Project project = XstreamSerializer.getInstance()
				.loadProject(projectDir, ApplicationProvider.getApplicationContext());

		assertNotNull(project);

		assertEquals(projectName, project.getName());

		assertConvertedUserData(project);

		project.setCatrobatLanguageVersion(CURRENT_CATROBAT_LANGUAGE_VERSION);
		XstreamSerializer serializer = XstreamSerializer.getInstance();
		assertEquals(XstreamSerializer.SaveResult.SAVED, serializer.saveProjectWithResult(project));
		Project reopened = serializer.loadProject(projectDir, ApplicationProvider.getApplicationContext());
		assertConvertedUserData(reopened);
	}

	private void assertConvertedUserData(Project project) {
		assertEquals(2, project.getSceneList().size());

		Scene scene1 = project.getSceneList().get(0);
		Scene scene2 = project.getSceneList().get(1);

		assertEquals("Scene 1",
				scene1.getName());

		assertEquals("Scene 2",
				scene2.getName());

		Scope scopeLocal = new Scope(project, scene1.getSprite("SpriteWithLocalVarAndList"),
				new SequenceAction());
		Scope scopeGlobal = new Scope(project, scene1.getSprite("SpriteWithGlobalVarAndList"),
				new SequenceAction());

		assertNotNull(UserDataWrapper.getUserVariable("localVar", scopeLocal));

		assertNotNull(UserDataWrapper.getUserList("localList", scopeLocal));

		assertNull(UserDataWrapper.getUserVariable("localVar", scopeGlobal));

		assertNull(UserDataWrapper.getUserList("localList", scopeGlobal));

		assertNotNull(UserDataWrapper.getUserVariable("globalVar", scopeLocal));

		assertNotNull(UserDataWrapper.getUserList("globalList", scopeLocal));

		assertNull(UserDataWrapper.getUserVariable("localVar", scopeGlobal));

		assertNull(UserDataWrapper.getUserList("localList", scopeGlobal));

		assertNotSame(UserDataWrapper.getUserVariable("localVar", scopeLocal),
				UserDataWrapper.getUserVariable("globalList", scopeLocal));

		assertNotSame(UserDataWrapper.getUserList("localList", scopeLocal),
				UserDataWrapper.getUserList("globalList", scopeLocal));
	}
}
