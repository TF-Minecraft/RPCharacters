package net.tfminecraft.rpcharacters.grave;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.body.CharacterBodies;
import net.tfminecraft.rpcharacters.permadeath.PermakillCause;

class PvePermakillGravesTest extends GraveRuntimeFixture {

	private final Function<UUID, PvePermakillGraves.Affiliation> savedCharacterLookup =
			PvePermakillGraves.characterAffiliation;
	private final Function<Player, PvePermakillGraves.Affiliation> savedPlayerLookup =
			PvePermakillGraves.playerAffiliation;

	@AfterEach
	void resetPvePermakillState() {
		PvePermakillGraves.clearAll();
		PvePermakillGraves.characterAffiliation = savedCharacterLookup;
		PvePermakillGraves.playerAffiliation = savedPlayerLookup;
	}

	@Test
	void pvePermakillGraveOpensForFactionOrGuildMembersButNotOutsiders() {
		UUID victimId = player.getUniqueId();
		Player factionMate = server.addPlayer("FactionMate");
		Player guildMate = server.addPlayer("GuildMate");
		Player outsider = server.addPlayer("Outsider");
		Player unaffiliated = server.addPlayer("Unaffiliated");
		Player admin = server.addPlayer("Admin");
		admin.addAttachment(plugin, "rpchar.grave.admin", true);

		PvePermakillGraves.playerAffiliation = viewer -> {
			if (viewer.getUniqueId().equals(factionMate.getUniqueId())) {
				return new PvePermakillGraves.Affiliation("VALORIA", "other_guild");
			}
			if (viewer.getUniqueId().equals(guildMate.getUniqueId())) {
				return new PvePermakillGraves.Affiliation("other_faction", "IRON_SMITHS");
			}
			if (viewer.getUniqueId().equals(outsider.getUniqueId())) {
				return new PvePermakillGraves.Affiliation("other_faction", "other_guild");
			}
			return PvePermakillGraves.Affiliation.NONE;
		};

		Grave grave = new Grave(UUID.randomUUID(), victimId, world.getBlockAt(1, 64, 1).getLocation());
		grave.setCharacterOwner(UUID.randomUUID());
		grave.setPvePermakill(true);
		grave.setOwnerFactionId("valoria");
		grave.setOwnerGuildId("iron_smiths");

		assertTrue(GraveLootRules.canRecover(factionMate, grave));
		assertTrue(GraveLootRules.canRecover(guildMate, grave));
		assertTrue(GraveLootRules.canRecover(admin, grave));
		assertFalse(GraveLootRules.canRecover(outsider, grave));
		assertFalse(GraveLootRules.canRecover(unaffiliated, grave));
		assertFalse(GraveLootRules.canSteal(factionMate, grave));
	}

	@Test
	void nonPermakillAndPvpAndKillerOnlyGravesStayLockedToAllies() {
		Player ally = server.addPlayer("Ally");
		Player killer = server.addPlayer("Killer");
		PvePermakillGraves.playerAffiliation = viewer -> new PvePermakillGraves.Affiliation("valoria", "iron_smiths");

		Grave normalPve = new Grave(UUID.randomUUID(), player.getUniqueId(), world.getBlockAt(1, 64, 1).getLocation());
		normalPve.setOwnerFactionId("valoria");
		normalPve.setOwnerGuildId("iron_smiths");
		assertFalse(GraveLootRules.canRecover(ally, normalPve), "Normal non-permakill grave stays locked to allies");

		Grave pvpGrave = new Grave(UUID.randomUUID(), player.getUniqueId(), world.getBlockAt(2, 64, 1).getLocation());
		pvpGrave.setKiller(killer.getUniqueId());
		pvpGrave.setPvePermakill(true);
		pvpGrave.setOwnerFactionId("valoria");
		pvpGrave.setOwnerGuildId("iron_smiths");
		assertFalse(GraveLootRules.canRecover(ally, pvpGrave), "PvP grave never opens via PvE ally rule");

		Grave killerOnly = new Grave(UUID.randomUUID(), player.getUniqueId(), world.getBlockAt(3, 64, 1).getLocation());
		killerOnly.setKiller(killer.getUniqueId());
		killerOnly.setKillerOnly(true);
		killerOnly.setPvePermakill(true);
		killerOnly.setOwnerFactionId("valoria");
		killerOnly.setOwnerGuildId("iron_smiths");
		assertFalse(GraveLootRules.canRecover(ally, killerOnly));
		assertTrue(GraveLootRules.canRecover(killer, killerOnly));

		Grave unaffiliatedPve = new Grave(UUID.randomUUID(), player.getUniqueId(), world.getBlockAt(4, 64, 1).getLocation());
		unaffiliatedPve.setPvePermakill(true);
		assertFalse(GraveLootRules.canRecover(ally, unaffiliatedPve), "Dead character with no faction or guild stays locked");
	}

