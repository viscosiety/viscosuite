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

/*
 * Writes THIRD-PARTY-NOTICES.md from the BUILT artifacts (Foundry spec 2026-12-03
 * third-party-notices section 4). Run with `java scripts/ThirdPartyNotices.java`; JDK only, no network.
 */
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

public class ThirdPartyNotices {

	static final Set<String> OWN_GROUPS = Set.of("com.visco", "com.viscosiety");
	static final String STALE = "THIRD-PARTY-NOTICES.md is out of date; run sh scripts/third-party-notices.sh after a build and commit the result,"
		+ " or download the job artifact viscorunner/target/THIRD-PARTY-NOTICES.md.";

	record Coords(String group, String artifact, String version) {
		String ga() { return group + ":" + artifact; }
	}
	record Row(String name, String version, String licence) {}
	record JarInfo(String file, List<Coords> coords, Map<String, String> poms, Map<String, String> licenceFiles, Map<String, String> noticeFiles, String sha1) {}

	final Path repo;
	final Properties names = new Properties();
	final Properties overrides = new Properties();
	final Path licenceTexts;
	final List<String> problems = new ArrayList<>();
	/** component -> rows, sorted. */
	final Map<String, TreeMap<String, Row>> components = new LinkedHashMap<>();
	final TreeSet<String> usedIds = new TreeSet<>();
	/** text -> the jars it came from. */
	final TreeMap<String, TreeSet<String>> licenceFiles = new TreeMap<>();
	final TreeMap<String, TreeSet<String>> noticeFiles = new TreeMap<>();

	ThirdPartyNotices(Path repo, Path legal) throws IOException {
		this.repo = repo;
		try (var in = Files.newBufferedReader(legal.resolve("licence-names.properties"))) { names.load(in); }
		try (var in = Files.newBufferedReader(legal.resolve("third-party-overrides.properties"))) { overrides.load(in); }
		this.licenceTexts = legal.resolve("licences");
	}

	public static void main(String[] args) throws Exception {
		Path repo = null, legal = null, out = null, regenerated = null;
		boolean check = false;
		Map<String, Path> inputs = new LinkedHashMap<>();
		for (int i = 0; i < args.length; i++) {
			switch (args[i]) {
				case "--repo" -> repo = Path.of(args[++i]);
				case "--legal" -> legal = Path.of(args[++i]);
				case "--out" -> out = Path.of(args[++i]);
				case "--check" -> check = true;
				case "--regenerated" -> regenerated = Path.of(args[++i]);
				default -> {
					int eq = args[i].indexOf('=');
					if (eq <= 0) { System.err.println("third-party: bad argument " + args[i]); System.exit(2); }
					inputs.put(args[i].substring(0, eq), Path.of(args[i].substring(eq + 1)));
				}
			}
		}
		if (repo == null || legal == null || out == null || inputs.isEmpty()) {
			System.err.println("usage: ThirdPartyNotices --repo <m2> --legal <dir> --out <file> [--check [--regenerated <file>]] <component>=<path> ...");
			System.exit(2);
		}
		ThirdPartyNotices gen = new ThirdPartyNotices(repo, legal);
		for (var e : inputs.entrySet()) gen.component(e.getKey(), e.getValue());
		String md = gen.problems.isEmpty() ? gen.render() : null;
		if (!gen.problems.isEmpty()) {
			gen.problems.stream().sorted().distinct().forEach(p -> System.err.println("third-party: " + p));
			System.exit(1);
		}
		if (check) {
			String current = Files.exists(out) ? Files.readString(out) : "";
			if (!current.equals(md)) {
				System.err.println(STALE);
				if (regenerated != null) {
					if (regenerated.toAbsolutePath().getParent() != null) Files.createDirectories(regenerated.toAbsolutePath().getParent());
					Files.writeString(regenerated, md);
					List<String> before = tableRows(current), after = tableRows(md);
					List<String> added = after.stream().filter(r -> !before.contains(r)).toList();
					List<String> removed = before.stream().filter(r -> !after.contains(r)).toList();
					System.err.println("third-party: " + added.size() + " table rows added, " + removed.size() + " removed; the regenerated file is " + regenerated);
					added.stream().limit(40).forEach(r -> System.err.println("third-party: + " + r));
					removed.stream().limit(40).forEach(r -> System.err.println("third-party: - " + r));
				}
				System.exit(1);
			}
			return;
		}
		Files.writeString(out, md);
		System.out.println("third-party: wrote " + out);
	}

