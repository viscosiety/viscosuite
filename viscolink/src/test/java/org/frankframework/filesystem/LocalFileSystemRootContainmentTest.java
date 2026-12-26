/*
 * Copyright 2026 Viscosiety B.V.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.frankframework.filesystem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.frankframework.core.HasApplicationContext;

/**
 * Every folder and filename a configuration reaches through a {@code LocalFileSystemPipe} or
 * {@code LocalFileSystemSender} stays inside the configured {@code root} (frankframework/frankframework#12074).
 *
 * <p>Runs against the framework's own {@link LocalFileSystem}: until Frank!Framework 10.4.0 ViscoLink carried a
 * patched copy of that class. The test stays because {@code FileSystemActor.determineFilename} falls back to the input
 * message when neither the {@code filename} attribute nor the {@code filename} parameter is set, which puts the path
 * under the control of whoever sends the message. If a bump turns it red, the framework stopped confining paths.
 */
class LocalFileSystemRootContainmentTest {

	@TempDir
	Path base;

	private Path root;
	private Path outside;
	private LocalFileSystem fileSystem;

	@BeforeEach
	void setUp() throws Exception {
		root = Files.createDirectories(base.resolve("root"));
		outside = Files.createDirectories(base.resolve("outside"));

		fileSystem = new LocalFileSystem(owner());
		fileSystem.setRoot(root.toAbsolutePath().toString());
	}

	private void open(LocalFileSystem fs) throws Exception {
		fs.configure();
		fs.open();
	}

	private static HasApplicationContext owner() {
		return mock(HasApplicationContext.class);
	}

	/** Nothing has to be switched on. */
	@Test
	void containmentIsOnWithoutAnyConfiguration() throws Exception {
		open(fileSystem);

		assertThrows(FileSystemException.class, () -> fileSystem.toFile("../outside/nope.txt"));
	}

	@Nested
	class WhenPathsOutsideRootAreRejected {

		@BeforeEach
		void setUp() throws Exception {
			open(fileSystem);
		}

		@Test
		void absoluteFilenameOutsideRootIsRejected() {
			String filename = outside.resolve("nope.txt").toAbsolutePath().toString();

			FileSystemException e = assertThrows(FileSystemException.class, () -> fileSystem.toFile(filename));
			assertTrue(e.getMessage().contains("outside the specified root"), e.getMessage());
		}

		@Test
		void parentTraversalIsRejected() {
			assertThrows(FileSystemException.class, () -> fileSystem.toFile("../outside/nope.txt"));
		}

		/** The folder parameter is prepended to the filename, so it escapes just as well. */
		@Test
		void parentTraversalViaFolderParameterIsRejected() {
			assertThrows(FileSystemException.class, () -> fileSystem.toFile("../outside", "nope.txt"));
		}

		@Test
		void readOutsideRootIsRejected() throws Exception {
			Files.writeString(outside.resolve("secret.txt"), "credentials");

			assertThrows(FileSystemException.class, () -> fileSystem.toFile("../outside/secret.txt"));
		}

		@Test
		void relativeFilenameInsideRootIsAllowed() throws Exception {
			Path resolved = fileSystem.toFile("sub/file.txt");

			assertTrue(resolved.toAbsolutePath().normalize().startsWith(root));
		}

		@Test
		void absoluteFilenameInsideRootIsAllowed() throws Exception {
			Path resolved = fileSystem.toFile(root.resolve("file.txt").toAbsolutePath().toString());

			assertEquals(root.resolve("file.txt"), resolved);
		}

		@Test
		void traversalThatStaysInsideRootIsAllowed() throws Exception {
			Path resolved = fileSystem.toFile("sub/../file.txt");

			assertTrue(resolved.toAbsolutePath().normalize().startsWith(root));
		}

		@Test
		void writeInsideRootIsAllowed() throws Exception {
			Path resolved = fileSystem.toFile("allowed.txt");
			try (ByteArrayInputStream in = new ByteArrayInputStream("payload".getBytes(StandardCharsets.UTF_8))) {
				fileSystem.createFile(resolved, in);
			}

			assertEquals("payload", Files.readString(root.resolve("allowed.txt")));
		}

		/**
		 * Regression guard for the framework's real-path fallback: a purely lexical check
		 * rejects valid paths when the root and the filename reach the same place through different
		 * symlinks, as /var and /private/var do on macOS, or a symlinked mount point does on Linux. The
		 * framework real-paths some derived names (rollover targets, {@code .tmp-} staging files,
		 * inProcessFolder and errorFolder moves) while {@code root} keeps the symlinked form. Dropping the
		 * fallback broke 19 existing framework tests.
		 */
		@Test
		void rootReachedThroughASymlinkStillContainsItsFiles() throws Exception {
			LocalFileSystem viaLink = fileSystemRootedAt(Files.createSymbolicLink(base.resolve("link-to-root"), root));

			Path resolved = viaLink.toFile(root.resolve("real-path-file.txt").toAbsolutePath().toString());

			assertEquals(root.resolve("real-path-file.txt"), resolved);
		}

		/** The fallback must not become an escape hatch of its own. */
		@Test
		void symlinkedRootStillRejectsPathsOutsideIt() throws Exception {
			LocalFileSystem viaLink = fileSystemRootedAt(Files.createSymbolicLink(base.resolve("link-to-root-2"), root));

			assertThrows(FileSystemException.class, () -> viaLink.toFile("../outside/nope.txt"));
		}

		/** Unchanged upstream behaviour: with no root there is no boundary to enforce. */
		@Test
		void withoutRootAbsolutePathsRemainAllowed() throws Exception {
			LocalFileSystem noRoot = new LocalFileSystem(owner());
			open(noRoot);

			Path target = outside.resolve("no-root.txt").toAbsolutePath();

			assertEquals(target, noRoot.toFile(target.toString()));
		}

		private LocalFileSystem fileSystemRootedAt(Path newRoot) throws Exception {
			LocalFileSystem fs = new LocalFileSystem(owner());
			fs.setRoot(newRoot.toAbsolutePath().toString());
			open(fs);
			return fs;
		}
	}
}
