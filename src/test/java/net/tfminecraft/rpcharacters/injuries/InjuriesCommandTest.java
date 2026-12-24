package net.tfminecraft.rpcharacters.injuries;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.md_5.bungee.api.ChatColor;
import org.junit.jupiter.api.Test;

class InjuriesCommandTest extends HealingRuntimeFixture {
    @Test void listsHealingAndPermanentInjuriesOnly() {
        character.addTrait(trait("Broken Arm", "injury", "72h")); character.setDurationRemainingMs("Broken Arm", 90_000_000);
        character.addTrait(trait("Blind", "injury", null)); character.addTrait(trait("Brave", "personality", "1h"));
        character.addTrait(trait("Manaless", "injury", null, "hidden", true));
        assertEquals(List.of("Injuries of Patient", "■ Broken Arm (healing, 1d 1h left)", "■ Blind (permanent)"), run());
    }

    @Test void showsUnstartedAndRunOutTimersWithoutMissingOrZeroTime() {
        character.getTraits().add(trait("Fresh", "injury", "2h"));
        character.addTrait(trait("Over", "injury", "2h")); character.setDurationExpiresAtMs("Over", 1);
        assertEquals(List.of("Injuries of Patient", "■ Fresh (healing, 2h left)", "■ Over (healing, 1m left)"), run());
    }

    @Test void saysSoWithoutVisibleInjuriesOrCharacter() {
        character.addTrait(trait("Manaless", "injury", null, "hidden", true));
        assertEquals(List.of("Patient has no injuries."), run());
        loaded.put(player, new PlayerData(player)); assertEquals(List.of("You need an active character."), run());
        loaded.clear(); assertEquals(List.of("You need an active character."), run());
    }

    @Test void consoleIsToldItIsForPlayers() {
        var console = org.mockito.Mockito.mock(org.bukkit.command.CommandSender.class);
        assertTrue(new InjuriesCommand().onCommand(console, null, "injuries", new String[0]));
        org.mockito.Mockito.verify(console).sendMessage(org.mockito.ArgumentMatchers.anyString());
    }

    private List<String> run() {
        while (player.nextMessage() != null) { }
        assertTrue(new InjuriesCommand().onCommand(player, null, "injuries", new String[0]));
        var lines = new ArrayList<String>();
        for (String line; (line = player.nextMessage()) != null;) lines.add(ChatColor.stripColor(line).trim());
        return lines;
    }
}
