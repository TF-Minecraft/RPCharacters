package net.tfminecraft.rpcharacters.utils;

import java.util.Arrays;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.tfminecraft.tlibs.feedback.Arg;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.feedback.PluginMessages;
import net.tfminecraft.tlibs.feedback.SharedText;
import net.tfminecraft.tlibs.objects.api.subapi.StringFormatter;

/**
 * RPCharacters' wording, from {@code messages.yml}. Until {@link #load} it is the copy in the jar.
 *
 * <p>Placeholders are passed as name and value in turn: {@code info(player, "kit.claimed", "kit", name)}. A
 * {@link Component} and a name that already has section codes keep their colours, anything else is plain text.
 */
public final class Texts {

	private static final LegacyComponentSerializer CODES = LegacyComponentSerializer.builder()
			.hexColors().useUnusualXRepeatedCharacterHexFormat().build();

	private static volatile PluginMessages messages = PluginMessages.bundled(Texts.class);
	private static Plugin loadedFor;

	private Texts() {}

	/** Reads the server's {@code messages.yml}. A later call reads it again and keeps the old texts if it is broken. */
	public static void load(Plugin plugin) {
		if (plugin == loadedFor) {
			messages.reload();
			return;
		}
		messages = PluginMessages.load(plugin);
		loadedFor = plugin;
	}

	/** Whether the server's file is broken or holds texts that cannot be used; the log lists them. */
	public static boolean hasProblems() {
		return !messages.problems().isEmpty();
	}

	public static Message get(String key, MessageType type, Object... values) {
		return messages.get(key, type, args(values));
	}

	public static void info(CommandSender to, String key, Object... values) {
		get(key, MessageType.INFO, values).send(to);
	}

	public static void success(CommandSender to, String key, Object... values) {
		get(key, MessageType.SUCCESS, values).send(to);
	}

	public static void reward(CommandSender to, String key, Object... values) {
		get(key, MessageType.REWARD, values).send(to);
	}

	public static void warning(CommandSender to, String key, Object... values) {
		get(key, MessageType.WARNING, values).send(to);
	}

	public static void tip(CommandSender to, String key, Object... values) {
		get(key, MessageType.TIP, values).send(to);
	}

	/** Refused or failed, with something to read: chat. */
	public static void error(CommandSender to, String key, Object... values) {
		get(key, MessageType.ERROR, values).send(to);
	}

	/** Refused with nothing lost and an obvious reason: action bar, so not while a menu is open. */
	public static void denied(CommandSender to, String key, Object... values) {
		get(key, MessageType.DENIED, values).send(to);
	}

	/** Something still running, on the action bar. */
	public static void progress(CommandSender to, String key, Object... values) {
		get(key, MessageType.PROGRESS, values).send(to);
	}

	/** Asks for an answer in chat. */
	public static void prompt(CommandSender to, String key, Object... values) {
		get(key, MessageType.PROMPT, values).send(to);
	}

	public static void confirm(CommandSender to, String key, Object... values) {
		get(key, MessageType.CONFIRM, values).send(to);
	}

	public static void usage(CommandSender to, String key, Object... values) {
		get(key, MessageType.USAGE, values).send(to);
	}

	public static void list(CommandSender to, String key, Object... values) {
		get(key, MessageType.LIST, values).send(to);
	}

	/** Staff only; the message names the plugin. */
	public static void staff(CommandSender to, String key, Object... values) {
		get(key, MessageType.STAFF, values).send(to);
	}

	public static void noPermission(CommandSender to) {
		silent(to, SharedText.NO_PERMISSION);
	}

	public static void playersOnly(CommandSender to) {
		silent(to, SharedText.PLAYERS_ONLY);
	}

	/** Shared wording without the error note: these refusals have never made a sound here. */
	private static void silent(CommandSender to, SharedText text) {
		to.sendMessage(messages.shared(text).legacy());
	}

