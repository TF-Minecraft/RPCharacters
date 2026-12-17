package net.tfminecraft.rpcharacters.pvp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import net.kyori.adventure.text.Component;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.loaders.DuelLoader;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.permadeath.PermadeathBattleExemption;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.tlibs.feedback.MessageType;

/**
 * Friendly duels. Only damage between the two duellists belongs to the duel: it is given
 * back when the duel ends, the wear it puts on their gear is spared, and a blow that would
 * kill ends the duel instead. Anything else that happens to them stays real, so a duel
 * can't heal or shield anyone.
 */
public final class Duels {

	/** How a duel ended, and whether hunger, mana and effects go back too. */
	enum Ending {
		WON(true, null),
		YIELDED(true, null),
		TIMEOUT(true, "duel.reason-timeout"),
		APART(true, "duel.reason-apart"),
		LEFT(true, "duel.reason-left"),
		FIGHT(true, "duel.reason-fight"),
		BATTLE(true, "duel.reason-battle"),
		GAMEMODE(true, "duel.reason-gamemode"),
		DIED(true, "duel.reason-died"),
		STOPPED(true, "duel.reason-stopped"),
		/** Someone else joined in, so only the duel's own damage is given back. */
		INTERRUPTED(false, null);

		private final boolean fullRestore;
		private final String reasonKey;

		Ending(boolean fullRestore, String reasonKey) {
			this.fullRestore = fullRestore;
			this.reasonKey = reasonKey;
		}
	}

	private record Challenge(UUID challenger, UUID target, long expiresAtMs, DuelBanner banner) {
	}

	/** Effects whose damage has no attacker, so the duel tracks who applied them. */
	private static final Set<PotionEffectType> LINGERING_EFFECTS = Set.of(PotionEffectType.POISON, PotionEffectType.WITHER);
	/** What wears when a duellist shoots. */
	private static final Set<Material> SHOT_WEAPONS = Set.of(Material.BOW, Material.CROSSBOW, Material.TRIDENT);

	private static final Map<UUID, Challenge> challengesByChallenger = new LinkedHashMap<>();
	private static final Map<UUID, Duel> duelsByPlayer = new HashMap<>();
	private static Predicate<Player> downed = player -> false;
	private static BukkitTask ticker;

	private Duels() {
	}

	public static void start(Predicate<Player> downedCheck) {
		downed = downedCheck;
		if (ticker != null) {
			ticker.cancel();
		}
		ticker = Bukkit.getScheduler().runTaskTimer(RPCharacters.plugin, Duels::tick, 10L, 10L);
	}

	/** Everyone duelling gets back what their duel took before the server stops. */
	public static void shutdown() {
		if (ticker != null) {
			ticker.cancel();
			ticker = null;
		}
		for (Duel duel : activeDuels()) {
			end(duel, Ending.STOPPED, null);
		}
		for (Challenge challenge : challengesByChallenger.values()) {
			challenge.banner().remove();
		}
		challengesByChallenger.clear();
	}

	public static boolean isDuelling(UUID playerId) {
		return duelsByPlayer.containsKey(playerId);
	}

	static void challenge(Player challenger, Player target) {
		if (challenger.getUniqueId().equals(target.getUniqueId())) {
			Texts.error(challenger, "duel.self");
			return;
		}
		Challenge theirs = challengesByChallenger.get(target.getUniqueId());
		if (theirs != null && theirs.target().equals(challenger.getUniqueId())) {
			accept(challenger, target.getUniqueId().toString());
			return;
		}
		if (!canDuel(challenger, target)) {
			return;
		}
		Challenge earlier = challengesByChallenger.remove(challenger.getUniqueId());
		if (earlier != null) {
			earlier.banner().remove();
		}
		if (earlier != null && !earlier.target().equals(target.getUniqueId())) {
			Player old = Bukkit.getPlayer(earlier.target());
			if (old != null) {
				Texts.info(old, "duel.withdrawn-target", "name", name(challenger));
			}
		}
		challengesByChallenger.put(challenger.getUniqueId(), new Challenge(challenger.getUniqueId(),
				target.getUniqueId(), System.currentTimeMillis() + DuelLoader.getChallengeMs(), DuelBanner.plant(challenger, target)));
		Texts.info(challenger, "duel.challenge-sent", "name", name(target),
				"seconds", DuelLoader.getChallengeSeconds());
		String id = challenger.getUniqueId().toString();
		Texts.confirm(target, "duel.challenge-received", "name", name(challenger), "id", id);
	}

