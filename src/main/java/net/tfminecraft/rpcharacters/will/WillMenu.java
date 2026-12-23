package net.tfminecraft.rpcharacters.will;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextDecoration;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.body.CharacterSelectView;
import net.tfminecraft.rpcharacters.body.SelectPortraits;
import net.tfminecraft.rpcharacters.estate.EstateHooks;
import net.tfminecraft.rpcharacters.estate.EstateLink;
import net.tfminecraft.rpcharacters.loaders.RaceLoader;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.paidchange.DenarEconomyWallet;
import net.tfminecraft.rpcharacters.paidchange.DenarWallet;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeService;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.will.WillForecast.Guild;
import net.tfminecraft.rpcharacters.will.WillScreens.Button;
import net.tfminecraft.rpcharacters.will.WillScreens.Input;
import net.tfminecraft.rpcharacters.will.WillScreens.Screen;
import net.tfminecraft.rpcharacters.will.WillView.Estate;
import net.tfminecraft.rpcharacters.will.WillView.Row;
import net.tfminecraft.tlibs.character.CharacterInfo;
import net.tfminecraft.tlibs.character.CharacterRef;
import net.tfminecraft.tlibs.character.CharacterSession;
import net.tfminecraft.tlibs.character.CharacterStatus;
import net.tfminecraft.tlibs.character.Characters;

/**
 * {@code /will} and the Character Info button (design W3): the current character's heir with their portrait,
 * what the estate holds today and who would take it, and naming or revoking an heir. The session is captured
 * when the menu opens and re-checked on every click; the heir is never told.
 */
public final class WillMenu {
    static final double NEARBY_BLOCKS = 16;
    static final int PORTRAIT_CACHE = 64;
    static BiConsumer<Player, Screen> screens = WillScreens::show;
    static DenarWallet wallet = new DenarEconomyWallet();
    static CharacterSelectView.PortraitLoader portraits = SelectPortraits::load;
    static BiFunction<ClickCallback<Audience>, ClickCallback.Options, ClickEvent> clickEvents = ClickEvent::callback;
    static Executor mainThread = task -> Bukkit.getScheduler().runTask(RPCharacters.plugin, task);
    static LongSupplier clock = System::currentTimeMillis;

