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
import org.w3c.dom.NodeList;

public class ThirdPartyNotices {

	static final Set<String> OWN_GROUPS = Set.of("com.visco", "com.viscosiety");
	static final String STALE = "THIRD-PARTY-NOTICES.md is out of date; run sh scripts/third-party-notices.sh after a build and commit the result.";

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
		Path repo = null, legal = null, out = null;
		boolean check = false;
		Map<String, Path> inputs = new LinkedHashMap<>();
		for (int i = 0; i < args.length; i++) {
			switch (args[i]) {
				case "--repo" -> repo = Path.of(args[++i]);
				case "--legal" -> legal = Path.of(args[++i]);
				case "--out" -> out = Path.of(args[++i]);
				case "--check" -> check = true;
				default -> {
					int eq = args[i].indexOf('=');
					if (eq <= 0) { System.err.println("third-party: bad argument " + args[i]); System.exit(2); }
					inputs.put(args[i].substring(0, eq), Path.of(args[i].substring(eq + 1)));
				}
			}
		}
		if (repo == null || legal == null || out == null || inputs.isEmpty()) {
			System.err.println("usage: ThirdPartyNotices --repo <m2> --legal <dir> --out <file> [--check] <component>=<path> ...");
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
			if (!current.equals(md)) { System.err.println(STALE); System.exit(1); }
			return;
		}
		Files.writeString(out, md);
		System.out.println("third-party: wrote " + out);
	}

	void component(String name, Path path) throws IOException {
		TreeMap<String, Row> rows = components.computeIfAbsent(name, k -> new TreeMap<>());
		for (JarInfo jar : jarsOf(path)) {
			if (jar.coords().isEmpty() && overrides.getProperty("file:" + jar.file()) == null) {
				JarInfo found = fromRepository(jar);
				if (found != null) jar = found;
			}
			List<Coords> third = jar.coords().stream().filter(c -> !OWN_GROUPS.contains(c.group())).toList();
			if (jar.coords().isEmpty()) {
				String id = overrides.getProperty("file:" + jar.file());
				if (id == null) { problems.add(jar.file() + ": no Maven metadata; add file\\:" + jar.file() + "=<SPDX> to legal/third-party-overrides.properties"); continue; }
				rows.put(jar.file(), new Row(jar.file(), "", id));
				noteIds(id);
				keepTexts(jar, jar.file());
				continue;
			}
			for (Coords c : third) {
				String id = licenceOf(c, jar.poms());
				if (id == null) continue;
				rows.put(c.ga() + ":" + c.version(), new Row(c.ga(), c.version(), id));
				noteIds(id);
			}
			if (!third.isEmpty()) keepTexts(jar, third.getFirst().ga());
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

	String licenceOf(Coords c, Map<String, String> poms) {
		String override = overrides.getProperty(c.ga());
		if (override != null) return override;
		String pomXml = poms.get(c.ga());
		for (int depth = 0; pomXml != null && depth < 10; depth++) {
			Document doc = parse(pomXml, c);
			if (doc == null) return null;
			List<String> ids = new ArrayList<>();
			NodeList licences = doc.getElementsByTagName("license");
			for (int i = 0; i < licences.getLength(); i++) {
				Element l = (Element) licences.item(i);
				String name = text(l, "name"), url = text(l, "url");
				String id = name == null ? null : names.getProperty(name.strip().toLowerCase(Locale.ROOT));
				if (id == null && url != null) id = names.getProperty(url.strip().toLowerCase(Locale.ROOT));
				if (id == null) { problems.add(c.ga() + ":" + c.version() + ": unknown licence name \"" + (name == null ? url : name.strip()) + "\"; add it to legal/licence-names.properties or override " + c.ga()); return null; }
				if (!ids.contains(id)) ids.add(id);
			}
			if (!ids.isEmpty()) return ids.size() == 1 ? ids.getFirst() : "(" + String.join(" OR ", ids) + ")";
			Element parent = (Element) doc.getElementsByTagName("parent").item(0);
			if (parent == null) break;
			String pg = text(parent, "groupId"), pa = text(parent, "artifactId"), pv = text(parent, "version");
			Path p = repo.resolve(pg.replace('.', '/')).resolve(pa).resolve(pv).resolve(pa + "-" + pv + ".pom");
			try { pomXml = Files.exists(p) ? Files.readString(p) : null; } catch (IOException e) { pomXml = null; }
			if (pomXml == null) { problems.add(c.ga() + ":" + c.version() + ": parent pom " + pg + ":" + pa + ":" + pv + " not in the Maven repository"); return null; }
		}
		problems.add(c.ga() + ":" + c.version() + ": no licence in its pom; override " + c.ga() + " in legal/third-party-overrides.properties");
		return null;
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
		NodeList l = parent.getElementsByTagName(tag);
		for (int i = 0; i < l.getLength(); i++) {
			if (l.item(i).getParentNode() == parent) return l.item(i).getTextContent();
		}
		return null;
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
				} else if (n.matches("(?i)META-INF/(LICEN[CS]E|COPYING)[^/]*")) {
					lic.put(n, clean(z.readAllBytes()));
				} else if (n.matches("(?i)META-INF/NOTICE[^/]*")) {
					notice.put(n, clean(z.readAllBytes()));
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
			.append("See also `NOTICE`.\n");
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