	/** The library rows of a rendered file, each prefixed with its component heading ("Runtime | a:b | 1 | MIT |"). */
	static List<String> tableRows(String md) {
		List<String> rows = new ArrayList<>();
		String component = "";
		for (String line : md.split("\n")) {
			if (line.startsWith("## ")) component = line.substring(3);
			else if (line.startsWith("| ") && !line.startsWith("| Library |")) rows.add(component + " " + line);
		}
		return rows;
	}

	/**
	 * The coordinate a jar's file name ("artifactId-version[-classifier].jar") says it is, among the coordinates
	 * its META-INF/maven describes; null when every one of them describes a library the jar only BUNDLES
	 * (graphql-java carries guava's and antlr's, never its own).
	 */
	static Coords ownOf(String file, List<Coords> coords) {
		String stem = file.endsWith(".jar") ? file.substring(0, file.length() - 4) : file;
		for (Coords c : coords) if (stem.equals(c.artifact() + "-" + c.version())) return c;
		for (Coords c : coords) if (stem.startsWith(c.artifact() + "-" + c.version() + "-")) return c;
		for (Coords c : coords) {
			// a snapshot jar is named with its timestamp: a-1.0-20261105.111401-3.jar for version 1.0-SNAPSHOT
			if (!c.version().endsWith("-SNAPSHOT")) continue;
			String base = c.artifact() + "-" + c.version().substring(0, c.version().length() - "SNAPSHOT".length());
			if (stem.startsWith(base) && stem.substring(base.length()).matches("\\d{8}\\.\\d{6}(-\\d+)?(-.+)?")) return c;
		}
		return null;
	}

	void component(String name, Path path) throws IOException {
		TreeMap<String, Row> rows = components.computeIfAbsent(name, k -> new TreeMap<>());
		for (JarInfo jar : jarsOf(path)) {
			Coords own = ownOf(jar.file(), jar.coords());
			Map<String, String> poms = new TreeMap<>(jar.poms());
			String fileId = overrides.getProperty("file:" + jar.file());
			if (own == null && fileId == null) {
				// no pom.properties describes this jar itself: look the jar up in the repository by its name
				JarInfo found = fromRepository(jar);
				if (found != null) {
					own = found.coords().getFirst();
					poms.put(own.ga(), found.poms().get(own.ga()));
				}
			}
			final Coords self = own;
			List<Coords> bundled = jar.coords().stream().filter(c -> !c.equals(self) && !OWN_GROUPS.contains(c.group())).toList();
			boolean thirdParty = false;
			if (own == null && fileId == null) {
				problems.add(jar.coords().isEmpty()
						? jar.file() + ": no Maven metadata; add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties"
						: jar.file() + ": its Maven metadata describes only libraries it bundles (" + jar.coords().stream().map(c -> c.ga() + ":" + c.version()).toList()
							+ ") and the Maven repository has no jar of that name; add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties");
			} else if (own == null) {
				rows.put(jar.file(), new Row(jar.file(), "", fileId));
				noteIds(fileId);
				thirdParty = true;
			} else if (!OWN_GROUPS.contains(own.group())) {
				String id = licenceOf(own, poms, jar.file(), true);
				if (id != null) {
					rows.put(own.ga() + ":" + own.version(), new Row(own.ga(), own.version(), id));
					noteIds(id);
				}
				thirdParty = true;
			}
			// a library bundled in a third-party jar gets its licence from the pom embedded there (or an override)
			// only: Maven never resolved it, so its parent poms need not be in the repository. One bundled in a jar
			// we built ourselves (the shaded shared library) was resolved by our own build, parents included.
			boolean builtHere = own != null && OWN_GROUPS.contains(own.group());
			for (Coords c : bundled) {
				String id = licenceOf(c, poms, jar.file(), builtHere);
				if (id == null) continue;
				rows.put(c.ga() + ":" + c.version(), new Row(c.ga(), c.version(), id));
				noteIds(id);
			}
			if (thirdParty || !bundled.isEmpty()) keepTexts(jar, own != null ? own.ga() : jar.file());
		}
	}

