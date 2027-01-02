/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025  The Catrobat Team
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

package org.catrobat.catroid.test.io;

import org.catrobat.catroid.io.StorageOperations;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

public class StorageOperationsDirectoryCopyTest {
	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void rejectsCopyOntoSourceBeforeCreatingDirectories() throws IOException {
		File source = temporaryFolder.newFolder("project");
		assertRejectedBeforeMutation(source, source);
	}

	@Test
	public void rejectsCopyIntoSourceBeforeCreatingDirectories() throws IOException {
		File source = temporaryFolder.newFolder("project");
		assertRejectedBeforeMutation(source, new File(source, "copy"));
	}

	@Test
	public void rejectsCanonicalAliasOfSource() throws IOException {
		File source = temporaryFolder.newFolder("project");
		assertRejectedBeforeMutation(source, new File(source, "."));
	}

	@Test
	public void rejectsDestinationThroughSymbolicLinkToSource() throws IOException {
		File source = temporaryFolder.newFolder("project");
		File alias = new File(temporaryFolder.getRoot(), "alias");
		Files.createSymbolicLink(alias.toPath(), source.toPath());
		assertRejectedBeforeMutation(source, new File(alias, "copy"));
	}

	@Test
	public void copiesNestedFilesToSiblingWithSameNamePrefix() throws IOException {
		File source = temporaryFolder.newFolder("project");
		File nested = new File(source, "scene");
		Files.createDirectory(nested.toPath());
		Files.write(new File(nested, "code.xml").toPath(), new byte[] {1, 2, 3});
		File destination = new File(temporaryFolder.getRoot(), "project-copy");

		StorageOperations.copyDir(source, destination);

		assertArrayEquals(new byte[] {1, 2, 3},
				Files.readAllBytes(new File(destination, "scene/code.xml").toPath()));
	}

	private void assertRejectedBeforeMutation(File source, File destination) {
		File guardedDestination = new File(destination.getPath()) {
			private static final long serialVersionUID = 1L;

			@Override
			public boolean mkdir() {
				throw new AssertionError("Overlapping copies must be rejected before mkdir");
			}
		};
		assertThrows(IOException.class, () -> StorageOperations.copyDir(source, guardedDestination));
	}
}
