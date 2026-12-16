package com.tac5studios.elementsclaims.util;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;

public final class Players {
    private Players() {}

    /** The server a player is on. */
    @SuppressWarnings("resource") // levels belong to the server
    public static MinecraftServer server(ServerPlayer p) {
        return Objects.requireNonNull(p.level().getServer());
    }

    /** The level a player is in. */
    public static ServerLevel level(ServerPlayer p) {
        return (ServerLevel) p.level();
    }
}
