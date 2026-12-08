package net.luojiayuan.jython.mod.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.language.IModFileInfo;

public final class NeoForgePlatformHooks implements PlatformHooks {
    private static final String MOD_ID = "jythonmod";

    @Override
    public Path getGameDir() {
        return FMLLoader.getCurrent().getGameDir();
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLLoader.getCurrent().isProduction();
    }

    @Override
    public boolean usesOfficialMappings() {
        return true;
    }

    @Override
    public boolean supportsResourcePacks() {
        return true;
    }

    @Override
    public boolean supportsDataPacks() {
        return true;
    }

    @Override
    public void registerGeneratedPacks(java.util.List<net.luojiayuan.jython.mod.builder.GeneratedPack> packs) {
        // Packs are registered lazily by NeoForgePackFinder on AddPackFindersEvent,
        // which fires after Loader built them (RegisterEvent phase).
    }

    @Override
    public int resourcePackFormatMajor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).major();
    }

    @Override
    public int resourcePackFormatMinor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).minor();
    }

    @Override
    public int dataPackFormatMajor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.SERVER_DATA).major();
    }

    @Override
    public int dataPackFormatMinor() {
        return net.minecraft.SharedConstants.getCurrentVersion()
                .packVersion(net.minecraft.server.packs.PackType.SERVER_DATA).minor();
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public String getModId() {
        return MOD_ID;
    }

    @Override
    public InputStream findModResource(String modId, String path) {
        IModFileInfo info = ModList.get().getModFileById(modId);
        if (info == null) {
            return null;
        }
        try {
            return info.getFile().getContents().openFile(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
