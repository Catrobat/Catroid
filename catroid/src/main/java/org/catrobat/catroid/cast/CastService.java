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
package org.catrobat.catroid.cast;

import android.content.Context;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import android.widget.RelativeLayout;

import com.google.android.gms.cast.CastPresentation;
import com.google.android.gms.cast.CastRemoteDisplayLocalService;

import org.catrobat.catroid.R;

public class CastService extends CastRemoteDisplayLocalService {

	private static final String TAG = CastService.class.getSimpleName();
	private FirstScreenPresentation presentation;

	@Override
	public void onCreatePresentation(Display display) {
		createPresentation(display);
	}

	@Override
	public void onDismissPresentation() {
		dismissPresentation();
	}

	private void dismissPresentation() {
		if (presentation != null) {
			presentation.dismiss();
			presentation = null;
		}
	}

	public void createPresentation(Display display) {
		dismissPresentation();
		try {
			presentation = new FirstScreenPresentation(this, display);
			presentation.show();
			CastManager.getInstance().setRemoteLayout(presentation.layout);
		} catch (WindowManager.InvalidDisplayException | WindowManager.BadTokenException
				| IllegalArgumentException exception) {
			Log.e(TAG, "Could not show the Cast presentation", exception);
			dismissPresentation();
			CastManager.getInstance().connectionFailed();
		}
	}

	public static class FirstScreenPresentation extends CastPresentation {
		final RelativeLayout layout;

		public FirstScreenPresentation(Context serviceContext, Display display) {
			super(serviceContext, display);
			layout = new RelativeLayout(getContext());
			layout.setBackgroundResource(R.drawable.idle_screen_1);
			setContentView(layout);
		}
	}
}
