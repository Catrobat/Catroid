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
package org.catrobat.catroid.ui.recyclerview.fragment;

import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Log;
import android.view.ActionMode;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ListAdapter;

import org.catrobat.catroid.BuildConfig;
import org.catrobat.catroid.ProjectManager;
import org.catrobat.catroid.R;
import org.catrobat.catroid.common.ScreenValues;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Scene;
import org.catrobat.catroid.content.Script;
import org.catrobat.catroid.content.Sprite;
import org.catrobat.catroid.content.StartScript;
import org.catrobat.catroid.content.bricks.Brick;
import org.catrobat.catroid.content.bricks.EmptyEventBrick;
import org.catrobat.catroid.content.bricks.FormulaBrick;
import org.catrobat.catroid.content.bricks.ScriptBrick;
import org.catrobat.catroid.content.bricks.UserDefinedBrick;
import org.catrobat.catroid.content.bricks.UserDefinedReceiverBrick;
import org.catrobat.catroid.content.bricks.VisualPlacementBrick;
import org.catrobat.catroid.formulaeditor.InternToExternGenerator;
import org.catrobat.catroid.formulaeditor.Sensors;
import org.catrobat.catroid.io.XstreamSerializer;
import org.catrobat.catroid.io.asynctask.ProjectLoader;
import org.catrobat.catroid.io.asynctask.ProjectSaver;
import org.catrobat.catroid.ui.BottomBar;
import org.catrobat.catroid.ui.ScriptFinder;
import org.catrobat.catroid.ui.SpriteActivity;
import org.catrobat.catroid.ui.UiUtils;
import org.catrobat.catroid.ui.controller.BackpackListManager;
import org.catrobat.catroid.ui.controller.RecentBrickListManager;
import org.catrobat.catroid.ui.dragndrop.BrickListView;
import org.catrobat.catroid.ui.fragment.AddBrickFragment;
import org.catrobat.catroid.ui.fragment.BrickCategoryFragment;
import org.catrobat.catroid.ui.fragment.BrickCategoryFragment.OnCategorySelectedListener;
import org.catrobat.catroid.ui.fragment.BrickSearchFragment;
import org.catrobat.catroid.ui.fragment.CategoryBricksFactory;
import org.catrobat.catroid.ui.fragment.UserDefinedBrickListFragment;
import org.catrobat.catroid.ui.recyclerview.adapter.BrickAdapter;
import org.catrobat.catroid.ui.recyclerview.backpack.BackpackActivity;
import org.catrobat.catroid.ui.recyclerview.controller.BrickController;
import org.catrobat.catroid.ui.recyclerview.controller.ScriptController;
import org.catrobat.catroid.ui.recyclerview.dialog.TextInputDialog;
import org.catrobat.catroid.ui.recyclerview.dialog.textwatcher.DuplicateInputTextWatcher;
import org.catrobat.catroid.ui.recyclerview.util.UniqueNameProvider;
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment;
import org.catrobat.catroid.utils.SnackbarUtil;
import org.catrobat.catroid.utils.ToastUtil;

import java.io.File;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import androidx.annotation.IntDef;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.fragment.app.ListFragment;

public class ScriptFragment extends ListFragment implements ActionMode.Callback, BrickAdapter.OnBrickClickListener, BrickAdapter.SelectionListener, OnCategorySelectedListener, AddBrickFragment.OnAddBrickListener, BrickListView.OnMoveCommittedListener {

	public static final String TAG = ScriptFragment.class.getSimpleName();
	private static final String BRICK_TAG = "brickToFocus";
	private static final String SCRIPT_TAG = "scriptToFocus";

	@Retention(RetentionPolicy.SOURCE)
	@IntDef({NONE, BACKPACK, COPY, DELETE, COMMENT})
	@interface ActionModeType {
	}

	private static final int NONE = 0;
	private static final int BACKPACK = 1;
	private static final int COPY = 2;
	private static final int DELETE = 3;
	private static final int COMMENT = 4;

	@ActionModeType
	private int actionModeType = NONE;

	private ActionMode actionMode;
	private BrickAdapter adapter;
	private BrickListView listView;
	private ScriptFinder scriptFinder;
	private String currentSceneName;
	private String currentSpriteName;
	private int undoBrickPosition;

	private ScriptController scriptController = new ScriptController();
	private BrickController brickController = new BrickController();

	private Parcelable savedListViewState;
	private Brick brickToFocus;
	private Script scriptToFocus;

	private SpriteActivity activity;
	private boolean pendingMoveUndoSnapshot = false;
	private ProjectUndoManager.UndoEntry capturedMoveEntry;
	private UserDefinedBrick pendingDefinition;
	private int undoSession;

	public static ScriptFragment newInstance(Brick brickToFocus) {
		ScriptFragment scriptFragment = new ScriptFragment();
		Bundle bundle = new Bundle();
		bundle.putSerializable(BRICK_TAG, brickToFocus);
		scriptFragment.setArguments(bundle);
		return scriptFragment;
	}

	public static ScriptFragment newInstance(Script scriptToFocus) {
		ScriptFragment scriptFragment = new ScriptFragment();
		Bundle bundle = new Bundle();
		bundle.putSerializable(SCRIPT_TAG, scriptToFocus);
		scriptFragment.setArguments(bundle);
		return scriptFragment;
	}

	public ScriptFragment() {
		// required empty constructor
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Bundle bundle = getArguments();
		if (bundle != null) {
			this.brickToFocus = (Brick) bundle.get(BRICK_TAG);
			this.scriptToFocus = (Script) bundle.get(SCRIPT_TAG);
		}
		undoSession = savedInstanceState == null
				? RestoreLoadListener.startSession(ProjectManager.getInstance().getCurrentProject())
				: ProjectUndoManager.currentSession();
		RestoreLoadListener.showResultIn(this, savedInstanceState == null);
	}

	@Override
	public boolean onCreateActionMode(ActionMode mode, Menu menu) {
		MenuInflater inflater = mode.getMenuInflater();
		inflater.inflate(R.menu.context_menu, menu);

		switch (actionModeType) {
			case BACKPACK:
				adapter.setCheckBoxMode(BrickAdapter.SCRIPTS_ONLY);
				mode.setTitle(getString(R.string.am_backpack));
				break;
			case COPY:
				adapter.setCheckBoxMode(BrickAdapter.CONNECTED_ONLY);
				mode.setTitle(getString(R.string.am_copy));
				break;
			case DELETE:
				adapter.setCheckBoxMode(BrickAdapter.ALL);
				mode.setTitle(getString(R.string.am_delete));
				break;
			case COMMENT:
				adapter.selectAllCommentedOutBricks();
				adapter.setCheckBoxMode(BrickAdapter.ALL);
				mode.setTitle(getString(R.string.comment_in_out));
				break;
			case NONE:
				adapter.setCheckBoxMode(NONE);
				actionMode.finish();
				return false;
		}
		return true;
	}