	/** pom file name without ".pom" ("spring-core-6.2.19") -> the pom files of the repository with that name. */
	TreeMap<String, List<Path>> repoPoms;

	/**
	 * A jar without embedded Maven metadata (Spring, Micrometer, ...) is looked up in the Maven repository by its
	 * file name: "artifact-version[-classifier].jar" names the pom "artifact-version.pom"; the group is the path.
	 */
	JarInfo fromRepository(JarInfo jar) throws IOException {
		if (repoPoms == null) {
			repoPoms = new TreeMap<>();
			if (Files.isDirectory(repo)) {
				try (Stream<Path> s = Files.walk(repo)) {
					for (Path p : s.filter(x -> x.getFileName().toString().endsWith(".pom")).toList()) {
						String n = p.getFileName().toString();
						repoPoms.computeIfAbsent(n.substring(0, n.length() - 4), k -> new ArrayList<>()).add(p);
					}
				}
			}
		}
		String key = jar.file().endsWith(".jar") ? jar.file().substring(0, jar.file().length() - 4) : jar.file();
		// the exact name first, then at most one trailing dash segment (a classifier), never further into the artifactId
		for (int strip = 0; strip <= 1; strip++) {
			List<Path> hits = repoPoms.get(key);
			if (hits != null) {
				if (hits.size() > 1) {
					problems.add(jar.file() + ": more than one pom in the Maven repository matches; add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties");
					return null;
				}
				Path pom = hits.getFirst();
				Path versionDir = pom.getParent(), artifactDir = versionDir.getParent();
				Path same = versionDir.resolve(jar.file());
				if (!Files.isRegularFile(same)) {
					problems.add(jar.file() + ": the Maven repository has no " + same.getFileName() + " to confirm it against; add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties");
					return null;
				}
				if (!jar.sha1().equals(sha1Hex(Files.readAllBytes(same)))) {
					problems.add(jar.file() + ": differs from " + same.getFileName() + " in the Maven repository (SHA-1); add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties");
					return null;
				}
				String group = repo.relativize(artifactDir.getParent()).toString().replace('/', '.');
				Coords c = new Coords(group, artifactDir.getFileName().toString(), versionDir.getFileName().toString());
				return new JarInfo(jar.file(), List.of(c), Map.of(c.ga(), Files.readString(pom)), jar.licenceFiles(), jar.noticeFiles(), jar.sha1());
			}
			int dash = key.lastIndexOf('-');
			if (dash <= 0) return null;
			key = key.substring(0, dash);
		}
		return null;
	}