	static void accept(Player target, String from) {
		Challenge challenge = challengeTo(target, from);
		Player challenger = challenge == null ? null : Bukkit.getPlayer(challenge.challenger());
		if (challenger == null) {
			Texts.error(target, "duel.no-challenge");
			return;
		}
		if (!canDuel(target, challenger)) {
			return;
		}
		// No challenge back the other way can exist: challenging your challenger accepts theirs.
		challengesByChallenger.remove(challenger.getUniqueId());
		begin(challenger, target, challenge.banner());
	}

	static void decline(Player target, String from) {
		Challenge challenge = challengeTo(target, from);
		if (challenge == null) {
			Texts.error(target, "duel.no-challenge");
			return;
		}
		challengesByChallenger.remove(challenge.challenger());
		challenge.banner().remove();
		Player challenger = Bukkit.getPlayer(challenge.challenger());
		if (challenger != null) {
			Texts.info(challenger, "duel.declined-challenger", "name", name(target));
			Texts.info(target, "duel.declined-target", "name", name(challenger));
		}
	}

	static void cancel(Player challenger) {
		Challenge challenge = challengesByChallenger.remove(challenger.getUniqueId());
		if (challenge == null) {
			Texts.error(challenger, "duel.nothing-to-cancel");
			return;
		}
		challenge.banner().remove();
		Player target = Bukkit.getPlayer(challenge.target());
		if (target != null) {
			Texts.info(target, "duel.withdrawn-target", "name", name(challenger));
			Texts.info(challenger, "duel.withdrawn-challenger", "name", name(target));
		}
	}

	static void yield(Player player) {
		Duel duel = duelsByPlayer.get(player.getUniqueId());
		if (duel == null) {
			Texts.error(player, "duel.not-duelling");
			return;
		}
		end(duel, Ending.YIELDED, player);
	}

	/**
	 * Before other plugins settle the hit: duellists can't hurt other players, or each other
	 * during the countdown. Anything else hurting a duellist, or a duellist fighting a mob,
	 * interrupts the duel, so mana or hunger spent outside it is never handed back.
	 */
	static void screenDamage(EntityDamageEvent event) {
		Entity source = causingEntity(event);
		Player attacker = source instanceof Player player ? player : null;
		Duel own = attacker == null ? null : duelsByPlayer.get(attacker.getUniqueId());
		if (!(event.getEntity() instanceof Player victim)) {
			// Armour stands are often furniture; knocking one is no fight.
			if (own != null && event.getEntity() instanceof LivingEntity && !(event.getEntity() instanceof ArmorStand)) {
				end(own, Ending.INTERRUPTED, attacker);
			}
			return;
		}
		if (own != null && !attacker.getUniqueId().equals(victim.getUniqueId())
				&& (!own.includes(victim.getUniqueId()) || !own.isFighting())) {
			event.setCancelled(true);
			return;
		}
		Duel duel = duelsByPlayer.get(victim.getUniqueId());
		if (duel != null && source != null && !source.getUniqueId().equals(victim.getUniqueId())
				&& !source.getUniqueId().equals(duel.opponentOf(victim.getUniqueId()))) {
			end(duel, Ending.INTERRUPTED, victim);
		}
	}

	/** After the hit lands: remember what the duel cost so it can be given back. */
	static void recordDamage(EntityDamageEvent event) {
		if (!(event.getEntity() instanceof Player victim)) {
			return;
		}
		Duel duel = duelsByPlayer.get(victim.getUniqueId());
		if (duel == null || !duel.isFighting()) {
			return;
		}
		if (!countsForDuel(event, victim, duel)) {
			// This hurt's armour wear comes next and is real, even on the tick of a duel blow.
			duel.clearWear(victim.getUniqueId(), Duel.Wear.ARMOUR);
			return;
		}
		int tick = Bukkit.getCurrentTick();
		duel.wears(victim.getUniqueId(), Duel.Wear.ARMOUR, tick);
		if (causingEntity(event) != null) {
			boolean projectile = directlyByProjectile(event);
			duel.touchedByOpponent(victim.getUniqueId(), projectile ? Duel.Touch.PROJECTILE : Duel.Touch.HIT, tick);
			// Only a swing wears the held weapon; a bow or trident wears when shot, a skill or cloud not at all.
			if (!projectile && (event.getCause() == DamageCause.ENTITY_ATTACK || event.getCause() == DamageCause.ENTITY_SWEEP_ATTACK)
					&& causingEntity(event) instanceof Player striker) {
				ItemStack weapon = striker.getInventory().getItemInMainHand();
				if (weapon != null && !weapon.getType().isAir()) {
					duel.swung(striker.getUniqueId(), weapon, tick);
				}
			}
		}
		duel.addDamage(victim.getUniqueId(), Math.max(0.0, Math.min(event.getFinalDamage(), victim.getHealth())));
	}

