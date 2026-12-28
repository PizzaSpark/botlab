package dev.botlab.loader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * One loaded copy of the runtime and bots. Classes are read into memory first, so their files are
 * never locked, and dropping the loader drops the old code.
 */
public final class Generation extends ClassLoader {
	private final Map<String, byte[]> classes;

	public Generation(Map<String, byte[]> classes, ClassLoader parent) {
		super("botlab", parent);
		this.classes = classes;
	}

	public Set<String> names() {
		return classes.keySet();
	}

	@Override
	protected Class<?> findClass(String name) throws ClassNotFoundException {
		byte[] bytes = classes.get(name);
		if (bytes == null) throw new ClassNotFoundException(name);
		return defineClass(name, bytes, 0, bytes.length);
	}

	/** Reads .class files from a folder, and from any jars directly inside it. */
	public static void readFolder(Path folder, Map<String, byte[]> into) throws IOException {
		if (!Files.isDirectory(folder)) return;
		List<Path> files;
		try (Stream<Path> found = Files.walk(folder)) {
			files = found.toList();
		}
		for (Path file : files) {
			String name = file.getFileName().toString();
			if (name.endsWith(".class")) {
				into.put(className(folder.relativize(file).toString().replace('\\', '/')), Files.readAllBytes(file));
			} else if (name.endsWith(".jar") && folder.equals(file.getParent())) {
				readZip(Files.newInputStream(file), into);
			}
		}
	}

	public static void readZip(InputStream stream, Map<String, byte[]> into) throws IOException {
		try (ZipInputStream zip = new ZipInputStream(stream)) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				if (entry.getName().endsWith(".class")) into.put(className(entry.getName()), zip.readAllBytes());
			}
		}
	}

	/** Reads .java files from a folder and the folders in it, by their path inside it. */
	public static void readSources(Path folder, Map<String, String> into) throws IOException {
		if (!Files.isDirectory(folder)) return;
		List<Path> files;
		try (Stream<Path> found = Files.walk(folder)) {
			files = found.filter(it -> it.getFileName().toString().endsWith(".java")).toList();
		}
		for (Path file : files) into.put(folder.relativize(file).toString().replace('\\', '/'), Files.readString(file));
	}

	private static String className(String path) {
		return path.substring(0, path.length() - ".class".length()).replace('/', '.');
	}
}
