package dev.botlab.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ScriptCompilerTest {
	private static ScriptCompiler.Result compile(Map<String, String> sources) {
		return ScriptCompiler.compile(sources, Map.of(), ScriptCompilerTest.class.getClassLoader());
	}

	@Test
	void compilesModernJavaAcrossFiles() {
		ScriptCompiler.Result result = compile(Map.of(
				"One.java", """
						import java.util.*;
						public class One {
							record Pair(String name, int count) { }
							int total(Map<String, Integer> map) {
								var pairs = map.entrySet().stream().map(it -> new Pair(it.getKey(), it.getValue())).toList();
								Object first = pairs.getFirst();
								return first instanceof Pair(String name, int count) && !name.isEmpty() ? count : other.Two.ZERO;
							}
						}
						""",
				"other/Two.java", "package other; public class Two { public static final int ZERO = 0; }"));
		assertEquals("[]", result.problems().toString());
		assertEquals(Set.of("One", "One$Pair", "other.Two"), result.classes().keySet());
	}

	@Test
	void oneMistakeOnlyCostsTheScriptsThatNeedIt() {
		ScriptCompiler.Result result = compile(Map.of(
				"Good.java", "public class Good { }",
				"Bad.java", "public class Bad {\n	Missing it;\n	public static int size() { return 1; }\n}",
				"NeedsBad.java", "public class NeedsBad { int size = Bad.size(); }"));
		assertEquals(Set.of("Good"), result.classes().keySet());
		assertEquals(Set.of("Bad.java", "NeedsBad.java"), result.broken());
		assertTrue(result.problems().stream().anyMatch(it -> it.startsWith("Bad.java line 2: ") && it.contains("Missing")), result.problems().toString());
		assertTrue(result.problems().stream().anyMatch(it -> it.startsWith("NeedsBad.java line 1: ")), result.problems().toString());
	}
}