	static String sha1Hex(byte[] bytes) {
		try {
			return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(bytes));
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	void keepTexts(JarInfo jar, String label) {
		jar.licenceFiles().values().forEach(t -> licenceFiles.computeIfAbsent(t, k -> new TreeSet<>()).add(label));
		jar.noticeFiles().values().forEach(t -> noticeFiles.computeIfAbsent(t, k -> new TreeSet<>()).add(label));
	}

	void noteIds(String expression) {
		for (String id : expression.replace("(", " ").replace(")", " ").split("\\s+(?:OR|AND|WITH)\\s+|\\s+")) {
			if (!id.isBlank()) usedIds.add(id.strip());
		}
	}

	/**
	 * The SPDX expression for one library: its override, else the licences of its pom. A jar's OWN coordinate
	 * (walkParents) may inherit them from parent poms in the Maven repository, because Maven resolved it; a
	 * bundled one is read from the pom embedded in the jar alone.
	 */
	String licenceOf(Coords c, Map<String, String> poms, String jarFile, boolean walkParents) {
		String override = overrides.getProperty(c.ga());
		if (override != null) return override;
		String pomXml = poms.get(c.ga());
		if (pomXml == null && !walkParents) {
			problems.add(c.ga() + ":" + c.version() + ": bundled in " + jarFile + " without its pom; override " + c.ga() + " in legal/third-party-overrides.properties");
			return null;
		}
		for (int depth = 0; pomXml != null && depth < 10; depth++) {
			Document doc = parse(pomXml, c);
			if (doc == null) return null;
			Element project = doc.getDocumentElement();
			List<String> ids = new ArrayList<>();
			for (Element l : children(child(project, "licenses"), "license")) {
				String name = text(l, "name"), url = text(l, "url");
				String id = name == null ? null : names.getProperty(name.strip().toLowerCase(Locale.ROOT));
				if (id == null && url != null) id = names.getProperty(url.strip().toLowerCase(Locale.ROOT));
				if (id == null) { problems.add(c.ga() + ":" + c.version() + ": unknown licence name \"" + (name == null ? url : name.strip()) + "\"; add it to legal/licence-names.properties or override " + c.ga()); return null; }
				if (!ids.contains(id)) ids.add(id);
			}
			if (!ids.isEmpty()) return ids.size() == 1 ? ids.getFirst() : "(" + String.join(" OR ", ids) + ")";
			Element parent = child(project, "parent");
			if (parent == null) break;
			if (!walkParents) {
				problems.add(c.ga() + ":" + c.version() + ": bundled in " + jarFile + "; its embedded pom names no licence (parent poms are not read for a bundled library); override " + c.ga() + " in legal/third-party-overrides.properties");
				return null;
			}
			String pg = text(parent, "groupId"), pa = text(parent, "artifactId"), pv = text(parent, "version");
			if (pg == null || pa == null || pv == null) break;
			Path p = repo.resolve(pg.strip().replace('.', '/')).resolve(pa.strip()).resolve(pv.strip()).resolve(pa.strip() + "-" + pv.strip() + ".pom");
			try { pomXml = Files.exists(p) ? Files.readString(p) : null; } catch (IOException e) { pomXml = null; }
			if (pomXml == null) { problems.add(c.ga() + ":" + c.version() + ": parent pom " + pg + ":" + pa + ":" + pv + " not in the Maven repository"); return null; }
		}
		problems.add(c.ga() + ":" + c.version() + ": no licence in its pom; override " + c.ga() + " in legal/third-party-overrides.properties");
		return null;
	}

	/** The first direct child element of parent named tag (a namespace prefix ignored); null when parent is null or has none. */
	static Element child(Element parent, String tag) {
		List<Element> l = children(parent, tag);
		return l.isEmpty() ? null : l.getFirst();
	}

	static List<Element> children(Element parent, String tag) {
		List<Element> out = new ArrayList<>();
		if (parent == null) return out;
		for (org.w3c.dom.Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof Element e) {
				String nodeName = e.getNodeName();
				if (nodeName.substring(nodeName.indexOf(':') + 1).equals(tag)) out.add(e);
			}
		}
		return out;
	}

