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

package org.catrobat.catroid.uiespresso.ui.activity;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;

import org.catrobat.catroid.R;
import org.catrobat.catroid.stage.StageActivity;
import org.catrobat.catroid.ui.SpriteActivity;
import org.catrobat.catroid.uiespresso.util.UiTestUtils;
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.test.espresso.intent.Intents;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;

import static androidx.test.espresso.intent.Intents.intended;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent;

@RunWith(AndroidJUnit4.class)
public class SpriteActivityPlayButtonTest {

	@Rule
	public FragmentActivityTestRule<SpriteActivity> activityRule = new FragmentActivityTestRule<>(
			SpriteActivity.class, SpriteActivity.EXTRA_FRAGMENT_POSITION, SpriteActivity.FRAGMENT_SCRIPTS);

	@Before
	public void setUp() {
		UiTestUtils.createProjectAndGetStartScript("SpriteActivityPlayButtonTest");
		activityRule.launchActivity();
		Intents.init();
		intending(hasComponent(StageActivity.class.getName()))
				.respondWith(new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, new Intent()));
	}

	@After
	public void tearDown() {
		Intents.release();
	}

	@Test
	public void playLaunchesStageFromScripts() throws Throwable {
		checkPlayWithBackStackDepth(0);
	}

	@Test
	public void playClearsSingleEntryAndLaunchesStage() throws Throwable {
		checkPlayWithBackStackDepth(1);
	}

	@Test
	public void playClearsNestedEntriesAndLaunchesStage() throws Throwable {
		checkPlayWithBackStackDepth(2);
	}

	@Test
	public void playClearsPendingReplacementAndLaunchesStage() throws Throwable {
		activityRule.runOnUiThread(() -> {
			FragmentManager fragmentManager = activityRule.getActivity().getSupportFragmentManager();
			addEntry(fragmentManager);
			fragmentManager.executePendingTransactions();
			fragmentManager.popBackStack();
			addEntry(fragmentManager);

			clickPlayAndCheckStack(fragmentManager);
		});
		intended(hasComponent(StageActivity.class.getName()));
	}

	private void checkPlayWithBackStackDepth(int depth) throws Throwable {
		activityRule.runOnUiThread(() -> {
			FragmentManager fragmentManager = activityRule.getActivity().getSupportFragmentManager();
			for (int i = 0; i < depth; i++) {
				addEntry(fragmentManager);
			}
			fragmentManager.executePendingTransactions();
			assertEquals(depth, fragmentManager.getBackStackEntryCount());

			clickPlayAndCheckStack(fragmentManager);
		});
		intended(hasComponent(StageActivity.class.getName()));
	}

	private void addEntry(FragmentManager fragmentManager) {
		fragmentManager.beginTransaction().add(new Fragment(), null).addToBackStack(null).commit();
	}

	private void clickPlayAndCheckStack(FragmentManager fragmentManager) {
		activityRule.getActivity().findViewById(R.id.button_play).performClick();

		// Check before the main looper can process any deferred pops.
		assertEquals(0, fragmentManager.getBackStackEntryCount());
	}
}
