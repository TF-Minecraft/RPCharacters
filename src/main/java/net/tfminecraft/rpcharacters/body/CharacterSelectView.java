package net.tfminecraft.rpcharacters.body;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.Indyuce.mmocore.MMOCore;
import net.Indyuce.mmocore.api.player.profess.PlayerClass;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.calendar.AgeCalculator;
import net.tfminecraft.rpcharacters.calendar.FantasyCalendar;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.managers.InventoryManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.paidchange.DenarEconomyWallet;
import net.tfminecraft.rpcharacters.paidchange.DenarWallet;
import net.tfminecraft.rpcharacters.paidchange.DenarWallet.Account;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeService;
import net.tfminecraft.rpcharacters.persona.CharacterSlotService;
import net.tfminecraft.rpcharacters.persona.PermissionGroupService;
import net.tfminecraft.rpcharacters.playerlist.SkinPortrait;
import net.tfminecraft.rpcharacters.playerlist.SkinPortrait.SkinTexture;
import net.tfminecraft.rpcharacters.utils.AgeFormatter;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.tlibs.character.CharacterRef;

/**
 * Join-time character picker, shown while the player has no active body. It
 * focuses one living character at a time with a skin bust, a roster strip,
 * background and end-character pages and a separate memorials page. Every
 * button rechecks that the click came from the same connection, the same
 * selector session and the current view, and that the owner still considers
 * this selector current. Previews only read skins.
 */
public final class CharacterSelectView {

	/** Owner hooks. One instance belongs to one player's connection. */
	public interface Actions {
		boolean isCurrent(Player player, PlayerData data);

		/** Why the character cannot be played now, or null when it can. */
		String blockReason(RPCharacter character);

		void play(RPCharacter character);

		void create();

		/** Kills a living character for good; false when it was refused or failed. */
		boolean endCharacter(RPCharacter character);

		void leave();

		default boolean needsDiscordLink() { return false; }

		default void linkDiscord() {}

		/**
		 * The switch cooldown that playing {@code character} would start, or null when it starts none.
		 * A null {@code character} asks about a character that is not created yet.
		 */
		default SwitchCooldown switchCooldown(RPCharacter character) { return null; }
	}

	/**
	 * A cooldown that entering a character would start: its length in days and the name of the living
	 * character being left behind, or null when that one has died or cannot be found.
	 */
	public record SwitchCooldown(int days, String leaving) {
		/** "7 days", for how long it lasts. */
		String length() {
			return days == 1 ? Texts.plain("selection.day") : Texts.plain("selection.days", "count", days);
		}

		/** "7-day", before the word cooldown. */
		String hyphenated() {
			return Texts.plain("selection.day-long", "count", days);
		}
	}

	/** Loads one character's 16x32 front view, completing with null when there is none. */
	@FunctionalInterface
	public interface PortraitLoader {
		CompletableFuture<BufferedImage> load(UUID owner, String characterId, SkinTexture accountFallback);
	}

	/** Memorials per page. */
	static final int PAGE_SIZE = 6;
	/** Character tabs per row. The whole roster stays visible. */
	static final int TABS = 3;
	/** Skin rows in the bust: the head and upper chest. */
	static final int BUST_ROWS = 14;
	static final int TAB_NAME = 11;
	static final String NO_COOLDOWN_PERMISSION = "rpcharacters.no_cooldown";
	/**
	 * How long End for good ignores clicks after the final page opens, so a double click or clicks a
	 * frozen client sends all at once can't run through both steps.
	 */
	static final long END_CONFIRM_DELAY_MS = 1500;
	static String endTooSoon() {
		return Texts.plain("selection.end-too-soon");
	}

	/** Shown when Switch was clicked on a warning whose cooldown length has since changed. */
	static String termsChanged() {
		return Texts.plain("selection.cooldown-changed");
	}

	public static String loading() {
		return Texts.plain("selection.portrait-loading");
	}

	public static String noPortrait() {
		return Texts.plain("selection.portrait-none");
	}

	public static final TextColor TEAL = TextColor.color(0x66F0E2);
	public static final TextColor PALE = TextColor.color(0xFFFFFF);
	public static final TextColor MUTED = TextColor.color(0xD0DCDD);
	public static final TextColor DIM = TextColor.color(0xA4B0B1);
	public static final TextColor WARN = TextColor.color(0xFF8F7D);
	private static final int WIDTH = 300;
	private static final ClickCallback.Options CALLBACKS = ClickCallback.Options.builder()
			.uses(1).lifetime(Duration.ofMinutes(10)).build();

	static DenarWallet wallet = new DenarEconomyWallet();
	/** Guild name, "" for none, or null when guilds can't be read. */
	static Function<UUID, String> guilds = CharacterSelectView::simpleFactionsGuild;
	static PortraitLoader portraits = SelectPortraits::load;
	static Function<Player, SkinTexture> accountTextures = CharacterSelectView::accountSkin;
	static BiFunction<ClickCallback<Audience>, ClickCallback.Options, ClickEvent> clickEvents = ClickEvent::callback;
	static Function<RPCharacter, List<String>> traits = InventoryManager::traitLines;
	static Executor mainThread = task -> Bukkit.getScheduler().runTask(RPCharacters.plugin, task);
	static LongSupplier clock = System::currentTimeMillis;

