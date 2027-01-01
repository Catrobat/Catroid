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

package org.catrobat.catroid.cast;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.RelativeLayout;

import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20;
import com.google.android.gms.cast.CastDevice;
import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.CastRemoteDisplayLocalService;
import com.google.android.gms.common.api.Status;

import org.catrobat.catroid.ProjectManager;
import org.catrobat.catroid.R;
import org.catrobat.catroid.common.Constants;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.bricks.CameraBrick;
import org.catrobat.catroid.content.bricks.ChooseCameraBrick;
import org.catrobat.catroid.content.bricks.FlashBrick;
import org.catrobat.catroid.formulaeditor.Sensors;
import org.catrobat.catroid.stage.StageActivity;
import org.catrobat.catroid.stage.StageListener;
import org.catrobat.catroid.ui.adapter.CastDevicesAdapter;
import org.catrobat.catroid.ui.dialogs.SelectCastDialog;
import org.catrobat.catroid.utils.ToastUtil;

import java.util.ArrayList;
import java.util.EnumMap;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.mediarouter.media.MediaRouteSelector;
import androidx.mediarouter.media.MediaRouter;

import static org.catrobat.catroid.common.Constants.CAST_IDLE_BACKGROUND_COLOR;

public final class CastManager {
	private static final String TAG = CastManager.class.getSimpleName();
	private static final CastManager INSTANCE = new CastManager();
	private final ArrayList<MediaRouter.RouteInfo> routeInfos = new ArrayList<MediaRouter.RouteInfo>();
	private StageActivity gamepadActivity;
	private EnumMap<Sensors, Boolean> isGamepadButtonPressed = new EnumMap<>(Sensors.class);
	private MediaRouter mediaRouter;
	private MediaRouteSelector mediaRouteSelector;
	private MyMediaRouterCallback callback;
	private ArrayAdapter<MediaRouter.RouteInfo> deviceAdapter;
	private CastDevice selectedDevice;
	private GLSurfaceView20 stageViewDisplayedOnCast;
	private AppCompatActivity initializingActivity;
	private RelativeLayout remoteLayout;
	private RelativeLayout pausedView = null;
	private MenuItem castButton;
	private final Handler connectionHandler = new Handler(Looper.getMainLooper());
	private Runnable connectionTimeout;
	private int connectionAttempt;
	// The Cast SDK keeps only a weak reference to the session callbacks.
	private CastRemoteDisplayLocalService.Callbacks sessionCallbacks;

	public static ArrayList<Class<?>> unsupportedBricks = new ArrayList<Class<?>>() {
		{
			add(CameraBrick.class);
			add(ChooseCameraBrick.class);
			add(FlashBrick.class);
		}
	};

	private CastManager() {
		isGamepadButtonPressed.put(Sensors.GAMEPAD_A_PRESSED, false);
		isGamepadButtonPressed.put(Sensors.GAMEPAD_B_PRESSED, false);
		isGamepadButtonPressed.put(Sensors.GAMEPAD_LEFT_PRESSED, false);
		isGamepadButtonPressed.put(Sensors.GAMEPAD_RIGHT_PRESSED, false);
		isGamepadButtonPressed.put(Sensors.GAMEPAD_UP_PRESSED, false);
		isGamepadButtonPressed.put(Sensors.GAMEPAD_DOWN_PRESSED, false);
	}

	public static CastManager getInstance() {
		return INSTANCE;
	}

	public synchronized void initializeGamepadActivity(StageActivity gamepadActivity) { //TODO needs to be synced?
		this.gamepadActivity = gamepadActivity;
		initGamepadListeners();
	}

	private void updateCastButton() {
		if (castButton != null) {
			castButton.setIcon(isConnected() ? R.drawable.ic_cast_connected_white : R.drawable.ic_cast_white);
		}
	}

	private void updateCastButtonVisibility() {
		if (castButton != null) {
			castButton.setVisible(mediaRouter.isRouteAvailable(mediaRouteSelector,
					MediaRouter.AVAILABILITY_FLAG_REQUIRE_MATCH));
		}
	}

	public void startCastButtonAnimation() {
		if (castButton == null) {
			return;
		}
		int drawableId = R.drawable.animation_cast_button_connecting;
		castButton.setIcon(drawableId);
		Drawable icon = castButton.getIcon();
		if (icon instanceof AnimationDrawable) {
			((AnimationDrawable) icon).start();
		}
	}

