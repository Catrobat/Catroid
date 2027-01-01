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

package org.catrobat.catroid.stage;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.nfc.NdefMessage;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;
import com.badlogic.gdx.backends.android.AndroidGraphics;
import com.badlogic.gdx.scenes.scene2d.Action;

import org.catrobat.catroid.BuildConfig;
import org.catrobat.catroid.ProjectManager;
import org.catrobat.catroid.R;
import org.catrobat.catroid.bluetooth.base.BluetoothDeviceService;
import org.catrobat.catroid.camera.CameraManager;
import org.catrobat.catroid.common.CatroidService;
import org.catrobat.catroid.common.ScreenValues;
import org.catrobat.catroid.common.ServiceProvider;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Scene;
import org.catrobat.catroid.content.Sprite;
import org.catrobat.catroid.content.actions.ShowToastAction;
import org.catrobat.catroid.content.bricks.Brick;
import org.catrobat.catroid.devices.raspberrypi.RaspberryPiService;
import org.catrobat.catroid.io.StageAudioFocus;
import org.catrobat.catroid.nfc.NfcHandler;
import org.catrobat.catroid.stage.gamepad.AndroidGamepadInputAdapter;
import org.catrobat.catroid.stage.gamepad.StageGamepadInputAdapterFactory;
import org.catrobat.catroid.ui.MarketingActivity;
import org.catrobat.catroid.ui.dialogs.StageDialog;
import org.catrobat.catroid.ui.recyclerview.dialog.PlaySceneDialog;
import org.catrobat.catroid.ui.runtimepermissions.BrickResourcesToRuntimePermissions;
import org.catrobat.catroid.ui.runtimepermissions.PermissionAdaptingActivity;
import org.catrobat.catroid.ui.runtimepermissions.PermissionHandlingActivity;
import org.catrobat.catroid.ui.runtimepermissions.PermissionRequestActivityExtension;
import org.catrobat.catroid.ui.runtimepermissions.RequiresPermissionTask;
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment;
import org.catrobat.catroid.utils.Resolution;
import org.catrobat.catroid.utils.ScreenValueHandler;
import org.catrobat.catroid.utils.ToastUtil;
import org.catrobat.catroid.utils.VibrationManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import androidx.annotation.NonNull;
import androidx.test.espresso.idling.CountingIdlingResource;

import static org.catrobat.catroid.common.Constants.SCREENSHOT_AUTOMATIC_FILE_NAME;
import static org.catrobat.catroid.stage.TestResult.TEST_RESULT_MESSAGE;
import static org.catrobat.catroid.ui.MainMenuActivity.surveyCampaign;
import static org.koin.java.KoinJavaComponent.get;

public class StageActivity extends AndroidApplication implements PermissionHandlingActivity, PermissionAdaptingActivity {

	public static final String TAG = StageActivity.class.getSimpleName();
	public static StageListener stageListener;

	public static final int REQUEST_START_STAGE = 101;
	public static final String EXTRA_IS_FROM_SHORTCUT = "is_from_shortcut";

	public static final int REGISTER_INTENT = 0;
	private static final int PERFORM_INTENT = 1;
	public static final int SHOW_DIALOG = 2;
	public static final int SHOW_TOAST = 3;

	StageAudioFocus stageAudioFocus;
	PendingIntent pendingIntent;
	NfcAdapter nfcAdapter;
	private static NdefMessage nfcTagMessage;
	StageDialog stageDialog;
	BrickDialogManager brickDialogManager;
	private boolean resizePossible;

	static int numberOfSpritesCloned;

	public static Handler messageHandler;
	CameraManager cameraManager;
	public VibrationManager vibrationManager;

	public static SparseArray<IntentListener> intentListeners = new SparseArray<>();
	public static Random randomGenerator = new Random();

	AndroidApplicationConfiguration configuration = null;