	@Test
	void selectingOrApplyingBodyCannotRecoverAsAlly() {
		Player ally = server.addPlayer("Ally");
		PvePermakillGraves.playerAffiliation = viewer -> new PvePermakillGraves.Affiliation("valoria", null);

		Grave grave = new Grave(UUID.randomUUID(), player.getUniqueId(), world.getBlockAt(1, 64, 1).getLocation());
		grave.setPvePermakill(true);
		grave.setOwnerFactionId("valoria");

		CharacterBodies bodies = mock(CharacterBodies.class);
		try (var runtime = mockStatic(RPCharacters.class)) {
			runtime.when(RPCharacters::getCharacterBodies).thenReturn(bodies);
			when(bodies.isSelecting(ally)).thenReturn(true);
			assertFalse(GraveLootRules.canRecover(ally, grave));
			when(bodies.isSelecting(ally)).thenReturn(false);
			when(bodies.isApplying(ally)).thenReturn(true);
			assertFalse(GraveLootRules.canRecover(ally, grave));
			when(bodies.isApplying(ally)).thenReturn(false);
			assertTrue(GraveLootRules.canRecover(ally, grave));
		}
	}

	@Test
	void permadeathZoneFlowMarksSpawnedGraveAndPersistsAffiliation() {
		UUID deadChar = UUID.randomUUID();
		CharacterBodies bodies = mock(CharacterBodies.class);
		when(bodies.liveCharacter(player)).thenReturn(deadChar);
		PvePermakillGraves.characterAffiliation = id ->
				deadChar.equals(id) ? new PvePermakillGraves.Affiliation("valoria", "iron_smiths")
						: PvePermakillGraves.Affiliation.NONE;

		try (var runtime = mockStatic(RPCharacters.class)) {
			runtime.when(RPCharacters::getCharacterBodies).thenReturn(bodies);
			Grave grave = manager.spawn(player, world.getBlockAt(1, 64, 1), null, null, 5, true,
					new ItemStack[] { new ItemStack(Material.DIAMOND, 2) }, null, null, List.of());
			assertNotNull(grave);
			PvePermakillGraves.rememberPveGrave(player.getUniqueId(), grave.getId());

			PvePermakillGraves.onPermakill(player, deadChar, PermakillCause.PERMADEATH_ZONE, null, true);

			assertTrue(grave.isPvePermakill());
			assertEquals("valoria", grave.getOwnerFactionId());
			assertEquals("iron_smiths", grave.getOwnerGuildId());

			manager.loadAll();
			Grave loaded = manager.getById(grave.getId());
			assertNotNull(loaded);
			assertTrue(loaded.isPvePermakill());
			assertEquals("valoria", loaded.getOwnerFactionId());
			assertEquals("iron_smiths", loaded.getOwnerGuildId());
		}
	}

