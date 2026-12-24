package net.tfminecraft.rpcharacters.database;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

import java.nio.file.*;
import java.util.*;
import net.tfminecraft.rpcharacters.loaders.*;
import net.tfminecraft.rpcharacters.objects.*;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.utils.*;
import org.json.simple.*;
import org.junit.jupiter.api.*;

/** A broken trait or race file must never cost a character its traits, their state or its race. */
class MissingTraitsTest extends DatabaseFixture {
    static final String INJURIES = "broken_rib: {name: Broken Rib, key: injury, duration: 2h, attribute-modifiers: ['vitality.-2']}\nold_wound: {name: Old Wound, key: injury}\n";
    static final String GEAR = "iron_arm: {name: Iron Arm, key: prosthetic, fuel-template: coal, fuel-capacity: 100}\n";
    static final String VIRTUES = "brave: {name: Brave, key: virtue, attribute-modifiers: ['strength.3']}\nkind: {name: Kind, key: virtue}\n";
    static final String RACES = "human: {name: Human}\nelf: {name: Elf}\n";
    static final String BROKEN = "broken_rib: {name: [\n";
    static final List<Object> SAVED = List.of("brave", "broken_rib", "old_wound", "iron_arm", "kind");

    Path traits, races;
    final long expiresAt = System.currentTimeMillis() + 3_600_000L;

    @BeforeEach void files() throws Exception {
        traits = Files.createDirectories(temp.resolve("traits")); races = temp.resolve("races.yml");
        Files.writeString(traits.resolve("injury.yml"), INJURIES); Files.writeString(traits.resolve("gear.yml"), GEAR);
        Files.writeString(traits.resolve("virtue.yml"), VIRTUES); Files.writeString(races, RACES);
        var json = characterJson("alpha");
        json.put("race", "elf"); json.put("active", "true"); json.put("traits", array(SAVED.toArray()));
        json.put("trait-state", obj("broken_rib", obj("expires-at-ms", expiresAt, "duration-remaining-ms", 5L),
                "old_wound", obj("second-limb", true), "iron_arm", obj("fuel", 41.5D)));
        write(characterFile("alpha"), json); write(playerFile, obj("eighteen", "true"));
        loadConfigs();
    }

    void loadConfigs() { new RaceLoader().load(races.toFile()); new TraitLoader().loadFolder(traits.toFile()); }
    RPCharacter load() { return db.loadPlayerData(owner).getCharacters().getFirst(); }
    void save(RPCharacter character) { var data = new PlayerData(owner); data.addCharacter(character); assertTrue(db.trySaveCharacter(data, character)); }
    static List<String> ids(RPCharacter character) { return character.getTraits().stream().map(Trait::getId).toList(); }

    void assertSavedInFull() throws Exception {
        JSONObject json = read(characterFile("alpha"));
        assertEquals(SAVED, json.get("traits")); assertEquals("elf", json.get("race"));
        JSONObject state = (JSONObject) json.get("trait-state"); assertEquals(Set.of("broken_rib", "old_wound", "iron_arm"), state.keySet());
        assertEquals(expiresAt, ((JSONObject) state.get("broken_rib")).get("expires-at-ms"));
        assertEquals(obj("second-limb", true), state.get("old_wound")); assertEquals(obj("fuel", 41.5D), state.get("iron_arm"));
    }

    @Test void healthyFilesKeepEveryTraitItsStateAndTheRace() throws Exception {
        var character = load();
        assertEquals(SAVED, ids(character)); assertFalse(character.hasMissingContent()); assertEquals("elf", character.getRace().getId());
        save(character); assertSavedInFull();
        verify(logger, never()).severe(anyString()); verify(logger, never()).warning(anyString());
    }

    @Test void aBrokenFileHidesItsTraitsAndEverySaveKeepsThem() throws Exception {
        Files.writeString(traits.resolve("injury.yml"), BROKEN); loadConfigs();
        verify(logger).severe(contains("injury.yml"));
        for (int round = 0; round < 2; round++) {
            var character = load();
            assertEquals(List.of("brave", "iron_arm", "kind"), ids(character)); assertTrue(character.hasMissingContent());
            character.ensureTraitStateDefaults(); save(character); assertSavedInFull();
        }
        verify(logger, never()).warning(anyString());
        Files.writeString(traits.resolve("injury.yml"), INJURIES); loadConfigs();
        var repaired = load(); assertEquals(SAVED, ids(repaired)); assertFalse(repaired.hasMissingContent());
        assertTrue(repaired.isSecondLimb("old_wound")); assertTrue(repaired.getDurationRemainingMs("broken_rib") > 0L);
    }

    @Test void aFolderThatCannotBeReadOrAnEmptyFileIsNotAnAbsenceOfTraits() throws Exception {
        new TraitLoader().loadFolder(temp.resolve("not-there").toFile());
        verify(logger).severe(contains("not-there")); assertEquals(List.of(), TraitLoader.get());
        var character = load(); assertEquals(List.of(), ids(character)); save(character); assertSavedInFull();
        Files.writeString(traits.resolve("gear.yml"), ""); loadConfigs();
        verify(logger).severe(contains("gear.yml")); save(load()); assertSavedInFull();
    }

