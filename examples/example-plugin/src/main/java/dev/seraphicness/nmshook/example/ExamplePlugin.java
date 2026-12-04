package dev.seraphicness.nmshook.example;

import dev.seraphicness.nmshook.api.HookHandle;
import dev.seraphicness.nmshook.api.NMSHookLib;
import dev.seraphicness.nmshook.api.hook.HookPoint;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Example plugin for NMSHook: lambda hooks and a Mixin on real server classes.
 *
 * <p>Started with {@code -Dnmshook.selftest=true} it is also the integration test used in CI: after a few
 * ticks it checks every hook, writes {@code plugins/NMSHookExample/selftest.txt} (last line
 * {@code RESULT PASS} or {@code RESULT FAIL}) and stops the server.
 */
public final class ExamplePlugin extends JavaPlugin {

    private final AtomicLong ticks = new AtomicLong();
    private final AtomicLong itemStacks = new AtomicLong();
    private volatile boolean forceHardcore;
    private HookHandle hardcoreHook;

    @Override
    public void onEnable() {
        // BEFORE hook: count server ticks. Runs on the server thread, so keep it cheap.
        NMSHookLib.hook().owner(this)
                .target(MinecraftServer.class).method("tickServer").at(HookPoint.BEFORE)
                .listener(ctx -> ticks.incrementAndGet())
                .register();

        // Cancellable BEFORE hook: override isHardcore() while a flag is set.
        hardcoreHook = NMSHookLib.hook().owner(this)
                .target(MinecraftServer.class).method("isHardcore").at(HookPoint.BEFORE).cancellable(true)
                .filter(ctx -> forceHardcore)
                .listener(ctx -> {
                    ctx.setReturnValue(true);
                    ctx.cancel();
                })
                .register();

        // Constructor hook ("<init>" = every constructor, AFTER only).
        NMSHookLib.hook().owner(this)
                .target(ItemStack.class).method("<init>").at(HookPoint.AFTER)
                .listener(ctx -> itemStacks.incrementAndGet())
                .register();

        // Mixin class; unregistered with the owner like the lambda hooks.
        NMSHookLib.registerMixin(ServerMixin.class, this);

        getLogger().info("Hooks registered");

        if (Boolean.getBoolean("nmshook.selftest")) {
            Bukkit.getGlobalRegionScheduler().runDelayed(this, task -> selfTest(), 40L);
        }
    }

    @Override
    public void onDisable() {
        // Not required (NMSHook removes a disabled plugin's hooks), shown for completeness.
        NMSHookLib.unregisterAll(this);
    }

    private void selfTest() {
        List<String> lines = new ArrayList<>();
        boolean ok = true;
        MinecraftServer server = MinecraftServer.getServer();

        ok &= check(lines, "lambda BEFORE tickServer", ticks.get() > 0, "ticks=" + ticks.get());

        String motd = server.getMotd();
        ok &= check(lines, "mixin @ModifyReturnValue getMotd", motd.endsWith(ServerMixin.MOTD_SUFFIX), motd);

        String version = server.getServerVersion();
        ok &= check(lines, "mixin @WrapOperation getServerVersion", version.endsWith(ServerMixin.VERSION_SUFFIX),
                version);

        boolean before = server.isHardcore();
        forceHardcore = true;
        boolean forced = server.isHardcore();
        forceHardcore = false;
        ok &= check(lines, "lambda cancellable BEFORE + filter isHardcore", forced && server.isHardcore() == before,
                "before=" + before + " forced=" + forced);

        hardcoreHook.unregister();
        forceHardcore = true;
        boolean afterUnregister = server.isHardcore();
        forceHardcore = false;
        ok &= check(lines, "unregister restores isHardcore", afterUnregister == before && !hardcoreHook.isRegistered(),
                "value=" + afterUnregister);

        long stacks = itemStacks.get();
        new ItemStack(Items.DIAMOND);
        ok &= check(lines, "lambda AFTER ItemStack.<init>", itemStacks.get() > stacks,
                "constructed=" + (itemStacks.get() - stacks));

        lines.add("RESULT " + (ok ? "PASS" : "FAIL"));
        lines.forEach(getLogger()::info);
        try {
            Files.createDirectories(getDataFolder().toPath());
            Files.write(getDataFolder().toPath().resolve("selftest.txt"), lines);
        } catch (IOException e) {
            getLogger().severe("Could not write selftest.txt: " + e);
        }
        Bukkit.shutdown();
    }

    private static boolean check(List<String> lines, String name, boolean passed, String detail) {
        lines.add((passed ? "PASS " : "FAIL ") + name + " (" + detail + ")");
        return passed;
    }
}
