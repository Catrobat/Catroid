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

package org.catrobat.catroid.test.sensing;

import com.badlogic.gdx.math.Polygon;
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction;

import org.catrobat.catroid.ProjectManager;
import org.catrobat.catroid.common.ScreenModes;
import org.catrobat.catroid.common.ScreenValues;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Sprite;
import org.catrobat.catroid.formulaeditor.Formula;
import org.catrobat.catroid.formulaeditor.Sensors;
import org.catrobat.catroid.formulaeditor.common.FormulaElementOperations;
import org.catrobat.catroid.io.XstreamSerializer;
import org.catrobat.catroid.sensing.CollisionDetection;
import org.catrobat.catroid.test.physics.collision.CollisionTestUtils;
import org.catrobat.catroid.test.utils.TestUtils;
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController;
import org.catrobat.catroid.utils.Resolution;
import org.catrobat.catroid.utils.TouchUtil;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import static junit.framework.Assert.assertEquals;

import static org.junit.Assert.assertNotEquals;

@RunWith(AndroidJUnit4.class)
public class TouchesFingerTest {
	protected Project project;
	protected Sprite sprite1;
	private Resolution originalResolution;

	@Before
	public void setUp() throws Exception {
		originalResolution = ScreenValues.currentScreenResolution;
		TestUtils.deleteProjects();

		project = new Project(ApplicationProvider.getApplicationContext(), TestUtils.DEFAULT_TEST_PROJECT_NAME);
		sprite1 = new Sprite("TestSprite1");
		project.getDefaultScene().addSprite(sprite1);

		XstreamSerializer.getInstance().saveProject(project);
		ProjectManager.getInstance().setCurrentProject(project);

		CollisionTestUtils.initializeSprite(sprite1, org.catrobat.catroid.test.R.raw.collision_donut,
				"collision_donut.png", InstrumentationRegistry.getInstrumentation().getContext(), project);
	}

	@After
	public void tearDown() {
		TouchUtil.reset();
		ScreenValues.currentScreenResolution = originalResolution;
	}

	private void setScreen(int screenWidth, int screenHeight, ScreenModes mode) {
		project.getXmlHeader().virtualScreenWidth = 400;
		project.getXmlHeader().virtualScreenHeight = 400;
		project.setScreenMode(mode);
		ScreenValues.currentScreenResolution = new Resolution(screenWidth, screenHeight);
	}

	private Sprite createSquare() throws Exception {
		Sprite square = new Sprite("Square");
		initializeSquare(square);
		return square;
	}

	private void initializeSquare(Sprite square) throws Exception {
		project.getDefaultScene().addSprite(square);
		CollisionTestUtils.initializeSprite(square, org.catrobat.catroid.test.R.raw.rectangle_125x125,
				"rectangle_125x125.png", InstrumentationRegistry.getInstrumentation().getContext(), project);
	}

	private double touchesFinger(Sprite sprite, float x, float y) {
		TouchUtil.reset();
		TouchUtil.touchDown(x, y, 1);
		return (double) FormulaElementOperations.interpretObjectSensor(Sensors.COLLIDES_WITH_FINGER,
				sprite, project.getDefaultScene(), project);
	}

	@Test
	public void shrinkingCloneOnEnlargedStageLeavesOriginalTouchAreaIntact() throws Exception {
		setScreen(800, 800, ScreenModes.MAXIMIZE);
		// Install the test texture after cloning because this test runs without OpenGL.
		Sprite square = new Sprite("Square");
		square.resetSprite();
		Sprite clone = new SpriteController().copyForCloneBrick(square);
		initializeSquare(square);
		clone.look.setLookData(square.look.getLookData());
		assertEquals(1d, touchesFinger(clone, 70, 0), 0d);

		clone.getActionFactory().createSetSizeToAction(clone, new SequenceAction(), new Formula(50)).act(1f);

		// The clone now ends at 31.25 stage units. The finger reaches another 25 units.
		assertEquals(0d, touchesFinger(clone, 70, 0), 0d);
		assertEquals(1d, touchesFinger(clone, 50, 0), 0d);
		assertEquals(1d, touchesFinger(square, 70, 0), 0d);
	}