	public synchronized boolean isConnected() {
		return remoteLayout != null;
	}

	public MediaRouter getMediaRouter() {
		return mediaRouter;
	}

	public ArrayAdapter<MediaRouter.RouteInfo> getDeviceAdapter() {
		return deviceAdapter;
	}

	public ArrayList<MediaRouter.RouteInfo> getRouteInfos() {
		return routeInfos;
	}

	public synchronized boolean isButtonPressed(Sensors btnSensor) {
		return isGamepadButtonPressed.get(btnSensor);
	}

	public synchronized void setButtonPress(Sensors btn, boolean b) {
		isGamepadButtonPressed.put(btn, b);
	}

	public CastDevice getSelectedDevice() {
		return selectedDevice;
	}

	public synchronized void initializeCast(AppCompatActivity activity) {

		initializingActivity = activity;

		if (mediaRouter != null) {
			return;
		}
		deviceAdapter = new CastDevicesAdapter(activity, R.layout.fragment_cast_device_list_item, routeInfos);
		mediaRouter = MediaRouter.getInstance(activity.getApplicationContext());
		mediaRouteSelector = new MediaRouteSelector.Builder()
				.addControlCategory(CastMediaControlIntent.categoryForCast(Constants.REMOTE_DISPLAY_APP_ID))
				.build();
		setCallback();
	}

	public synchronized void setCallback() {
		setCallback(MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY);
	}

	public synchronized void setCallback(int callbackFlag) {
		if (callback == null) {
			callback = new MyMediaRouterCallback();
		}
		mediaRouter.addCallback(mediaRouteSelector, callback, callbackFlag);
	}

	public void openDeviceSelectorOrDisconnectDialog() {
		openDeviceSelectorOrDisconnectDialog(initializingActivity);
	}