    /** Painted busts by heir character, so a second open shows the portrait at once. Main thread. */
    private static final Map<UUID, Component> PORTRAITS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Component> eldest) {
            return size() > PORTRAIT_CACHE;
        }
    };

    /** Heirs whose bust is loading. Main thread. */
    private static final Set<UUID> LOADING = new HashSet<>();
    /** Bumped by {@link #reset()}, so a load started before a disable never fills the cache after it. */
    private static int generation;

    /** One open will menu. */
    private static final class Context {
        final Player player;
        final CharacterSession session;
        final PlayerData data;
        final RPCharacter character;

        Context(Player player, CharacterSession session, PlayerData data, RPCharacter character) {
            this.player = player;
            this.session = session;
            this.data = data;
            this.character = character;
        }
    }

    private WillMenu() {}

    public static void open(Player player) {
        PlayerData data = PlayerManager.get(player);
        Optional<CharacterSession> session = Characters.currentSession(player);
        RPCharacter character = data == null || session.isEmpty() ? null
                : data.getCharacterById(session.get().ref().characterId().toString());
        if (character == null) {
            Texts.error(player, "will.need-character");
            return;
        }
        heir(character).ifPresent(WillMenu::prefetch);
        main(new Context(player, session.get(), data, character));
    }

    /** The character's living heir, if one is named. */
    static Optional<CharacterInfo> heir(RPCharacter character) {
        CharacterWill will = character.getWill();
        return will.named() ? WillService.lookup().info(will.heir()).filter(info -> info.status() == CharacterStatus.ALIVE)
                : Optional.empty();
    }

    /** Forgets cached and loading portraits; called on enable and disable. Main thread. */
    public static void reset() {
        generation++;
        PORTRAITS.clear();
        LOADING.clear();
    }

    private static void main(Context ctx) {
        CharacterWill will = ctx.character.getWill();
        String name = WillView.plain(ctx.character.getName());
        UUID self = UUID.fromString(ctx.character.getId());
        Optional<CharacterInfo> heir = will.named() ? WillService.lookup().info(will.heir()) : Optional.empty();
        boolean living = heir.map(info -> info.status() == CharacterStatus.ALIVE).orElse(false);
        boolean unreadable = will.named() && WillService.lookup().unreadable(will.heir());
        Guild guild = WillForecast.guild(self);
        Estate estate = WillView.estate(holdings(self), money(ctx));
        List<Component> lines = new ArrayList<>();
        Component portrait = null;
        if (unreadable) {
            lines.add(WillView.lines(List.of(Texts.part("will.heir-cant-checked-right"),
                    Texts.part("will.if-died-now-estate", "name", name))));
            if (!estate.isEmpty()) lines.add(heirGets(Texts.plain("will.estate-today"), estate, true));
        } else if (living) {
            CharacterInfo info = heir.get();
            portrait = PORTRAITS.getOrDefault(info.ref().characterId(), CharacterSelectView.placeholder(
                    LOADING.contains(info.ref().characterId()) ? CharacterSelectView.loading() : CharacterSelectView.noPortrait()));
            lines.add(WillView.lines(List.of(Component.text(info.name(), Texts.colour("success"), TextDecoration.BOLD),
                    Component.text(about(ctx, info, will), WillView.MUTED))));
            lines.add(Component.text("— ✦ —", WillView.MUTED));
            Optional<WillForecast.Realm> solo = solo(guild);
            // The heir who takes on a realm leads its guild, so guild and faction locks follow the rest.
            lines.add(heirGets(Texts.plain("will.would-get", "name", info.name()), estate, solo.isPresent()
                    || !(guild instanceof Guild.Member) && !(guild instanceof Guild.Unknown)));
            if (solo.isPresent()) {
                lines.add(realmTo(info, solo.get()));
            } else {
                Component elsewhere = elsewhere(ctx, estate, guild);
                if (elsewhere != null) lines.add(elsewhere);
            }
        } else {
            List<Component> top = new ArrayList<>();
            top.add(!will.named() ? Texts.part("will.no-heir") : heir.isEmpty() ? Texts.part("will.heir-missing")
                    : Texts.part("will.heir-died", "heir", heir.get().name()));
            top.add(Texts.part(estate.isEmpty() ? "will.estate-holds-nothing-recorded" : "will.if-died-good-today", "name", name));
            lines.add(WillView.lines(top));
            if (!estate.isEmpty()) lines.add(noHeir(ctx, estate, guild));
            lines.add(Component.text(noHeirNote(guild), WillView.MUTED));
        }
        lines.add(link(ctx, Texts.part("will.rules-link"),
                Texts.plain("will.rules-hover"), () -> rules(ctx)));
        List<Button> buttons = new ArrayList<>();
        buttons.add(button(ctx, will.named() ? Texts.plain("will.change-heir") : Texts.plain("will.name-heir"), values -> ask(ctx)));
        if (will.named()) buttons.add(button(ctx, Texts.plain("will.revoke"), values -> confirm(ctx, null, Texts.plain("will.revoke-nobody-named"))));
        buttons.add(button(ctx, Texts.plain("will.close"), values -> ctx.player.closeDialog()));
        show(ctx, new Screen(Texts.plain("will.will-of", "name", name), portrait, lines, null, buttons));
    }

    private static List<EstateHooks.Held> holdings(UUID self) {
        EstateHooks estates = EstateLink.current();
        return estates == null ? List.of() : estates.holdings(self);
    }

    /** Pouch and bank from the ledger, or null to use DenarEconomy's own line. */
    private static String money(Context ctx) {
        try {
            if (!wallet.available()) return null;
            CharacterRef ref = ctx.session.ref();
            return Texts.plain("will.carried-banked", "pouch", PaidChangeService.formatCents(wallet.balance(ref, DenarWallet.Account.POUCH)), "bank", PaidChangeService.formatCents(wallet.balance(ref, DenarWallet.Account.BANK)));
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /** "Elf · one of your characters · named 3 days ago". */
    private static String about(Context ctx, CharacterInfo heir, CharacterWill will) {
        List<String> parts = new ArrayList<>();
        Race race = heir.raceId() == null ? null : RaceLoader.getByString(heir.raceId());
        if (race != null) parts.add(WillView.plain(race.getName()));
        if (heir.ref().ownerId().equals(ctx.player.getUniqueId())) parts.add(Texts.plain("will.one-characters"));
        if (will.updatedAtMs() != null) {
            long days = Math.max(0, (clock.getAsLong() - will.updatedAtMs()) / 86_400_000L);
            parts.add(days == 0 ? Texts.plain("will.named-today") : days == 1 ? Texts.plain("will.named-yesterday") : Texts.plain("will.named-days-ago", "days", days));
        }
        return String.join(" · ", parts);
    }

    /** {@code guildLocks}: guild and faction locks go with the rest, as they do to an heir without a guild. */
    private static Component heirGets(String heading, Estate estate, boolean guildLocks) {
        List<Component> lines = new ArrayList<>();
        lines.add(WillView.heading(heading));
        if (estate.isEmpty()) lines.add(Texts.part("will.nothing-recorded-today"));
        if (estate.money() != null) lines.add(WillView.money(estate.money()));
        for (Row row : estate.rows()) {
            if (guildLocks || !WillView.GUILD_LOCKS.equals(row.key())) lines.add(WillView.row(row));
        }
        return WillView.lines(lines);
    }

    private static Optional<WillForecast.Realm> solo(Guild guild) {
        return guild instanceof Guild.Member member ? member.soloRealm() : Optional.empty();
    }

    /** A realm this character is alone in is held for the heir, who takes it on if in no faction by then. */
    private static Component realmTo(CharacterInfo heir, WillForecast.Realm realm) {
        return WillView.lines(List.of(WillView.heading(Texts.plain("will.realm")),
                Component.text(realm.name(), WillView.TEXT).append(arrow()).append(Texts.part("will.after-death", "name", heir.name(), "time", span(realm.heirWaitHours()))),
                Texts.part("will.only-if-no-faction", "name", heir.name())));
    }

    /** "24 hours", or minutes for a wait shortened for a rehearsal. */
    static String span(double hours) {
        long minutes = Math.round(hours * 60);
        if (minutes >= 60 && minutes % 60 == 0) {
            return minutes == 60 ? Texts.plain("will.hour") : Texts.plain("will.hours", "count", minutes / 60);
        }
        return minutes == 1 ? Texts.plain("will.minute") : Texts.plain("will.minutes", "count", minutes);
    }

    /** With an heir and a guild, guild and faction locks go to the guild's leader, else the realm's. */
    private static Component elsewhere(Context ctx, Estate estate, Guild guild) {
        Row locks = estate.rows().stream().filter(row -> WillView.GUILD_LOCKS.equals(row.key())).findFirst().orElse(null);
        if (locks == null || guild instanceof Guild.None) return null;
        Component to = guild instanceof Guild.Member member ? locksTo(ctx, member)
                : Texts.part("will.guilds-leader-else-realms");
        return WillView.lines(List.of(WillView.heading(Texts.plain("will.goes-elsewhere")), WillView.row(locks).append(arrow()).append(to)));
    }

    private static Component noHeir(Context ctx, Estate estate, Guild guild) {
        List<Component> lines = new ArrayList<>();
        // A solo realm closes before its estate is decided, so its guild takes nothing; the note says so.
        Guild.Member member = guild instanceof Guild.Member m && m.soloRealm().isEmpty() ? m : null;
        if (estate.money() != null) {
            Component money = WillView.money(estate.money());
            lines.add(member == null ? money
                    : money.append(arrow()).append(Texts.part("will.treasury", "guild", member.name())));
        }
        for (Row row : estate.rows()) {
            Component line = WillView.row(row);
            if (WillView.LETTERS.equals(row.key())) line = line.append(arrow()).append(Texts.part("will.back-writers"));
            else if (member != null) line = line.append(arrow()).append(WillView.GUILD_LOCKS.equals(row.key())
                    ? locksTo(ctx, member) : propertyTo(ctx, member));
            lines.add(line);
        }
        return WillView.lines(lines);
    }

    private static String noHeirNote(Guild guild) {
        String alts = Texts.plain("will.other-characters-get-nothing");
        if (guild instanceof Guild.None) return Texts.plain("will.youre-no-guild-so");
        if (!(guild instanceof Guild.Member member)) {
            return Texts.plain("will.money-goes-guild-property");
        }
        if (member.soloRealm().isPresent()) {
            return Texts.plain("will.youre-only-member-so", "guild", member.soloRealm().get().name(), "note", alts);
        }
        if (member.youLead()) {
            return Texts.plain("will.lead-so-its-next", "guild", member.name(), "note", alts);
        }
        return member.leader().map(leader -> Texts.plain("will.leads", "leader", leader.name(), "guild", member.name(), "note", alts))
                .orElse(Texts.plain("will.no-leader-so-property", "guild", member.name(), "note", alts));
    }

    /** Property waits while the guild has no living leader, so a successor is never promised. */
    private static Component propertyTo(Context ctx, Guild.Member member) {
        if (member.youLead()) return Texts.part("will.next-leader", "guild", member.name());
        return member.leader().map(leader -> WillView.named(leader, ctx.data, WillView.TEXT))
                .orElse(Texts.part("will.waits-next-leader", "guild", member.name()));
    }

    /** The guild's leader, else the realm's; a leader's successor is not known until the death. */
    private static Component locksTo(Context ctx, Guild.Member member) {
        if (member.youLead()) {
            return member.realmLeader().map(realm -> Texts.part("will.next-leader-else", "guild", member.name(),
                    "leader", WillView.named(realm, ctx.data, WillView.TEXT)))
                    .orElse(Texts.part("will.next-leader", "guild", member.name()));
        }
        Optional<CharacterInfo> to = member.leader().or(member::realmLeader);
        return to.map(info -> WillView.named(info, ctx.data, WillView.TEXT))
                .orElse(Texts.part("will.waits-next-leader", "guild", member.name()));
    }

    private static Component arrow() {
        return Component.text(" → ", WillView.MUTED);
    }

    /**
     * Loads the heir's bust into the cache. It is only ever cached, never shown when it arrives, so a late portrait
     * cannot appear over another screen; it is fetched when a character starts playing and when an heir is named,
     * so it is usually ready when /will opens.
     */
    static void prefetch(CharacterInfo heir) {
        UUID id = heir.ref().characterId();
        if (PORTRAITS.containsKey(id) || !LOADING.add(id)) return;
        CompletableFuture<BufferedImage> future;
        try {
            Player owner = WillView.online.apply(heir.ref().ownerId());
            future = portraits.load(heir.ref().ownerId(), id.toString(),
                    owner == null ? null : CharacterSelectView.accountSkin(owner));
        } catch (RuntimeException | LinkageError unavailable) {
            future = null;
        }
        if (future == null) future = CompletableFuture.completedFuture(null);
        int started = generation;
        future.whenComplete((front, error) -> dispatch(() -> {
            if (started != generation) return;
            BufferedImage image = error == null ? front : null;
            LOADING.remove(id);
            PORTRAITS.put(id, image == null ? CharacterSelectView.placeholder(CharacterSelectView.noPortrait())
                    : CharacterSelectView.bust(image));
        }));
    }

    private static void dispatch(Runnable task) {
        try {
            mainThread.execute(task);
        } catch (RuntimeException disabled) {
            // The plugin is shutting down; the menu goes with it.
        }
    }

    private static void rules(Context ctx) {
        List<String> rules = List.of(
                Texts.plain("will.name-one-living-character"),
                Texts.plain("will.fixed-moment-character-dies"),
                Texts.plain("will.everything-passes-24-hours"),
                Texts.plain("will.heir-collects-stored-items"),
                Texts.plain("will.no-living-heir-money"),
                // Only a SimpleFactions that seats will heirs lets a realm pass.
                WillForecast.heirWaitHours.get() == null ? Texts.plain("will.leading-guild-realm-never")
                        : Texts.plain("will.leading-never-passes-except"));
        List<Component> lines = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            lines.add(Component.text((i + 1) + " ", Texts.colour("accent")).append(Component.text(rules.get(i), WillView.TEXT)));
        }
        lines.add(Texts.part("will.also-change-profile-tfminecraft"));
        show(ctx, new Screen(Texts.plain("will.rules-title"), null, lines, null, List.of(button(ctx, Texts.plain("will.back"), values -> main(ctx)))));
    }

    private static void ask(Context ctx) {
        List<Component> lines = new ArrayList<>();
        List<CharacterInfo> own = own(ctx);
        if (!own.isEmpty()) lines.add(picks(ctx, Texts.plain("will.characters"), own, info -> race(info)));
        List<Map.Entry<CharacterInfo, Integer>> near = nearby(ctx);
        if (!near.isEmpty()) {
            Map<CharacterInfo, Integer> blocks = new LinkedHashMap<>();
            near.forEach(entry -> blocks.put(entry.getKey(), entry.getValue()));
            lines.add(picks(ctx, Texts.plain("will.nearby"), List.copyOf(blocks.keySet()), info -> Texts.plain("will.blocks", "count", blocks.get(info))));
        }
        lines.add(WillView.heading(Texts.plain("will.anyone-else")));
        List<Button> buttons = List.of(button(ctx, Texts.plain("will.find"), values -> find(ctx, values.apply("heir"))),
                button(ctx, Texts.plain("will.back"), values -> main(ctx)));
        show(ctx, new Screen(Texts.plain("will.name-heir"), null, lines, new Input("heir", Texts.plain("will.character-name"), List.of()), buttons));
    }

    private static Component picks(Context ctx, String heading, List<CharacterInfo> infos,
            java.util.function.Function<CharacterInfo, String> detail) {
        List<Component> lines = new ArrayList<>();
        lines.add(WillView.heading(heading));
        for (CharacterInfo info : infos) {
            Component name = link(ctx, Component.text(info.name(), WillView.TEXT, TextDecoration.UNDERLINED),
                    Texts.plain("will.name-hover", "name", info.name()), () -> chosen(ctx, info));
            String more = detail.apply(info);
            lines.add(WillView.face(info, ctx.data).append(name)
                    .append(more == null || more.isEmpty() ? Component.empty() : Component.text(" " + more, WillView.MUTED)));
        }
        return WillView.lines(lines);
    }

    /** This account's other living characters. */
    private static List<CharacterInfo> own(Context ctx) {
        List<CharacterInfo> found = new ArrayList<>();
        for (RPCharacter other : ctx.data.getCharacters()) {
            if (other.getId().equalsIgnoreCase(ctx.character.getId())) continue;
            UUID id;
            try {
                id = UUID.fromString(other.getId());
            } catch (IllegalArgumentException notACharacter) {
                continue;
            }
            Characters.info(id).filter(info -> info.status() == CharacterStatus.ALIVE).ifPresent(found::add);
        }
        return found;
    }

    private static void find(Context ctx, String name) {
        List<CharacterInfo> found = new ArrayList<>();
        String wanted = name == null ? "" : name.trim();
        if (!wanted.isEmpty()) {
            for (CharacterInfo info : Characters.findByName(wanted)) {
                if (!info.ref().characterId().toString().equalsIgnoreCase(ctx.character.getId())) found.add(info);
            }
        }
        if (found.isEmpty()) {
            show(ctx, new Screen(Texts.plain("will.no-match"), null, List.of(Texts.part("will.no-other-living-character", "wanted", wanted)), null, List.of(button(ctx, Texts.plain("will.back"), values -> ask(ctx)))));
        } else if (found.size() == 1) {
            chosen(ctx, found.getFirst());
        } else {
            List<String[]> options = new ArrayList<>();
            for (CharacterInfo info : found) options.add(new String[] {info.ref().characterId().toString(), describe(ctx, info)});
            show(ctx, new Screen(Texts.plain("will.several-characters"), null, List.of(Texts.part("will.several-living-characters-share")), new Input("pick", Texts.plain("will.character"), options), List.of(
                            button(ctx, Texts.plain("will.choose"), values -> found.stream()
                                    .filter(info -> info.ref().characterId().toString().equals(values.apply("pick")))
                                    .findFirst().ifPresent(info -> chosen(ctx, info))),
                            button(ctx, Texts.plain("will.back"), values -> ask(ctx)))));
        }
    }

    private static void chosen(Context ctx, CharacterInfo heir) {
        confirm(ctx, heir.ref().characterId(), Texts.plain("will.name-question", "heir", describe(ctx, heir)));
    }

    private static void confirm(Context ctx, UUID heir, String question) {
        show(ctx, new Screen(Texts.plain("will.your-will"), null, List.of(Component.text(question, WillView.TEXT)), null, List.of(
                button(ctx, Texts.plain("will.confirm"), values -> apply(ctx, heir)), button(ctx, Texts.plain("will.back"), values -> main(ctx)))));
    }

    private static void apply(Context ctx, UUID heir) {
        WillService.Change change = WillService.change(ctx.data, ctx.character, ctx.player.getUniqueId(), heir, null);
        ctx.player.closeDialog();
        if (change.applied()) {
            Texts.success(ctx.player, heir == null ? "will.revoked" : "will.heir-named");
            heir(ctx.character).ifPresent(WillMenu::prefetch);
            return;
        }
        Texts.error(ctx.player, switch (change.verdict()) {
            case OK -> "will.not-saved";
            case HEIR_UNREADABLE -> "will.heir-unreadable";
            default -> "will.heir-refused";
        });
    }

    private static void show(Context ctx, Screen screen) {
        screens.accept(ctx.player, screen);
    }

    private static boolean current(Context ctx) {
        if (Characters.isCurrent(ctx.session)) return true;
        ctx.player.closeDialog();
        Texts.error(ctx.player, "will.character-changed");
        return false;
    }

    private static Button button(Context ctx, String label, java.util.function.Consumer<java.util.function.Function<String, String>> action) {
        return new Button(label, values -> {
            if (current(ctx)) action.accept(values);
        });
    }

    /** Body text that acts like a button: once, for this player, while the character is current. */
    private static Component link(Context ctx, Component label, String hover, Runnable action) {
        return label.hoverEvent(HoverEvent.showText(Component.text(hover))).clickEvent(clickEvents.apply(audience -> {
            if (audience == ctx.player && current(ctx)) action.run();
        }, WillScreens.ONCE));
    }

    /** Characters played by players within 16 blocks, excluding this one, with their distance. */
    private static List<Map.Entry<CharacterInfo, Integer>> nearby(Context ctx) {
        List<Map.Entry<CharacterInfo, Integer>> found = new ArrayList<>();
        Player self = ctx.player;
        for (Player other : self.getWorld().getPlayers()) {
            if (other == self) continue;
            double distance = other.getLocation().distance(self.getLocation());
            if (distance > NEARBY_BLOCKS) continue;
            Characters.currentSession(other).flatMap(session -> Characters.info(session.ref().characterId()))
                    .filter(CharacterInfo::alive)
                    .ifPresent(info -> found.add(Map.entry(info, (int) Math.round(distance))));
        }
        return found;
    }

    private static String race(CharacterInfo info) {
        Race race = info.raceId() == null ? null : RaceLoader.getByString(info.raceId());
        return race == null ? info.raceId() : WillView.plain(race.getName());
    }

    private static String describe(Context ctx, CharacterInfo info) {
        return Texts.plain(info.ref().ownerId().equals(ctx.player.getUniqueId()) ? "will.described-own" : "will.described",
                "name", info.name(), "race", String.valueOf(race(info)),
                "id", info.ref().characterId().toString().substring(0, 8));
    }
}
