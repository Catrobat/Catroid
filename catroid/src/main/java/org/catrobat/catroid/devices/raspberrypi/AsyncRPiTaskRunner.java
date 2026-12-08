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
package org.catrobat.catroid.devices.raspberrypi;

import android.os.AsyncTask;
import android.util.Log;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

public class AsyncRPiTaskRunner {

	private static final String TAG = AsyncRPiTaskRunner.class.getSimpleName();
	private static final int CONNECT_TIMEOUT_MS = 2000;

	private boolean connected;

	private RPiSocketConnection connection = new RPiSocketConnection();

	public boolean connect(String host, int port) {
		return connect(host, port, null);
	}

	public boolean connect(String host, int port, Thread previousDisconnect) {
		AsyncConnectTask task = new AsyncConnectTask(connection, host, port, previousDisconnect);
		try {
			connected = task.execute().get(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
		} catch (InterruptedException interrupted) {
			task.cancel(true);
			Thread.currentThread().interrupt();
			return false;
		} catch (Exception e) {
			task.cancel(true);
			Log.e(TAG, "RPi connecting took too long" + e);
			return false;
		}

		return true;
	}

	public RPiSocketConnection getConnection() {
		return connection;
	}

	public void disconnect() {
		if (connected) {
			new AsyncDisconnectTask(connection).execute();
		}
	}

	private static class AsyncConnectTask extends AsyncTask<Void, Void, Boolean> {
		private RPiSocketConnection connection;
		private String host;
		private int port;
		private final Thread previousDisconnect;

		AsyncConnectTask(RPiSocketConnection connection, String host, int port, Thread previousDisconnect) {
			this.connection = connection;
			this.host = host;
			this.port = port;
			this.previousDisconnect = previousDisconnect;
		}

		@Override
		protected Boolean doInBackground(Void... args) {
			try {
				// The Pi serves one client. The caller's timeout also bounds this wait.
				if (previousDisconnect != null) {
					previousDisconnect.join();
				}
				if (isCancelled()) {
					return false;
				}
				connection.connect(host, port);

				for (Integer pin : RaspberryPiService.getInstance().getPinInterrupts()) {
					connection.activatePinInterrupt(pin);
				}
				return true;
			} catch (InterruptedException e) {
				// The caller timed out and cancelled this task, so it does not connect any more.
				Thread.currentThread().interrupt();
			} catch (UnknownHostException e) {
				Log.e(TAG, "RPi: Host not found!");
			} catch (ConnectException e) {
				Log.e(TAG, "RPi: Could not connect!");
			} catch (SocketTimeoutException e) {
				Log.e(TAG, "RPi: Connection timeout!");
			} catch (Exception e) {
				Log.e(TAG, "Exception during connect: " + e);
			}
			return false;
		}

		@Override
		protected void onCancelled(Boolean result) {
			// A handshake already in socket I/O may finish after the caller times out.
			new AsyncDisconnectTask(connection).executeOnExecutor(THREAD_POOL_EXECUTOR);
		}
	}

	private static class AsyncDisconnectTask extends AsyncTask<Void, Void, Void> {
		private RPiSocketConnection connection;

		AsyncDisconnectTask(RPiSocketConnection connection) {
			this.connection = connection;
		}

		@Override
		protected Void doInBackground(Void... voids) {
			try {
				connection.disconnect();
			} catch (Exception e) {
				Log.e(TAG, "RPi: Exception during disconnect " + e);
			}
			return null;
		}
	}
}
