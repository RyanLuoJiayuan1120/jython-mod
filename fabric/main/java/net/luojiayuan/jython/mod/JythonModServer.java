package net.luojiayuan.jython.mod;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.luojiayuan.jython.mod.loader.Loader;
import net.luojiayuan.jython.mod.platform.FabricPlatformHooks;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.threading.ThreadScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JythonModServer implements DedicatedServerModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("jython-mod-server");

	@Override
	public void onInitializeServer() {
		LOGGER.info("Initializing Jython Mod Server...");
		if (!PlatformHooks.isInitialized()) {
			PlatformHooks.set(new FabricPlatformHooks());
		}
		ModBootstrap.start(LOGGER, "server");
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			ThreadScheduler.shutdownAll();
			Loader.closeAll();
		});
	}
}
