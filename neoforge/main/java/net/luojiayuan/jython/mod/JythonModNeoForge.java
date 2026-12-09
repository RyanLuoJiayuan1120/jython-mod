package net.luojiayuan.jython.mod;

import net.luojiayuan.jython.mod.loader.Loader;
import net.luojiayuan.jython.mod.platform.NeoForgePackFinder;
import net.luojiayuan.jython.mod.platform.NeoForgePlatformHooks;
import net.luojiayuan.jython.mod.platform.PlatformHooks;
import net.luojiayuan.jython.mod.threading.ThreadScheduler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLDedicatedServerSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * NeoForge entrypoint.
 *
 * <p>Unlike Fabric, NeoForge freezes its registries during mod construction, so
 * Python mods that register items/blocks cannot run in the constructor. The
 * shared {@code main} environment is therefore deferred to the
 * {@link RegisterEvent} phase, while client/server-only scripts run on the
 * corresponding lifecycle events.</p>
 *
 * <p>The Java scheduler is wired here as well: the server/client main thread is
 * captured on the matching lifecycle event, tick tasks are driven by
 * {@link ServerTickEvent.Post} / the client tick event, and everything is shut
 * down when the server stops.</p>
 */
@Mod("jythonmod")
public class JythonModNeoForge {
	private static final org.slf4j.Logger LOGGER =
			org.slf4j.LoggerFactory.getLogger(JythonModNeoForge.class);
	private static final AtomicBoolean MAIN_RAN = new AtomicBoolean(false);
	private static final AtomicBoolean CLIENT_RAN = new AtomicBoolean(false);
	private static final AtomicBoolean SERVER_RAN = new AtomicBoolean(false);

	public JythonModNeoForge(IEventBus modBus) {
		PlatformHooks.set(new NeoForgePlatformHooks());
		NeoForgePackFinder.register(modBus);
		modBus.addListener(this::onRegister);
		modBus.addListener(this::onClientSetup);
		modBus.addListener(this::onServerSetup);

		NeoForge.EVENT_BUS.addListener(this::onServerStarted);
		NeoForge.EVENT_BUS.addListener(this::onServerStopping);
		NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> ThreadScheduler.tickAll());
		if (FMLEnvironment.getDist().isClient()) {
			// The config screen hook lives in the client-only source set, so it is
			// resolved reflectively and never loaded on a dedicated server.
			Class<?> configScreenHook = null;
			try {
				configScreenHook = Class.forName("net.luojiayuan.jython.mod.client.NeoForgeConfigScreen");
				configScreenHook.getMethod("register").invoke(null);
			} catch (Throwable t) {
				LOGGER.warn("Cloth Config GUI hook unavailable: {}", t.toString());
			}
			final Class<?> hook = configScreenHook;
			try {
				NeoForge.EVENT_BUS.addListener(
						(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> {
							ThreadScheduler.tickAll();
							if (hook != null) {
								try {
									hook.getMethod("tickAutoOpen").invoke(null);
								} catch (Throwable ignored) {
									// Auto-open is a test-only hook; ignore failures.
								}
							}
						});
			} catch (Throwable t) {
				LOGGER.warn("Client tick scheduler hook unavailable: {}", t.toString());
			}
		}
	}

	@SubscribeEvent
	public void onRegister(RegisterEvent event) {
		// Any registry event works as the "registries are mutable now" marker.
		// Run the shared Python environment exactly once.
		if (MAIN_RAN.compareAndSet(false, true)) {
			ModBootstrap.start(LOGGER, "main");
		}
	}

	@SubscribeEvent
	public void onClientSetup(FMLClientSetupEvent event) {
		if (FMLEnvironment.getDist().isClient() && CLIENT_RAN.compareAndSet(false, true)) {
			try {
				PlatformHooks hooks = PlatformHooks.get();
				if (hooks instanceof NeoForgePlatformHooks neoHooks) {
					neoHooks.installClientThread();
				}
			} catch (Throwable t) {
				LOGGER.warn("Could not capture the client main thread: {}", t.toString());
			}
			ModBootstrap.start(LOGGER, "client");
		}
	}

	@SubscribeEvent
	public void onServerSetup(FMLDedicatedServerSetupEvent event) {
		if (FMLEnvironment.getDist().isDedicatedServer() && SERVER_RAN.compareAndSet(false, true)) {
			ModBootstrap.start(LOGGER, "server");
		}
	}

	private void onServerStarted(ServerStartedEvent event) {
		try {
			PlatformHooks hooks = PlatformHooks.get();
			if (hooks instanceof NeoForgePlatformHooks neoHooks) {
				neoHooks.installServerThread(event.getServer()::execute);
			}
		} catch (Throwable t) {
			LOGGER.warn("Could not capture the server main thread: {}", t.toString());
		}
	}

	private void onServerStopping(ServerStoppingEvent event) {
		ThreadScheduler.shutdownAll();
		Loader.closeAll();
	}
}
