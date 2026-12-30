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

package org.catrobat.catroid.sensing;

import android.graphics.PointF;

import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.Polygon;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;

import org.catrobat.catroid.common.Constants;
import org.catrobat.catroid.content.Look;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Scene;
import org.catrobat.catroid.content.Sprite;

import java.util.ArrayList;

public final class CollisionDetection {

	private CollisionDetection() {
	}

	public static boolean checkCollisionBetweenLooks(Look firstLook, Look secondLook) {

		if (!firstLook.isVisible() || !firstLook.isLookVisible() || !secondLook.isVisible() || !secondLook.isLookVisible()) {
			return false;
		}

		if (!firstLook.getHitbox().overlaps(secondLook.getHitbox())) {
			return false;
		}

		return checkCollisionBetweenPolygons(firstLook.getCurrentCollisionPolygon(),
				secondLook.getCurrentCollisionPolygon());
	}

	public static boolean checkCollisionBetweenPolygons(Polygon[] first, Polygon[] second) {
		Rectangle[] firstBoxes = createBoundingBoxesOfCollisionPolygons(first);
		Rectangle[] secondBoxes = createBoundingBoxesOfCollisionPolygons(second);

		for (int firstIndex = 0; firstIndex < first.length; firstIndex++) {
			for (int secondIndex = 0; secondIndex < second.length; secondIndex++) {
				if (firstBoxes[firstIndex].overlaps(secondBoxes[secondIndex])
						&& intersectPolygons(first[firstIndex], second[secondIndex])) {
					return true;
				}
			}
		}
		return checkCollisionForPolygonsInPolygons(first, second);
	}

	private static Rectangle[] createBoundingBoxesOfCollisionPolygons(Polygon[] polygons) {
		Rectangle[] boundingBoxes = new Rectangle[polygons.length];
		for (int i = 0; i < polygons.length; i++) {
			boundingBoxes[i] = polygons[i].getBoundingRectangle();
		}
		return boundingBoxes;
	}

	public static boolean intersectPolygons(Polygon first, Polygon second) {
		float[] firstVertices = first.getTransformedVertices();
		int firstLength = firstVertices.length;
		Vector2 v1 = new Vector2();
		Vector2 v2 = new Vector2();

		for (int firstIndex = 0; firstIndex < firstLength; firstIndex += 2) {
			v1.x = firstVertices[firstIndex];
			v1.y = firstVertices[firstIndex + 1];
			v2.x = firstVertices[(firstIndex + 2) % firstLength];
			v2.y = firstVertices[(firstIndex + 3) % firstLength];

			if (Intersector.intersectSegmentPolygon(v1, v2, second)) {
				return true;
			}
		}
		return false;
	}

	public static boolean checkCollisionForPolygonsInPolygons(Polygon[] first, Polygon[] second) {
		for (Polygon firstPolygon : first) {
			int containedIn = 0;
			for (Polygon secondPolygon : second) {
				if (secondPolygon.contains(firstPolygon.getTransformedVertices()[0], firstPolygon.getTransformedVertices()[1])) {
					containedIn++;
				}
			}
			if (containedIn % 2 != 0) {
				return true;
			}
		}

		for (Polygon secondPolygon : second) {
			int containedIn = 0;
			for (Polygon firstPolygon : first) {
				if (firstPolygon.contains(secondPolygon.getTransformedVertices()[0], secondPolygon.getTransformedVertices()[1])) {
					containedIn++;
				}
			}
			if (containedIn % 2 != 0) {
				return true;
			}
		}
		return false;
	}

	public static String getSecondSpriteNameFromCollisionFormulaString(String formula, Project currentProject) {

		int indexOfSpriteInFormula = formula.length();
		for (Scene scene : currentProject.getSceneList()) {
			for (Sprite sprite : scene.getSpriteList()) {
				int index = formula.lastIndexOf(sprite.getName());
				if (index > 0 && index + sprite.getName().length() == formula.length() && index
						< indexOfSpriteInFormula) {
					indexOfSpriteInFormula = index;
				}
			}
		}
		if (indexOfSpriteInFormula >= formula.length()) {
			return null;
		}
		String secondSpriteName = formula.substring(indexOfSpriteInFormula);
		return secondSpriteName;
	}

	public static boolean collidesWithEdge(Polygon[] currentCollisionPolygon, Rectangle screen) {
		Vector2 firstPoint = new Vector2();
		Vector2 secondPoint = new Vector2();
		//check if any line of the collision polygons intersects with the screen boundary
		for (Polygon polygon : currentCollisionPolygon) {
			float[] transformedVertices = polygon.getTransformedVertices();
			for (int i = 0; i < transformedVertices.length - 4; i += 2) {
				firstPoint.set(transformedVertices[i], transformedVertices[i + 1]);
				secondPoint.set(transformedVertices[i + 2], transformedVertices[i + 3]);

				//if the line crosses the screen boarder, a collision is detected
				if (screen.contains(firstPoint) ^ screen.contains(secondPoint)) {
					return true;
				}
			}
		}
		return false;
	}

	public static double collidesWithFinger(Polygon[] currentCollisionPolygon, ArrayList<PointF> touchingPoints) {
		return collidesWithFinger(currentCollisionPolygon, touchingPoints, 1f, 1f);
	}

	public static double collidesWithFinger(Polygon[] polygons, ArrayList<PointF> touchingPoints,
			float scaleX, float scaleY) {
		float radius = Constants.COLLISION_WITH_FINGER_TOUCH_RADIUS;
		float radiusX = radius / scaleX;
		float radiusY = radius / scaleY;
		Vector2 start = new Vector2();
		Vector2 end = new Vector2();
		Vector2 center = new Vector2();

		for (PointF point : touchingPoints) {
			center.set(point.x * scaleX, point.y * scaleY);
			int containedIn = 0;
			for (Polygon polygon : polygons) {
				Rectangle bounds = polygon.getBoundingRectangle();
				if (point.x < bounds.x - radiusX || point.x > bounds.x + bounds.width + radiusX
						|| point.y < bounds.y - radiusY || point.y > bounds.y + bounds.height + radiusY) {
					continue;
				}

				// Test in screen pixels so the finger stays circular even when the stage is stretched.
				float[] vertices = polygon.getTransformedVertices();
				int last = vertices.length - 2;
				start.set(vertices[last] * scaleX, vertices[last + 1] * scaleY);
				for (int i = 0; i < vertices.length; i += 2) {
					end.set(vertices[i] * scaleX, vertices[i + 1] * scaleY);
					if (Intersector.intersectSegmentCircle(start, end, center, radius * radius)) {
						return 1d;
					}
					start.set(end);
				}
				if (polygon.contains(point.x, point.y)) {
					containedIn++;
				}
			}
			// Nested polygons alternate between solid regions and transparent holes.
			if (containedIn % 2 != 0) {
				return 1d;
			}
		}
		return 0d;
	}
}
