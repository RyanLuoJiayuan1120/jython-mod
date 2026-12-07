package net.luojiayuan.jython.mod.mapping;

import java.util.function.Supplier;
import net.luojiayuan.jython.mod.ModRuntime;

/**
 * Platform-neutral MC helpers exposed to Python as the global {@code McApi}.
 *
 * <p>Unlike the former {@code FabricMcApi}, this implementation does not import
 * {@code net.minecraft.*} at compile time: every call goes through
 * {@link McReflect}, so the same code works on Fabric production (intermediary
 * class names translated through the mapping bridge), NeoForge (official names,
 * direct) and any other platform exposing Minecraft classes. Paper has no
 * {@code net.minecraft.*} classes at plugin runtime, so
 * {@code PaperPlatformHooks.createMcApi()} returns {@code null} there.</p>
 */
public final class McApi {

    private static final String COMMAND_SOURCE = "net.minecraft.commands.CommandSourceStack";
    private static final String SERVER_PLAYER = "net.minecraft.server.level.ServerPlayer";
    private static final String MINECRAFT_SERVER = "net.minecraft.server.MinecraftServer";
    private static final String ITEM_STACK = "net.minecraft.world.item.ItemStack";
    private static final String BUILT_IN_REGISTRIES = "net.minecraft.core.registries.BuiltInRegistries";
    private static final String IDENTIFIER = "net.minecraft.resources.Identifier";
    private static final String COMPONENT = "net.minecraft.network.chat.Component";
    private static final String PERMISSIONS = "net.minecraft.server.permissions.Permissions";

    // ------------------------------------------------------------------
    // Player / command source helpers
    // ------------------------------------------------------------------

    public Object playerOf(Object source) {
        if (!McReflect.isInstance(source, COMMAND_SOURCE)) {
            return null;
        }
        try {
            return McReflect.invoke(source, "getPlayerOrException");
        } catch (Exception e) {
            // Command source without a player (console, command block, ...).
            return null;
        }
    }