	private static final Map<UUID, Session> SESSIONS = new HashMap<>();
	private static final AtomicLong SESSION_IDS = new AtomicLong();

	/** One opened selector. Main thread only; replaced on every open. */
	static final class Session {
		final long id;
		final Player player;
		final PlayerData data;
		final Actions actions;
		final SkinTexture accountSkin;
		final Map<String, Component> portraits = new HashMap<>();
		final Set<String> loading = new HashSet<>();
		int revision;
		boolean closed;
		boolean painting;
		boolean memorials;
		boolean creating;
		int memorialPage;
		String selected;
		/** The character whose background is open, or null. */
		String reading;
		/** The character whose clues page is open, or null. */
		String clues;
		/** The character on the end page, or null. */
		String ending;
		boolean sure;
		/** When the final End for good page opened, by {@link CharacterSelectView#clock}. */
		long sureAt;
		/** The character on the switch cooldown warning page, or null. */
		String confirming;
		String notice;

		Session(Player player, PlayerData data, Actions actions, SkinTexture accountSkin) {
			this.id = SESSION_IDS.incrementAndGet();
			this.player = player;
			this.data = data;
			this.actions = actions;
			this.accountSkin = accountSkin;
		}

		boolean live() {
			Session current = SESSIONS.get(player.getUniqueId());
			return !closed && current != null && current.id == id && actions.isCurrent(player, data);
		}

		boolean accepts(Audience audience, int seen) {
			return audience == player && seen == revision && live();
		}
	}

	private CharacterSelectView() {}

	public static void open(Player player, PlayerData data, Actions actions) {
		if (player == null || data == null || actions == null || !actions.isCurrent(player, data)) return;
		Session session = new Session(player, data, actions, accountTexture(player));
		Session previous = SESSIONS.put(player.getUniqueId(), session);
		if (previous != null) previous.closed = true;
		render(session);
	}

	/** Ends this connection's selector. A newer connection with the same UUID keeps its own. */
	public static void close(Player player) {
		if (player == null) return;
		Session session = SESSIONS.get(player.getUniqueId());
		if (session != null && session.player == player) end(session);
	}

	public static void notice(Player player, String message) {
		Session session = SESSIONS.get(player.getUniqueId());
		if (session != null && session.player == player && session.live()) notice(session, message);
	}

	/** Ends every selector, for plugin shutdown. */
	public static void cleanupAll() {
		for (Session session : SESSIONS.values()) {
			session.closed = true;
			session.player.closeDialog();
		}
		SESSIONS.clear();
	}

	/** Renews idle selectors from the five-minute checkpoint before callbacks expire. */
	static void refreshAll() {
		for (Session session : List.copyOf(SESSIONS.values())) {
			try {
				if (session.live()) {
					session.revision++;
					render(session);
				} else {
					end(session);
					session.player.closeDialog();
				}
			} catch (RuntimeException error) {
				Logger.getLogger(CharacterSelectView.class.getName()).log(Level.WARNING,
						"Could not refresh character selector for " + session.player.getUniqueId(), error);
				end(session);
				session.player.closeDialog();
			}
		}
	}

	static Session session(UUID owner) {
		return SESSIONS.get(owner);
	}

	private static void end(Session session) {
		session.closed = true;
		SESSIONS.remove(session.player.getUniqueId(), session);
	}

	/** The room dresses everyone as Steve; portraits fall back to the skin worn before it. */
	public static SkinTexture accountSkin(Player player) {
		var saved = net.tfminecraft.rpcharacters.wardrobe.WardrobeCache.getAccountSkin(player);
		return saved == null ? SkinPortrait.texture(player) : SkinPortrait.parseTextures(saved.getValue());
	}

	private static SkinTexture accountTexture(Player player) {
		try {
			return accountTextures.apply(player);
		} catch (RuntimeException unreadable) {
			return null;
		}
	}

	private static void render(Session session) {
		session.painting = true;
		try {
			if (session.ending != null) renderEnding(session);
			else if (session.confirming != null) renderSwitchWarning(session);
			else if (session.reading != null) renderBackground(session);
			else if (session.clues != null) renderClues(session);
			else if (session.memorials) renderMemorials(session);
			else renderRoster(session);
		} finally {
			session.painting = false;
		}
	}