	@Test
	void scheduledEntityDeathFlowAppliesSnapshottedAffiliationWhenGraveSpawns() {
		UUID deadChar = UUID.randomUUID();
		CharacterBodies bodies = mock(CharacterBodies.class);
		when(bodies.liveCharacter(player)).thenReturn(deadChar);
		PvePermakillGraves.characterAffiliation = id ->
				deadChar.equals(id) ? new PvePermakillGraves.Affiliation("valoria", "iron_smiths")
						: PvePermakillGraves.Affiliation.NONE;

		// Non-zone permakill runs before player.setHealth(0) fires PlayerDeathEvent.
		PvePermakillGraves.onPermakill(player, deadChar, PermakillCause.SACRIFICE, null, true);

		// Simulate SimpleFactions already having removed the dead character before PlayerDeathEvent.
		PvePermakillGraves.characterAffiliation = id -> PvePermakillGraves.Affiliation.NONE;

		try (var runtime = mockStatic(RPCharacters.class)) {
			runtime.when(RPCharacters::getCharacterBodies).thenReturn(bodies);
			Grave grave = manager.spawn(player, world.getBlockAt(2, 64, 1), null, null, 5, true,
					new ItemStack[] { new ItemStack(Material.IRON_INGOT, 4) }, null, null, List.of());
			assertNotNull(grave);
			assertTrue(PvePermakillGraves.applyPending(player.getUniqueId(), grave));
			assertTrue(grave.isPvePermakill());
			assertEquals("valoria", grave.getOwnerFactionId());
			assertEquals("iron_smiths", grave.getOwnerGuildId());

			manager.loadAll();
			Grave loaded = manager.getById(grave.getId());
			assertNotNull(loaded);
			assertTrue(loaded.isPvePermakill());
			assertEquals("valoria", loaded.getOwnerFactionId());
			assertEquals("iron_smiths", loaded.getOwnerGuildId());
		}
	}

	@Test
	void pvpStrikeAndInactiveAltPermakillsDoNotMarkPvePermakill() {
		UUID deadChar = UUID.randomUUID();
		Player killer = server.addPlayer("Killer");
		PvePermakillGraves.characterAffiliation = id -> new PvePermakillGraves.Affiliation("valoria", "iron_smiths");

		Grave grave = manager.spawn(player, world.getBlockAt(3, 64, 1), null, null, 1, true,
				new ItemStack[] { new ItemStack(Material.STICK, 1) }, null, null, List.of());
		assertNotNull(grave);
		PvePermakillGraves.rememberPveGrave(player.getUniqueId(), grave.getId());

		// PvP strike permakill is ignored.
		PvePermakillGraves.onPermakill(player, deadChar, PermakillCause.STRIKES, killer, true);
		assertFalse(grave.isPvePermakill());

		// Inactive alt permakill does not queue a pending entity death.
		PvePermakillGraves.forget(player.getUniqueId());
		PvePermakillGraves.onPermakill(player, deadChar, PermakillCause.COMMAND, null, false);
		assertFalse(PvePermakillGraves.applyPending(player.getUniqueId(), grave));
		assertFalse(grave.isPvePermakill());
	}

	@Test
	void unaffiliatedCharacterDoesNotFallbackToPlayerLookup() {
		UUID deadChar = UUID.randomUUID();
		CharacterBodies bodies = mock(CharacterBodies.class);
		when(bodies.liveCharacter(player)).thenReturn(deadChar);
		PvePermakillGraves.characterAffiliation = id -> PvePermakillGraves.Affiliation.NONE;
		PvePermakillGraves.playerAffiliation = viewer -> new PvePermakillGraves.Affiliation("wrong_faction", "wrong_guild");

		try (var runtime = mockStatic(RPCharacters.class)) {
			runtime.when(RPCharacters::getCharacterBodies).thenReturn(bodies);
			Grave grave = manager.spawn(player, world.getBlockAt(4, 64, 1), null, null, 1, true,
					new ItemStack[] { new ItemStack(Material.STICK, 1) }, null, null, List.of());
			assertNotNull(grave);
			PvePermakillGraves.rememberPveGrave(player.getUniqueId(), grave.getId());

			PvePermakillGraves.onPermakill(player, deadChar, PermakillCause.PERMADEATH_ZONE, null, true);

			assertTrue(grave.isPvePermakill());
			assertNull(grave.getOwnerFactionId());
			assertNull(grave.getOwnerGuildId());
			assertFalse(GraveLootRules.canRecover(server.addPlayer("Other"), grave));
		}
	}
}