	/**
	 * Any bow, crossbow or trident shot a duellist makes during the fight wears nothing, hit or
	 * miss: the wear comes as it is shot, before anyone knows where it lands.
	 */
	static void recordShot(Entity shooter) {
		Duel duel = fightingDuelOf(shooter);
		if (duel != null) {
			duel.wears(shooter.getUniqueId(), Duel.Wear.SHOT, Bukkit.getCurrentTick());
		}
	}

	/**
	 * A duel blow or shot wears gear on its own tick: the struck player's armour or raised
	 * shield, the weapon the striker swung (once per swing), the shooter's bow. Only that gear's
	 * wear on that tick is spared; a tool mining, an elytra gliding or any other wear stays real.
	 */
	static void spareDuelWear(PlayerItemDamageEvent event) {
		Player player = event.getPlayer();
		Duel duel = fightingDuelOf(player);
		if (duel == null) {
			return;
		}
		UUID id = player.getUniqueId();
		int tick = Bukkit.getCurrentTick();
		ItemStack item = event.getItem();
		if (item.isSimilar(player.getInventory().getItemInMainHand()) && duel.takeSwing(id, item, tick)) {
			event.setCancelled(true);
		} else if ((duel.wearsAt(id, Duel.Wear.ARMOUR, tick) && isWornArmourOrShield(player, item))
				|| (duel.wearsAt(id, Duel.Wear.SHOT, tick) && SHOT_WEAPONS.contains(item.getType()))) {
			event.setCancelled(true);
		}
	}

	/**
	 * Breaking a block or using an item wears it after this, so a swing left over from the same
	 * tick (its wear skipped by Unbreaking) can't cover that wear.
	 */
	static void forgetSwing(Player player) {
		Duel duel = duelsByPlayer.get(player.getUniqueId());
		if (duel != null) {
			duel.forgetSwing(player.getUniqueId());
		}
	}