	private static void renderRoster(Session session) {
		Player player = session.player;
		PlayerData data = session.data;
		List<RPCharacter> alive = alive(data);
		RPCharacter selected = focus(session, alive);
		if (selected == null) session.creating = true;

		List<DialogBody> body = new ArrayList<>();
		if (session.notice != null) body.add(text(Component.text(session.notice, WARN)));
		if (session.actions.needsDiscordLink()) {
			body.add(text(link(Texts.part("selection.link-discord-play"), Texts.plain("selection.get-discord-link-code"), session, s -> {
				end(s);
				s.player.closeDialog();
				s.actions.linkDiscord();
			})));
		}
		body.add(DialogBody.plainMessage(strip(session, alive, selected), 360));
		String reason = null;
		if (session.creating) {
			body.add(DialogBody.plainMessage(placeholder(Texts.plain("selection.new-character")), SkinPortrait.ROW_WIDTH));
			body.add(text(Texts.part("selection.create-title")));
			body.add(text(Texts.part("selection.choose-name-class-race")));
			String blocked = createBlockReason(player, data);
			if (blocked != null) body.add(text(Component.text(blocked, WARN)));
			else {
				SwitchCooldown cooldown = session.actions.switchCooldown(null);
				if (cooldown != null) body.add(text(Texts.part("selection.new-starts-cooldown", "length", cooldown.hyphenated())));
			}
		} else {
			reason = session.actions.blockReason(selected);
			body.add(DialogBody.plainMessage(portrait(session, selected), SkinPortrait.ROW_WIDTH));
			body.add(text(characterCard(selected, reason)));
			Component extras = extras(session, selected);
			if (extras != null) body.add(text(extras));
		}

		List<ActionButton> buttons = new ArrayList<>();
		if (!session.creating) {
			String id = selected.getId();
			Component label = reason == null ? Texts.part("selection.play")
					: Texts.part("selection.play-disabled");
			String action = reason == null ? Texts.plain("selection.play-as", "character", name(selected)) : reason;
			SwitchCooldown cooldown = reason == null ? session.actions.switchCooldown(selected) : null;
			if (cooldown != null) action += "\n" + Texts.plain("selection.starts-cooldown", "length", cooldown.hyphenated());
			buttons.add(button(label, action + "\n" + details(player.getUniqueId(), selected), 110, session,
					s -> play(s, id, null)));
		}
		else {
			String createBlock = createBlockReason(player, data);
			buttons.add(button(Texts.part(createBlock == null ? "selection.create" : "selection.create-blocked"),
					(createBlock == null ? Texts.plain("selection.start-new-character") : createBlock) + "\n" + slotsUsed(player, alive.size()),
					160, session, CharacterSelectView::create));
		}
		int fallen = memorials(data).size();
		if (fallen > 0) {
			body.add(text(link(Texts.part("selection.memorials-link", "count", fallen),
					Texts.plain("selection.memorials-hover"), session, s -> navigate(s, v -> {
						v.memorials = true;
						v.memorialPage = 0;
					}))));
		}
		// Kept apart from the reading links above, so checking a character can't land on ending it.
		if (!session.creating) body.add(text(endLink(session, selected)));
		// One row of buttons: a shared grid would widen columns to the widest button.
		show(session, Texts.part("selection.title"), body, buttons, null, 1);
	}

