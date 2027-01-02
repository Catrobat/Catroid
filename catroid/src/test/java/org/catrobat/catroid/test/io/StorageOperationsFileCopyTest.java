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

public class StorageOperationsFileCopyTest {
	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void copyingFileOntoItselfPreservesContents() throws IOException {
		File source = createSource();
		assertRejectedWithoutDataLoss(source, source);
	}

	@Test
	public void copyingOntoCanonicalAliasPreservesContents() throws IOException {
		File source = createSource();
		assertRejectedWithoutDataLoss(source, new File(source.getParentFile(), "./" + source.getName()));
	}

	@Test
	public void copyingOntoHardLinkPreservesContents() throws IOException {
		File source = createSource();
		File alias = new File(temporaryFolder.getRoot(), "alias");
		Files.createLink(alias.toPath(), source.toPath());
		assertRejectedWithoutDataLoss(source, alias);
	}

	@Test
	public void copyingOntoSymbolicLinkPreservesContents() throws IOException {
		File source = createSource();
		File alias = new File(temporaryFolder.getRoot(), "alias");
		Files.createSymbolicLink(alias.toPath(), source.toPath());
		assertRejectedWithoutDataLoss(source, alias);
	}

	@Test
	public void copyingToAnotherFileReplacesItsContents() throws IOException {
		File source = createSource();
		File destination = temporaryFolder.newFile("destination");
		Files.write(destination.toPath(), new byte[100]);
		StorageOperations.copyFile(source, destination);
		assertArrayEquals(Files.readAllBytes(source.toPath()), Files.readAllBytes(destination.toPath()));
	}

	private File createSource() throws IOException {
		File source = temporaryFolder.newFile("source");
		Files.write(source.toPath(), new byte[] {1, 2, 3});
		return source;
	}

	private void assertRejectedWithoutDataLoss(File source, File destination) throws IOException {
		byte[] original = Files.readAllBytes(source.toPath());
		assertThrows(IOException.class, () -> StorageOperations.transferData(source, destination));
		assertArrayEquals(original, Files.readAllBytes(source.toPath()));
	}
}
