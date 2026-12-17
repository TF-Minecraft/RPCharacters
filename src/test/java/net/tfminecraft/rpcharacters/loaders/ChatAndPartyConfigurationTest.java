package net.tfminecraft.rpcharacters.loaders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import net.tfminecraft.rpcharacters.*;
import net.tfminecraft.rpcharacters.chat.ChatCommandRegistry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockito.MockedStatic;

class ChatAndPartyConfigurationTest {
    @TempDir Path directory;
    RuntimeTestState state;
    MockedStatic<ChatCommandRegistry> registry;
    @BeforeEach void setup() {
        MockBukkit.mock(); state = new RuntimeTestState(RPCharacters.class, ChatLoader.class, PartyLoader.class);
        registry = mockStatic(ChatCommandRegistry.class); RPCharacters.plugin = mock(RPCharacters.class);
    }
    @AfterEach void restore() { registry.close(); state.close(); MockBukkit.unmock(); }
    File yaml(String text) throws Exception { return Files.writeString(directory.resolve("settings.yml"), text).toFile(); }

    @Test void channelsResolveCommandsAndReloadReplacesRegistries() throws Exception {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        Cache.chatSwitchableChannels = List.of(); Cache.chatToggleableChannels = List.of();
        new ChatLoader().load(yaml("""
            default: RP
            bypass-cooldown-perm: chat.bypass
            no-character-message: Missing
            channel-switcher: {enabled: false, switchable-channels: [RP, IRIS, RP, '']}
            channel-toggler: {enabled: false, toggleable-channels: [OOC, OOC, '']}
            channels:
              scalar: ignored
              RP: {commands: [rp, speak, '', speak]}
              IRIS: {commands: [iris, speak]}
              OOC: {commands: [ooc]}
            """));
        assertEquals("chat.bypass", Cache.chatBypassCooldownPermission);
        assertFalse(Cache.chatChannelSwitcherEnabled); assertFalse(Cache.chatChannelTogglerEnabled);
        assertEquals(List.of("rp", "iris"), Cache.chatSwitchableChannels); assertEquals(List.of("ooc"), Cache.chatToggleableChannels);
        assertSame(ChatLoader.getChannel("rp"), ChatLoader.getDefaultChannel());
        assertNotNull(ChatLoader.getChannel("IRIS")); assertEquals("iris", ChatLoader.resolveChannelFromCommand("IRIS"));
        assertNull(ChatLoader.getChannel(null)); assertNull(ChatLoader.getChannel("missing")); assertNull(ChatLoader.resolveChannelFromCommand(null));
        assertEquals(List.of("rp", "iris", "ooc", "speak"), ChatLoader.getChannelCommands());
        assertThrows(UnsupportedOperationException.class, () -> ChatLoader.getChannelCommands().clear());
        registry.verify(() -> ChatCommandRegistry.sync(RPCharacters.plugin));
        for (String defaultId : List.of("iris", "ooc", "speak", "rp")) {
            Cache.chatDefaultChannel = defaultId; assertEquals(defaultId, ChatLoader.getChannelCommands().getFirst());
        }
        Cache.chatDefaultChannel = null; assertEquals("rp", ChatLoader.getChannelCommands().getFirst());
        new ChatLoader().load(yaml("{}")); assertTrue(ChatLoader.getChannelCommands().isEmpty()); assertNull(ChatLoader.getChannel("rp"));
        assertEquals(List.of("rp", "iris"), Cache.chatSwitchableChannels);
    }

    @Test void defaultChannelSwitchersPopulateAbsentAndEmptySections() throws Exception {
        for (String content : List.of("{}", "channel-switcher: {switchable-channels: []}\nchannel-toggler: {toggleable-channels: []}")) {
            Cache.chatSwitchableChannels = List.of(); Cache.chatToggleableChannels = List.of();
            new ChatLoader().load(yaml(content));
            assertEquals(List.of("rp", "ooc", "looc", "whisper", "shout", "yell", "action"), Cache.chatSwitchableChannels);
            assertEquals(List.of("looc", "ooc", "helper", "admin"), Cache.chatToggleableChannels);
            new ChatLoader().load(yaml(content)); assertEquals(7, Cache.chatSwitchableChannels.size());
        }
        RPCharacters.plugin = null; assertDoesNotThrow(() -> new ChatLoader().load(yaml("{}")));
    }

    @Test void partyLimitsAreReadAndNeverDropBelowOne() throws Exception {
        new PartyLoader().load(yaml("invite-expiry-seconds: 45\nmax-name-length: 24"));
        assertEquals(45, PartyLoader.getInviteExpirySeconds()); assertEquals(24, PartyLoader.getMaxNameLength());
        new PartyLoader().load(yaml("invite-expiry-seconds: 0\nmax-name-length: -1"));
        assertEquals(1, PartyLoader.getInviteExpirySeconds()); assertEquals(1, PartyLoader.getMaxNameLength());
    }

    @Test void invalidYamlCanRecoverOnTheNextReload() throws Exception {
        File file = yaml("bad: [unterminated"); new ChatLoader().load(file); new PartyLoader().load(file);
        assertTrue(ChatLoader.getChannelCommands().isEmpty()); assertEquals(60, PartyLoader.getInviteExpirySeconds());
        new PartyLoader().load(yaml("invite-expiry-seconds: 8")); assertEquals(8, PartyLoader.getInviteExpirySeconds());
    }
}