	public StageResourceHolder stageResourceHolder;
	public CountingIdlingResource idlingResource = new CountingIdlingResource("StageActivity");
	private PermissionRequestActivityExtension permissionRequestActivityExtension = new PermissionRequestActivityExtension();
	public static WeakReference<StageActivity> activeStageActivity;
	private boolean isFromShortcut;
	private AndroidGamepadInputAdapter gamepadInputAdapter;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		isFromShortcut = getIntent().getBooleanExtra(EXTRA_IS_FROM_SHORTCUT, false);
		gamepadInputAdapter = StageGamepadInputAdapterFactory.create(ProjectManager.getInstance().getCurrentProject(),
				SettingsFragment.isGamepadFaceButtonSwapEnabled(this));
		StageLifeCycleController.stageCreate(this);
		activeStageActivity = new WeakReference<>(this);
	}

	@Override
	public void onPause() {
		StageLifeCycleController.stagePause(this);
		gamepadInputAdapter.releaseAll();
		gamepadInputAdapter.unregister(getSystemService(InputManager.class));
		super.onPause();
		// Toasts are shown above every screen. The render thread has stopped now, so no new one can follow.
		ShowToastAction.cancelToasts();

		if (surveyCampaign != null) {
			surveyCampaign.endStageTime();

			PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);

			if (isApplicationSentToBackground(this) || !pm.isInteractive()) {
				surveyCampaign.endAppTime(this);
			}
		}
	}

	private boolean isApplicationSentToBackground(final Context context) {
		ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
		List<ActivityManager.RunningAppProcessInfo> runningProcesses = activityManager.getRunningAppProcesses();
		for (ActivityManager.RunningAppProcessInfo processInfo : runningProcesses) {
			if (processInfo.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
				for (String activeProcess : processInfo.pkgList) {
					if (activeProcess.equals(context.getPackageName())) {
						return false;
					}
				}
			}
		}
		return true;
	}

	@Override
	public void onResume() {
		StageLifeCycleController.stageResume(this);
		gamepadInputAdapter.register(getSystemService(InputManager.class));
		super.onResume();
		activeStageActivity = new WeakReference<>(this);

		if (surveyCampaign != null) {
			surveyCampaign.startAppTime(this);
			surveyCampaign.startStageTime();
		}
	}

	@Override
	protected void onDestroy() {
		if (graphics == null) {
			destroyWithoutGameEngine();
			return;
		}
		if (ProjectManager.getInstance().getCurrentProject() != null) {
			StageLifeCycleController.stageDestroy(this);
		}
		super.onDestroy();
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (!hasFocus) {
			gamepadInputAdapter.releaseAll();
		}
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		return gamepadInputAdapter.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
	}

	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		return gamepadInputAdapter.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event);
	}

	/**
	 * The stage closed in onCreate before libGDX started, because the project was gone after Android
	 * stopped the app in the background. AndroidApplication.onDestroy() first runs Activity.onDestroy()
	 * and then closes a keyboard helper that libGDX only creates when it starts; that step is skipped.
	 */
	private void destroyWithoutGameEngine() {
		try {
			super.onDestroy();
		} catch (NullPointerException expected) {
			Log.d(TAG, "libGDX never started, so there is no keyboard helper to close");
		}
	}

	AndroidGraphics getGdxGraphics() {
		return graphics;
	}

	void setupAskHandler() {
		final StageActivity currentStage = this;
		messageHandler = new Handler(Looper.getMainLooper()) {
			@Override
			public void handleMessage(Message message) {
				List<Object> params = (ArrayList<Object>) message.obj;

				switch (message.what) {
					case REGISTER_INTENT:
						currentStage.queueIntent((IntentListener) params.get(0));
						break;
					case PERFORM_INTENT:
						currentStage.startQueuedIntent((Integer) params.get(0));
						break;
					case SHOW_DIALOG:
						brickDialogManager.showDialog((BrickDialogManager.DialogType) params.get(0),
								(Action) params.get(1), (String) params.get(2));
						break;
					case SHOW_TOAST:
						showToastMessage((String) params.get(0));
						break;
					default:
						Log.e(TAG, "Unhandled message in messagehandler, case " + message.what);
				}
			}
		};
	}

	public boolean dialogIsShowing() {
		return (stageDialog.isShowing() || brickDialogManager.dialogIsShowing());
	}

	private void showToastMessage(String message) {
		ToastUtil.showError(this, message);
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		NfcHandler.processIntent(intent);

		if (nfcTagMessage != null) {
			Tag currentTag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
			synchronized (StageActivity.class) {
				NfcHandler.writeTag(currentTag, nfcTagMessage);
				setNfcTagMessage(null);
			}
		}
	}

	@Override
	public void onBackPressed() {
		if (isFromShortcut) {
			StageExitController.requestExitOfRunningStage(this::finishFromShortcut);
			return;
		}
		if (BuildConfig.FEATURE_APK_GENERATOR_ENABLED) {
			StageExitController.requestExitOfRunningStage(this::finishToMarketingScreen);
		} else {
			StageExitController.requestExitOfRunningStage(this::showStageMenu);
		}
	}

	private void showStageMenu() {
		if (isFinishing()) {
			return;
		}
		stageListener.getStageExitController().reset();
		StageLifeCycleController.stagePause(this);
		idlingResource.increment();
		stageListener.requestTakingScreenshot(SCREENSHOT_AUTOMATIC_FILE_NAME,
				success -> runOnUiThread(() -> idlingResource.decrement()));
		stageDialog.show();
	}

	private void finishFromShortcut() {
		manageLoadAndFinish();
		finish();
	}

	private void finishToMarketingScreen() {
		BluetoothDeviceService service = ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE);
		if (service != null) {
			service.disconnectDevices();
		}

		TextToSpeechHolder.getInstance().deleteSpeechFiles();
		Intent marketingIntent = new Intent(this, MarketingActivity.class);
		startActivity(marketingIntent);
		finish();
	}

	public void manageLoadAndFinish() {
		if (stageListener != null) {
			stageListener.pause();
			stageListener.finish();
		}

		TextToSpeechHolder.getInstance().shutDownTextToSpeech(this);
		get(SpeechRecognitionHolderFactory.class).getInstance().destroy();

		BluetoothDeviceService service = ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE);
		if (service != null) {
			service.pause();
		}

		RaspberryPiService.getInstance().disconnect();
	}

	public static CameraManager getActiveCameraManager() {
		StageActivity stageActivity = activeStageActivity != null ? activeStageActivity.get() : null;
		return stageActivity != null ? stageActivity.cameraManager : null;
	}

	public static VibrationManager getActiveVibrationManager() {
		if (activeStageActivity != null) {
			return activeStageActivity.get().vibrationManager;
		}
		return null;
	}

	public boolean hasAudioFocus() {
		return stageAudioFocus.isAudioFocusGranted();
	}

	public boolean isResizePossible() {
		return resizePossible;
	}

	void calculateScreenSizes() {
		ScreenValueHandler.updateScreenWidthAndHeight(getContext());

		Resolution projectResolution = new Resolution(
				ProjectManager.getInstance().getCurrentProject().getXmlHeader().virtualScreenWidth,
				ProjectManager.getInstance().getCurrentProject().getXmlHeader().virtualScreenHeight);

		// Cast renders into a buffer with the project's dimensions, independently of the phone's display.
		ScreenValues.currentScreenResolution = ProjectManager.getInstance().getCurrentProject().isCastProject()
				? projectResolution : ScreenValues.currentScreenResolution.flipToFit(projectResolution);

		resizePossible = !ScreenValues.currentScreenResolution.sameRatioOrMeasurements(projectResolution)
				&& !ProjectManager.getInstance().getCurrentProject().isCastProject();

		if (resizePossible) {
			stageListener.setMaxViewPort(projectResolution.resizeToFit(ScreenValues.currentScreenResolution));
		} else {
			stageListener.setMaxViewPort(ScreenValues.currentScreenResolution);
		}
	}

	@Override
	public ApplicationListener getApplicationListener() {
		return stageListener;
	}

	@Override
	public void log(String tag, String message, Throwable exception) {
		Log.d(tag, message, exception);
	}

	@Override
	public int getLogLevel() {
		return 0;
	}

	//for running Asynchronous Tasks from the stage
	public void post(Runnable r) {
		handler.post(r);
	}

	public void jsDestroy() {
		stageListener.finish();
		manageLoadAndFinish();
		exit();
	}

	public static int getAndIncrementNumberOfClonedSprites() {
		return ++numberOfSpritesCloned;
	}

	public static void resetNumberOfClonedSprites() {
		numberOfSpritesCloned = 0;
	}

	public static void setNfcTagMessage(NdefMessage message) {
		nfcTagMessage = message;
	}

	public static NdefMessage getNfcTagMessage() {
		return nfcTagMessage;
	}

	public synchronized void queueIntent(IntentListener asker) {
		if (StageActivity.messageHandler == null) {
			return;
		}
		int newIdentId;
		do {
			newIdentId = StageActivity.randomGenerator.nextInt(Integer.MAX_VALUE);
		} while (intentListeners.indexOfKey(newIdentId) >= 0);

		intentListeners.put(newIdentId, asker);
		ArrayList<Object> params = new ArrayList<>();
		params.add(newIdentId);
		Message message = StageActivity.messageHandler.obtainMessage(StageActivity.PERFORM_INTENT, params);
		message.sendToTarget();
	}

	private void startQueuedIntent(int intentKey) {
		if (intentListeners.indexOfKey(intentKey) < 0) {
			return;
		}
		Intent queuedIntent = intentListeners.get(intentKey).getTargetIntent();
		if (queuedIntent == null) {
			return;
		}
		Package pack = this.getClass().getPackage();
		if (pack != null) {
			queuedIntent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, pack.getName());
		}
		this.startActivityForResult(queuedIntent, intentKey);
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, Intent data) {
		if (resultCode == TestResult.STAGE_ACTIVITY_TEST_SUCCESS
				|| resultCode == TestResult.STAGE_ACTIVITY_TEST_FAIL) {
			String message = data.getStringExtra(TEST_RESULT_MESSAGE);
			ToastUtil.showError(this, message);
			ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
			ClipData testResult = ClipData.newPlainText("TestResult",
					ProjectManager.getInstance().getCurrentProject().getName() + "\n" + message);
			clipboard.setPrimaryClip(testResult);
		}

		if (intentListeners.indexOfKey(requestCode) >= 0) {
			IntentListener asker = intentListeners.get(requestCode);
			if (data != null) {
				asker.onIntentResult(resultCode, data);
			}
			intentListeners.remove(requestCode);
		} else {
			stageResourceHolder.onActivityResult(requestCode, resultCode, data);
		}
	}

	@Override
	public void adaptToDeniedPermissions(List<String> deniedPermissions) {
		Brick.ResourcesSet requiredResources = new Brick.ResourcesSet();
		Project project = ProjectManager.getInstance().getCurrentProject();

		for (Scene scene: project.getSceneList()) {
			for (Sprite sprite : scene.getSpriteList()) {
				for (Brick brick : sprite.getAllBricks()) {
					brick.addRequiredResources(requiredResources);
					List<String> requiredPermissions = BrickResourcesToRuntimePermissions.translate(
							requiredResources, Build.VERSION.SDK_INT);
					requiredPermissions.retainAll(deniedPermissions);

					if (!requiredPermissions.isEmpty()) {
						brick.setCommentedOut(true);
					}
					requiredResources.clear();
				}
			}
		}
	}

	public interface IntentListener {
		Intent getTargetIntent();
		void onIntentResult(int resultCode, Intent data); //don't do heavy processing here
	}

	@Override
	public void addToRequiresPermissionTaskList(RequiresPermissionTask task) {
		permissionRequestActivityExtension.addToRequiresPermissionTaskList(task);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
		permissionRequestActivityExtension.onRequestPermissionsResult(this, requestCode, permissions, grantResults);
	}

	public static void handlePlayButton(ProjectManager projectManager, final Activity activity) {
		Scene currentScene = projectManager.getCurrentlyEditedScene();
		Scene defaultScene = projectManager.getCurrentProject().getDefaultScene();

		if (currentScene.getName().equals(defaultScene.getName())) {
			projectManager.setCurrentlyPlayingScene(defaultScene);
			projectManager.setStartScene(defaultScene);
			startStageActivity(activity);
		} else {
			new PlaySceneDialog.Builder(activity)
					.setPositiveButton(R.string.play, (dialog, which) -> startStageActivity(activity))
					.create()
					.show();
		}
	}

	private static void startStageActivity(Activity activity) {
		Intent intent = new Intent(activity, StageActivity.class);
		activity.startActivityForResult(intent, StageActivity.REQUEST_START_STAGE);
	}

	public static void finishStage() {
		StageActivity stageActivity = StageActivity.activeStageActivity.get();
		if (stageActivity != null && !stageActivity.isFinishing()) {
			stageActivity.finish();
		}
	}

	public static void finishTestWithResult(TestResult testResult) {
		StageActivity stageActivity = StageActivity.activeStageActivity.get();
		if (stageActivity != null && !stageActivity.isFinishing()) {
			Intent resultIntent = new Intent();
			resultIntent.putExtra(TEST_RESULT_MESSAGE, testResult.getMessage());
			stageActivity.setResult(testResult.getResultCode(), resultIntent);
			stageActivity.finish();
		}
	}
}
