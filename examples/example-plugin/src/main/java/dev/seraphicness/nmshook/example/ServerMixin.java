package dev.seraphicness.nmshook.example;

import dev.seraphicness.nmshook.api.annotation.At;
import dev.seraphicness.nmshook.api.annotation.ModifyReturnValue;
import dev.seraphicness.nmshook.api.annotation.NMSMixin;
import dev.seraphicness.nmshook.api.annotation.WrapOperation;
import dev.seraphicness.nmshook.api.callback.Operation;
import net.minecraft.WorldVersion;
import net.minecraft.server.MinecraftServer;

/**
 * Mixin-style hooks on {@link MinecraftServer}. The annotation processor (nmshook-processor) checks these
 * signatures at compile time.
 */
@NMSMixin(target = MinecraftServer.class)
public class ServerMixin {

    static final String MOTD_SUFFIX = " [NMSHook]";
    static final String VERSION_SUFFIX = "+nmshook";

    /** Appends a suffix to the MOTD (also visible in the server list). */
    @ModifyReturnValue(method = "getMotd")
    private String tagMotd(String original) {
        return original + MOTD_SUFFIX;
    }

    /**
     * Wraps the {@code WorldVersion.name()} call inside {@code getServerVersion()}: other plugins can wrap the
     * same call and all wrappers are chained.
     */
    @WrapOperation(method = "getServerVersion",
            at = @At(value = At.INVOKE, target = "Lnet/minecraft/WorldVersion;name()Ljava/lang/String;"))
    private String tagVersion(WorldVersion version, Operation<String> original) {
        return original.call(version) + VERSION_SUFFIX;
    }
}