    @Test void oneBadEntryOrARemovedIdCostsOnlyThatTrait() throws Exception {
        Files.writeString(traits.resolve("virtue.yml"), "brave: {name: Brave, key: virtue, dependency: none}\nkind: {name: Kind, key: virtue}\n"); loadConfigs();
        verify(logger).severe(contains("'brave'")); assertEquals(List.of("broken_rib", "old_wound", "iron_arm", "kind"), ids(load()));
        Files.writeString(traits.resolve("virtue.yml"), "kind: {name: Kind, key: virtue}\n"); loadConfigs();
        save(load()); save(load()); assertSavedInFull();
        verify(logger).warning(contains("'brave'"));
    }

    @Test void givingATraitAgainOrTakingItAwayStillWorksWhileItsFileIsBroken() throws Exception {
        Trait rib = TraitLoader.getByString("broken_rib");
        Files.writeString(traits.resolve("injury.yml"), BROKEN); loadConfigs();
        var character = load(); character.setActiveState(false);
        character.addTrait(rib); assertFalse(character.isSecondLimb("broken_rib"));
        assertTrue(character.removeMissingTrait("OLD_WOUND")); assertFalse(character.removeMissingTrait("old_wound")); assertFalse(character.removeMissingTrait("brave"));
        character.removeTrait(TraitLoader.getByString("brave"));
        assertEquals(List.of("iron_arm", "kind", "broken_rib"), character.getSavedTraitIds()); assertFalse(character.hasMissingContent());
        save(character); JSONObject state = (JSONObject) read(characterFile("alpha")).get("trait-state");
        assertEquals(Set.of("broken_rib", "iron_arm"), state.keySet());
        assertTrue(((Number) ((JSONObject) state.get("broken_rib")).get("expires-at-ms")).longValue() > expiresAt, "A new injury starts a new duration");
        var reset = load(); reset.setTraits(new ArrayList<>()); assertEquals(List.of(), reset.getSavedTraitIds());
    }

    @Test void theOwnRaceIsKeptUntilItIsChangedOnPurpose() throws Exception {
        Files.writeString(races, "human: {name: Human}\n"); loadConfigs();
        var character = load(); assertEquals("human", character.getRace().getId()); assertTrue(character.isRaceMissing());
        verify(logger).severe(contains("'elf'")); save(character); assertSavedInFull();
        character.modify("race", "human"); save(character); assertEquals("human", read(characterFile("alpha")).get("race"));
        Files.writeString(races, "human: [\n"); loadConfigs();
        verify(logger).severe(contains("race file")); byte[] before = Files.readAllBytes(characterFile("alpha"));
        assertEquals(List.of(), db.loadPlayerData(owner).getCharacters()); assertArrayEquals(before, Files.readAllBytes(characterFile("alpha")));
    }

    @Test void aReloadGivesTraitsAndRaceBackToOnlineCharacters() throws Exception {
        Files.writeString(traits.resolve("injury.yml"), BROKEN); Files.writeString(traits.resolve("virtue.yml"), BROKEN);
        Files.writeString(races, "human: {name: Human}\n"); loadConfigs();
        var character = load(); assertEquals(List.of("iron_arm"), ids(character));
        try (var integrators = mockConstruction(Integrator.class)) {
            assertFalse(TraitChangeService.restoreMissing(player, character));
            Files.writeString(traits.resolve("virtue.yml"), VIRTUES); loadConfigs();
            assertTrue(TraitChangeService.restoreMissing(player, character));
            assertEquals(List.of("brave", "iron_arm", "kind"), ids(character)); save(character); assertSavedInFull();
            Files.writeString(traits.resolve("injury.yml"), INJURIES); Files.writeString(races, RACES); loadConfigs();
            assertTrue(TraitChangeService.restoreMissing(player, character)); assertFalse(TraitChangeService.restoreMissing(player, character));
            verify(integrators.constructed().getFirst()).reapply(player, Map.of(), character);
        }
        assertEquals(SAVED, ids(character)); assertEquals("elf", character.getRace().getId()); assertFalse(character.hasMissingContent());
        assertEquals(Set.of("strength", "vitality"), Integrator.snapshot(character).keySet()); save(character); assertSavedInFull();
    }

    @Test void timeStillRunsOutWhileATraitIsMissing() throws Exception {
        Files.writeString(traits.resolve("injury.yml"), BROKEN); loadConfigs();
        var character = load(); character.setActiveState(false); character.setDurationExpiresAtMs("broken_rib", 1L);
        Files.writeString(traits.resolve("injury.yml"), INJURIES); loadConfigs();
        assertTrue(character.restoreMissing()); assertEquals(List.of("brave", "old_wound", "iron_arm", "kind"), ids(character));
    }
}