    public String uuidOf(Object player) {
        if (!McReflect.isInstance(player, SERVER_PLAYER)) {
            return "";
        }
        try {
            Object uuid = McReflect.invoke(player, "getUUID");
            return uuid == null ? "" : uuid.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public String nameOf(Object player) {
        if (!McReflect.isInstance(player, SERVER_PLAYER)) {
            return "";
        }
        try {
            Object name = McReflect.invoke(player, "getName");
            if (name == null) {
                return "";
            }
            Object text = McReflect.invoke(name, "getString");
            return text == null ? "" : text.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public long seedOf(Object server) {
        if (!McReflect.isInstance(server, MINECRAFT_SERVER)) {
            return 0L;
        }
        try {
            Object world = McReflect.invoke(server, "overworld");
            Object seed = McReflect.invoke(world, "getSeed");
            return seed instanceof Number ? ((Number) seed).longValue() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    public boolean isOp(Object source) {
        if (!McReflect.isInstance(source, COMMAND_SOURCE)) {
            return true;
        }
        try {
            Object permissions = McReflect.invoke(source, "permissions");
            Object moderator = McReflect.call(PERMISSIONS, "COMMANDS_MODERATOR", null);
            Object allowed = McReflect.invoke(permissions, "hasPermission", moderator);
            return Boolean.TRUE.equals(allowed);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Item helpers
    // ------------------------------------------------------------------

    public String heldItemId(Object player) {
        if (!McReflect.isInstance(player, SERVER_PLAYER)) {
            return "";
        }
        try {
            return itemId(McReflect.invoke(player, "getMainHandItem"));
        } catch (Exception e) {
            return "";
        }
    }

    public String itemId(Object stackObject) {
        if (!McReflect.isInstance(stackObject, ITEM_STACK)) {
            return "";
        }
        try {
            Object empty = McReflect.invoke(stackObject, "isEmpty");
            if (Boolean.TRUE.equals(empty)) {
                return "";
            }
            Object item = McReflect.invoke(stackObject, "getItem");
            Object registry = McReflect.call(BUILT_IN_REGISTRIES, "ITEM", null);
            Object id = McReflect.invoke(registry, "getKey", item);
            return id == null ? "" : id.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public int countItem(Object player, String wantedId) {
        if (!McReflect.isInstance(player, SERVER_PLAYER)) {
            return 0;
        }
        try {
            Object inventory = McReflect.invoke(player, "getInventory");
            int size = toInt(McReflect.invoke(inventory, "getContainerSize"));
            int total = 0;
            for (int i = 0; i < size; i++) {
                Object stack = McReflect.invoke(inventory, "getItem", i);
                Object empty = McReflect.invoke(stack, "isEmpty");
                if (Boolean.TRUE.equals(empty)) {
                    continue;
                }
                if (wantedId.equals(itemId(stack))) {
                    total += toInt(McReflect.invoke(stack, "getCount"));
                }
            }
            return total;
        } catch (Exception e) {
            return 0;
        }
    }

    public int removeItem(Object player, String wantedId, int max) {
        if (!McReflect.isInstance(player, SERVER_PLAYER) || max <= 0) {
            return 0;
        }
        try {
            Object inventory = McReflect.invoke(player, "getInventory");
            int size = toInt(McReflect.invoke(inventory, "getContainerSize"));
            int remaining = max;
            int removed = 0;
            for (int i = 0; i < size && remaining > 0; i++) {
                Object stack = McReflect.invoke(inventory, "getItem", i);
                Object empty = McReflect.invoke(stack, "isEmpty");
                if (Boolean.TRUE.equals(empty) || !wantedId.equals(itemId(stack))) {
                    continue;
                }
                int count = toInt(McReflect.invoke(stack, "getCount"));
                int take = Math.min(remaining, count);
                McReflect.invoke(stack, "shrink", take);
                remaining -= take;
                removed += take;
            }
            return removed;
        } catch (Exception e) {
            return 0;
        }
    }

    public int giveItem(Object player, String wantedId, int count) {
        if (!McReflect.isInstance(player, SERVER_PLAYER) || count <= 0) {
            return 0;
        }
        try {
            Object id = McReflect.call(IDENTIFIER, "tryParse", null, wantedId);
            if (id == null) {
                return 0;
            }
            Object registry = McReflect.call(BUILT_IN_REGISTRIES, "ITEM", null);
            Object item = McReflect.invoke(registry, "getValue", id);
            if (item == null) {
                return 0;
            }
            Object stack = McReflect.call(ITEM_STACK, "<init>", null, item, count);
            int before = toInt(McReflect.invoke(stack, "getCount"));
            Object inventory = McReflect.invoke(player, "getInventory");
            McReflect.invoke(inventory, "add", stack);
            return before - toInt(McReflect.invoke(stack, "getCount"));
        } catch (Exception e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // Chat feedback
    // ------------------------------------------------------------------

    public void send(Object source, String text) {
        if (McReflect.isInstance(source, COMMAND_SOURCE)) {
            try {
                Object component = McReflect.call(COMPONENT, "literal", null, text);
                Supplier<Object> supplier = () -> component;
                McReflect.invoke(source, "sendSuccess", supplier, false);
                return;
            } catch (Exception ignored) {
                // fall through to the log
            }
        }
        ModRuntime.LOGGER.info(text);
    }

    public void sendFailure(Object source, String text) {
        if (McReflect.isInstance(source, COMMAND_SOURCE)) {
            try {
                Object component = McReflect.call(COMPONENT, "literal", null, text);
                McReflect.invoke(source, "sendFailure", component);
                return;
            } catch (Exception ignored) {
                // fall through to the log
            }
        }
        ModRuntime.LOGGER.warn(text);
    }

    // ------------------------------------------------------------------
    // Misc
    // ------------------------------------------------------------------

    public int onlinePlayers(Object server) {
        if (!McReflect.isInstance(server, MINECRAFT_SERVER)) {
            return 0;
        }
        try {
            Object playerList = McReflect.invoke(server, "getPlayerList");
            return toInt(McReflect.invoke(playerList, "getPlayerCount"));
        } catch (Exception e) {
            return 0;
        }
    }

    private static int toInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }
}
