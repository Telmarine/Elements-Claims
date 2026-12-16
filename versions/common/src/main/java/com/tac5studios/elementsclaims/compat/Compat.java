package com.tac5studios.elementsclaims.compat;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The calls that differ between the Minecraft versions this jar runs on. One class per version range. */
public interface Compat {

    // ---------- entities ----------

    /** Loads saved data into an entity. */
    void loadEntity(Entity e, CompoundTag tag, HolderLookup.Provider registries);

    /** The owner of a pet, or null. */
    @Nullable
    UUID ownerId(OwnableEntity e);

    /** Mobs a saddle goes on (horses, pigs, striders, camels and the like). */
    boolean saddleable(Entity e);

    /** The mob a spawn egg makes. */
    EntityType<?> spawnEggType(Level level, ItemStack stack);

    // ---------- events ----------

    void denyUseBlock(PlayerInteractEvent.RightClickBlock e);

    void denyUseItem(PlayerInteractEvent.RightClickBlock e);

    void denyPickup(ItemEntityPickupEvent.Pre e);

    // ---------- chat, sound and permissions ----------

    ClickEvent runCommand(String command);

    ClickEvent suggestCommand(String command);

    HoverEvent showText(Component text);

    boolean hasOp(ServerPlayer player, int level);

    boolean hasOp(CommandSourceStack source, int level);

    /** A line above the player's hotbar. */
    void actionBar(ServerPlayer player, Component text);

    /** A sound only this player hears, at their position. */
    void notifySound(ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch);

    // ---------- items ----------

    /** Hides the whole tooltip. */
    void hideTooltip(ItemStack s);

    /** Hides the extra tooltip lines (attributes, enchantments and the like). */
    void hideExtraTooltip(ItemStack s);

    /** A player head's profile. */
    ResolvableProfile headProfile(UUID id, String name);

    /** An item as SNBT text. */
    String itemToSnbt(ItemStack stack, HolderLookup.Provider registries);

    /** An item from SNBT text. */
    ItemStack itemFromSnbt(String snbt, HolderLookup.Provider registries) throws Exception;

    /** Whether the block has an item capability (chests, barrels, machines with slots). */
    boolean hasItemHandler(Level level, BlockPos pos, BlockState state, @Nullable BlockEntity be);

    // ---------- NBT ----------

    /** "" when missing. */
    String str(CompoundTag t, String key);

    /** 0 when missing. */
    int integer(CompoundTag t, String key);

    /** Empty when missing. */
    CompoundTag compound(CompoundTag t, String key);

    /** Empty when missing. */
    ListTag list(CompoundTag t, String key);

    /** Empty when missing. */
    long[] longs(CompoundTag t, String key);

    Set<String> keys(CompoundTag t);

    /** A string tag's text. */
    String text(Tag t);

    // ---------- players and worlds ----------

    /** A player who has joined before, from the server's name cache. */
    Optional<Profile> cached(MinecraftServer server, String name);

    Optional<Profile> cached(MinecraftServer server, UUID id);

    /** The players named by a GameProfileArgument. */
    Collection<Profile> profileArgs(CommandContext<CommandSourceStack> c, String arg) throws CommandSyntaxException;

    /** The world spawn of this level. */
    BlockPos spawnPos(ServerLevel level);
}