	private static void renderMemorials(Session session) {
		List<RPCharacter> fallen = memorials(session.data);
		int pages = Math.max(1, (fallen.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int page = Math.max(0, Math.min(session.memorialPage, pages - 1));
		session.memorialPage = page;

		List<Component> cards = new ArrayList<>();
		for (RPCharacter character : page(fallen, page)) cards.add(memorialCard(character));
		List<DialogBody> body = new ArrayList<>();
		body.add(text(cards.isEmpty() ? Texts.part("selection.no-memorials")
				: Component.join(JoinConfiguration.separator(Component.text("\n\n")), cards)));
		if (pages > 1) body.add(text(Texts.part("selection.page", "page", (page + 1), "pages", pages)));

		List<ActionButton> buttons = new ArrayList<>();
		if (page > 0) buttons.add(button(Texts.part("selection.newer"), null, 80, session,
				s -> navigate(s, v -> v.memorialPage = page - 1)));
		if (page + 1 < pages) buttons.add(button(Texts.part("selection.older"), null, 80, session,
				s -> navigate(s, v -> v.memorialPage = page + 1)));
		buttons.add(button(Texts.part("selection.back"), Texts.plain("selection.back-characters"), 100, session,
				s -> navigate(s, v -> v.memorials = false)));
		show(session, Texts.part("selection.memorials-title"), body, buttons, leave(session),
				buttons.size());
	}

	/** Backgrounds run taller than a tooltip, so they get the dialog's scrolling body. */
	private static void renderBackground(Session session) {
		RPCharacter character = session.data.getCharacterById(session.reading);
		if (character == null || character.getStatus() != Status.ALIVE) {
			session.reading = null;
			renderRoster(session);
			return;
		}
		List<DialogBody> body = List.of(text(Component.text(background(character), MUTED)));
		List<ActionButton> buttons = List.of(button(Texts.part("selection.back"),
				Texts.plain("selection.back-characters"), 100, session, s -> navigate(s, v -> v.reading = null)));
		show(session, Texts.part("selection.background-title", "character", name(character)), body, buttons, null, 1);
	}

	/** The character's clues, one per line, with how many are still needed. */
	private static void renderClues(Session session) {
		RPCharacter character = session.data.getCharacterById(session.clues);
		if (character == null || character.getStatus() != Status.ALIVE) {
			session.clues = null;
			renderRoster(session);
			return;
		}
		List<DialogBody> body = List.of(text(Component.text(cluesText(character), MUTED)));
		List<ActionButton> buttons = List.of(button(Texts.part("selection.back"),
				Texts.plain("selection.back-characters"), 100, session, s -> navigate(s, v -> v.clues = null)));
		show(session, Texts.part("selection.clues-title", "character", name(character)), body, buttons, null, 1);
	}

	/**
	 * Confirms twice; the second step does the deed. The final page puts Back where End character was
	 * and End for good on the other side, so a repeated click on one spot steps back instead.
	 */
	private static void renderEnding(Session session) {
		RPCharacter character = session.data.getCharacterById(session.ending);
		if (character == null || character.getStatus() != Status.ALIVE) {
			session.ending = null;
			renderRoster(session);
			return;
		}
		String id = character.getId();
		String name = name(character);
		List<DialogBody> body = new ArrayList<>();
		if (session.notice != null) body.add(text(Component.text(session.notice, WARN)));
		body.add(text(session.sure
				? Texts.part("selection.end-sure")
				: Texts.part("selection.end-warning", "name", name)));
		// Same width as the action buttons, so Back covers the whole spot End character had.
		ActionButton back = button(Texts.part("selection.back"), Texts.plain("selection.back-characters"), 120,
				session, s -> navigate(s, v -> v.ending = null));
		List<ActionButton> buttons = session.sure
				? List.of(back, button(Texts.part("selection.end-good"), Texts.plain("selection.end-good-hover", "name", name),
						120, session, s -> endCharacter(s, id)))
				: List.of(button(Texts.part("selection.end-character"), null, 120, session,
						s -> navigate(s, v -> {
							v.sure = true;
							v.sureAt = clock.getAsLong();
						})), back);
		show(session, Texts.part("selection.end-title", "name", name), body, buttons, null, buttons.size());
	}

	/** Warns before a switch that starts the cooldown; one confirmation, since it is no permanent loss. */
	private static void renderSwitchWarning(Session session) {
		RPCharacter character = session.data.getCharacterById(session.confirming);
		SwitchCooldown cooldown = character == null || character.getStatus() != Status.ALIVE
				|| session.actions.blockReason(character) != null ? null : session.actions.switchCooldown(character);
		if (cooldown == null) {
			// Nothing left to confirm here; the roster shows why the character can't be played, if it can't.
			session.confirming = null;
			if (termsChanged().equals(session.notice)) session.notice = null;
			renderRoster(session);
			return;
		}
		String id = character.getId();
		String name = name(character);
		String others = cooldown.leaving() == null ? Texts.plain("selection.others")
				: Texts.plain("selection.others-including", "character", cooldown.leaving());
		// Prison-marked characters never fall under the cooldown, so the warning must not promise otherwise.
		List<String> jailed = alive(session.data).stream()
				.filter(c -> c.isPrisonSwitch() && !c.getId().equalsIgnoreCase(id)).map(CharacterSelectView::name).toList();
		List<DialogBody> body = new ArrayList<>();
		if (session.notice != null) body.add(text(Component.text(session.notice, WARN)));
		body.add(text(Texts.part("selection.switch-warning", "length", cooldown.hyphenated())));
		body.add(text(Texts.part("selection.switch-terms", "length", cooldown.length(), "name", name, "others", others)));
		if (!jailed.isEmpty()) body.add(text(Texts.part(jailed.size() == 1
				? "selection.jailed-one" : "selection.jailed-many", "characters", listed(jailed))));
		List<ActionButton> buttons = List.of(
				button(Texts.part("selection.switch"), Texts.plain("selection.switch-hover", "name", name),
						100, session, s -> play(s, id, cooldown)),
				button(Texts.part("selection.back"), Texts.plain("selection.back-characters"), 100, session,
						s -> navigate(s, v -> v.confirming = null)));
		show(session, Texts.part("selection.switch-title", "name", name), body, buttons, null,
				buttons.size());
	}

	/** "Aria", "Aria and Bram", "Aria, Bram and Cole". */
	static String listed(List<String> names) {
		if (names.size() < 2) return String.join("", names);
		return Texts.plain("selection.names-and", "names", String.join(", ", names.subList(0, names.size() - 1)), "last", names.getLast());
	}

	private static ActionButton leave(Session session) {
		return button(Texts.part("selection.leave"), Texts.plain("selection.disconnect-server"), 80, session, s -> {
			end(s);
			s.actions.leave();
		});
	}

	private static void show(Session session, Component title, List<DialogBody> body, List<ActionButton> buttons,
			ActionButton exit, int columns) {
		session.player.showDialog(Dialog.create(builder -> builder.empty()
				.base(DialogBase.builder(title).canCloseWithEscape(false).pause(false)
						.afterAction(DialogBase.DialogAfterAction.NONE).body(body).build())
				.type(DialogType.multiAction(buttons, exit, columns))));
	}

	private static DialogBody text(Component contents) {
		return DialogBody.plainMessage(contents, WIDTH);
	}

	/** Keeps the focus on the same character by id; falls back to the most recent one. */
	private static RPCharacter focus(Session session, List<RPCharacter> alive) {
		for (RPCharacter character : alive) {
			if (character.getId().equals(session.selected)) return character;
		}
		RPCharacter first = alive.isEmpty() ? null : alive.getFirst();
		session.selected = first == null ? null : first.getId();
		return first;
	}

	/** Compact roster rows; arrows wrap around every character and the creation tab. */
	private static Component strip(Session session, List<RPCharacter> alive, RPCharacter selected) {
		TextComponent.Builder line = Component.text();
		Component next = alive.isEmpty() ? Component.empty() : link(Component.text("›", PALE, TextDecoration.BOLD), Texts.plain("selection.next-character"), session, s -> step(s, 1));
		if (!alive.isEmpty()) line.append(link(Component.text("‹", PALE, TextDecoration.BOLD), Texts.plain("selection.previous-character"), session, s -> step(s, -1)));
		int index = 0;
		for (RPCharacter character : alive) {
			if (index > 0 && index % TABS == 0) {
				if (index == TABS) line.append(Component.text("   ")).append(next);
				line.append(Component.newline());
			} else line.append(Component.text("   "));
			line.append(tab(session, character, !session.creating && character == selected));
			index++;
		}
		line.append(Component.text(alive.isEmpty() ? "" : "   ")).append(link(session.creating
				? Texts.part("selection.new-character-selected")
				: Texts.part("selection.new-character"), Texts.plain("selection.new-character-hover"), session, s -> navigate(s, v -> v.creating = true)));
		if (!alive.isEmpty() && alive.size() <= TABS) line.append(Component.text("   ")).append(next);
		return line.build();
	}

	private static Component tab(Session session, RPCharacter character, boolean focused) {
		String id = character.getId();
		String name = name(character);
		String label = name.length() > TAB_NAME ? name.substring(0, TAB_NAME - 1) + "…" : name;
		Component text = focused ? Component.text(label, TEAL, TextDecoration.BOLD, TextDecoration.UNDERLINED)
				: Component.text(label, MUTED);
		return link(text, name, session, s -> navigate(s, v -> { v.selected = id; v.creating = false; }));
	}

	private static void step(Session session, int delta) {
		navigate(session, s -> {
			List<RPCharacter> alive = alive(s.data);
			if (alive.isEmpty()) { s.creating = true; return; }
			int index = s.creating ? alive.size() : alive.indexOf(focus(s, alive));
			int next = Math.floorMod(index + delta, alive.size() + 1);
			s.creating = next == alive.size();
			if (!s.creating) s.selected = alive.get(next).getId();
		});
	}

	private static void navigate(Session session, Consumer<Session> change) {
		session.revision++;
		session.notice = null;
		change.accept(session);
		render(session);
	}

	private static void notice(Session session, String notice) {
		session.revision++;
		session.notice = notice;
		render(session);
	}

	/** Cached bust, or a placeholder while the selected character's skin loads. */
	private static Component portrait(Session session, RPCharacter character) {
		String id = character.getId();
		Component cached = session.portraits.get(id);
		if (cached != null) return cached;
		request(session, id);
		return session.portraits.getOrDefault(id, placeholder(loading()));
	}

	private static void request(Session session, String id) {
		if (!session.loading.add(id)) return;
		CompletableFuture<BufferedImage> future;
		try {
			future = portraits.load(session.player.getUniqueId(), id, session.accountSkin);
		} catch (RuntimeException failure) {
			future = null;
		}
		if (future == null) future = CompletableFuture.completedFuture(null);
		future.whenComplete((image, error) -> dispatch(() -> arrived(session, id, error == null ? image : null)));
	}

	private static void dispatch(Runnable task) {
		try {
			mainThread.execute(task);
		} catch (RuntimeException disabled) {
			// The plugin is shutting down; the selector is going away with it.
		}
	}

	private static void arrived(Session session, String id, BufferedImage front) {
		session.loading.remove(id);
		if (!session.live()) return;
		session.portraits.put(id, front == null ? placeholder(noPortrait()) : bust(front));
		if (!session.painting && !session.memorials && !session.creating && Objects.equals(id, session.selected)) render(session);
	}

	public static Component bust(BufferedImage front) {
		return Component.join(JoinConfiguration.newlines(), SkinPortrait.rows(front).subList(0, BUST_ROWS));
	}

	/** A neutral figure with a caption on the last row, the same height as a bust. */
	public static Component placeholder(String caption) {
		List<Component> rows = new ArrayList<>(SkinPortrait.rows(silhouette()).subList(0, BUST_ROWS - 1));
		rows.add(Component.text(caption, DIM));
		return Component.join(JoinConfiguration.newlines(), rows);
	}

	static BufferedImage silhouette() {
		BufferedImage image = new BufferedImage(SkinPortrait.WIDTH, SkinPortrait.HEIGHT, BufferedImage.TYPE_INT_ARGB);
		fill(image, 4, 0, 8, 8, 0xFF46525A);
		fill(image, 4, 8, 8, 12, 0xFF3A4547);
		fill(image, 0, 8, 4, 12, 0xFF333D3F);
		fill(image, 12, 8, 4, 12, 0xFF333D3F);
		return image;
	}

	private static void fill(BufferedImage image, int x, int y, int width, int height, int argb) {
		for (int dy = 0; dy < height; dy++) {
			for (int dx = 0; dx < width; dx++) image.setRGB(x + dx, y + dy, argb);
		}
	}

	private static String slotsUsed(Player player, int alive) {
		return Texts.plain("selection.character-slots-used", "count", alive, "max", CharacterSlotService.getMaxAliveCharacters(player));
	}

	/** Living characters, most recently played first, then memorials. */
	static List<RPCharacter> cards(PlayerData data) {
		List<RPCharacter> cards = new ArrayList<>(alive(data));
		cards.addAll(memorials(data));
		return cards;
	}

	static List<RPCharacter> alive(PlayerData data) {
		return data.getCharacters(Status.ALIVE).stream()
				.sorted(Comparator.comparing(RPCharacter::getLastPlayedAt,
						Comparator.nullsLast(Comparator.<Instant>reverseOrder())).thenComparing(byName()))
				.toList();
	}

	static List<RPCharacter> memorials(PlayerData data) {
		return data.getCharacters().stream().filter(c -> c.getStatus() != Status.ALIVE)
				.sorted(Comparator.comparing(RPCharacter::getDiedAt,
						Comparator.nullsLast(Comparator.<Instant>reverseOrder())).thenComparing(byName()))
				.toList();
	}

	private static Comparator<RPCharacter> byName() {
		return Comparator.comparing(c -> c.getName() == null ? "" : c.getName(), String.CASE_INSENSITIVE_ORDER);
	}

	static List<RPCharacter> page(List<RPCharacter> cards, int page) {
		int start = Math.min(Math.max(0, page) * PAGE_SIZE, cards.size());
		return cards.subList(start, Math.min(start + PAGE_SIZE, cards.size()));
	}

	/** Mirrors CreationManager's slot and switch-cooldown checks; null when a character can be created. */
	static String createBlockReason(Player player, PlayerData data) {
		if (!CharacterSlotService.hasFreeSlot(player, data)) return Texts.plain("selection.no-free-character-slot");
		if (!data.getCharacters(Status.ALIVE).isEmpty() && !player.hasPermission(NO_COOLDOWN_PERMISSION)
				&& PermissionGroupService.hasCharacterSwitchCooldown(player, data)) {
			long minutes = PermissionGroupService.getRemainingCooldownMinutes(player, data);
			return Texts.plain("selection.new-character-available", "time", AgeFormatter.formatCountdown(minutes * 60_000L));
		}
		return null;
	}

	/** The character's guild name, or null when it has none or guilds can't be read. */
	static String guild(RPCharacter character) {
		UUID id;
		try { id = UUID.fromString(character.getId()); }
		catch (IllegalArgumentException | NullPointerException invalid) { return null; }
		String guild = guilds.apply(id);
		return guild == null || guild.isBlank() ? null : guild;
	}

	/** This character's own pouch and bank; empty for a record without a character ID. */
	static String balances(UUID owner, RPCharacter character) {
		CharacterRef ref;
		try {
			ref = new CharacterRef(owner, UUID.fromString(character.getId()));
		} catch (IllegalArgumentException | NullPointerException notACharacterId) {
			return "";
		}
		if (!wallet.available()) return Texts.plain("selection.pouch-bank-unavailable");
		return Texts.plain("selection.pouch-bank", "pouch", PaidChangeService.formatCents(wallet.balance(ref, Account.POUCH)), "bank", PaidChangeService.formatCents(wallet.balance(ref, Account.BANK)));
	}

	/** The card keeps to who the character is; the Play tooltip carries the rest. */
	static Component characterCard(RPCharacter character, String blockReason) {
		TextComponent.Builder card = Component.text()
				.append(Component.text(name(character), PALE, TextDecoration.BOLD));
		line(card, joined(race(character), className(character), age(character)), TEAL);
		line(card, joined(guild(character), lastPlayed(character)), MUTED);
		if (character.isPrisonSwitch()) line(card, Texts.plain("selection.prison-no-switch-cooldown"), TEAL);
		if (blockReason != null) line(card, blockReason, WARN);
		return card.build();
	}

	/** Background and clues pages, traits on hover; null when the character has none of them. */
	static Component extras(Session session, RPCharacter character) {
		List<Component> parts = new ArrayList<>();
		String id = character.getId();
		if (!background(character).isBlank()) {
			parts.add(link(Texts.part("selection.background"), Texts.plain("selection.read-s-background", "character", name(character)), session,
					s -> navigate(s, v -> v.reading = id)));
		}
		hover(parts, Texts.plain("selection.traits"), traits.apply(character));
		List<String> clues = character.getPlayerClues() == null ? List.of() : character.getPlayerClues();
		if (character.getCluesNeeded() > 0 || !clues.isEmpty()) {
			parts.add(link(Texts.part("selection.clues"), cluesText(character), session, s -> navigate(s, v -> v.clues = id)));
		}
		return parts.isEmpty() ? null : Component.join(JoinConfiguration.separator(Component.text(" • ", DIM)), parts);
	}

	/** The way to end the character, on a line of its own below everything else. */
	private static Component endLink(Session session, RPCharacter character) {
		String id = character.getId();
		return Component.text().append(Component.newline())
				.append(link(Texts.part("selection.end-link"), Texts.plain("selection.end-link-hover"), session,
						s -> navigate(s, v -> { v.ending = id; v.sure = false; })))
				.build();
	}

	private static String cluesText(RPCharacter character) {
		List<String> clues = character.getPlayerClues() == null ? List.of() : character.getPlayerClues();
		String text = clues.isEmpty() ? Texts.plain("selection.no-clues-yet") : plain(clues);
		int missing = character.getCluesNeeded() - clues.size();
		if (missing > 0) text += "\n" + Texts.plain("selection.clues-needed", "count", missing);
		return text;
	}

	private static void hover(List<Component> parts, String label, List<String> lines) {
		String contents = lines == null ? "" : plain(lines);
		if (!contents.isBlank()) parts.add(Component.text(label, MUTED).hoverEvent(HoverEvent.showText(Component.text(contents))));
	}

	private static String background(RPCharacter character) {
		return character.getDescription() == null ? "" : plain(character.getDescription());
	}

	private static String plain(List<String> lines) {
		return String.join("\n", lines.stream().map(ClueFormatter::stripColor).toList()).strip();
	}

	/** Birthday, playtime and money, one per line. */
	static String details(UUID owner, RPCharacter character) {
		List<String> lines = new ArrayList<>();
		String born = birthday(character);
		if (born != null) lines.add(Texts.plain("selection.born", "born", born));
		lines.add(Texts.plain("selection.played", "time", formatPlaytime(character.getOnlinePlaytimeSeconds())));
		String money = balances(owner, character);
		if (!money.isEmpty()) lines.add(money);
		return String.join("\n", lines);
	}

	private static String lastPlayed(RPCharacter character) {
		if (character.getLastPlayedAt() == null) return null;
		long seconds = Duration.between(character.getLastPlayedAt(), Instant.now()).getSeconds();
		return seconds < 3600 ? Texts.plain("selection.last-played-1h-ago") : Texts.plain("selection.last-played-ago", "time", AgeFormatter.formatAge(seconds));
	}

	static Component memorialCard(RPCharacter character) {
		String fate = character.getStatus() == Status.MISSING ? Texts.plain("selection.missing") : Texts.plain("selection.deceased");
		if (character.getStatus() == Status.DEAD && character.getDiedAt() != null) {
			fate += " " + FantasyCalendar.formatDate(character.getDiedAt().toEpochMilli());
		}
		return Component.text()
				.append(Component.text("† " + name(character), PALE, TextDecoration.ITALIC))
				.append(Component.newline())
				.append(Component.text(joined(race(character), className(character), fate), MUTED))
				.build();
	}

	private static void line(TextComponent.Builder card, String text, TextColor color) {
		if (text.isEmpty()) return;
		card.append(Component.newline()).append(Component.text(text, color));
	}

	private static String joined(String... parts) {
		List<String> present = new ArrayList<>();
		for (String part : parts) {
			if (part != null && !part.isBlank()) present.add(part);
		}
		return String.join(" • ", present);
	}

	private static String name(RPCharacter character) {
		return character.getName() == null || character.getName().isBlank() ? Texts.plain("selection.unnamed") : character.getName();
	}

	private static String race(RPCharacter character) {
		return character.getRace() == null ? null : ClueFormatter.stripColor(character.getRace().getName());
	}

	static String className(RPCharacter character) {
		String id = character.getMMOClass();
		if (id == null || id.isBlank()) return null;
		try {
			PlayerClass playerClass = MMOCore.plugin.classManager.get(id);
			if (playerClass != null && playerClass.getName() != null) return ClueFormatter.stripColor(playerClass.getName());
		} catch (RuntimeException ignored) {
			// MMOCore not ready or the class was removed; fall back to the stored id.
		}
		return id.charAt(0) + id.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
	}

	private static String age(RPCharacter character) {
		return birthday(character) == null ? null : Texts.plain("selection.age", "age", AgeCalculator.formatAge(character.getBirthday()));
	}

	private static String birthday(RPCharacter character) {
		String birthday = character.getBirthday();
		if (birthday == null || birthday.isBlank() || FantasyCalendar.fromIso(birthday) == null) return null;
		return FantasyCalendar.formatBirthday(birthday);
	}

	static String formatPlaytime(int seconds) {
		long minutes = Math.max(0L, seconds) / 60;
		return (minutes / 1440) + "d " + (minutes / 60 % 24) + "h " + (minutes % 60) + "m";
	}

	/**
	 * Re-resolves by id so a stale button can't play a character that has since changed. A switch that
	 * starts the cooldown opens the warning page first, unless the player {@code accepted} the cooldown
	 * length it would start now; a changed length (a rank change while the page was open) is shown again.
	 */
	private static void play(Session session, String characterId, SwitchCooldown accepted) {
		RPCharacter character = session.data.getCharacterById(characterId);
		session.confirming = null;
		if (character == null || character.getStatus() != Status.ALIVE) {
			notice(session, Texts.plain("selection.character-no-longer-played"));
			return;
		}
		String reason = session.actions.blockReason(character);
		if (reason != null) {
			notice(session, reason);
			return;
		}
		SwitchCooldown current = session.actions.switchCooldown(character);
		// Only the length is agreed to; a renamed or fallen character left behind is no reason to ask again.
		if (current != null && (accepted == null || current.days() != accepted.days())) {
			session.revision++;
			session.confirming = characterId;
			session.notice = accepted == null ? null : termsChanged();
			render(session);
			return;
		}
		end(session);
		session.player.closeDialog();
		session.actions.play(character);
	}

	private static void endCharacter(Session session, String characterId) {
		RPCharacter character = session.data.getCharacterById(characterId);
		boolean alive = character != null && character.getStatus() == Status.ALIVE;
		if (alive && clock.getAsLong() - session.sureAt < END_CONFIRM_DELAY_MS) {
			// Too soon after the page opened to be a deliberate second confirmation; ask again.
			notice(session, endTooSoon());
			return;
		}
		session.ending = null;
		if (!alive) {
			notice(session, Texts.plain("selection.character-already-gone"));
			return;
		}
		boolean ended;
		try {
			ended = session.actions.endCharacter(character);
		} catch (RuntimeException failure) {
			// The death may already be saved, so this must not claim the character survived.
			Logger.getLogger(CharacterSelectView.class.getName()).log(Level.WARNING,
					"Could not end character " + characterId + " for " + session.player.getUniqueId(), failure);
			if (session.live()) notice(session, Texts.plain("selection.something-went-wrong-check"));
			return;
		}
		if (!session.live()) return;
		if (ended) session.selected = null;
		notice(session, ended ? Texts.plain("selection.died-find-them-memorials", "character", name(character))
				: Texts.plain("selection.character-could-not-ended"));
	}

	private static void create(Session session) {
		String reason = createBlockReason(session.player, session.data);
		if (reason != null) {
			notice(session, reason + ".");
			return;
		}
		end(session);
		session.player.closeDialog();
		session.actions.create();
	}

	/** Body text that runs a guarded callback, like a button. */
	private static Component link(Component label, String hover, Session session, Consumer<Session> onClick) {
		int seen = session.revision;
		return label.hoverEvent(HoverEvent.showText(Component.text(hover)))
				.clickEvent(clickEvents.apply(audience -> {
					if (session.accepts(audience, seen)) onClick.accept(session);
				}, CALLBACKS));
	}

	private static ActionButton button(Component label, String tooltip, int width, Session session,
			Consumer<Session> onClick) {
		int seen = session.revision;
		ActionButton.Builder builder = ActionButton.builder(label).width(width)
				.action(DialogAction.customClick((response, audience) -> {
					if (session.accepts(audience, seen)) onClick.accept(session);
				}, CALLBACKS));
		if (tooltip != null) builder.tooltip(Component.text(tooltip));
		return builder.build();
	}

	/** The guild belonging to the character shown on this card. */
	static String simpleFactionsGuild(UUID characterId) {
		if (!Bukkit.getPluginManager().isPluginEnabled("SimpleFactions")) return null;
		try {
			return SimpleFactionsGuild.name(characterId);
		} catch (NoClassDefFoundError | RuntimeException failure) {
			return null;
		}
	}

	/** Keeps SimpleFactions types out of the view so it loads without SimpleFactions. */
	static final class SimpleFactionsGuild {
		private SimpleFactionsGuild() {}

		static String name(UUID characterId) {
			if (!net.tfminecraft.simplefactions.api.SimpleFactionsApi.ready()) return null;
			net.tfminecraft.simplefactions.guild.Guild guild =
					net.tfminecraft.simplefactions.managers.FactionManager.getGuildByMember(characterId);
			return guild == null || guild.getName() == null ? "" : ClueFormatter.stripColor(guild.getName());
		}
	}
}