	Document parse(String xml, Coords c) {
		try {
			DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
			f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			f.setXIncludeAware(false);
			f.setExpandEntityReferences(false);
			return f.newDocumentBuilder().parse(new org.xml.sax.InputSource(new StringReader(xml)));
		} catch (Exception e) {
			problems.add(c.ga() + ":" + c.version() + ": pom cannot be read (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	static String text(Element parent, String tag) {
		Element e = child(parent, tag);
		return e == null ? null : e.getTextContent();
	}

	List<JarInfo> jarsOf(Path path) throws IOException {
		List<JarInfo> jars = new ArrayList<>();
		if (Files.isDirectory(path)) {
			try (Stream<Path> s = Files.list(path)) {
				for (Path p : s.filter(x -> x.toString().endsWith(".jar")).sorted().toList()) jars.add(readJar(p.getFileName().toString(), Files.readAllBytes(p)));
			}
		} else if (path.toString().endsWith(".jar")) {
			jars.add(readJar(path.getFileName().toString(), Files.readAllBytes(path)));
		} else {
			try (ZipInputStream z = new ZipInputStream(Files.newInputStream(path))) {
				for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
					if (!e.isDirectory() && e.getName().endsWith(".jar")) {
						String file = e.getName().substring(e.getName().lastIndexOf('/') + 1);
						jars.add(readJar(file, z.readAllBytes()));
					}
				}
			}
		}
		return jars;
	}

	static JarInfo readJar(String file, byte[] bytes) throws IOException {
		Map<String, Properties> props = new TreeMap<>();
		Map<String, String> poms = new TreeMap<>(), lic = new TreeMap<>(), notice = new TreeMap<>();
		try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(bytes))) {
			for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
				String n = e.getName();
				if (n.startsWith("META-INF/maven/") && n.endsWith("/pom.properties")) {
					Properties p = new Properties();
					p.load(new ByteArrayInputStream(z.readAllBytes()));
					props.put(n, p);
				} else if (n.startsWith("META-INF/maven/") && n.endsWith("/pom.xml")) {
					String[] parts = n.split("/");
					poms.put(parts[2] + ":" + parts[3], new String(z.readAllBytes(), StandardCharsets.UTF_8));
				} else if (!e.isDirectory() && LICENCE_OR_NOTICE.matcher(n).find() && !n.matches("(?i).*\\.(class|java)$")) {
					// anywhere in the jar: META-INF/, the root (spring-data notice.txt), nested licence folders
					byte[] text = z.readAllBytes();
					if (isBinary(text)) continue;
					String last = n.substring(n.lastIndexOf('/') + 1);
					(last.toUpperCase(Locale.ROOT).startsWith("NOTICE") ? notice : lic).put(n, clean(text));
				}
			}
		}
		List<Coords> coords = new ArrayList<>();
		for (Properties p : props.values()) {
			String g = p.getProperty("groupId"), a = p.getProperty("artifactId"), v = p.getProperty("version");
			if (g != null && a != null && v != null) coords.add(new Coords(g, a, v));
		}
		return new JarInfo(file, coords, poms, lic, notice, sha1Hex(bytes));
	}

	static final java.util.regex.Pattern LICENCE_OR_NOTICE = java.util.regex.Pattern.compile("(?i)(^|/)(LICEN[CS]E|NOTICE|COPYING)[^/]*$");

	/** A NUL byte: a class file or another binary that only happens to be named License* (ehcache's *.class_terracotta). */
	static boolean isBinary(byte[] bytes) {
		for (byte b : bytes) if (b == 0) return true;
		return false;
	}

	static String clean(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
	}

	String render() throws IOException {
		StringBuilder md = new StringBuilder();
		md.append("# Third-party notices\n\n")
			.append("Generated by `scripts/third-party-notices.sh` from the built artifacts; do not edit by hand.\n")
			.append("It lists every third-party Java library ViscoSuite ships, per component, with its licence,\n")
			.append("the licence texts, and the licence and NOTICE files the libraries carry. The base image's own\n")
			.append("contents (Ubuntu packages, the Temurin JRE, Apache Tomcat) keep their notices inside the image:\n")
			.append("`/usr/share/doc/*/copyright`, and Tomcat's `LICENSE` and `NOTICE` in `/usr/local/tomcat`.\n")
			.append("Where a library's pom lists several licences, they are shown joined with OR (a choice); overrides with AND\n")
			.append("mark parts under different licences. See also `NOTICE`.\n");
		for (var c : components.entrySet()) {
			md.append("\n## ").append(c.getKey()).append("\n\n| Library | Version | Licence |\n|---|---|---|\n");
			for (Row r : c.getValue().values()) md.append("| ").append(r.name()).append(" |").append(r.version().isEmpty() ? "" : " " + r.version()).append(" | ").append(r.licence()).append(" |\n");
		}
		md.append("\n## Licence texts\n");
		for (String id : usedIds) {
			Path p = licenceTexts.resolve(id + ".txt");
			if (!Files.exists(p)) { problems.add("no text for licence " + id + ": add legal/licences/" + id + ".txt"); continue; }
			md.append("\n### ").append(id).append("\n\n```text\n").append(Files.readString(p).strip()).append("\n```\n");
		}
		section(md, "Licence files shipped in the libraries", licenceFiles);
		section(md, "NOTICE files shipped in the libraries", noticeFiles);
		if (!problems.isEmpty()) {
			problems.forEach(p -> System.err.println("third-party: " + p));
			System.exit(1);
		}
		return md.toString();
	}

	static void section(StringBuilder md, String title, TreeMap<String, TreeSet<String>> texts) {
		md.append("\n## ").append(title).append("\n");
		for (var t : texts.entrySet()) {
			md.append("\n### ").append(String.join(", ", t.getValue())).append("\n\n```text\n").append(t.getKey().replace("```", "'''")).append("\n```\n");
		}
	}
}
