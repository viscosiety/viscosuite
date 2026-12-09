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

package com.viscosiety.viscorunner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** scripts/ThirdPartyNotices.java on fixture artifacts (no network, no real build). */
class ThirdPartyNoticesTest {

	static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();
	static final Path PROGRAM = REPO_ROOT.resolve("scripts/ThirdPartyNotices.java");

	record Run(int exit, String out, String err) {}

	static Run run(Path cwd, String... args) throws IOException, InterruptedException {
		List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), PROGRAM.toString()));
		cmd.addAll(List.of(args));
		Process p = new ProcessBuilder(cmd).directory(cwd.toFile()).start();
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
		return new Run(p.waitFor(), out.strip(), err.strip());
	}

	static byte[] zip(Map<String, byte[]> entries) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream z = new ZipOutputStream(bytes)) {
			for (var e : entries.entrySet()) { z.putNextEntry(new ZipEntry(e.getKey())); z.write(e.getValue()); z.closeEntry(); }
		}
		return bytes.toByteArray();
	}

	static byte[] s(String text) { return text.getBytes(StandardCharsets.UTF_8); }

	static String pom(String g, String a, String v, String licenceName, String parent) {
		String par = parent == null ? "" : "<parent>" + parent + "</parent>";
		String lic = licenceName == null ? "" : "<licenses><license><name>" + licenceName + "</name></license></licenses>";
		return "<project>" + par + "<groupId>" + g + "</groupId><artifactId>" + a + "</artifactId><version>" + v + "</version>" + lic + "</project>";
	}

	static byte[] jar(String g, String a, String v, String licenceName, Map<String, String> extra) throws IOException {
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/" + g + "/" + a + "/pom.properties", s("groupId=" + g + "\nartifactId=" + a + "\nversion=" + v + "\n"));
		m.put("META-INF/maven/" + g + "/" + a + "/pom.xml", s(pom(g, a, v, licenceName, null)));
		for (var e : extra.entrySet()) m.put(e.getKey(), s(e.getValue()));
		return zip(m);
	}

	/** A legal dir with the name table and texts for the ids the fixtures use. */
	static Path legal(Path dir, String overrides) throws IOException {
		Path l = Files.createDirectories(dir.resolve("legal/licences"));
		Files.writeString(dir.resolve("legal/licence-names.properties"),
				"the\\ apache\\ software\\ license,\\ version\\ 2.0=Apache-2.0\nmit\\ license=MIT\n");
		Files.writeString(dir.resolve("legal/third-party-overrides.properties"), overrides);
		Files.writeString(l.resolve("Apache-2.0.txt"), "APACHE TEXT\n");
		Files.writeString(l.resolve("MIT.txt"), "MIT TEXT\n");
		return dir.resolve("legal");
	}

	@Test
	void listsThirdPartyJarsSkipsOwnOnesAndCopiesNotices(@TempDir Path dir) throws Exception {
		Path war = dir.resolve("viscolink-1.0.0-SNAPSHOT.war");
		Files.write(war, zip(Map.of(
				"WEB-INF/lib/alpha-1.2.jar", jar("org.alpha", "alpha", "1.2", "The Apache Software License, Version 2.0",
						Map.of("META-INF/NOTICE", "Alpha\r\nCopyright Alpha people\n")),
				"WEB-INF/lib/beta-3.0.jar", jar("org.beta", "beta", "3.0", "MIT License",
						Map.of("META-INF/LICENSE.txt", "Copyright Beta\nMIT TEXT\n")),
				"WEB-INF/lib/own-1.0.0-SNAPSHOT.jar", jar("com.visco", "own", "1.0.0-SNAPSHOT", null, Map.of()))));
		Path out = dir.resolve("THIRD-PARTY-NOTICES.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "runtime=" + war);
		assertEquals(0, r.exit(), r.err());
		String md = Files.readString(out);
		assertTrue(md.contains("| org.alpha:alpha | 1.2 | Apache-2.0 |"), md);
		assertTrue(md.contains("| org.beta:beta | 3.0 | MIT |"), md);
		assertFalse(md.contains("com.visco:own"), md);
		assertTrue(md.contains("Alpha\nCopyright Alpha people"), md);
		assertTrue(md.contains("Copyright Beta"), md);
		assertTrue(md.contains("APACHE TEXT"), md);
		assertFalse(md.contains("SNAPSHOT"), md);
	}

	@Test
	void readsTheLicenceFromAParentPomInTheRepository(@TempDir Path dir) throws Exception {
		Path parentDir = Files.createDirectories(dir.resolve("m2/org/gamma/gamma-parent/7"));
		Files.writeString(parentDir.resolve("gamma-parent-7.pom"), pom("org.gamma", "gamma-parent", "7", "MIT License", null));
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/org.gamma/gamma/pom.properties", s("groupId=org.gamma\nartifactId=gamma\nversion=1.0\n"));
		m.put("META-INF/maven/org.gamma/gamma/pom.xml", s(pom("org.gamma", "gamma", "1.0", null,
				"<groupId>org.gamma</groupId><artifactId>gamma-parent</artifactId><version>7</version>")));
		Path libs = Files.createDirectories(dir.resolve("drivers"));
		Files.write(libs.resolve("gamma-1.0.jar"), zip(m));
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "runtime=" + libs);
		assertEquals(0, r.exit(), r.err());
		assertTrue(Files.readString(out).contains("| org.gamma:gamma | 1.0 | MIT |"));
	}

	@Test
	void namesEveryJarWithoutAKnownLicenceAndAcceptsAnOverride(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("delta-2.jar"), jar("org.delta", "delta", "2", "Weird Licence 9", Map.of()));
		Files.write(libs.resolve("bare-5.jar"), zip(Map.of("x/Y.class", s("x"))));
		Path out = dir.resolve("out.md");
		Run bad = run(dir, "--repo", dir.toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, bad.exit());
		assertTrue(bad.err().contains("org.delta:delta:2: unknown licence name \"Weird Licence 9\""), bad.err());
		assertTrue(bad.err().contains("bare-5.jar: no Maven metadata"), bad.err());
		Run ok = run(dir, "--repo", dir.toString(), "--legal", legal(dir, "org.delta\\:delta=MIT\nfile\\:bare-5.jar=Apache-2.0\n").toString(),
				"--out", out.toString(), "c=" + libs);
		assertEquals(0, ok.exit(), ok.err());
		String md = Files.readString(out);
		assertTrue(md.contains("| org.delta:delta | 2 | MIT |"), md);
		assertTrue(md.contains("| bare-5.jar | | Apache-2.0 |"), md);
	}

	@Test
	void failsWhenALicenceTextIsMissing(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("e-1.jar"), jar("org.e", "e", "1", "MIT License", Map.of()));
		Path legal = legal(dir, "");
		Files.delete(legal.resolve("licences/MIT.txt"));
		Run r = run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", dir.resolve("o.md").toString(), "c=" + libs);
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("no text for licence MIT: add legal/licences/MIT.txt"), r.err());
	}

	@Test
	void checkModeFailsOnADifferenceAndPassesOnTheSameFile(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("f-1.jar"), jar("org.f", "f", "1", "MIT License", Map.of()));
		Path legal = legal(dir, "");
		Path out = dir.resolve("o.md");
		assertEquals(0, run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", out.toString(), "c=" + libs).exit());
		assertEquals(0, run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", out.toString(), "--check", "c=" + libs).exit());
		Files.writeString(out, Files.readString(out) + "edited\n");
		Run r = run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", out.toString(), "--check", "c=" + libs);
		assertNotEquals(0, r.exit());
		assertTrue(r.err().contains("THIRD-PARTY-NOTICES.md is out of date"), r.err());
	}

	@Test
	void refusesADoctypeInAPom(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/org.x/x/pom.properties", s("groupId=org.x\nartifactId=x\nversion=1\n"));
		m.put("META-INF/maven/org.x/x/pom.xml", s("<!DOCTYPE p [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><project>&e;</project>"));
		Files.write(libs.resolve("x-1.jar"), zip(m));
		Run r = run(dir, "--repo", dir.toString(), "--legal", legal(dir, "").toString(), "--out", dir.resolve("o.md").toString(), "c=" + libs);
		assertEquals(1, r.exit());
		assertFalse(r.err().contains("root:"), r.err());
	}

	@Test
	void findsAJarWithoutMavenMetadataInTheRepositoryByItsFileName(@TempDir Path dir) throws Exception {
		Path pomDir = Files.createDirectories(dir.resolve("m2/org/eps/eps-core/4.2"));
		Files.writeString(pomDir.resolve("eps-core-4.2.pom"), pom("org.eps", "eps-core", "4.2", "MIT License", null));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		byte[] bytes = zip(Map.of("x/Y.class", s("x")));
		Files.write(libs.resolve("eps-core-4.2.jar"), bytes);
		Files.write(pomDir.resolve("eps-core-4.2.jar"), bytes);
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, r.exit(), r.err());
		assertTrue(Files.readString(out).contains("| org.eps:eps-core | 4.2 | MIT |"));
	}

	@Test
	void confirmsAClassifierJarAgainstTheRepositoryJarOfTheSameName(@TempDir Path dir) throws Exception {
		Path pomDir = Files.createDirectories(dir.resolve("m2/org/eps/eps-core/4.2"));
		Files.writeString(pomDir.resolve("eps-core-4.2.pom"), pom("org.eps", "eps-core", "4.2", "MIT License", null));
		byte[] bytes = zip(Map.of("x/Y.class", s("classified")));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("eps-core-4.2-jdk8.jar"), bytes);
		Files.write(pomDir.resolve("eps-core-4.2-jdk8.jar"), bytes);
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, r.exit(), r.err());
		assertTrue(Files.readString(out).contains("| org.eps:eps-core | 4.2 | MIT |"));
	}

	@Test
	void doesNotStripTwoSegmentsToFindAPom(@TempDir Path dir) throws Exception {
		Path pomDir = Files.createDirectories(dir.resolve("m2/org/eps/eps-core/4.2"));
		Files.writeString(pomDir.resolve("eps-core-4.2.pom"), pom("org.eps", "eps-core", "4.2", "MIT License", null));
		byte[] bytes = zip(Map.of("x/Y.class", s("two")));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("eps-core-4.2-a-b.jar"), bytes);
		Files.write(pomDir.resolve("eps-core-4.2-a-b.jar"), bytes);
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("eps-core-4.2-a-b.jar: no Maven metadata"), r.err());
	}

	@Test
	void failsWhenTheJarDiffersFromTheRepositoryJarOrIsMissingThere(@TempDir Path dir) throws Exception {
		Path pomDir = Files.createDirectories(dir.resolve("m2/org/eps/eps-core/4.2"));
		Files.writeString(pomDir.resolve("eps-core-4.2.pom"), pom("org.eps", "eps-core", "4.2", "MIT License", null));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("eps-core-4.2.jar"), zip(Map.of("x/Y.class", s("shipped"))));
		Path out = dir.resolve("out.md");
		Run missing = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, missing.exit());
		assertTrue(missing.err().contains("eps-core-4.2.jar: the Maven repository has no eps-core-4.2.jar"), missing.err());
		Files.write(pomDir.resolve("eps-core-4.2.jar"), zip(Map.of("x/Y.class", s("other"))));
		Run bad = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, bad.exit());
		assertTrue(bad.err().contains("eps-core-4.2.jar: differs from eps-core-4.2.jar in the Maven repository (SHA-1)"), bad.err());
	}

	@Test
	void listsTwoVersionsOfOneLibraryInTheSameComponent(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("zeta-1.0.jar"), jar("org.zeta", "zeta", "1.0", "MIT License", Map.of()));
		Files.write(libs.resolve("zeta-2.0.jar"), jar("org.zeta", "zeta", "2.0", "MIT License", Map.of()));
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, r.exit(), r.err());
		String md = Files.readString(out);
		assertTrue(md.contains("| org.zeta:zeta | 1.0 | MIT |"), md);
		assertTrue(md.contains("| org.zeta:zeta | 2.0 | MIT |"), md);
	}

	/** A jar that carries only another library's META-INF/maven (graphql-java bundles guava's). */
	static byte[] bundlingJar(Map<String, String> extra) throws IOException {
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/org.inner/inner/pom.properties", s("groupId=org.inner\nartifactId=inner\nversion=9\n"));
		m.put("META-INF/maven/org.inner/inner/pom.xml", s(pom("org.inner", "inner", "9", "MIT License", null)));
		m.put("x/Y.class", s("outer"));
		for (var e : extra.entrySet()) m.put(e.getKey(), s(e.getValue()));
		return zip(m);
	}

	@Test
	void listsTheJarItselfWhenItsMavenMetadataOnlyDescribesABundledLibrary(@TempDir Path dir) throws Exception {
		Path pomDir = Files.createDirectories(dir.resolve("m2/org/outer/outer/1.0"));
		Files.writeString(pomDir.resolve("outer-1.0.pom"), pom("org.outer", "outer", "1.0", "The Apache Software License, Version 2.0", null));
		byte[] bytes = bundlingJar(Map.of("NOTICE", "Outer notice"));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("outer-1.0.jar"), bytes);
		Files.write(pomDir.resolve("outer-1.0.jar"), bytes);
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, r.exit(), r.err());
		String md = Files.readString(out);
		assertTrue(md.contains("| org.outer:outer | 1.0 | Apache-2.0 |"), md);
		assertTrue(md.contains("| org.inner:inner | 9 | MIT |"), md);
		assertTrue(md.contains("### org.outer:outer\n\n```text\nOuter notice"), "texts are labelled with the jar's own library: " + md);
	}

	@Test
	void namesAJarWhoseMetadataOnlyDescribesABundledLibraryAndThatIsNotInTheRepository(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("outer-1.0.jar"), bundlingJar(Map.of()));
		Path out = dir.resolve("out.md");
		Run bad = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, bad.exit());
		assertTrue(bad.err().contains("outer-1.0.jar: its Maven metadata describes only libraries it bundles ([org.inner:inner:9])"), bad.err());
		Run ok = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "file\\:outer-1.0.jar=Apache-2.0\n").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, ok.exit(), ok.err());
		String md = Files.readString(out);
		assertTrue(md.contains("| outer-1.0.jar | | Apache-2.0 |"), md);
		assertTrue(md.contains("| org.inner:inner | 9 | MIT |"), md);
	}

	@Test
	void neverReadsParentPomsForABundledLibraryButDoesForTheJarItself(@TempDir Path dir) throws Exception {
		Path parentDir = Files.createDirectories(dir.resolve("m2/org/inner/inner-parent/1"));
		Files.writeString(parentDir.resolve("inner-parent-1.pom"), pom("org.inner", "inner-parent", "1", "MIT License", null));
		String parent = "<groupId>org.inner</groupId><artifactId>inner-parent</artifactId><version>1</version>";
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/org.host/host/pom.properties", s("groupId=org.host\nartifactId=host\nversion=2\n"));
		m.put("META-INF/maven/org.host/host/pom.xml", s(pom("org.host", "host", "2", null, parent)));
		m.put("META-INF/maven/org.inner/inner/pom.properties", s("groupId=org.inner\nartifactId=inner\nversion=9\n"));
		m.put("META-INF/maven/org.inner/inner/pom.xml", s(pom("org.inner", "inner", "9", null, parent)));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("host-2.jar"), zip(m));
		Path out = dir.resolve("out.md");
		Run bad = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(1, bad.exit());
		assertTrue(bad.err().contains("org.inner:inner:9: bundled in host-2.jar; its embedded pom names no licence"), bad.err());
		assertFalse(bad.err().contains("org.host:host"), "the jar's own coordinate inherits from its parent: " + bad.err());
		Run ok = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "org.inner\\:inner=MIT\n").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, ok.exit(), ok.err());
		assertTrue(Files.readString(out).contains("| org.host:host | 2 | MIT |"));
	}

	@Test
	void keepsLicenceAndNoticeFilesFromAnywhereInTheJarButNotBinaries(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Map<String, String> extra = new LinkedHashMap<>();
		extra.put("notice.txt", "Root notice text");
		extra.put("licenses/LICENSE-Other.txt", "Nested licence text");
		extra.put("META-INF/licenses/org.x/y-1/META-INF/LICENSE", "Deep licence text");
		extra.put("org/x/License.class", "class licence");
		Files.write(libs.resolve("kappa-1.jar"), jar("org.kappa", "kappa", "1", "MIT License", extra));
		Map<String, byte[]> bin = new LinkedHashMap<>();
		bin.put("META-INF/maven/org.lam/lam/pom.properties", s("groupId=org.lam\nartifactId=lam\nversion=1\n"));
		bin.put("META-INF/maven/org.lam/lam/pom.xml", s(pom("org.lam", "lam", "1", "MIT License", null)));
		bin.put("x/LicenseService.class_other", new byte[] {'a', 0, 'b'});
		Files.write(libs.resolve("lam-1.jar"), zip(bin));
		Path out = dir.resolve("out.md");
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", out.toString(), "c=" + libs);
		assertEquals(0, r.exit(), r.err());
		String md = Files.readString(out);
		String notices = md.substring(md.indexOf("## NOTICE files shipped in the libraries"));
		String licences = md.substring(md.indexOf("## Licence files shipped in the libraries"), md.indexOf("## NOTICE files shipped in the libraries"));
		assertTrue(notices.contains("Root notice text"), md);
		assertTrue(licences.contains("Nested licence text"), md);
		assertTrue(licences.contains("Deep licence text"), md);
		assertFalse(md.contains("class licence"), md);
		assertFalse(md.contains("\u0000"), md);
		assertFalse(md.contains("### org.lam:lam"), md);
	}

	@Test
	void readsOnlyTheProjectsOwnLicencesNotOnesInPluginConfiguration(@TempDir Path dir) throws Exception {
		Map<String, byte[]> m = new LinkedHashMap<>();
		m.put("META-INF/maven/org.mu/mu/pom.properties", s("groupId=org.mu\nartifactId=mu\nversion=1\n"));
		m.put("META-INF/maven/org.mu/mu/pom.xml", s("<project><groupId>org.mu</groupId><artifactId>mu</artifactId><version>1</version>"
				+ "<build><plugins><plugin><configuration><licenses><license><name>MIT License</name></license></licenses>"
				+ "<parent>nonsense</parent></configuration></plugin></plugins></build></project>"));
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("mu-1.jar"), zip(m));
		Run r = run(dir, "--repo", dir.resolve("m2").toString(), "--legal", legal(dir, "").toString(), "--out", dir.resolve("o.md").toString(), "c=" + libs);
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("org.mu:mu:1: no licence in its pom"), r.err());
	}

	@Test
	void checkModeWritesTheRegeneratedFileAndCountsTheRows(@TempDir Path dir) throws Exception {
		Path libs = Files.createDirectories(dir.resolve("lib"));
		Files.write(libs.resolve("f-1.jar"), jar("org.f", "f", "1", "MIT License", Map.of()));
		Path legal = legal(dir, "");
		Path out = dir.resolve("o.md");
		assertEquals(0, run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", out.toString(), "c=" + libs).exit());
		String good = Files.readString(out);
		Files.writeString(out, good.replace("| org.f:f | 1 | MIT |", "| org.old:old | 0 | MIT |\n| org.gone:gone | 0 | MIT |"));
		Path regenerated = dir.resolve("target/sub/regen.md");
		Run r = run(dir, "--repo", dir.toString(), "--legal", legal.toString(), "--out", out.toString(), "--check", "--regenerated", regenerated.toString(), "c=" + libs);
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("or download the job artifact viscorunner/target/THIRD-PARTY-NOTICES.md"), r.err());
		assertTrue(r.err().contains("1 table rows added, 2 removed"), r.err());
		assertTrue(r.err().contains("+ c | org.f:f | 1 | MIT |"), r.err());
		assertEquals(good, Files.readString(regenerated));
	}
}
