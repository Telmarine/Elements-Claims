package com.tac5studios.elementsclaims.compat.v9;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.tac5studios.elementsclaims.compat.Profile;
import com.tac5studios.elementsclaims.compat.v6.Compat6;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/** Minecraft 1.21.9 - 1.21.10: NameAndId player names, world respawn data and NeoForge's item resource handlers. */
@SuppressWarnings("unused") // loaded by name in V
public class Compat9 extends Compat6 {

    private static Profile of(NameAndId n) {
        return new Profile(n.id(), n.name());
    }

    @Override
    public ResolvableProfile headProfile(UUID id, String name) {
        return ResolvableProfile.createResolved(new GameProfile(id, name));
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, String name) {
        return server.services().nameToIdCache().get(name).map(Compat9::of);
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, UUID id) {
        return server.services().nameToIdCache().get(id).map(Compat9::of);
    }

    @Override
    public Collection<Profile> profileArgs(CommandContext<CommandSourceStack> c, String arg) throws CommandSyntaxException {
        return GameProfileArgument.getGameProfiles(c, arg).stream().map(Compat9::of).toList();
    }

    @Override
    public BlockPos spawnPos(ServerLevel level) {
        return level.getRespawnData().pos();
    }

    @Override
    public boolean hasItemHandler(Level level, BlockPos pos, BlockState state, @Nullable BlockEntity be) {
        return level.getCapability(Capabilities.Item.BLOCK, pos, state, be, null) != null;
    }
}
