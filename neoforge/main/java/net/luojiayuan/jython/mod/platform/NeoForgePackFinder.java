package net.luojiayuan.jython.mod.platform;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.luojiayuan.jython.mod.builder.GeneratedPack;
import net.luojiayuan.jython.mod.builder.ModPackBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Registers the generated per-module packs on NeoForge.
 *
 * <p>NeoForge has no "built-in pack" API like Fabric's
 * {@code ResourceLoader.registerBuiltinPack}; instead packs are injected into
 * the vanilla pack repository through {@link AddPackFindersEvent}. Each
 * generated pack directory becomes a {@link PathPackResources} backed
 * {@link Pack} that is required (always enabled) and positioned on top of the
 * stack.</p>
 */
public final class NeoForgePackFinder {
    private static final Logger LOGGER = LoggerFactory.getLogger("jython-mod");

    private NeoForgePackFinder() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(NeoForgePackFinder::onAddPackFinders);
    }

    private static void onAddPackFinders(AddPackFindersEvent event) {
        List<GeneratedPack> packs = ModPackBuilder.generatedPacks();
        if (packs.isEmpty()) {
            return;
        }
        boolean resources = event.getPackType() == PackType.CLIENT_RESOURCES;
        event.addRepositorySource(consumer -> {
            for (GeneratedPack pack : packs) {
                Path dir = resources ? pack.resourceDir() : pack.dataDir();
                if (dir == null) {
                    continue;
                }
                String id = "jython-mod/" + pack.id() + (resources ? "" : "_data");
                try {
                    PackLocationInfo location = new PackLocationInfo(
                            id,
                            Component.literal(pack.displayName()),
                            PackSource.BUILT_IN,
                            Optional.empty());
                    Pack.Metadata metadata = new Pack.Metadata(
                            Component.literal(pack.displayName()),
                            PackCompatibility.COMPATIBLE,
                            FeatureFlagSet.of(),
                            List.of());
                    PackSelectionConfig selection = new PackSelectionConfig(
                            true, Pack.Position.TOP, false);
                    Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
                        @Override
                        public PackResources openPrimary(PackLocationInfo info) {
                            return new PathPackResources(info, dir);
                        }

                        @Override
                        public PackResources openFull(PackLocationInfo info, Pack.Metadata meta) {
                            return new PathPackResources(info, dir);
                        }
                    };
                    consumer.accept(new Pack(location, supplier, metadata, selection));
                    LOGGER.info("Registered {} pack '{}' from {}", resources ? "resource" : "data", id, dir);
                } catch (Throwable t) {
                    LOGGER.error("Failed to register pack '{}': {}", id, t.toString(), t);
                }
            }
        });
    }
}
