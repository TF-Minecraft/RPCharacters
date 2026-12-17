package net.tfminecraft.rpcharacters.aspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.MockedStatic;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.RuntimeTestState;
import net.tfminecraft.rpcharacters.creation.CharacterCreation;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.creation.StageEditLock;
import net.tfminecraft.rpcharacters.creation.stages.SelectionStage;
import net.tfminecraft.rpcharacters.database.Database;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.managers.CreationManager;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.mmocore.AttributePointService;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.utils.Integrator;

class ArcanumRollTest {

	private static final ArcanumRoll.Settings ONE_IN_150 = new ArcanumRoll.Settings(true, "arcanum", 150, 3600);

	private ServerMock server;
	private PlayerMock player;
	private RuntimeTestState state;
	private PlayerManager manager;
	private final List<AutoCloseable> mocks = new ArrayList<>();
	private Trait osenis;
	private Trait varden;
	private Trait arcanum;
	private Trait brave;

	@BeforeEach
	void setup() {
		server = MockBukkit.mock();
		state = new RuntimeTestState(RPCharacters.class, TraitLoader.class, ArcanumRoll.class);
		Cache.attributes = new ArrayList<>(List.of("strength", "dexterity"));
		Cache.professions = new ArrayList<>();
		Cache.backgroundTraitTypes = new ArrayList<>();
		TraitLoader.oList = new ArrayList<>();
		player = server.addPlayer("Owner");
		RPCharacters plugin = mock(RPCharacters.class);
		when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
		RPCharacters.plugin = plugin;
		manager = mock(PlayerManager.class);
		boundary(RPCharacters.class).when(RPCharacters::getPlayerManager).thenReturn(manager);
		boundary(Database.class);
		boundary(AttributePointService.class);
		mocks.add(mockConstruction(Integrator.class));
		osenis = trait("osenis", "celestial", "strength.1");
		varden = trait("varden", "celestial", "dexterity.1");
		arcanum = trait("arcanum", "celestial", "strength.1");
		brave = trait("brave", "virtue", "strength.1");
		ArcanumRoll.configure(ONE_IN_150);
	}

	@AfterEach
	void cleanup() throws Exception {
		try {
			CreationManager.activeCreators.clear();
			for (int i = mocks.size() - 1; i >= 0; i--) {
				mocks.get(i).close();
			}
			state.close();
		} finally {
			MockBukkit.unmock();
		}
	}

	private <T> MockedStatic<T> boundary(Class<T> type) {
		MockedStatic<T> mocked = mockStatic(type);
		mocks.add(mocked);
		return mocked;
	}

	private Trait trait(String id, String key, String modifier) {
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("name", "Aspect of " + id);
		yaml.set("key", key);
		yaml.set("attribute-modifiers", List.of(modifier));
		Trait trait = new Trait(id, yaml);
		TraitLoader.oList.add(trait);
		return trait;
	}

	private RPCharacter character(int playtimeSeconds, Trait... traits) {
		YamlConfiguration race = new YamlConfiguration();
		race.set("name", "Human");
		RPCharacter character = new RPCharacter(player, UUID.randomUUID().toString(), "Aria", true, Status.ALIVE,
				new Race("human", race), new ArrayList<>(List.of(traits)), "HUMAN");
		character.setOnlinePlaytimeSeconds(playtimeSeconds);
		return character;
	}

	private static RandomGenerator rolls(int value) {
		return new RandomGenerator() {
			@Override
			public long nextLong() {
				return value;
			}

			@Override
			public int nextInt(int bound) {
				return value;
			}
		};
	}

	private static SelectionStage selection(String key) {
		YamlConfiguration config = new YamlConfiguration();
		config.set("target", "trait");
		config.set("key", key);
		config.set("max-select", 1);
		config.set("points", 1);
		config.set("slots", List.of(0, 1, 2));
		Stage base = new Stage();
		base.setLockTimeMs(5L * 24 * 3600 * 1000);
		return new SelectionStage(base, config);
	}

