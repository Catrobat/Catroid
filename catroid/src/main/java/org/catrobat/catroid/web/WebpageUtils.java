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

package org.catrobat.catroid.web;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import static androidx.core.content.ContextCompat.startActivity;

public final class WebpageUtils {
	private WebpageUtils() {
	}

	private static final String REGEX_WIKI = "https://catrobat.org/docs/";

	public static void openWikiPage(Context context) {
		startActivity(context, new Intent(Intent.ACTION_VIEW,
				Uri.parse(REGEX_WIKI)), null);
	}

	public static void openDocumentationPage(Context context, String url) {
		String locale = context.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
		Uri localizedUrl = Uri.parse(url).buildUpon().appendQueryParameter("locale", locale).build();
		startActivity(context, new Intent(Intent.ACTION_VIEW, localizedUrl), null);
	}

	public static void openWebPage(Context context, String url) {
		startActivity(context, new Intent(Intent.ACTION_VIEW,
				Uri.parse(url)), null);
	}
}