	private static boolean isWornArmourOrShield(Player player, ItemStack item) {
		if (item.getType() == Material.SHIELD) {
			return item.isSimilar(player.getActiveItem());
		}
		if (item.getType() == Material.ELYTRA) {
			return false;
		}
		for (ItemStack worn : player.getInventory().getArmorContents()) {
			if (item.isSimilar(worn)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Called with a blow that would kill. If it is the duel's, the victim loses the duel
	 * instead of dying, so no knockout, death, grave or strike follows.
	 */
	public static boolean settleLethalBlow(EntityDamageEvent event, Player victim) {
		Duel duel = duelsByPlayer.get(victim.getUniqueId());
		if (duel == null || !duel.isFighting() || !countsForDuel(event, victim, duel)) {
			return false;
		}
		event.setCancelled(true);
		end(duel, Ending.WON, victim);
		return true;
	}

	/** A real fight takes over: its players' duels end, mended, before it starts. */
	static void endFor(Collection<UUID> players, Ending ending) {
		for (UUID id : players) {
			Duel duel = duelsByPlayer.get(id);
			if (duel != null) {
				end(duel, ending, Bukkit.getPlayer(id));
			}
		}
	}

	/** Leaving for character selection withdraws open challenges, as a logout does. */
	public static void forget(Player player) {
		challengesByChallenger.values().removeIf(c -> {
			if (c.challenger().equals(player.getUniqueId()) || c.target().equals(player.getUniqueId())) {
				c.banner().remove();
				return true;
			}
			return false;
		});
	}

	static void handleQuit(Player player) {
		forget(player);
		Duel duel = duelsByPlayer.get(player.getUniqueId());
		if (duel != null) {
			end(duel, Ending.LEFT, player);
		}
	}

	static void handleDeath(Player player) {
		Duel duel = duelsByPlayer.get(player.getUniqueId());
		if (duel != null) {
			end(duel, Ending.DIED, player);
		}
	}

	static void tick() {
		long now = System.currentTimeMillis();
		Iterator<Challenge> challenges = challengesByChallenger.values().iterator();
		while (challenges.hasNext()) {
			Challenge challenge = challenges.next();
			if (now < challenge.expiresAtMs()) {
				continue;
			}
			challenges.remove();
			challenge.banner().remove();
			Player challenger = Bukkit.getPlayer(challenge.challenger());
			Player target = Bukkit.getPlayer(challenge.target());
			if (challenger != null && target != null) {
				Texts.info(challenger, "duel.challenge-expired-challenger", "name", name(target));
				Texts.info(target, "duel.challenge-expired-target", "name", name(challenger));
			}
		}
		for (Duel duel : activeDuels()) {
			checkStillDuelling(duel, now);
		}
	}

	private static void checkStillDuelling(Duel duel, long now) {
		Player first = Bukkit.getPlayer(duel.first());
		Player second = Bukkit.getPlayer(duel.second());
		if (first == null || second == null) {
			end(duel, Ending.LEFT, first == null ? second : first);
			return;
		}
		for (Player player : List.of(first, second)) {
			if (!fightsInGameMode(player)) {
				end(duel, Ending.GAMEMODE, player);
				return;
			}
			if (PermadeathBattleExemption.isInStartedBattle(player)) {
				end(duel, Ending.BATTLE, player);
				return;
			}
		}
		Location a = first.getLocation();
		Location b = second.getLocation();
		double leash = DuelLoader.getLeashRange();
		if (a.getWorld() != b.getWorld() || a.distanceSquared(b) > leash * leash) {
			end(duel, Ending.APART, first);
			return;
		}
		long maxMs = DuelLoader.getMaxMs();
		if (duel.isFighting() && maxMs > 0L && now - duel.fightStartedMs() >= maxMs) {
			end(duel, Ending.TIMEOUT, first);
		}
	}

	private static void begin(Player first, Player second, DuelBanner banner) {
		Duel duel = new Duel(first.getUniqueId(), second.getUniqueId());
		duel.banner(banner);
		long now = System.currentTimeMillis();
		duel.snapshot(first.getUniqueId(), DuelSnapshot.take(first, now));
		duel.snapshot(second.getUniqueId(), DuelSnapshot.take(second, now));
		duel.name(first.getUniqueId(), name(first));
		duel.name(second.getUniqueId(), name(second));
		duelsByPlayer.put(first.getUniqueId(), duel);
		duelsByPlayer.put(second.getUniqueId(), duel);
		int countdown = DuelLoader.getCountdownSeconds();
		for (int count = countdown; count >= 1; count--) {
			String shown = Texts.line("duel.countdown", "count", count);
			duel.addTask(Bukkit.getScheduler().runTaskLater(RPCharacters.plugin,
					() -> {
						if (duelsByPlayer.get(duel.first()) == duel) {
							titleBoth(duel, shown);
							soundBoth(duel, Sound.BLOCK_NOTE_BLOCK_BELL, .6f, 1);
						}
					}, (countdown - count) * 20L));
		}
		if (countdown == 0) {
			startFight(duel);
		} else {
			duel.addTask(Bukkit.getScheduler().runTaskLater(RPCharacters.plugin,
					() -> startFight(duel), countdown * 20L));
		}
	}

	private static void startFight(Duel duel) {
		Player first = Bukkit.getPlayer(duel.first());
		Player second = Bukkit.getPlayer(duel.second());
		if (duelsByPlayer.get(duel.first()) != duel || first == null || second == null) {
			return;
		}
		duel.startFight(System.currentTimeMillis());
		titleBoth(duel, Texts.line("duel.fight-title"));
		soundBoth(duel, Sound.BLOCK_BELL_USE, .6f, 1.3f);
		Texts.info(first, "duel.started", "name", name(second));
		Texts.info(second, "duel.started", "name", name(first));
		announce(first, second, "duel.announce-start", "a", name(first), "b", name(second));
	}

	/** {@code subject} is the player the ending is about: the loser, the one who left, and so on. */
	private static void end(Duel duel, Ending ending, Player subject) {
		duelsByPlayer.remove(duel.first());
		duelsByPlayer.remove(duel.second());
		duel.cancelTasks();
		duel.removeBanner();
		long now = System.currentTimeMillis();
		Player first = participant(duel.first(), subject);
		Player second = participant(duel.second(), subject);
		for (Player player : new Player[] { first, second }) {
			if (player == null || player.isDead() || player.getHealth() <= 0) {
				continue;
			}
			mend(player, duel.damageTaken(player.getUniqueId()));
			if (ending.fullRestore) {
				duel.snapshotOf(player.getUniqueId()).restore(player, now);
			}
		}
		tell(duel, ending, subject, first, second);
	}

	/** Names come from the start of the duel: someone logging out no longer has a character to name. */
	private static void tell(Duel duel, Ending ending, Player subject, Player first, Player second) {
		String subjectName = subject == null ? "" : duel.nameOf(subject.getUniqueId());
		if (ending == Ending.WON || ending == Ending.YIELDED) {
			Player winner = subject.getUniqueId().equals(duel.first()) ? second : first;
			if (winner == null) {
				return;
			}
			String winnerName = duel.nameOf(winner.getUniqueId());
			boolean yielded = ending == Ending.YIELDED;
			Texts.success(winner, yielded ? "duel.yield-winner" : "duel.won", "name", subjectName);
			Texts.info(subject, yielded ? "duel.yield-loser" : "duel.lost", "name", winnerName);
			result(winner, "duel.victory-title", yielded ? "duel.yield-victory-subtitle" : "duel.victory-subtitle",
					yielded ? Sound.ENTITY_PLAYER_LEVELUP : Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f,
					"name", subjectName);
			result(subject, yielded ? "duel.yield-title" : "duel.defeat-title", yielded ? "duel.yield-subtitle" : "duel.defeat-subtitle",
					Sound.BLOCK_NOTE_BLOCK_BASS, .8f, "name", winnerName);
			announce(winner, subject, yielded ? "duel.announce-yield" : "duel.announce-win",
					"winner", winnerName, "loser", subjectName);
			return;
		}
		if (ending == Ending.INTERRUPTED) {
			sendAbout(duel, first, MessageType.WARNING, "duel.interrupted", "victim", subjectName);
			sendAbout(duel, second, MessageType.WARNING, "duel.interrupted", "victim", subjectName);
			for (Player player : new Player[] { first, second }) {
				result(player, "duel.interrupted-title", "duel.interrupted-subtitle", Sound.BLOCK_NOTE_BLOCK_BASS, 1,
						"victim", subjectName);
			}
			return;
		}
		Component reason = Texts.part(ending.reasonKey, "name", subjectName);
		// Whoever left or died doesn't need telling.
		boolean subjectGone = ending == Ending.LEFT || ending == Ending.DIED;
		for (Player player : new Player[] { first, second }) {
			if (!(subjectGone && player == subject)) {
				sendAbout(duel, player, MessageType.INFO, "duel.draw", "reason", reason);
				result(player, "duel.draw-title", "duel.draw-subtitle", Sound.BLOCK_NOTE_BLOCK_BASS, 1,
						"reason", reason);
			}
		}
	}

	private static void sendAbout(Duel duel, Player to, MessageType type, String key, String placeholder, Object value) {
		if (to != null) {
			Texts.get(key, type, "name", duel.nameOf(duel.opponentOf(to.getUniqueId())), placeholder, value).send(to);
		}
	}

	/** The health the opponent took, given back up to full. */
	private static void mend(Player player, double amount) {
		if (amount <= 0.0) {
			return;
		}
		double max = 20.0;
		var attribute = player.getAttribute(Attribute.MAX_HEALTH);
		if (attribute != null) {
			max = attribute.getValue();
		}
		player.setHealth(Math.min(max, player.getHealth() + amount));
	}

	private static boolean canDuel(Player self, Player other) {
		String mine = whyNot(self);
		if (mine != null) {
			Texts.error(self, "duel.you-busy", "why", Texts.plain(mine));
			return false;
		}
		String theirs = whyNot(other);
		if (theirs != null) {
			Texts.error(self, "duel.other-busy", "name", name(other), "why", Texts.plain(theirs));
			return false;
		}
		int range = DuelLoader.getChallengeRange();
		Location a = self.getLocation();
		Location b = other.getLocation();
		if (a.getWorld() != b.getWorld() || a.distanceSquared(b) > (double) range * range) {
			Texts.error(self, "duel.too-far", "name", name(other), "range", range);
			return false;
		}
		return true;
	}

	/** The message key saying why this player can't duel, or null if they can. */
	private static String whyNot(Player player) {
		PlayerData data = PlayerManager.get(player);
		if (data == null || !data.hasActiveCharacter()) {
			return "duel.why-character";
		}
		if (duelsByPlayer.containsKey(player.getUniqueId())) {
			return "duel.why-duelling";
		}
		if (!fightsInGameMode(player)) {
			return "duel.why-gamemode";
		}
		if (player.isDead() || downed.test(player)) {
			return "duel.why-down";
		}
		if (PvpSituations.involves(player.getUniqueId())
				|| PvpStartSessions.isActive(player.getUniqueId(), System.currentTimeMillis())) {
			return "duel.why-fight";
		}
		if (PermadeathBattleExemption.isInStartedBattle(player)) {
			return "duel.why-battle";
		}
		return null;
	}

	private static boolean fightsInGameMode(Player player) {
		GameMode mode = player.getGameMode();
		return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
	}

	/**
	 * Damage from the opponent, or burning, poison or wither the opponent is known to have
	 * caused. Lingering damage from anywhere else, such as a lava burn, stays real.
	 */
	private static boolean countsForDuel(EntityDamageEvent event, Player victim, Duel duel) {
		Entity source = causingEntity(event);
		if (source != null) {
			return source.getUniqueId().equals(duel.opponentOf(victim.getUniqueId()));
		}
		UUID id = victim.getUniqueId();
		return switch (event.getCause()) {
			case FIRE_TICK -> duel.isBurningFromOpponent(id);
			case POISON -> duel.hasEffectFromOpponent(id, PotionEffectType.POISON);
			case WITHER -> duel.hasEffectFromOpponent(id, PotionEffectType.WITHER);
			default -> false;
		};
	}

	/** Set alight by the opponent (fire aspect, a flame arrow), or by anything else. */
	static void recordCombust(EntityCombustEvent event) {
		Duel duel = fightingDuelOf(event.getEntity());
		if (duel == null) {
			return;
		}
		Entity combuster = event instanceof EntityCombustByEntityEvent byEntity ? byEntity.getCombuster() : null;
		if (combuster instanceof Projectile projectile) {
			combuster = projectile.getShooter() instanceof Entity shooter ? shooter : null;
		}
		UUID id = event.getEntity().getUniqueId();
		duel.setBurningFromOpponent(id, combuster != null && combuster.getUniqueId().equals(duel.opponentOf(id)));
	}

	/** A splash or lingering potion thrown by the opponent counts like their hit for the effects it gives. */
	static void recordPotionCloud(Entity thrower, Collection<? extends Entity> affected) {
		for (Entity entity : affected) {
			Duel duel = fightingDuelOf(entity);
			if (duel != null && thrower != null && thrower.getUniqueId().equals(duel.opponentOf(entity.getUniqueId()))) {
				duel.touchedByOpponent(entity.getUniqueId(), Duel.Touch.POTION, Bukkit.getCurrentTick());
			}
		}
	}

	/**
	 * Poison and wither are the opponent's only when the way they were applied matches
	 * something the opponent did on that same tick: a tipped arrow with their arrow's hit,
	 * an attack or skill (plugin) effect with their hit, a splash or cloud with their potion.
	 * Commands, food, drinks and every other cause never count, and take a mark back.
	 */
	static void recordEffect(EntityPotionEffectEvent event) {
		PotionEffectType type = event.getModifiedType();
		Duel duel = fightingDuelOf(event.getEntity());
		if (duel == null || !LINGERING_EFFECTS.contains(type)) {
			return;
		}
		UUID id = event.getEntity().getUniqueId();
		boolean added = event.getAction() == EntityPotionEffectEvent.Action.ADDED
				|| event.getAction() == EntityPotionEffectEvent.Action.CHANGED;
		Set<Duel.Touch> from = matchingTouches(event.getCause());
		duel.setEffectFromOpponent(id, type, added && duel.touchedByOpponentAt(id, from, Bukkit.getCurrentTick()));
	}

	private static Set<Duel.Touch> matchingTouches(EntityPotionEffectEvent.Cause cause) {
		if (cause == null) {
			return Set.of();
		}
		return switch (cause) {
			case ARROW -> Set.of(Duel.Touch.PROJECTILE);
			case ATTACK, PLUGIN -> Set.of(Duel.Touch.HIT, Duel.Touch.PROJECTILE);
			case POTION_SPLASH, AREA_EFFECT_CLOUD -> Set.of(Duel.Touch.POTION);
			default -> Set.of();
		};
	}

	private static boolean directlyByProjectile(EntityDamageEvent event) {
		if (event.getDamageSource() != null && event.getDamageSource().getDirectEntity() != null) {
			return event.getDamageSource().getDirectEntity() instanceof Projectile;
		}
		return event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Projectile;
	}

	private static Duel fightingDuelOf(Entity entity) {
		Duel duel = entity instanceof Player ? duelsByPlayer.get(entity.getUniqueId()) : null;
		return duel != null && duel.isFighting() ? duel : null;
	}

	static Entity causingEntity(EntityDamageEvent event) {
		if (event.getDamageSource() != null && event.getDamageSource().getCausingEntity() != null) {
			return event.getDamageSource().getCausingEntity();
		}
		if (event instanceof EntityDamageByEntityEvent byEntity) {
			if (byEntity.getDamager() instanceof Projectile projectile) {
				return projectile.getShooter() instanceof Entity shooter ? shooter : null;
			}
			return byEntity.getDamager();
		}
		return null;
	}

	/** The newest open challenge to this player, from the named challenger if one is given. */
	private static Challenge challengeTo(Player target, String from) {
		Challenge found = null;
		long now = System.currentTimeMillis();
		// A new challenge is always put last, so the last match is the newest.
		for (Challenge challenge : challengesByChallenger.values()) {
			if (challenge.target().equals(target.getUniqueId()) && now < challenge.expiresAtMs()
					&& (from == null || from(challenge, from))) {
				found = challenge;
			}
		}
		return found;
	}

	private static boolean from(Challenge challenge, String from) {
		if (challenge.challenger().toString().equalsIgnoreCase(from)) {
			return true;
		}
		Player challenger = Bukkit.getPlayer(challenge.challenger());
		return challenger != null && challenger.getName().equalsIgnoreCase(from);
	}

	private static List<Duel> activeDuels() {
		return new ArrayList<>(new LinkedHashSet<>(duelsByPlayer.values()));
	}

	private static Player participant(UUID id, Player subject) {
		if (subject != null && subject.getUniqueId().equals(id)) {
			return subject;
		}
		return Bukkit.getPlayer(id);
	}

	private static void titleBoth(Duel duel, String title) {
		for (UUID id : new UUID[] { duel.first(), duel.second() }) {
			Player player = Bukkit.getPlayer(id);
			if (player != null) {
				RPTexts.title(player, title, " ", 0, 25, 5);
			}
		}
	}

	private static void soundBoth(Duel duel, Sound sound, float volume, float pitch) {
		for (UUID id : new UUID[] { duel.first(), duel.second() }) {
			Player player = Bukkit.getPlayer(id);
			if (player != null) {
				player.playSound(player.getLocation(), sound, SoundCategory.PLAYERS, volume, pitch);
			}
		}
	}

	private static void result(Player player, String title, String subtitle, Sound sound, float pitch, Object... values) {
		if (player == null || !player.isOnline()) {
			return;
		}
		RPTexts.title(player, Texts.line(title, values), Texts.line(subtitle, values), 5, 60, 15);
		player.playSound(player.getLocation(), sound, SoundCategory.PLAYERS, .7f, pitch);
	}

	private static void announce(Player first, Player second, String key, Object... values) {
		int radius = DuelLoader.getAnnounceRadius();
		if (radius <= 0) {
			return;
		}
		Location at = second.getLocation();
		double radiusSq = (double) radius * radius;
		for (Player nearby : at.getWorld().getPlayers()) {
			UUID id = nearby.getUniqueId();
			if (!id.equals(first.getUniqueId()) && !id.equals(second.getUniqueId())
					&& nearby.getLocation().distanceSquared(at) <= radiusSq) {
				Texts.info(nearby, key, values);
			}
		}
	}

	private static String name(Player player) {
		return DisplayIdentityService.resolveDisplay(player);
	}

	static void clear() {
		challengesByChallenger.clear();
		duelsByPlayer.clear();
		downed = player -> false;
		ticker = null;
	}
}
