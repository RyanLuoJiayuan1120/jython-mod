package net.luojiayuan.jython.mod.client;

import me.shedaniel.autoconfig.AutoConfigClient;
import net.luojiayuan.jython.mod.config.ModConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NeoForge client hook that exposes the AutoConfig-generated Cloth Config screen
 * through the default "Config" button in the mods list.
 *
 * <p>This class lives in the {@code neoforgeClient} source set because it needs
 * client-side Minecraft classes; it is only loaded when the game runs as a
 * client (the entrypoint calls it from a client-dist guarded block).</p>
 */
public final class NeoForgeConfigScreen implements IConfigScreenFactory {

    private static final Logger LOGGER = LoggerFactory.getLogger("jython-mod-neoforge");
    private static boolean autoOpenTried;

    private NeoForgeConfigScreen() {
    }

    /** Registers the config screen factory for the mod's "Config" button. */
    public static void register() {
        ModList.get().getModContainerById("jythonmod").ifPresent(container -> {
            container.registerExtensionPoint(IConfigScreenFactory.class, new NeoForgeConfigScreen());
            LOGGER.info("[ConfigGui] registered IConfigScreenFactory (mods list config button)");
        });
    }

    /** Opens the generated screen once when {@code -Djythonmod.openConfigOnStart=true}. */
    public static void tickAutoOpen() {
        if (autoOpenTried || !Boolean.getBoolean("jythonmod.openConfigOnStart")) {
            return;
        }
        autoOpenTried = true;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            try {
                Screen screen = AutoConfigClient.getConfigScreen(ModConfig.class, client.screen).get();
                client.setScreen(screen);
                LOGGER.info("[ConfigGuiTest] auto-open screen="
                        + (screen == null ? "null" : screen.getClass().getName()));
            } catch (Throwable t) {
                LOGGER.error("[ConfigGuiTest] failed to open the generated config screen", t);
            }
        });
    }

    @Override
    public Screen createScreen(ModContainer container, Screen parent) {
        return AutoConfigClient.getConfigScreen(ModConfig.class, parent).get();
    }
}
