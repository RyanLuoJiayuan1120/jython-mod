package net.luojiayuan.jython.mod;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.autoconfig.AutoConfig;
import net.luojiayuan.jython.mod.config.ModConfig;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mod Menu integration: adds the "Config" button to the mods list and opens the
 * AutoConfig-generated Cloth Config screen.
 *
 * <p>Mod Menu is an optional dependency; this class is only loaded when Mod Menu
 * is installed because the entrypoint is looked up by Mod Menu itself.</p>
 */
public class JythonModModMenu implements ModMenuApi {

    private static final Logger LOGGER = LoggerFactory.getLogger("jython-mod-client");

    public JythonModModMenu() {
        LOGGER.info("[ConfigGui] Mod Menu integration loaded (mods list config button enabled)");
    }

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            Screen screen = AutoConfig.getConfigScreen(ModConfig.class, parent).get();
            LOGGER.info("[ConfigGui] Mod Menu opened "
                    + (screen == null ? "null" : screen.getClass().getName()));
            return screen;
        };
    }
}
