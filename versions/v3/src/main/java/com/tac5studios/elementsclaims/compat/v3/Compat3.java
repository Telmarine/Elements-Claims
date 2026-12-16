package com.tac5studios.elementsclaims.compat.v3;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.tac5studios.elementsclaims.compat.Compat;
import com.tac5studios.elementsclaims.compat.Profile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Minecraft 1.21.3 - 1.21.4. */
public class Compat3 implements Compat {

    /** SpawnEggItem.getType takes (HolderLookup.Provider, ItemStack) on 1.21.4 - 1.21.8 and (ItemStack) on the others. */
    private static final Method EGG_TYPE = eggType();

    @SuppressWarnings("JavaReflectionMemberAccess") // the method differs between versions
    private static Method eggType() {
        try {
            return SpawnEggItem.class.getMethod("getType", HolderLookup.Provider.class, ItemStack.class);
        } catch (NoSuchMethodException e) {
            try {
                return SpawnEggItem.class.getMethod("getType", ItemStack.class);
            } catch (NoSuchMethodException e2) {
                throw new IllegalStateException("[Claims] SpawnEggItem.getType not found", e2);
            }
        }
    }

    @Override
    public void loadEntity(Entity e, CompoundTag tag, HolderLookup.Provider registries) {
        e.load(tag);
    }

    @Override
    public @Nullable UUID ownerId(OwnableEntity e) {
        return e.getOwnerUUID();
    }

    @Override
    public boolean saddleable(Entity e) {
        return e instanceof Saddleable;
    }

    @Override
    public EntityType<?> spawnEggType(Level level, ItemStack stack) {
        try {
            Object type = EGG_TYPE.getParameterCount() == 2 ? EGG_TYPE.invoke(stack.getItem(), level.registryAccess(), stack)
                    : EGG_TYPE.invoke(stack.getItem(), stack);
            return (EntityType<?>) type;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("[Claims] Could not read the spawn egg's mob", e);
        }
    }

    @Override
    public void denyUseBlock(PlayerInteractEvent.RightClickBlock e) {
        e.setUseBlock(TriState.FALSE);
    }

    @Override
    public void denyUseItem(PlayerInteractEvent.RightClickBlock e) {
        e.setUseItem(TriState.FALSE);
    }

    @Override
    public void denyPickup(ItemEntityPickupEvent.Pre e) {
        e.setCanPickup(TriState.FALSE);
    }

    @Override
    public ClickEvent runCommand(String command) {
        return new ClickEvent(ClickEvent.Action.RUN_COMMAND, command);
    }

    @Override
    public ClickEvent suggestCommand(String command) {
        return new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command);
    }

    @Override
    public HoverEvent showText(Component text) {
        return new HoverEvent(HoverEvent.Action.SHOW_TEXT, text);
    }

    @Override
    public boolean hasOp(ServerPlayer player, int level) {
        return player.hasPermissions(level);
    }

    @Override
    public boolean hasOp(CommandSourceStack source, int level) {
        return source.hasPermission(level);
    }

    @Override
    public void actionBar(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    @Override
    public void notifySound(ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch) {
        player.playNotifySound(sound, source, volume, pitch);
    }

    @Override
    public void hideTooltip(ItemStack s) {
        s.set(DataComponents.HIDE_TOOLTIP, Unit.INSTANCE);
    }

    @Override
    public void hideExtraTooltip(ItemStack s) {
        s.set(DataComponents.HIDE_ADDITIONAL_TOOLTIP, Unit.INSTANCE);
    }

    @Override
    public ResolvableProfile headProfile(UUID id, String name) {
        return new ResolvableProfile(new GameProfile(id, name));
    }

    @Override
    public String itemToSnbt(ItemStack stack, HolderLookup.Provider registries) {
        return stack.save(registries).toString();
    }

    @Override
    public ItemStack itemFromSnbt(String snbt, HolderLookup.Provider registries) throws Exception {
        return ItemStack.parseOptional(registries, TagParser.parseTag(snbt));
    }

    @Override
    public boolean hasItemHandler(Level level, BlockPos pos, BlockState state, @Nullable BlockEntity be) {
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, be, null) != null;
    }

    @Override
    public String str(CompoundTag t, String key) {
        return t.getString(key);
    }

    @Override
    public int integer(CompoundTag t, String key) {
        return t.getInt(key);
    }

    @Override
    public CompoundTag compound(CompoundTag t, String key) {
        return t.getCompound(key);
    }

    @Override
    public ListTag list(CompoundTag t, String key) {
        Tag tag = t.get(key);
        return tag instanceof ListTag l ? l : new ListTag();
    }

    @Override
    public long[] longs(CompoundTag t, String key) {
        return t.getLongArray(key);
    }

    @Override
    public Set<String> keys(CompoundTag t) {
        return t.getAllKeys();
    }

    @Override
    public String text(Tag t) {
        return t.getAsString();
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, String name) {
        var cache = server.getProfileCache();
        return cache == null ? Optional.empty() : cache.get(name).map(Compat3::of);
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, UUID id) {
        var cache = server.getProfileCache();
        return cache == null ? Optional.empty() : cache.get(id).map(Compat3::of);
    }

    @Override
    public Collection<Profile> profileArgs(CommandContext<CommandSourceStack> c, String arg) throws CommandSyntaxException {
        return GameProfileArgument.getGameProfiles(c, arg).stream().map(Compat3::of).toList();
    }

    static Profile of(GameProfile g) {
        return new Profile(g.getId(), g.getName());
    }

    @Override
    public BlockPos spawnPos(ServerLevel level) {
        return level.getSharedSpawnPos();
    }
}