	@Test
	public void reducedStageKeepsFingerReachInScreenPixels() throws Exception {
		setScreen(200, 200, ScreenModes.MAXIMIZE);
		Sprite square = createSquare();
		assertEquals(1d, touchesFinger(square, 140, 0), 0d);
		assertEquals(0d, touchesFinger(square, 180, 0), 0d);
	}

	@Test
	public void maximizedStageExcludesSideBarsFromScale() throws Exception {
		setScreen(800, 400, ScreenModes.MAXIMIZE);
		Sprite square = createSquare();
		assertEquals(1d, touchesFinger(square, 100, 0), 0d);
		assertEquals(0d, touchesFinger(square, 120, 0), 0d);
	}

	@Test
	public void stretchedStageKeepsCircularFingerInScreenPixels() throws Exception {
		setScreen(800, 400, ScreenModes.STRETCH);
		Sprite square = createSquare();
		assertEquals(0d, touchesFinger(square, 100, 0), 0d);
		assertEquals(1d, touchesFinger(square, 0, 100), 0d);
		assertEquals(0d, touchesFinger(square, 82, 102), 0d);
	}

	@Test
	public void fingerCanReachMiddleOfEveryEdge() {
		Polygon square = new Polygon(new float[] {-100, -100, 100, -100, 100, 100, -100, 100});
		TouchUtil.reset();
		TouchUtil.touchDown(0, 0, 1);
		for (int angle = 0; angle < 360; angle += 90) {
			square.setRotation(angle);
			square.setPosition(-140, 0);
			assertEquals("Rotation " + angle, 1d, CollisionDetection.collidesWithFinger(
					new Polygon[] {square}, TouchUtil.getCurrentTouchingPoints()), 0d);
		}
	}

	@Test
	public void testBasicOneTouchingPoint() {
		TouchUtil.reset();
		TouchUtil.touchDown(150, 150, 1);
		assertEquals(1d, CollisionDetection.collidesWithFinger(
				sprite1.look.getCurrentCollisionPolygon(), TouchUtil.getCurrentTouchingPoints()));
		TouchUtil.touchUp(1);
		TouchUtil.touchDown(0, 0, 1);
		assertNotEquals(1d, CollisionDetection.collidesWithFinger(
				sprite1.look.getCurrentCollisionPolygon(), TouchUtil.getCurrentTouchingPoints()));
	}

	@Test
	public void testBasicMultipleTouchingPoints() {
		TouchUtil.reset();
		TouchUtil.touchDown(150, 150, 1);
		TouchUtil.touchDown(0, 0, 2);
		TouchUtil.touchDown(151, 151, 3);
		assertEquals(1d, CollisionDetection.collidesWithFinger(
				sprite1.look.getCurrentCollisionPolygon(), TouchUtil.getCurrentTouchingPoints()));
	}

	@Test
	public void testAdvancedOneTouchingPoint() {
		TouchUtil.reset();
		TouchUtil.touchDown(0, 0, 1);

		assertNotEquals(1d, CollisionDetection.collidesWithFinger(
				sprite1.look.getCurrentCollisionPolygon(), TouchUtil.getCurrentTouchingPoints()));

		float x = sprite1.look.getXInUserInterfaceDimensionUnit();
		float y = sprite1.look.getYInUserInterfaceDimensionUnit();

		sprite1.look.setXInUserInterfaceDimensionUnit(x - 150);
		sprite1.look.setYInUserInterfaceDimensionUnit(y - 150);

		assertEquals(1d, CollisionDetection.collidesWithFinger(
				sprite1.look.getCurrentCollisionPolygon(), TouchUtil.getCurrentTouchingPoints()));
	}
}
