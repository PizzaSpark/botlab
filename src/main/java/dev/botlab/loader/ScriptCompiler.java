package dev.botlab.loader;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.core.compiler.CharOperation;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.internal.compiler.ClassFile;
import org.eclipse.jdt.internal.compiler.Compiler;
import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileReader;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFormatException;
import org.eclipse.jdt.internal.compiler.env.ICompilationUnit;
import org.eclipse.jdt.internal.compiler.env.INameEnvironment;
import org.eclipse.jdt.internal.compiler.env.NameEnvironmentAnswer;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.lookup.LookupEnvironment;
import org.eclipse.jdt.internal.compiler.lookup.ModuleBinding;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.jspecify.annotations.Nullable;

/**
 * Compiles .java scripts inside the game, so players need no build tools. Uses the Eclipse compiler,
 * since not every launcher's Java has one. Finds Minecraft, Fabric and BotLab through the
 * running game's own classes.
 */
public final class ScriptCompiler {
	private static final String JAVA_VERSION = "25";

	/**
	 * @param broken   the files that were left out
	 * @param problems one line each, such as "MinerBot.java line 12: Foo cannot be resolved to a type"
	 */
	public record Result(Map<String, byte[]> classes, Set<String> broken, List<String> problems) {
	}

	private ScriptCompiler() {
	}

	/**
	 * Compiles all scripts together, so they can use each other. Ones with mistakes are left out,
	 * along with any that need them.
	 *
	 * @param sources file name to contents
	 * @param known   classes that aren't in {@code parent}, by name
	 */
	public static Result compile(Map<String, String> sources, Map<String, byte[]> known, ClassLoader parent) {
		Map<String, String> left = new HashMap<>(sources);
		Set<String> allBroken = new HashSet<>();
		List<String> problems = new ArrayList<>();
		while (!left.isEmpty()) {
			Map<String, byte[]> classes = new HashMap<>();
			Set<String> broken = new HashSet<>();
			compileOnce(left, new Names(known, parent), classes, broken, problems);
			if (broken.isEmpty()) return new Result(classes, allBroken, problems);
			allBroken.addAll(broken);
			left.keySet().removeAll(broken);
		}
		return new Result(Map.of(), allBroken, problems);
	}

	private static void compileOnce(Map<String, String> sources, Names names, Map<String, byte[]> classes, Set<String> broken, List<String> problems) {
		CompilerOptions options = new CompilerOptions(Map.of(
				CompilerOptions.OPTION_Source, JAVA_VERSION,
				CompilerOptions.OPTION_TargetPlatform, JAVA_VERSION,
				CompilerOptions.OPTION_Compliance, JAVA_VERSION,
				CompilerOptions.OPTION_LineNumberAttribute, CompilerOptions.GENERATE,
				CompilerOptions.OPTION_SourceFileAttribute, CompilerOptions.GENERATE,
				CompilerOptions.OPTION_LocalVariableAttribute, CompilerOptions.GENERATE));
		Compiler compiler = new Compiler(names, DefaultErrorHandlingPolicies.proceedWithAllProblems(), options, result -> {
			String file = new String(result.getFileName());
			if (result.hasErrors()) {
				broken.add(file);
				// The first mistake is the useful one: the rest often follow from it.
				IProblem first = result.getErrors()[0];
				problems.add(file + " line " + first.getSourceLineNumber() + ": " + first.getMessage());
				return;
			}
			for (ClassFile compiled : result.getClassFiles()) {
				classes.put(CharOperation.toString(compiled.getCompoundName()), compiled.getBytes());
			}
		}, new DefaultProblemFactory(Locale.ENGLISH));
		compiler.compile(sources.entrySet().stream().map(it -> new Source(it.getKey(), it.getValue())).toArray(ICompilationUnit[]::new));
	}

	private record Source(String file, String text) implements ICompilationUnit {
		@Override
		public char[] getFileName() {
			return file.toCharArray();
		}

		@Override
		public char[] getContents() {
			return text.toCharArray();
		}

		@Override
		public char[] getMainTypeName() {
			return file.substring(file.lastIndexOf('/') + 1, file.length() - ".java".length()).toCharArray();
		}

		/** Null: any package is fine, whatever folder the file is in. */
		@Override
		public char @Nullable [][] getPackageName() {
			return null;
		}

		@Override
		public ModuleBinding module(LookupEnvironment environment) {
			return environment.UnNamedModule;
		}
	}

	/** Answers the compiler's questions about classes that already exist. */
	private static final class Names implements INameEnvironment {
		private final Map<String, byte[]> known;
		private final ClassLoader parent;
		private final Map<String, Boolean> packages = new HashMap<>();

		private Names(Map<String, byte[]> known, ClassLoader parent) {
			this.known = known;
			this.parent = parent;
		}

		@Override
		@Nullable
		public NameEnvironmentAnswer findType(char[][] name) {
			return find(CharOperation.toString(name));
		}

		@Override
		@Nullable
		public NameEnvironmentAnswer findType(char[] name, char[][] inPackage) {
			return find(CharOperation.toString(CharOperation.arrayConcat(inPackage, name)));
		}

		@Nullable
		private NameEnvironmentAnswer find(String name) {
			byte[] bytes = known.get(name);
			String path = name.replace('.', '/') + ".class";
			if (bytes == null) bytes = read(parent, path);
			if (bytes == null) bytes = read(ClassLoader.getPlatformClassLoader(), path);
			if (bytes == null) return null;
			try {
				return new NameEnvironmentAnswer(new ClassFileReader(bytes, path.toCharArray()), null);
			} catch (ClassFormatException e) {
				throw new IllegalStateException("Can't read the class " + name, e);
			}
		}

		private static byte @Nullable [] read(ClassLoader loader, String path) {
			try (InputStream stream = loader.getResourceAsStream(path)) {
				return stream == null ? null : stream.readAllBytes();
			} catch (IOException e) {
				return null;
			}
		}

		/** Class loaders can't list packages, so anything that isn't a class and starts in lower case counts. */
		@Override
		public boolean isPackage(char @Nullable [][] inPackage, char[] name) {
			if (Character.isUpperCase(name[0])) return false;
			String full = CharOperation.toString(inPackage == null ? new char[][] {name} : CharOperation.arrayConcat(inPackage, name));
			return packages.computeIfAbsent(full, it -> find(it) == null);
		}

		@Override
		public void cleanup() {
		}
	}
}