	private void initGamepadListeners() {

		View.OnClickListener pauseButtonListener = new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
				gamepadActivity.onBackPressed();
			}
		};

		gamepadActivity.findViewById(R.id.gamepadPauseButton).setOnClickListener(pauseButtonListener);

		View.OnTouchListener otl = new View.OnTouchListener() {
			@Override
			public boolean onTouch(View v, MotionEvent event) {
				handleGamepadTouch((ImageButton) v, event);
				return true;
			}
		};

		ImageButton[] gamepadButtons = {

				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonA),
				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonB),
				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonUp),
				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonDown),
				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonLeft),
				(ImageButton) gamepadActivity.findViewById(R.id.gamepadButtonRight)
		};

		for (ImageButton btn : gamepadButtons) {
			btn.setOnTouchListener(otl);
		}
	}

	private synchronized void handleGamepadTouch(ImageButton button, MotionEvent event) {

		if (event.getAction() != MotionEvent.ACTION_DOWN && event.getAction() != MotionEvent.ACTION_UP
				&& event.getAction() != MotionEvent.ACTION_CANCEL) {
			return;
		}

		if (gamepadActivity == null) {
			return;
		}

		boolean isActionDown = (event.getAction() == MotionEvent.ACTION_DOWN);

		Sensors buttonPressed;
		String buttonPressedName;
		switch (button.getId()) {
			case R.id.gamepadButtonA:
				button.setImageResource(isActionDown ? R.drawable.gamepad_button_a_pressed : R.drawable.gamepad_button_a);
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_A);
				buttonPressed = Sensors.GAMEPAD_A_PRESSED;
				break;
			case R.id.gamepadButtonB:
				button.setImageResource(isActionDown ? R.drawable.gamepad_button_b_pressed : R.drawable.gamepad_button_b);
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_B);
				buttonPressed = Sensors.GAMEPAD_B_PRESSED;
				break;
			case R.id.gamepadButtonUp:
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_up);
				buttonPressed = Sensors.GAMEPAD_UP_PRESSED;
				break;
			case R.id.gamepadButtonDown:
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_down);
				buttonPressed = Sensors.GAMEPAD_DOWN_PRESSED;
				break;
			case R.id.gamepadButtonLeft:
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_left);
				buttonPressed = Sensors.GAMEPAD_LEFT_PRESSED;
				break;
			case R.id.gamepadButtonRight:
				buttonPressedName = gamepadActivity.getString(R.string.cast_gamepad_right);
				buttonPressed = Sensors.GAMEPAD_RIGHT_PRESSED;
				break;
			default:
				throw new IllegalArgumentException("Unknown button pressed");
		}
		setButtonPress(buttonPressed, isActionDown);

		if (isActionDown) {
			// Input can arrive before the first frame. Dispatch it after the GL thread creates the scene.
			StageListener listener = (StageListener) gamepadActivity.getApplicationListener();
			gamepadActivity.postRunnable(() -> listener.gamepadPressed(buttonPressedName));
			button.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
		}
	}

	public synchronized void addStageViewToLayout(GLSurfaceView20 stageView) {
		stageViewDisplayedOnCast = stageView;
		remoteLayout.setBackgroundColor(ContextCompat.getColor(remoteLayout.getContext(), android.R.color.white));
		remoteLayout.removeAllViews();
		// The pause screen of an older stage is removed too, so the next pause adds a new one.
		pausedView = null;
		Project project = ProjectManager.getInstance().getCurrentProject();
		// Size the actual rendering buffer. Android delivers surfaceChanged once the surface is ready.
		stageView.getHolder().setFixedSize(project.getXmlHeader().getVirtualScreenWidth(),
				project.getXmlHeader().getVirtualScreenHeight());
		remoteLayout.addView(stageViewDisplayedOnCast, new RelativeLayout.LayoutParams(
				RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
	}

	public synchronized boolean currentlyConnecting() {
		return !isConnected() && selectedDevice != null;
	}

	public synchronized void openDeviceSelectorOrDisconnectDialog(AppCompatActivity activity) {
		SelectCastDialog dialog = new SelectCastDialog();
		dialog.show(activity.getSupportFragmentManager(), SelectCastDialog.TAG);
	}

	public synchronized void setCastButton(MenuItem castButton) {
		this.castButton = castButton;
		updateCastButtonVisibility();
		updateCastButton();
	}

	public void selectRoute(MediaRouter.RouteInfo routeInfo) {
		mediaRouter.selectRoute(routeInfo);
	}

	synchronized void setRemoteLayout(RelativeLayout remoteLayout) {
		this.remoteLayout = remoteLayout;
		cancelConnectionTimeout();
		updateCastButton();
	}

	public synchronized void setRemoteLayoutToPauseScreen() {
		if (remoteLayout != null) {
			if (pausedView == null) {
				pausedView = (RelativeLayout) LayoutInflater.from(remoteLayout.getContext())
						.inflate(R.layout.cast_pause_screen, remoteLayout, false);
				remoteLayout.addView(pausedView, RelativeLayout.LayoutParams.MATCH_PARENT,
						RelativeLayout.LayoutParams.MATCH_PARENT);
				pausedView.setBackgroundColor(CAST_IDLE_BACKGROUND_COLOR);
			}
			pausedView.setVisibility(View.VISIBLE);
		}
	}

	public synchronized void resumeRemoteLayoutFromPauseScreen() {
		if (remoteLayout != null && pausedView != null) {
			pausedView.setVisibility(View.GONE);
		}
	}

	public synchronized void onStageDestroyed() {
		if (remoteLayout != null) {
			remoteLayout.removeAllViews();
			remoteLayout.setBackgroundResource(R.drawable.idle_screen_1);
		}
		stageViewDisplayedOnCast = null;
		pausedView = null;
		gamepadActivity = null;
		releaseGamepadButtons();
	}

	private void releaseGamepadButtons() {
		isGamepadButtonPressed.replaceAll((sensor, pressed) -> false);
	}

	private void cancelConnectionTimeout() {
		if (connectionTimeout != null) {
			connectionHandler.removeCallbacks(connectionTimeout);
			connectionTimeout = null;
		}
	}

	void connectionFailed() {
		disconnect();
		ToastUtil.showError(initializingActivity, R.string.cast_error_not_connected_msg);
	}

	synchronized void disconnect() {
		connectionAttempt++;
		sessionCallbacks = null;
		StageActivity activity = gamepadActivity;
		boolean stageWasRunning = stageViewDisplayedOnCast != null;
		stageViewDisplayedOnCast = null;
		setRemoteLayout(null);
		selectedDevice = null;
		gamepadActivity = null;
		pausedView = null;
		releaseGamepadButtons();
		if (stageWasRunning && activity != null) {
			activity.finish();
		}
		CastRemoteDisplayLocalService.stopService();
		if (mediaRouter != null && mediaRouter.getSelectedRoute().matchesSelector(mediaRouteSelector)) {
			mediaRouter.unselect(MediaRouter.UNSELECT_REASON_STOPPED);
		}
	}

	private class MyMediaRouterCallback extends MediaRouter.Callback {

		@Override
		public void onRouteAdded(MediaRouter router, MediaRouter.RouteInfo info) {
			// Add route to list of discovered routes
			synchronized (this) {
				for (int i = 0; i < routeInfos.size(); i++) {
					MediaRouter.RouteInfo routeInfo = routeInfos.get(i);
					if (routeInfo.equals(info)) {
						routeInfos.remove(i);
					}
				}
				routeInfos.add(info);
				updateCastButtonVisibility();
				deviceAdapter.notifyDataSetChanged();
			}
		}

		@Override
		public void onRouteRemoved(MediaRouter router, MediaRouter.RouteInfo info) {
			// Remove route from list of routes
			synchronized (this) {
				for (int i = 0; i < routeInfos.size(); i++) {
					MediaRouter.RouteInfo routeInfo = routeInfos.get(i);
					if (routeInfo.equals(info)) {
						routeInfos.remove(i);
						updateCastButtonVisibility();
						deviceAdapter.notifyDataSetChanged();
					}
				}
			}
		}

		@Override
		public void onRouteSelected(MediaRouter router, MediaRouter.RouteInfo info) {
			synchronized (this) {
				CastDevice device = CastDevice.getFromBundle(info.getExtras());
				if (device == null) {
					updateCastButton();
					return;
				}
				selectedDevice = device;
				cancelConnectionTimeout();
				final int attempt = ++connectionAttempt;
				connectionTimeout = () -> {
					if (attempt == connectionAttempt && currentlyConnecting()) {
						disconnect();
						ToastUtil.showError(initializingActivity, R.string.cast_connection_timout_msg);
					}
				};
				connectionHandler.postDelayed(connectionTimeout, Constants.CAST_CONNECTION_TIMEOUT);
				try {
					startCastService(initializingActivity, attempt);
				} catch (IllegalArgumentException | IllegalStateException | SecurityException exception) {
					Log.e(TAG, "Could not start the Cast session", exception);
					connectionFailed();
				}
			}
		}

		@Override
		public void onRouteUnselected(MediaRouter router, MediaRouter.RouteInfo info) {
			if (selectedDevice != null || isConnected()) {
				disconnect();
			}
		}

		public void startCastService(final AppCompatActivity activity, final int attempt) {
			Intent intent = new Intent(activity, activity.getClass());
			intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
			PendingIntent notificationPendingIntent = PendingIntent.getActivity(
					activity, 0, intent, PendingIntent.FLAG_IMMUTABLE);

			CastRemoteDisplayLocalService.NotificationSettings settings = new CastRemoteDisplayLocalService
					.NotificationSettings.Builder()
					.setNotificationPendingIntent(notificationPendingIntent).build();

			sessionCallbacks = new CastRemoteDisplayLocalService.Callbacks() {

				@Override
				public void onServiceCreated(CastRemoteDisplayLocalService castRemoteDisplayLocalService) {
				}

				@Override
				public void onRemoteDisplaySessionStarted(
						CastRemoteDisplayLocalService service) {
				}

				@Override
				public void onRemoteDisplayMuteStateChanged(boolean isMuted) {
					// StageActivity manages project playback when the app enters or leaves the background.
				}

				@Override
				public void onRemoteDisplaySessionError(Status errorReason) {
					if (attempt == connectionAttempt) {
						Log.e(TAG, "Cast session failed: " + errorReason);
						connectionFailed();
					}
				}

				@Override
				public void onRemoteDisplaySessionEnded(CastRemoteDisplayLocalService castRemoteDisplayLocalService) {
					if (attempt == connectionAttempt) {
						disconnect();
					}
				}
			};

			CastRemoteDisplayLocalService.startService(activity, CastService.class,
					Constants.REMOTE_DISPLAY_APP_ID, selectedDevice, settings, sessionCallbacks);
		}
	}
}
