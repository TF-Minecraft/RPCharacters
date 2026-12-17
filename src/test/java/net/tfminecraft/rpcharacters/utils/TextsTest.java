package net.tfminecraft.rpcharacters.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class TextsTest {

	/** Anything in the code that looks like a key of one of the file's sections. */
	private static final Pattern QUOTED = Pattern.compile("\"([a-z][a-z0-9-]*\\.[a-z0-9][a-z0-9-]*)\"");

	@Test
	void everyKeyInTheCodeIsInTheFileAndEveryTextIsUsed() throws IOException {
		YamlConfiguration file = file();
		Set<String> keys = keys(file);
		Set<String> used = new TreeSet<>();
		Set<String> missing = new TreeSet<>();
		try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
			for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
				for (String line : Files.readAllLines(source)) {
					String code = line.strip();
					if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//")) continue;
					Matcher quoted = QUOTED.matcher(code);
					while (quoted.find()) {
						String key = quoted.group(1);
						if (keys.contains(key)) {
							used.add(key);
						} else if (!key.endsWith(".yml") && !key.endsWith("-")
								&& (code.contains("Texts.") || file.isConfigurationSection(key.substring(0, key.indexOf('.'))))) {
							missing.add(key);
						}
					}
				}
			}
		}
		assertEquals(Set.of(), missing, "Not in messages.yml");
		Set<String> unused = new TreeSet<>(keys);
		unused.removeAll(used);
		assertEquals(Set.of(), unused, "Never shown");
	}

	/** YAML turns a key such as yes or no into true or false, and the text would never be found. */
	@Test
	void everyKeyIsPlainWordsAndEveryTextCanBeRead() {
		for (String key : keys(file())) {
			assertTrue(QUOTED.matcher('"' + key + '"').matches(), key);
			assertFalse(key.endsWith(".true") || key.endsWith(".false"), key);
		}
		assertFalse(Texts.hasProblems());
	}

	@Test
	void playersNeverSeeThePluginsName() {
		YamlConfiguration file = file();
		for (String key : keys(file)) {
			String text = file.isConfigurationSection(key) ? file.getString(key + ".text") : file.getString(key);
			assertFalse(text.toLowerCase(Locale.ROOT).contains("rpcharacters"), key);
		}
	}

	@Test
	void aPlaceholderWithoutAValueIsAMistakeInTheCode() {
		assertThrows(IllegalArgumentException.class, () -> Texts.plain("grave.killed-by", "killer"));
	}

	private static YamlConfiguration file() {
		return YamlConfiguration.loadConfiguration(
				new InputStreamReader(TextsTest.class.getResourceAsStream("/messages.yml"), StandardCharsets.UTF_8));
	}

	private static Set<String> keys(YamlConfiguration file) {
		Set<String> keys = new TreeSet<>();
		for (String section : file.getKeys(false)) {
			ConfigurationSection texts = file.getConfigurationSection(section);
			texts.getKeys(false).forEach(key -> keys.add(section + '.' + key));
		}
		return keys;
	}
}
