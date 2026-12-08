package net.luojiayuan.jython.mod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.luojiayuan.jython.mod.loader.Loader;
import net.luojiayuan.jython.mod.platform.FabricPlatformHooks;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.threading.ThreadScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Jythonmod implements ModInitializer {
	public static final String MOD_ID = "jython-mod";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		if (!PlatformHooks.isInitialized()) {
			PlatformHooks.set(new FabricPlatformHooks());
		}
		ModBootstrap.start(LOGGER, "main");

		// Java-side scheduler wiring: capture the server thread (dedicated or
		// integrated), drive tick tasks, and shut everything down on server stop.
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			PlatformHooks hooks = PlatformHooks.get();
			if (hooks instanceof FabricPlatformHooks fabricHooks) {
				fabricHooks.installServerThread(server::execute);
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> ThreadScheduler.tickAll());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			ThreadScheduler.shutdownAll();
			Loader.closeAll();
		});
	}
}
