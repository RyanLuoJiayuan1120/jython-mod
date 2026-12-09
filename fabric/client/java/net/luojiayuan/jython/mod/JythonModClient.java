package net.luojiayuan.jython.mod;

import com.mojang.blaze3d.platform.InputConstants;
import me.shedaniel.autoconfig.AutoConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.luojiayuan.jython.mod.config.ModConfig;
import net.luojiayuan.jython.mod.platform.FabricPlatformHooks;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.threading.ThreadScheduler;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JythonModClient implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("jython-mod-client");

	/** Opens the AutoConfig-generated Cloth Config screen. */
	private static KeyMapping openConfigKey;

	@Override
	public void onInitializeClient() {
		LOGGER.info("Initializing Jython Mod Client...");
		if (!PlatformHooks.isInitialized()) {
			PlatformHooks.set(new FabricPlatformHooks());
		}
		ModBootstrap.start(LOGGER, "client");

		// Cloth Config GUI entry: a key binding that opens the generated screen.
		openConfigKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.jython-mod.open_config",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_J,
				KeyMapping.Category.MISC));
		LOGGER.info("Registered config key binding 'key.jython-mod.open_config' (J)");

		// Java-side scheduler: the client main thread is the render thread.
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			PlatformHooks hooks = PlatformHooks.get();
			if (hooks instanceof FabricPlatformHooks fabricHooks) {
				fabricHooks.installClientThread(client::execute);
			}
			// Headless/CI verification hook: open the generated screen once.
			if (Boolean.getBoolean("jythonmod.openConfigOnStart")) {
				client.execute(() -> {
					openConfigScreen(client);
					LOGGER.info("[ConfigGuiTest] auto-open requested");
				});
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ThreadScheduler.tickAll();
			while (openConfigKey.consumeClick()) {
				openConfigScreen(client);
			}
		});
	}

	private static void openConfigScreen(Minecraft client) {
		try {
			Screen parent = client.screen;
			Screen screen = AutoConfig.getConfigScreen(ModConfig.class, parent).get();
			client.setScreen(screen);
			LOGGER.info("[ConfigGui] opened " + (screen == null ? "null" : screen.getClass().getName()));
		} catch (Throwable t) {
			LOGGER.error("[ConfigGui] failed to open the generated config screen", t);
		}
	}
}