	/** A part of another text, a dialog or floating text. */
	public static Component part(String key, Object... values) {
		return get(key, MessageType.INFO, values).component();
	}

	/** Only the characters, for a word that goes into another text. */
	public static String plain(String key, Object... values) {
		return get(key, MessageType.INFO, values).plain();
	}

	/** A line for a menu, title or kick screen, with section codes. */
	public static String line(String key, Object... values) {
		return get(key, MessageType.INFO, values).legacy();
	}

	/** {@link #line} in the colour of an error. */
	public static String errorText(String key, Object... values) {
		return get(key, MessageType.ERROR, values).legacy();
	}

	/** {@link #line} in the colour of a warning. */
	public static String warningText(String key, Object... values) {
		return get(key, MessageType.WARNING, values).legacy();
	}

	/** {@link #line} in the colour of a success. */
	public static String successText(String key, Object... values) {
		return get(key, MessageType.SUCCESS, values).legacy();
	}

	/** {@link #line} in the colours for a menu title. */
	public static String menuTitle(String key, Object... values) {
		return get(key, MessageType.INFO, values).onLightBackground().legacy();
	}

	/** A menu button word every plugin shares, such as back or confirm. */
	public static String button(String id) {
		return messages.button(id).legacy();
	}

	/**
	 * A line from a config file with a layout of its own, such as stages.yml, with section codes. The style tags of
	 * messages.yml work in it, and a line without tags is read as it always was. Values typed by players can't add
	 * tags: pass them as placeholders.
	 */
	public static String configLine(String raw, Object... values) {
		if (hasTags(raw)) {
			return configMessage(raw, values).legacy();
		}
		if (raw == null) {
			return null;
		}
		String filled = raw;
		for (int i = 0; i < values.length; i += 2) {
			filled = filled.replace("{" + values[i] + "}", String.valueOf(values[i + 1]));
		}
		return codes(filled);
	}

	/** The & and hex codes of a text as section codes. An & between words stays. */
	public static String codes(String raw) {
		return StringFormatter.formatHex(raw.replaceAll("(?i)&(?=#[0-9a-f]{6})", ""));
	}

	/** Only the characters of a {@link #configLine} with tags. */
	public static String configPlain(String raw) {
		return configMessage(raw).plain();
	}

	/** Whether a config line may use tags, so the old codes are not all there is to it. */
	public static boolean hasTags(String raw) {
		return raw != null && raw.indexOf('<') >= 0;
	}

	private static Message configMessage(String raw, Object... values) {
		return messages.text(raw, MessageType.INFO, args(values));
	}

	/** The colour of a style tag such as {@code accent}, for a component built in code. Of a gradient, the first one. */
	public static TextColor colour(String tag) {
		Component part = messages.text("<" + tag + ">.", MessageType.INFO).component();
		TextColor colour = part.color();
		while (!part.children().isEmpty()) {
			part = part.children().getFirst();
			colour = part.color() == null ? colour : part.color();
		}
		return colour;
	}

	/** {@link #colour} as section codes, for a line put together in code. */
	public static String code(String tag) {
		String coloured = CODES.serialize(Component.text(".", colour(tag)));
		return coloured.substring(0, coloured.length() - 1);
	}

	/** Text that already has section codes, such as a trait or character name, as a component. */
	public static Component coloured(String legacy) {
		return LegacyComponentSerializer.legacySection().deserialize(legacy == null ? "" : legacy);
	}

	private static Arg[] args(Object... values) {
		if (values.length % 2 != 0) {
			throw new IllegalArgumentException("A placeholder has no value: " + Arrays.toString(values));
		}
		Arg[] args = new Arg[values.length / 2];
		for (int i = 0; i < args.length; i++) {
			String name = (String) values[2 * i];
			Object value = values[2 * i + 1];
			if (value instanceof String text && text.indexOf('§') >= 0) {
				value = coloured(text);
			}
			args[i] = value instanceof Component part ? Arg.component(name, part) : Arg.text(name, value);
		}
		return args;
	}
}
