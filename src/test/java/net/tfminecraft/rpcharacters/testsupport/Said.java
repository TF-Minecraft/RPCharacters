package net.tfminecraft.rpcharacters.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.regex.Pattern;

import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import net.kyori.adventure.text.Component;
import net.tfminecraft.tlibs.feedback.Channel;
import net.tfminecraft.tlibs.feedback.SentMessages;
import net.tfminecraft.tlibs.feedback.TestDelivery;

/**
 * What players and the console were told in this test, as plain text. Active in every test through
 * {@code META-INF/services}, and it fails a test that left a placeholder empty.
 */
public final class Said implements BeforeEachCallback, AfterEachCallback {

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{[a-z_]+}");
	private static TestDelivery delivery;

	@Override
	public void beforeEach(ExtensionContext context) {
		delivery = TestDelivery.install();
	}

	@Override
	public void afterEach(ExtensionContext context) {
		delivery.close();
		for (SentMessages.Sent one : delivery.sent()) {
			assertFalse(PLACEHOLDER.matcher(one.message().plain()).find(), one::toString);
		}
	}

	public static List<String> all(CommandSender to) {
		return delivery.sent().stream().filter(one -> one.to() == to).map(one -> one.message().plain()).toList();
	}

	/** The same messages with their colours, hover texts and commands. */
	public static List<Component> components(CommandSender to) {
		return delivery.sent().stream().filter(one -> one.to() == to).map(one -> one.message().component()).toList();
	}

	/** Exactly this text, once. */
	public static void once(CommandSender to, String text) {
		times(1, to, text);
	}

	public static void times(int times, CommandSender to, String text) {
		List<String> all = all(to);
		assertEquals(times, all.stream().filter(text::equals).count(), () -> '"' + text + "\" in " + all);
	}

	/** A message holding this text, at least once. */
	public static void part(CommandSender to, String fragment) {
		List<String> all = all(to);
		assertFalse(all.stream().noneMatch(text -> text.contains(fragment)), () -> '"' + fragment + "\" in " + all);
	}

	public static void parts(int times, CommandSender to, String fragment) {
		List<String> all = all(to);
		assertEquals(times, all.stream().filter(text -> text.contains(fragment)).count(), () -> '"' + fragment + "\" in " + all);
	}

	/** Exactly this text, on the action bar and not in chat. */
	public static void onActionBar(CommandSender to, String text) {
		List<String> all = delivery.sent().stream()
				.filter(one -> one.to() == to && one.message().channels().contains(Channel.ACTION_BAR))
				.map(one -> one.message().plain()).toList();
		assertFalse(!all.contains(text), () -> '"' + text + "\" in " + all);
	}

	public static void nothing(CommandSender to) {
		assertEquals(List.of(), all(to));
	}

	public static void clear() {
		delivery.sent().clear();
	}
}