	@Override
	public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
		return false;
	}

	@Override
	public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
		switch (item.getItemId()) {
			case R.id.confirm:
				handleContextualAction();
				break;
			default:
				return false;
		}
		return true;
	}

	@Override
	public void onDestroyActionMode(ActionMode mode) {
		resetActionModeParameters();
		adapter.clearSelection();
		BottomBar.showBottomBar(getActivity());
	}

	private void handleContextualAction() {
		if (rejectEditWhileRestoring()) {
			actionMode.finish();
			return;
		}
		if (adapter.isEmpty()) {
			actionMode.finish();
		}

		switch (actionModeType) {
			case BACKPACK:
				showNewScriptGroupAlert(adapter.getSelectedItems());
				break;
			case COPY:
				copy(adapter.getSelectedItems());
				break;
			case DELETE:
				showDeleteAlert(adapter.getSelectedItems());
				break;
			case COMMENT:
				toggleComments(adapter.getSelectedItems());
				break;
			case NONE:
				throw new IllegalStateException("ActionModeType not set correctly");
		}
	}

	private void resetActionModeParameters() {
		actionModeType = NONE;
		actionMode = null;
		adapter.setCheckBoxMode(BrickAdapter.NONE);
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
		View view = View.inflate(getActivity(), R.layout.fragment_script, null);
		listView = view.findViewById(android.R.id.list);
		int bottomListPadding;
		if (BuildConfig.FEATURE_AI_ASSIST_ENABLED) {
			bottomListPadding = (int) (ScreenValues.currentScreenResolution.getHeight() / 2.5);
		} else {
			bottomListPadding = ScreenValues.currentScreenResolution.getHeight() / 3;
		}
		listView.setPadding(0, 0, 0, bottomListPadding);
		listView.setClipToPadding(false);

		activity = (SpriteActivity) getActivity();
		SettingsFragment.setToChosenLanguage(activity);

		scriptFinder = view.findViewById(R.id.findview);
		scriptFinder.setOnResultFoundListener((sceneIndex, spriteIndex, brickIndex, totalResults, textView) -> {
			Project currentProject = ProjectManager.getInstance().getCurrentProject();
			Scene currentScene = currentProject.getSceneList().get(sceneIndex);
			Sprite currentSprite = currentScene.getSpriteList().get(spriteIndex);

			textView.setText(createActionBarTitle(currentProject, currentScene, currentSprite));

			ProjectManager.getInstance().setCurrentSceneAndSprite(currentScene.getName(), currentSprite.getName());

			adapter.updateItems(currentSprite);
			adapter.notifyDataSetChanged();
			listView.smoothScrollToPosition(brickIndex);
			highlightBrickAtIndex(brickIndex);
			hideKeyboard();
		});

		scriptFinder.setOnCloseListener(() -> {
			listView.cancelHighlighting();
			finishActionMode();
			if (activity != null && !activity.isFinishing()) {
				activity.setCurrentSceneAndSprite(ProjectManager.getInstance().getCurrentlyEditedScene(), ProjectManager.getInstance().getCurrentSprite());
				activity.getSupportActionBar().setTitle(activity.createActionBarTitle());
				activity.addTabs();
			}
			activity.findViewById(R.id.toolbar).setVisibility(View.VISIBLE);
		});

		scriptFinder.setOnOpenListener(() -> {
			activity.removeTabs();
			activity.findViewById(R.id.toolbar).setVisibility(View.GONE);
		});

		setHasOptionsMenu(true);
		return view;
	}

	public String createActionBarTitle(Project currentProject, Scene currentScene, Sprite currentSprite) {
		if (currentProject.getSceneList().size() == 1) {
			return currentSprite.getName();
		} else {
			return currentScene.getName() + ": " + currentSprite.getName();
		}
	}

	private void highlightBrickAtIndex(int index) {
		listView.getBrickPositionsToHighlight().clear();
		listView.getBrickPositionsToHighlight().add(index);
	}

	private void hideKeyboard() {
		InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
		imm.hideSoftInputFromWindow(getView().getWindowToken(), 0);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (scriptFinder.isOpen() && activity != null) {
			activity.findViewById(R.id.toolbar).setVisibility(View.VISIBLE);
		}
	}

	@Override
	public void onActivityCreated(Bundle savedInstanceState) {
		super.onActivityCreated(savedInstanceState);

		Project currentProject = ProjectManager.getInstance().getCurrentProject();
		Scene currentScene = ProjectManager.getInstance().getCurrentlyEditedScene();
		Sprite currentSprite = getEditedSprite();
		currentProject.getBroadcastMessageContainer().update();

		currentSceneName = currentScene.getName();
		currentSpriteName = currentSprite.getName();

		adapter = new BrickAdapter(currentSprite);
		adapter.setSelectionListener(this);
		adapter.setOnItemClickListener(this);

		listView.setAdapter(adapter);
		listView.setOnItemClickListener(adapter);
		listView.setOnItemLongClickListener(adapter);
		listView.setOnMoveCommittedListener(this);

		if (currentSprite.equals(currentScene.getBackgroundSprite())) {
			InternToExternGenerator.setInternExternLanguageConverterMap(Sensors.OBJECT_NUMBER_OF_LOOKS, R.string.formula_editor_object_number_of_backgrounds);
		} else {
			InternToExternGenerator.setInternExternLanguageConverterMap(Sensors.OBJECT_NUMBER_OF_LOOKS, R.string.formula_editor_object_number_of_looks);
		}
	}

	@Override
	public void onResume() {
		super.onResume();

		Project project = ProjectManager.getInstance().getCurrentProject();
		Scene scene = ProjectManager.getInstance().getCurrentlyEditedScene();
		Sprite sprite = getEditedSprite();

		ActionBar actionBar = ((AppCompatActivity) getActivity()).getSupportActionBar();

		if (project.getSceneList().size() > 1) {
			actionBar.setTitle(scene.getName() + ": " + sprite.getName());
		} else {
			actionBar.setTitle(sprite.getName());
		}

		if (BackpackListManager.getInstance().isBackpackEmpty()) {
			BackpackListManager.getInstance().loadBackpack();
		}

		BottomBar.showBottomBar(getActivity());
		BottomBar.showPlayButton(getActivity());
		BottomBar.showAddButton(getActivity());

		SpriteActivity spriteActivity = (SpriteActivity) getActivity();
		ProjectUndoManager undoManager = spriteActivity != null ? spriteActivity.getUndoManager() : null;
		if (undoManager != null && undoManager.isRestoring() && !RestoreLoadListener.isLoading()) {
			RestoreLoadListener.recoverWithProjectInMemory(undoManager);
		}
		finishFormulaEdit();
		// Scripts unpacked from the backpack meanwhile are a new undo step.
		getActivity().invalidateOptionsMenu();

		if (BuildConfig.FEATURE_AI_ASSIST_ENABLED) {
			BottomBar.showAiAssistButton(getActivity());
		}

		adapter.updateItems(getEditedSprite());

		if (savedListViewState != null) {
			listView.onRestoreInstanceState(savedListViewState);
		}

		scrollToFocusItem();
		SnackbarUtil.showHintSnackbar(getActivity(), R.string.hint_scripts);
	}

	@Override
	public void onPause() {
		super.onPause();
		if (!isRemoving()) {
			// Not left for the formula editor, so values the stage changes next are not part of the edit.
			finishFormulaEdit();
		}
		Project currentProject = ProjectManager.getInstance().getCurrentProject();
		new ProjectSaver(currentProject, getContext()).saveProjectAsync();

		savedListViewState = listView.onSaveInstanceState();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (getActivity() == null || !getActivity().isChangingConfigurations()) {
			// History belongs to this script editing session, so edits made elsewhere (looks,
			// sounds, other sprites) can never be undone or overwritten from here.
			RestoreLoadListener.endSession(ProjectManager.getInstance().getCurrentProject(), undoSession);
		}
	}

	@Override
	public void onPrepareOptionsMenu(Menu menu) {
		menu.findItem(R.id.show_details).setVisible(false);
		menu.findItem(R.id.rename).setVisible(false);
		menu.findItem(R.id.find).setVisible(true);
		super.onPrepareOptionsMenu(menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		if (listView.isCurrentlyMoving()) {
			listView.highlightMovingItem();
			return true;
		}
		if (listView.isCurrentlyHighlighted()) {
			listView.cancelHighlighting();
		}
		if (item.getItemId() != R.id.find && rejectEditWhileRestoring()) {
			return true;
		}
		switch (item.getItemId()) {
			case R.id.backpack:
				prepareBackpackActionMode();
				break;
			case R.id.copy:
				prepareActionMode(COPY);
				break;
			case R.id.delete:
				prepareActionMode(DELETE);
				break;
			case R.id.comment_in_out:
				startActionMode(COMMENT);
				break;
			case R.id.find:
				scriptFinder.open();
				break;
			default:
				return super.onOptionsItemSelected(item);
		}
		return true;
	}

	public void notifyDataSetChanged() {
		adapter.notifyDataSetChanged();
	}

	public boolean isCurrentlyMoving() {
		if (listView != null) {
			return listView.isCurrentlyMoving();
		}
		return false;
	}

	public void highlightMovingItem() {
		listView.highlightMovingItem();
	}

	public void cancelMove() {
		pendingMoveUndoSnapshot = false;
		pendingDefinition = null;
		discardCapturedMove();
		listView.cancelMove();
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		adapter.updateItems(sprite);
	}

	@Override
	public void onMoveCommitted() {
		if (pendingMoveUndoSnapshot) {
			pendingMoveUndoSnapshot = false;
			discardCapturedMove();
			capturedMoveEntry = captureUndoState();
		}
		registerDefinition(pendingDefinition);
		pendingDefinition = null;
	}

	@Override
	public void onMoveCancelled() {
		cancelMove();
	}

	private static void registerDefinition(@Nullable UserDefinedBrick definition) {
		if (definition != null) {
			ProjectManager.getInstance().getCurrentSprite().addUserDefinedBrick(definition);
		}
	}

	@Override
	public void onMoveFinished() {
		ProjectUndoManager.UndoEntry entry = capturedMoveEntry;
		capturedMoveEntry = null;
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (entry == null || undoManager == null) {
			return;
		}
		publishCaptured(undoManager, entry);
		if (getActivity() instanceof SpriteActivity spriteActivity) {
			spriteActivity.invalidateOptionsMenu();
		}
	}

	private static void publishCaptured(ProjectUndoManager undoManager, ProjectUndoManager.UndoEntry entry) {
		if (saveProjectForUndo()) {
			// Dropping a brick where it was leaves the script unchanged and must not clear Redo.
			undoManager.pushCapturedIfChanged(entry);
		} else {
			// The edit is applied in memory, so the old Redo branch no longer fits it.
			undoManager.pushCaptured(entry);
		}
	}

	/**
	 * Runs an edit made outside the script editor, such as unpacking a script, as one undo step.
	 * If the state before it cannot be recorded the history is dropped, because an older step
	 * would undo this edit too.
	 */
	public static <T> T runAsUndoStep(Supplier<T> edit) {
		if (!isEditedSpriteLoaded() || isRestoreLoading()) {
			return edit.get();
		}
		ProjectManager projectManager = ProjectManager.getInstance();
		Project project = projectManager.getCurrentProject();
		Sprite sprite = projectManager.getCurrentSprite();
		RestoreLoadListener.recoverUnfinishedRestore(project);
		ProjectUndoManager undoManager = ProjectUndoManager.forProject(project.getDirectory());
		ProjectUndoManager.UndoEntry entry = saveProjectForUndo()
				? undoManager.captureState(projectManager.getCurrentlyEditedScene().getName(), sprite.getName(),
						createVariableSnapshot(project, sprite))
				: null;
		T result = edit.get();
		if (entry == null) {
			undoManager.clearHistory();
		} else {
			publishCaptured(undoManager, entry);
		}
		return result;
	}

	private void discardCapturedMove() {
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (capturedMoveEntry != null && undoManager != null) {
			undoManager.discardCaptured(capturedMoveEntry);
		}
		capturedMoveEntry = null;
	}

	public boolean isCurrentlyHighlighted() {
		return listView.isCurrentlyHighlighted();
	}

	public void cancelHighlighting() {
		listView.cancelHighlighting();
	}

	private void showCategoryFragment() {
		BrickCategoryFragment brickCategoryFragment = new BrickCategoryFragment();
		brickCategoryFragment.setOnCategorySelectedListener(this);

		getFragmentManager().beginTransaction().add(R.id.fragment_container, brickCategoryFragment, BrickCategoryFragment.BRICK_CATEGORY_FRAGMENT_TAG).addToBackStack(BrickCategoryFragment.BRICK_CATEGORY_FRAGMENT_TAG).commit();
	}

	@Override
	public void onCategorySelected(String category) {
		ListFragment fragment = null;
		String tag = "";
		Fragment currentFragment = getParentFragmentManager().findFragmentById(R.id.fragment_container);
		if (category.equals(getContext().getString(R.string.category_user_bricks))) {
			fragment = UserDefinedBrickListFragment.newInstance(this);
			tag = UserDefinedBrickListFragment.USER_DEFINED_BRICK_LIST_FRAGMENT_TAG;
		} else if (currentFragment instanceof AddBrickFragment || category.equals(getContext().getString(R.string.category_search_bricks))) {
			fragment = BrickSearchFragment.newInstance(this, category);
			tag = BrickSearchFragment.BRICK_SEARCH_FRAGMENT_TAG;
		} else {
			fragment = AddBrickFragment.newInstance(category, this);
			tag = AddBrickFragment.ADD_BRICK_FRAGMENT_TAG;
		}

		getFragmentManager().beginTransaction().add(R.id.fragment_container, fragment, tag).addToBackStack(null).commit();
	}

	protected void prepareActionMode(int type) {
		if (rejectEditWhileRestoring()) {
			return;
		}
		if (adapter.getCount() == 1) {
			switch (type) {
				case COPY:
					copy(adapter.getItems());
					break;
				case DELETE:
					delete(adapter.getItems());
					break;
				default:
					startActionMode(type);
					break;
			}
		} else {
			startActionMode(type);
		}
	}

	private void prepareBackpackActionMode() {

		if (BackpackListManager.getInstance().getBackpackedScriptGroups().isEmpty()) {
			startActionMode(BACKPACK);
		} else if (adapter.isEmpty()) {
			switchToBackpack();
		} else {
			showBackpackModeChooser();
		}
	}

	private void startActionMode(@ActionModeType int type) {
		if (adapter.isEmpty()) {
			ToastUtil.showError(getActivity(), R.string.am_empty_list);
		} else {
			actionModeType = type;
			actionMode = getActivity().startActionMode(this);
			BottomBar.hideBottomBar(getActivity());
		}
	}

	@Override
	public void onSelectionChanged(int selectedItemCnt) {
		switch (actionModeType) {
			case BACKPACK:
				actionMode.setTitle(getString(R.string.am_backpack) + " " + selectedItemCnt);
				break;
			case COPY:
				actionMode.setTitle(getString(R.string.am_copy) + " " + selectedItemCnt);
				break;
			case DELETE:
				actionMode.setTitle(getString(R.string.am_delete) + " " + selectedItemCnt);
				break;
			case COMMENT:
				actionMode.setTitle(getString(R.string.comment_in_out) + " " + selectedItemCnt);
				break;
			case NONE:
				throw new IllegalStateException("ActionModeType not set Correctly");
		}
	}

	public void finishActionMode() {
		adapter.clearSelection();
		if (actionModeType != NONE) {
			actionMode.finish();
		}
	}

	public Brick findBrickByHash(int hashCode) {
		return adapter.findByHash(hashCode);
	}

	public void handleAddButton() {
		if (listView.isCurrentlyHighlighted()) {
			listView.cancelHighlighting();
		}
		if (listView.isCurrentlyMoving()) {
			listView.highlightMovingItem();
		} else if (!rejectEditWhileRestoring()) {
			showCategoryFragment();
		}
	}

	public void addBrick(Brick brick) {
		if (rejectEditWhileRestoring()) {
			return;
		}
		UserDefinedBrick newDefinition = brick instanceof UserDefinedReceiverBrick receiverBrick
				? receiverBrick.getUserDefinedBrick() : null;
		if (willHoverBeforeInsert(brick, adapter)) {
			pendingMoveUndoSnapshot = true;
			pendingDefinition = newDefinition;
		} else {
			copyProjectForUndoOption();
			registerDefinition(newDefinition);
		}
		try {
			if (!brick.getClass().equals(UserDefinedReceiverBrick.class) && !brick.getClass().equals(UserDefinedBrick.class)) {
				RecentBrickListManager.getInstance().addBrick(brick.clone());
			}
		} catch (CloneNotSupportedException e) {
			Log.e(TAG, Log.getStackTraceString(e));
		}
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		addBrick(brick, sprite, adapter, listView);
	}

	@VisibleForTesting
	public static boolean willHoverBeforeInsert(Brick brick, BrickAdapter brickAdapter) {
		int count = brickAdapter.getCount();
		return count != 0 && !(count == 1 && !(brick instanceof ScriptBrick));
	}

	@VisibleForTesting
	public void addBrick(Brick brick, Sprite sprite, BrickAdapter brickAdapter, BrickListView brickListView) {
		if (brickAdapter.getCount() == 0) {
			if (brick instanceof ScriptBrick) {
				sprite.addScript(brick.getScript());
			} else {
				Script script = new StartScript();
				script.addBrick(brick);
				sprite.addScript(script);
			}
			brickAdapter.updateItems(sprite);
		} else if (brickAdapter.getCount() == 1 && !(brick instanceof ScriptBrick)) {
			sprite.getScriptList().get(0).addBrick(brick);
			brickAdapter.updateItems(sprite);
		} else {
			int firstVisibleBrick = brickListView.getFirstVisiblePosition();
			int lastVisibleBrick = brickListView.getLastVisiblePosition();
			int position = (1 + lastVisibleBrick - firstVisibleBrick) / 2;
			position += firstVisibleBrick;
			brickAdapter.addItem(position, brick);
			brickListView.startMoving(brick);
		}
	}

	@Override
	public void onBrickClick(Brick brick, int position) {
		if (listView.isCurrentlyHighlighted()) {
			listView.cancelHighlighting();
			return;
		}
		if (rejectEditWhileRestoring()) {
			return;
		}

		List<Integer> options = getContextMenuItems(brick);
		List<String> names = new ArrayList<>();
		for (Integer option : options) {
			names.add(getString(option));
		}

		ListAdapter arrayAdapter = UiUtils.getAlertDialogAdapterForMenuIcons(options, names, requireContext(), requireActivity());

		View brickView = brick.getView(getContext());
		brick.disableSpinners();

		new AlertDialog.Builder(getContext()).setCustomTitle(brickView).setAdapter(arrayAdapter, new DialogInterface.OnClickListener() {
			@Override
			public void onClick(DialogInterface dialog, int which) {
				handleContextMenuItemClick(options.get(which), brick, position);
			}
		}).show();
	}

	@VisibleForTesting
	public static List<Integer> getContextMenuItems(Brick brick) {
		List<Integer> items = new ArrayList<>();

		if (brick instanceof UserDefinedReceiverBrick) {
			items.add(R.string.backpack_add);
			items.add(R.string.brick_context_dialog_delete_definition);
			items.add(R.string.brick_context_dialog_move_definition);
			items.add(R.string.brick_context_dialog_help);
			return items;
		}

		if (brick instanceof ScriptBrick) {
			items.add(R.string.backpack_add);

			if (!(brick instanceof EmptyEventBrick)) {
				items.add(brick.isCommentedOut() ? R.string.brick_context_dialog_comment_in_script : R.string.brick_context_dialog_comment_out_script);
			}

			items.add(R.string.brick_context_dialog_copy_script);

			items.add(R.string.brick_context_dialog_delete_script);

			if (brick instanceof FormulaBrick && ((FormulaBrick) brick).hasEditableFormulaField()) {
				items.add(R.string.brick_context_dialog_formula_edit_brick);
			}
			items.add(R.string.brick_context_dialog_move_script);

			items.add(R.string.brick_context_dialog_help);
		} else {
			items.add(R.string.brick_context_dialog_copy_brick);
			if (brick.consistsOfMultipleParts()) {
				items.add(R.string.brick_context_dialog_highlight_brick_parts);
			}
			items.add(R.string.brick_context_dialog_delete_brick);

			items.add(brick.isCommentedOut() ? R.string.brick_context_dialog_comment_in : R.string.brick_context_dialog_comment_out);
			if (brick instanceof VisualPlacementBrick && ((VisualPlacementBrick) brick).areAllBrickFieldsNumbers()) {
				items.add(R.string.brick_option_place_visually);
			}
			if (brick instanceof FormulaBrick && ((FormulaBrick) brick).hasEditableFormulaField()) {
				items.add(R.string.brick_context_dialog_formula_edit_brick);
			}
			if (brick.equals(brick.getAllParts().get(0))) {
				items.add(R.string.brick_context_dialog_move_brick);
			}

			if (brick.hasHelpPage()) {
				items.add(R.string.brick_context_dialog_help);
			}
		}
		return items;
	}

	private void handleContextMenuItemClick(int itemId, Brick brick, int position) {
		if (rejectEditWhileRestoring()) {
			return;
		}
		switch (itemId) {
			case R.string.backpack_add:
				List<Brick> bricksToPack = new ArrayList<>();
				brick.addToFlatList(bricksToPack);
				showNewScriptGroupAlert(bricksToPack);
				break;
			case R.string.brick_context_dialog_copy_brick:
			case R.string.brick_context_dialog_copy_script:
				try {
					Brick clonedBrick = brick.getAllParts().get(0).clone();
					adapter.addItem(position, clonedBrick);
					pendingMoveUndoSnapshot = true;
					listView.startMoving(clonedBrick);
				} catch (CloneNotSupportedException e) {
					ToastUtil.showError(getContext(), R.string.error_copying_brick);
					Log.e(TAG, Log.getStackTraceString(e));
				}
				break;
			case R.string.brick_context_dialog_delete_brick:
			case R.string.brick_context_dialog_delete_script:
				showDeleteAlert(brick.getAllParts());
				break;
			case R.string.brick_context_dialog_delete_definition:
				showDeleteAlert(brick.getAllParts());
				break;
			case R.string.brick_context_dialog_comment_in:
			case R.string.brick_context_dialog_comment_in_script:
				copyProjectForUndoOption();
				for (Brick brickPart : brick.getAllParts()) {
					brickPart.setCommentedOut(false);
				}
				adapter.notifyDataSetChanged();
				break;
			case R.string.brick_context_dialog_comment_out:
			case R.string.brick_context_dialog_comment_out_script:
				copyProjectForUndoOption();
				for (Brick brickPart : brick.getAllParts()) {
					brickPart.setCommentedOut(true);
				}
				adapter.notifyDataSetChanged();
				break;
			case R.string.brick_option_place_visually:
				VisualPlacementBrick visualPlacementBrick = (VisualPlacementBrick) brick;
				visualPlacementBrick.placeVisually(visualPlacementBrick.getXBrickField(), visualPlacementBrick.getYBrickField());
				break;
			case R.string.brick_context_dialog_formula_edit_brick:
				((FormulaBrick) brick).onClick(listView);
				break;
			case R.string.brick_context_dialog_move_brick:
			case R.string.brick_context_dialog_move_script:
			case R.string.brick_context_dialog_move_definition:
				onBrickLongClick(brick, position);
				break;
			case R.string.brick_context_dialog_help:
				openWebViewWithHelpPage(brick);
				break;
			case R.string.brick_context_dialog_highlight_brick_parts:
				List<Brick> bricksOfControlStructure = brick.getAllParts();
				List<Integer> positions = new ArrayList<>();
				for (Brick brickInControlStructure : bricksOfControlStructure) {
					positions.add(adapter.getPosition(brickInControlStructure));
				}
				listView.highlightControlStructureBricks(positions);
				break;
		}
	}

	private void openWebViewWithHelpPage(Brick brick) {
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		Sprite backgroundSprite = ProjectManager.getInstance().getCurrentlyEditedScene().getBackgroundSprite();
		String category = new CategoryBricksFactory().getBrickCategory(brick, sprite == backgroundSprite, getContext());

		String brickHelpUrl = brick.getHelpUrl(category);
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(brickHelpUrl));
		startActivity(intent);
	}

	@Override
	public boolean onBrickLongClick(Brick brick, int position) {
		if (listView.isCurrentlyHighlighted()) {
			listView.cancelHighlighting();
		} else if (!rejectEditWhileRestoring()) {
			pendingMoveUndoSnapshot = true;
			listView.startMoving(brick);
		}
		return true;
	}

	private void showBackpackModeChooser() {
		CharSequence[] items = new CharSequence[] {getString(R.string.pack), getString(R.string.unpack)};
		new AlertDialog.Builder(getContext()).setTitle(R.string.backpack_title).setItems(items, (dialog, which) -> {
			switch (which) {
				case 0:
					if (adapter.getItems().size() == 1) {
						showNewScriptGroupAlert(adapter.getItems());
					} else {
						startActionMode(BACKPACK);
					}
					break;
				case 1:
					switchToBackpack();
			}
		}).show();
	}

	public void showNewScriptGroupAlert(List<Brick> selectedBricks) {
		TextInputDialog.Builder builder = new TextInputDialog.Builder(getContext());
		DuplicateInputTextWatcher duplicateInputTextwatcher = new DuplicateInputTextWatcher(null);
		duplicateInputTextwatcher.setScope(BackpackListManager.getInstance().getBackpackedScriptGroups());
		builder.setText(new UniqueNameProvider().getUniqueName(getString(R.string.default_script_group_name), BackpackListManager.getInstance().getBackpackedScriptGroups()));

		builder.setHint(getString(R.string.script_group_label)).setTextWatcher(duplicateInputTextwatcher).setPositiveButton(getString(R.string.ok), (TextInputDialog.OnClickListener) (dialog, textInput) -> pack(textInput, selectedBricks));

		builder.setTitle(R.string.new_group).setNegativeButton(R.string.cancel, null).show();
	}

	public void pack(String name, List<Brick> selectedBricks) {
		try {
			scriptController.pack(name, selectedBricks);
			ToastUtil.showSuccess(getActivity(), getString(R.string.packed_script_group));
			switchToBackpack();
		} catch (CloneNotSupportedException e) {
			Log.e(TAG, Log.getStackTraceString(e));
		}

		finishActionMode();
	}

	private void switchToBackpack() {
		Intent intent = new Intent(getActivity(), BackpackActivity.class);
		intent.putExtra(BackpackActivity.EXTRA_FRAGMENT_POSITION, BackpackActivity.FRAGMENT_SCRIPTS);
		startActivity(intent);
	}

	private void copy(List<Brick> selectedBricks) {
		if (selectedBricks.isEmpty()) {
			finishActionMode();
			return;
		}
		copyProjectForUndoOption();
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		brickController.copy(selectedBricks, sprite);
		adapter.updateItems(sprite);
		finishActionMode();
	}

	private void showDeleteAlert(List<Brick> selectedBricks) {
		if (selectedBricks.size() > 0 && copyProjectForUndoOption()) {
			showUndo(true);
			undoBrickPosition = adapter.getPosition(selectedBricks.get(0));
		}
		delete(selectedBricks);
	}

	private void delete(List<Brick> selectedItems) {
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		brickController.delete(selectedItems, sprite);
		adapter.updateItems(sprite);
		finishActionMode();
	}

	private void toggleComments(List<Brick> selectedBricks) {
		boolean changesComments = false;
		for (Brick brick : adapter.getItems()) {
			if (brick.isCommentedOut() != selectedBricks.contains(brick)) {
				changesComments = true;
				break;
			}
		}
		if (changesComments) {
			copyProjectForUndoOption();
		}
		for (Brick brick : adapter.getItems()) {
			brick.setCommentedOut(selectedBricks.contains(brick));
		}
		finishActionMode();
	}

	public void setUndoBrickPosition(Brick brick) {
		undoBrickPosition = adapter.getPosition(brick);
	}

	/** Remembers the state before a formula is edited; {@link #finishFormulaEdit()} records it. */
	public boolean beginFormulaEdit() {
		finishFormulaEdit();
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (undoManager == null || !isEditedSpriteLoaded() || !saveProjectForUndo()) {
			return false;
		}
		ProjectManager projectManager = ProjectManager.getInstance();
		Sprite sprite = projectManager.getCurrentSprite();
		return undoManager.beginEdit(projectManager.getCurrentlyEditedScene().getName(), sprite.getName(),
				createVariableSnapshot(projectManager.getCurrentProject(), sprite));
	}

	/** Records an undo step if the formula edit changed the project; otherwise Redo is kept. */
	public void finishFormulaEdit() {
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (undoManager == null || !undoManager.hasOpenEdit() || !isEditedSpriteLoaded()
				|| !saveProjectForUndo()) {
			return;
		}
		ProjectManager projectManager = ProjectManager.getInstance();
		if (undoManager.finishEdit(createVariableSnapshot(projectManager.getCurrentProject(),
				projectManager.getCurrentSprite())) && getActivity() != null) {
			getActivity().invalidateOptionsMenu();
		}
	}

	public boolean copyProjectForUndoOption() {
		finishFormulaEdit();
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (undoManager == null || !isEditedSpriteLoaded() || !saveProjectForUndo()) {
			return false;
		}
		ProjectManager projectManager = ProjectManager.getInstance();
		Sprite currentSprite = projectManager.getCurrentSprite();
		currentSpriteName = currentSprite.getName();
		currentSceneName = projectManager.getCurrentlyEditedScene().getName();
		boolean recorded = undoManager.pushState(currentSceneName, currentSpriteName,
				createVariableSnapshot(projectManager.getCurrentProject(), currentSprite));
		if (getActivity() != null) {
			getActivity().invalidateOptionsMenu();
		}
		return recorded;
	}

	@Nullable
	private ProjectUndoManager.UndoEntry captureUndoState() {
		finishFormulaEdit();
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (undoManager == null || !isEditedSpriteLoaded() || !saveProjectForUndo()) {
			return null;
		}
		ProjectManager projectManager = ProjectManager.getInstance();
		Sprite currentSprite = projectManager.getCurrentSprite();
		currentSpriteName = currentSprite.getName();
		currentSceneName = projectManager.getCurrentlyEditedScene().getName();
		return undoManager.captureState(currentSceneName, currentSpriteName,
				createVariableSnapshot(projectManager.getCurrentProject(), currentSprite));
	}

	/** The sprite shown here; while an undo or redo is loading there may be no current one yet. */
	@Nullable
	public static Sprite getEditedSprite() {
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		return sprite != null ? sprite : RestoreLoadListener.getReplacedSprite();
	}

	private static boolean isEditedSpriteLoaded() {
		ProjectManager projectManager = ProjectManager.getInstance();
		Project project = projectManager.getCurrentProject();
		return project != null && project.getDirectory() != null
				&& projectManager.getCurrentlyEditedScene() != null && projectManager.getCurrentSprite() != null;
	}

	private static boolean saveProjectForUndo() {
		Project project = ProjectManager.getInstance().getCurrentProject();
		return XstreamSerializer.getInstance().saveProjectWithResult(project) != XstreamSerializer.SaveResult.FAILED;
	}

	/** Null while an undo or redo of this project is still being applied. */
	@Nullable
	private ProjectUndoManager getUndoManagerForEdit() {
		SpriteActivity spriteActivity = (SpriteActivity) getActivity();
		ProjectUndoManager undoManager = spriteActivity != null ? spriteActivity.getUndoManager() : null;
		if (undoManager == null || isRestoreInProgress(undoManager)) {
			return null;
		}
		return undoManager;
	}

	private static boolean isRestoreInProgress(ProjectUndoManager undoManager) {
		return RestoreLoadListener.isLoading() || undoManager.isRestoring();
	}

	/** True while an undo or redo, or its rollback, is loading. */
	public static boolean isRestoreLoading() {
		return RestoreLoadListener.isLoading();
	}

	/** Returns true, and tells the user, if an undo or redo is still being applied. */
	private boolean rejectEditWhileRestoring() {
		SpriteActivity spriteActivity = (SpriteActivity) getActivity();
		ProjectUndoManager undoManager = spriteActivity != null ? spriteActivity.getUndoManager() : null;
		if (undoManager == null || !isRestoreInProgress(undoManager)) {
			return false;
		}
		if (!RestoreLoadListener.isLoading()) {
			RestoreLoadListener.recoverWithProjectInMemory(undoManager);
			spriteActivity.invalidateOptionsMenu();
			return false;
		}
		ToastUtil.showError(spriteActivity, R.string.undo_restore_in_progress);
		return true;
	}

	public void loadProjectAfterUndoOption() {
		restoreFromHistory(true);
	}

	public void loadProjectAfterRedoOption() {
		restoreFromHistory(false);
	}

	private void restoreFromHistory(boolean undo) {
		if (rejectEditWhileRestoring()) {
			return;
		}
		finishFormulaEdit();
		ProjectUndoManager undoManager = getUndoManagerForEdit();
		if (undoManager == null || !isEditedSpriteLoaded()) {
			return;
		}
		ProjectUndoManager.UndoEntry target = undo ? undoManager.peekUndo() : undoManager.peekRedo();
		if (target == null) {
			return;
		}
		SpriteActivity spriteActivity = (SpriteActivity) getActivity();
		ProjectManager projectManager = ProjectManager.getInstance();
		Project project = projectManager.getCurrentProject();
		String viewedSceneName = projectManager.getCurrentlyEditedScene().getName();
		String viewedSpriteName = projectManager.getCurrentSprite().getName();

		ProjectUndoManager.UndoEntry entry;
		// Holding the save lock keeps a queued save from writing the old project between these steps.
		synchronized (XstreamSerializer.getSaveLock()) {
			if (!saveProjectForUndo()) {
				ToastUtil.showError(spriteActivity, R.string.error_undo_save_project);
				return;
			}
			// Record the counterpart for the sprite this step changes, with that sprite's variables.
			Sprite targetSprite = findSprite(project, target.sceneName, target.spriteName);
			ProjectUndoManager.VariableSnapshot snapshot = createVariableSnapshot(project, targetSprite);
			XstreamSerializer.markStale(project);
			entry = undo
					? undoManager.popUndo(target.sceneName, target.spriteName, snapshot)
					: undoManager.popRedo(target.sceneName, target.spriteName, snapshot);
			if (entry == null) {
				XstreamSerializer.unmarkStale(project);
			}
		}
		if (entry == null) {
			ToastUtil.showError(spriteActivity, R.string.error_load_project);
			spriteActivity.invalidateOptionsMenu();
			return;
		}

		spriteActivity.showUndo(false);
		spriteActivity.showRedo(false);
		pendingMoveUndoSnapshot = false;
		pendingDefinition = null;
		discardCapturedMove();
		listView.cancelMove();
		listView.cancelHighlighting();
		new RestoreLoadListener(spriteActivity, this, undoManager, project, entry, viewedSceneName,
				viewedSpriteName).start();
	}

	private void onRestoreFinished() {
		if (!isAdded() || getActivity() == null) {
			return;
		}
		Sprite sprite = ProjectManager.getInstance().getCurrentSprite();
		Scene scene = ProjectManager.getInstance().getCurrentlyEditedScene();
		if (sprite != null && scene != null) {
			currentSpriteName = sprite.getName();
			currentSceneName = scene.getName();
			if (adapter != null) {
				adapter.updateItems(sprite);
			}
		}
		refreshFragmentAfterUndo();
	}

	/**
	 * Loads the project after an undo or redo, or after rolling one back. It does not depend on
	 * the fragment, so the history is confirmed or rolled back even if the fragment goes away.
	 */
	private static final class RestoreLoadListener implements ProjectLoader.ProjectLoadListener {
		// ProjectLoader keeps only a weak reference to its listener.
		private static RestoreLoadListener active;
		private static Integer sessionToEnd;

		private final Context appContext;
		private WeakReference<SpriteActivity> activityReference;
		private WeakReference<ScriptFragment> fragmentReference;
		private final ProjectUndoManager undoManager;
		private final Project replacedProject;
		private final File projectDir;
		private final ProjectUndoManager.UndoEntry entry;
		private final boolean isRollback;
		private String sceneNameToShow;
		private String spriteNameToShow;
		private boolean showsChangedSprite = true;

		RestoreLoadListener(SpriteActivity activity, ScriptFragment fragment, ProjectUndoManager undoManager,
				Project replacedProject, ProjectUndoManager.UndoEntry entry, String sceneNameToShow,
				String spriteNameToShow) {
			this.appContext = activity.getApplicationContext();
			this.activityReference = new WeakReference<>(activity);
			this.fragmentReference = new WeakReference<>(fragment);
			this.undoManager = undoManager;
			this.replacedProject = replacedProject;
			this.projectDir = replacedProject.getDirectory();
			this.entry = entry;
			this.isRollback = false;
			this.sceneNameToShow = sceneNameToShow;
			this.spriteNameToShow = spriteNameToShow;
		}

		private RestoreLoadListener(RestoreLoadListener failedRestore, ProjectUndoManager.UndoEntry reverted) {
			this.appContext = failedRestore.appContext;
			this.activityReference = failedRestore.activityReference;
			this.fragmentReference = failedRestore.fragmentReference;
			this.undoManager = failedRestore.undoManager;
			this.replacedProject = failedRestore.replacedProject;
			this.projectDir = failedRestore.projectDir;
			this.entry = reverted;
			this.isRollback = true;
			this.sceneNameToShow = failedRestore.sceneNameToShow;
			this.spriteNameToShow = failedRestore.spriteNameToShow;
			this.showsChangedSprite = failedRestore.showsChangedSprite;
		}

		static boolean isLoading() {
			return active != null;
		}

		@Nullable
		static Sprite getReplacedSprite() {
			return isLoading()
					? findSprite(active.replacedProject, active.sceneNameToShow, active.spriteNameToShow) : null;
		}

		private static void setActive(@Nullable RestoreLoadListener listener) {
			active = listener;
		}

		static int startSession(@Nullable Project project) {
			if (project == null || project.getDirectory() == null) {
				return ProjectUndoManager.currentSession();
			}
			recoverUnfinishedRestore(project);
			int session = ProjectUndoManager.startSession(project.getDirectory());
			if (isLoading()) {
				// The step still loading belongs to the previous session, so drop it once it is done.
				sessionToEnd = session;
			}
			return session;
		}

		/** Lets a script editor created during a load show its result instead of the old project. */
		static void showResultIn(ScriptFragment fragment, boolean isNewSession) {
			ProjectManager projectManager = ProjectManager.getInstance();
			if (!isLoading() || !active.isRestoredProject(projectManager.getCurrentProject())) {
				return;
			}
			active.activityReference = new WeakReference<>((SpriteActivity) fragment.getActivity());
			active.fragmentReference = new WeakReference<>(fragment);
			Sprite sprite = projectManager.getCurrentSprite();
			if (isNewSession && sprite != null) {
				active.sceneNameToShow = projectManager.getCurrentlyEditedScene().getName();
				active.spriteNameToShow = sprite.getName();
				active.showsChangedSprite = false;
			}
		}

		/** Ends a script editing session: its history is dropped, after any restore in progress. */
		static void endSession(@Nullable Project project, int session) {
			if (session != ProjectUndoManager.currentSession()) {
				return;
			}
			if (isLoading()) {
				sessionToEnd = session;
				return;
			}
			if (project == null || project.getDirectory() == null) {
				return;
			}
			recoverUnfinishedRestore(project);
			ProjectUndoManager.endSession(project.getDirectory(), session);
		}

		private static void recoverUnfinishedRestore(Project project) {
			ProjectUndoManager undoManager = ProjectUndoManager.forProject(project.getDirectory());
			if (!isLoading() && undoManager.isRestoring()) {
				recoverWithProjectInMemory(undoManager);
			}
		}

		/**
		 * After a failed load, the project from before the undo or redo is still in memory. Saving
		 * it puts code.xml back and ends the pending restore. If even that fails, the history is
		 * dropped, so the user can keep editing and the next save writes the project again.
		 */
		static void recoverWithProjectInMemory(ProjectUndoManager undoManager) {
			Project project = ProjectManager.getInstance().getCurrentProject();
			if (project == null) {
				undoManager.clearHistory();
				return;
			}
			XstreamSerializer.unmarkStale(project);
			if (XstreamSerializer.getInstance().saveProjectWithResult(project) != XstreamSerializer.SaveResult.FAILED) {
				undoManager.abandonRestore();
			} else {
				undoManager.clearHistory();
			}
		}

		void start() {
			XstreamSerializer.markStale(replacedProject);
			setActive(this);
			new ProjectLoader(projectDir, appContext).setListener(this).loadProjectAsync();
		}

		@Override
		public void onLoadFinished(boolean success) {
			setActive(null);
			try {
				handleLoadResult(success);
			} finally {
				clearHistoryIfSessionEnded(projectDir);
			}
		}

		/** Drops the history once the last load finishes if the session ended during it. */
		private static void clearHistoryIfSessionEnded(File projectDir) {
			if (!isLoading() && sessionToEnd != null) {
				ProjectUndoManager.endSession(projectDir, sessionToEnd);
				sessionToEnd = null;
			}
		}

		private void handleLoadResult(boolean success) {
			SpriteActivity activity = activityReference.get();
			boolean activityAlive = activity != null && !activity.isFinishing() && !activity.isDestroyed();
			if (success) {
				if (!isRollback) {
					undoManager.confirmRestore();
				}
			} else {
				ToastUtil.showError(activityAlive ? activity : appContext, R.string.error_load_project);
				if (startRollbackAfterFailure()) {
					return;
				}
			}

			Project project = ProjectManager.getInstance().getCurrentProject();
			if (!isRestoredProject(project)) {
				return;
			}
			if (success) {
				restoreVariables(project, entry);
			}
			showLocation();
			if (activityAlive) {
				refreshScreen(activity);
			}
		}

		/** Returns true if a rollback load was started. */
		private boolean startRollbackAfterFailure() {
			if (isRollback) {
				// code.xml again holds the state of the replaced project, so it may be saved.
				XstreamSerializer.unmarkStale(replacedProject);
				return false;
			}
			ProjectUndoManager.UndoEntry reverted = undoManager.revertRestore();
			if (reverted == null) {
				recoverWithProjectInMemory(undoManager);
				return false;
			}
			new RestoreLoadListener(this, reverted).start();
			return true;
		}

		private boolean isRestoredProject(@Nullable Project project) {
			return project != null && project.getDirectory() != null
					&& project.getDirectory().getAbsoluteFile().equals(projectDir.getAbsoluteFile());
		}

		private void refreshScreen(SpriteActivity activity) {
			activity.syncWithProjectManager();
			ScriptFragment fragment = activity.getCurrentFragment() instanceof ScriptFragment current
					? current : fragmentReference.get();
			if (fragment != null) {
				fragment.onRestoreFinished();
			}
			activity.invalidateOptionsMenu();
		}

		private static void restoreVariables(Project project, ProjectUndoManager.UndoEntry entry) {
			ProjectUndoManager.VariableSnapshot values = entry.variableSnapshot;
			if (project.getUserVariables() != null) {
				project.restoreUserDataValues(project.getUserVariables(), values.savedUserVariables);
			}
			if (project.getMultiplayerVariables() != null) {
				project.restoreUserDataValues(project.getMultiplayerVariables(), values.savedMultiplayerVariables);
			}
			if (project.getUserLists() != null) {
				project.restoreUserDataValues(project.getUserLists(), values.savedUserLists);
			}
			Sprite sprite = findSprite(project, entry.sceneName, entry.spriteName);
			if (sprite != null) {
				if (sprite.getUserVariables() != null) {
					sprite.restoreUserDataValues(sprite.getUserVariables(), values.savedLocalUserVariables);
				}
				if (sprite.getUserLists() != null) {
					sprite.restoreUserDataValues(sprite.getUserLists(), values.savedLocalLists);
				}
			}
		}

		/** Shows the sprite the step changed, so the change is visible. */
		private void showLocation() {
			ProjectManager projectManager = ProjectManager.getInstance();
			if (!showsChangedSprite
					|| !projectManager.setCurrentSceneAndSprite(entry.sceneName, entry.spriteName)) {
				projectManager.setCurrentSceneAndSprite(sceneNameToShow, spriteNameToShow);
			}
		}
	}

	@Nullable
	private static Sprite findSprite(Project project, String sceneName, String spriteName) {
		Scene scene = project.getSceneByName(sceneName);
		return scene != null ? scene.getSprite(spriteName) : null;
	}

	private static ProjectUndoManager.VariableSnapshot createVariableSnapshot(Project project,
			@Nullable Sprite sprite) {
		return new ProjectUndoManager.VariableSnapshot(
				project.getUserVariablesCopy(),
				project.getMultiplayerVariablesCopy(),
				project.getUserListsCopy(),
				sprite != null ? sprite.getUserVariablesCopy() : new ArrayList<>(),
				sprite != null ? sprite.getUserListsCopy() : new ArrayList<>());
	}

	private void refreshFragmentAfterUndo() {
		if (!isAdded() || getActivity() == null || getParentFragmentManager().isStateSaved()) {
			return;
		}
		Fragment scriptFragment = getParentFragmentManager().findFragmentById(R.id.fragment_container);
		if (!(scriptFragment instanceof ScriptFragment)) {
			scriptFragment = getParentFragmentManager().findFragmentByTag(TAG);
		}

		if (!(scriptFragment instanceof ScriptFragment)) {
			return;
		}

		Sprite currentSprite = ProjectManager.getInstance().getCurrentSprite();
		if (adapter != null && currentSprite != null) {
			adapter.updateItems(currentSprite);
		}

		final FragmentTransaction fragmentTransaction = getParentFragmentManager().beginTransaction();
		fragmentTransaction.detach(scriptFragment);
		fragmentTransaction.attach(scriptFragment);
		fragmentTransaction.commitNowAllowingStateLoss();

		if (listView != null
				&& undoBrickPosition >= 0
				&& (undoBrickPosition < listView.getFirstVisiblePosition()
				|| undoBrickPosition > listView.getLastVisiblePosition())) {
			listView.post(() -> listView.setSelection(undoBrickPosition));
		}
	}

	public void showUndo(boolean visible) {
		SpriteActivity activity = (SpriteActivity) getActivity();
		if (activity != null) {
			((SpriteActivity) getActivity()).showUndo(visible);
		}
	}

	private void scrollToFocusItem() {
		if (scriptToFocus == null && brickToFocus == null) {
			return;
		}

		int scrollToIndex = -1;
		for (int i = 0; i < listView.getAdapter().getCount(); ++i) {
			Object item = listView.getItemAtPosition(i);
			if (!(item instanceof Brick)) {
				continue;
			}
			Brick brick = (Brick) item;
			if ((brickToFocus != null && brick == brickToFocus) || (scriptToFocus != null && brick.getScript() == scriptToFocus)) {
				scrollToIndex = i;
				break;
			}
		}
		if (scrollToIndex == -1) {
			return;
		}
		if (getActivity() != null) {
			int finalScrollToIndex = scrollToIndex;
			getActivity().runOnUiThread(new Runnable() {
				@Override
				public void run() {
					listView.setSelection(finalScrollToIndex);
				}
			});
		}
		scriptToFocus = null;
		brickToFocus = null;
	}

	public int getActionModeType() {
		return actionModeType;
	}

	public boolean isFinderOpen() {
		return scriptFinder.isOpen();
	}

	public void closeFinder() {
		if (!scriptFinder.isClosed()) {
			scriptFinder.close();
		}
	}
}