	@Test
	void settingsFallBackToDefaultsAndReadTheConfigSection() {
		assertEquals(ArcanumRoll.Settings.DEFAULT, ArcanumRoll.Settings.from(null));
		assertEquals(new ArcanumRoll.Settings(true, "aspect7", 150, 3600), ArcanumRoll.Settings.DEFAULT);

		YamlConfiguration config = new YamlConfiguration();
		config.set("arcanum-roll.enabled", false);
		config.set("arcanum-roll.trait", "aspect9");
		config.set("arcanum-roll.one-in", 0);
		config.set("arcanum-roll.after-hours", 2.5);
		assertEquals(new ArcanumRoll.Settings(false, "aspect9", 1, 9000),
				ArcanumRoll.Settings.from(config.getConfigurationSection("arcanum-roll")));
	}

	@Test
	void configuringNothingRestoresTheDefaults() {
		ArcanumRoll.configure(null);
		assertEquals(ArcanumRoll.Settings.DEFAULT, ArcanumRoll.settings());
	}

	@Test
	void missingPlayersCharactersOrArcanumTraitSkipTheRoll() {
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "arcanum", 1, 3600));
		RPCharacter character = character(3600, osenis);
		ArcanumRoll.check(null, character);
		ArcanumRoll.check(player, null);
		RPCharacter fresh = character(60, osenis);
		ArcanumRoll.check(player, fresh);
		assertFalse(fresh.isArcanumRolled());
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "not_loaded", 1, 3600));
		ArcanumRoll.check(player, character);
		assertFalse(character.isArcanumRolled());
		assertEquals(List.of(osenis), character.getTraits());
		verify(manager, never()).savePlayer(any());
	}

	@Test
	void anArcanumWithoutAKeyReplacesNothingAndSealsNothing() {
		SelectionStage celestial = selection("celestial");
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("name", "Keyless");
		Trait keyless = new Trait("keyless", yaml);
		TraitLoader.oList.add(keyless);
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "keyless", 1, 3600));
		RPCharacter character = character(0, osenis, keyless);
		assertEquals(List.of(), ArcanumRoll.replacedBy(character, keyless));
		assertFalse(StageEditLock.isSealed(celestial, character));
		assertTrue(StageEditLock.sealedMessage().contains("Aspect of Arcanum"));
		assertFalse(StageEditLock.isSealed(mock(Stage.class), character));
		assertFalse(StageEditLock.isSealed(celestial, null));
	}

	@Test
	void anInactiveCharacterSwapsWithoutReapplyingAttributes() {
		RPCharacter character = character(3600, osenis);
		character.setActiveState(false);
		net.tfminecraft.rpcharacters.utils.TraitChangeService.replaceTraits(player, character, List.of(osenis), arcanum);
		assertEquals(List.of(arcanum), character.getTraits());
		verify(manager).savePlayer(player);
	}

	@Test
	void aCharacterRollsOnceWhenItReachesThePlaytime() {
		RPCharacter character = character(3540, osenis);
		assertEquals(ArcanumRoll.Outcome.NOT_DUE, ArcanumRoll.roll(character, arcanum, ONE_IN_150, rolls(0)));
		assertFalse(character.isArcanumRolled());

		character.setOnlinePlaytimeSeconds(3600);
		assertEquals(ArcanumRoll.Outcome.MISSED, ArcanumRoll.roll(character, arcanum, ONE_IN_150, rolls(1)));
		assertTrue(character.isArcanumRolled());

		// A later winning number cannot give a second chance.
		character.setOnlinePlaytimeSeconds(90_000);
		assertEquals(ArcanumRoll.Outcome.NOT_DUE, ArcanumRoll.roll(character, arcanum, ONE_IN_150, rolls(0)));
	}

	@Test
	void aZeroOutOfOneInWins() {
		assertEquals(ArcanumRoll.Outcome.WON,
				ArcanumRoll.roll(character(3600, osenis), arcanum, ONE_IN_150, rolls(0)));
		assertEquals(ArcanumRoll.Outcome.MISSED,
				ArcanumRoll.roll(character(3600, osenis), arcanum, ONE_IN_150, rolls(149)));
	}

	@Test
	void disabledRollsLeaveTheCharacterUnrolled() {
		RPCharacter character = character(7200, osenis);
		ArcanumRoll.Settings off = new ArcanumRoll.Settings(false, "arcanum", 150, 3600);
		assertEquals(ArcanumRoll.Outcome.NOT_DUE, ArcanumRoll.roll(character, arcanum, off, rolls(0)));
		assertFalse(character.isArcanumRolled());
	}

	@Test
	void aHandGrantedArcanumUsesUpTheRollWithoutRolling() {
		RPCharacter character = character(3600, arcanum);
		assertEquals(ArcanumRoll.Outcome.ALREADY_HAS, ArcanumRoll.roll(character, arcanum, ONE_IN_150, rolls(0)));
		assertTrue(character.isArcanumRolled());
	}

	@Test
	void arcanumReplacesEveryTraitWithItsKeyAndNothingElse() {
		RPCharacter character = character(3600, osenis, brave, varden);
		assertEquals(List.of(osenis, varden), ArcanumRoll.replacedBy(character, arcanum));
	}

	@Test
	void aWinSwapsTheAspectShowsATitleAndSaves() {
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "arcanum", 1, 3600));
		RPCharacter character = character(3600, osenis, brave);

		ArcanumRoll.check(player, character);

		assertEquals(List.of(brave, arcanum), character.getTraits());
		assertTrue(character.isArcanumRolled());
		assertEquals("Aspect of arcanum", player.nextTitle());
		verify(manager, org.mockito.Mockito.atLeastOnce()).savePlayer(player);
	}

	@Test
	void aMissSavesTheRollWithoutChangingTraits() {
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "arcanum", Integer.MAX_VALUE, 3600));
		RPCharacter character = character(3600, osenis);

		ArcanumRoll.check(player, character);

		assertEquals(List.of(osenis), character.getTraits());
		assertTrue(character.isArcanumRolled());
		assertNull(player.nextTitle());
		verify(manager).savePlayer(player);
	}

	@Test
	void anOpenCreationSessionPostponesTheRoll() {
		ArcanumRoll.configure(new ArcanumRoll.Settings(true, "arcanum", 1, 3600));
		RPCharacter character = character(3600, osenis);
		CreationManager.activeCreators.put(player, mock(CharacterCreation.class));

		ArcanumRoll.check(player, character);

		assertFalse(character.isArcanumRolled());
		assertEquals(List.of(osenis), character.getTraits());
		verify(manager, never()).savePlayer(any());
	}

	@Test
	void arcanumSealsItsSelectionStageEvenInsideTheLockWindowAndForBypassers() {
		SelectionStage celestial = selection("celestial");
		SelectionStage virtue = selection("virtue");
		RPCharacter chosen = character(0, osenis);
		RPCharacter blessed = character(0, arcanum);
		player.addAttachment(MockBukkit.createMockPlugin(), StageEditLock.BYPASS_PERMISSION, true);

		assertFalse(StageEditLock.isSealed(celestial, chosen));
		assertTrue(StageEditLock.canEdit(celestial, chosen));

		assertTrue(StageEditLock.isSealed(celestial, blessed));
		assertFalse(StageEditLock.canEdit(celestial, blessed));
		assertFalse(StageEditLock.canEdit(player, celestial, blessed));
		assertEquals(0L, StageEditLock.lockRemainingMs(celestial, blessed));
		assertTrue(StageEditLock.lockLore(celestial, blessed).contains("Locked"));

		assertFalse(StageEditLock.isSealed(virtue, blessed));
		assertTrue(StageEditLock.canEdit(virtue, blessed));
	}
}
