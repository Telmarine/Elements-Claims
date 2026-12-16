package com.tac5studios.elementsclaims.compat.v11;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.tac5studios.elementsclaims.compat.Compat;
import com.tac5studios.elementsclaims.compat.Profile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.TriState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Minecraft 1.21.11. */
@SuppressWarnings("unused") // loaded by name in V
public class Compat11 implements Compat {

    /** The lines that hiding the extra tooltip used to cover. */
    private static final List<DataComponentType<?>> EXTRA = List.of(
            DataComponents.ATTRIBUTE_MODIFIERS, DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS,
            DataComponents.UNBREAKABLE, DataComponents.DYED_COLOR, DataComponents.TRIM, DataComponents.CAN_BREAK,
            DataComponents.CAN_PLACE_ON, DataComponents.JUKEBOX_PLAYABLE, DataComponents.POTION_CONTENTS,
            DataComponents.BANNER_PATTERNS, DataComponents.CONTAINER, DataComponents.BUNDLE_CONTENTS,
            DataComponents.FIREWORKS, DataComponents.FIREWORK_EXPLOSION);

    // ---------- entities ----------

    @Override
    public void loadEntity(Entity e, CompoundTag tag, HolderLookup.Provider registries) {
        e.load(TagValueInput.create(ProblemReporter.DISCARDING, registries, tag));
    }

    @Override
    public @Nullable UUID ownerId(OwnableEntity e) {
        EntityReference<LivingEntity> ref = e.getOwnerReference();
        return ref == null ? null : ref.getUUID();
    }

    @Override
    public boolean saddleable(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(e.getType()).is(EntityTypeTags.CAN_EQUIP_SADDLE);
    }

    @Override
    public EntityType<?> spawnEggType(Level level, ItemStack stack) {
        return ((SpawnEggItem) stack.getItem()).getType(stack);
    }

    // ---------- events ----------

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

    // ---------- chat, sound and permissions ----------

    @Override
    public ClickEvent runCommand(String command) {
        return new ClickEvent.RunCommand(command);
    }

    @Override
    public ClickEvent suggestCommand(String command) {
        return new ClickEvent.SuggestCommand(command);
    }

    @Override
    public HoverEvent showText(Component text) {
        return new HoverEvent.ShowText(text);
    }

    @Override
    public boolean hasOp(ServerPlayer player, int level) {
        return opLevel(player.permissions(), level);
    }

    @Override
    public boolean hasOp(CommandSourceStack source, int level) {
        return opLevel(source.permissions(), level);
    }

    /** Op levels are checked through permission sets from 1.21.11 on. */
    private static boolean opLevel(PermissionSet permissions, int level) {
        return permissions.hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(level)));
    }

    @Override
    public void actionBar(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    @Override
    public void notifySound(ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch) {
        player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), source,
                player.getX(), player.getY(), player.getZ(), volume, pitch, player.getRandom().nextLong()));
    }

    // ---------- items ----------

    @Override
    public void hideTooltip(ItemStack s) {
        s.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(true, TooltipDisplay.DEFAULT.hiddenComponents()));
    }

    @Override
    public void hideExtraTooltip(ItemStack s) {
        TooltipDisplay d = s.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
        for (DataComponentType<?> type : EXTRA) d = d.withHidden(type, true);
        s.set(DataComponents.TOOLTIP_DISPLAY, d);
    }

    @Override
    public ResolvableProfile headProfile(UUID id, String name) {
        return ResolvableProfile.createResolved(new GameProfile(id, name));
    }

    @Override
    public String itemToSnbt(ItemStack stack, HolderLookup.Provider registries) {
        return ItemStack.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow().toString();
    }

    @Override
    public ItemStack itemFromSnbt(String snbt, HolderLookup.Provider registries) throws Exception {
        return ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), TagParser.parseCompoundFully(snbt)).getOrThrow();
    }

    @Override
    public boolean hasItemHandler(Level level, BlockPos pos, BlockState state, @Nullable BlockEntity be) {
        return level.getCapability(Capabilities.Item.BLOCK, pos, state, be, null) != null;
    }

    // ---------- NBT ----------

    @Override
    public String str(CompoundTag t, String key) {
        return t.getStringOr(key, "");
    }

    @Override
    public int integer(CompoundTag t, String key) {
        return t.getIntOr(key, 0);
    }

    @Override
    public CompoundTag compound(CompoundTag t, String key) {
        return t.getCompoundOrEmpty(key);
    }

    @Override
    public ListTag list(CompoundTag t, String key) {
        return t.getListOrEmpty(key);
    }

    @Override
    public long[] longs(CompoundTag t, String key) {
        return t.getLongArray(key).orElse(new long[0]);
    }

    @Override
    public Set<String> keys(CompoundTag t) {
        return t.keySet();
    }

    @Override
    public String text(Tag t) {
        return t.asString().orElse("");
    }

    // ---------- players and worlds ----------

    private static Profile of(NameAndId n) {
        return new Profile(n.id(), n.name());
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, String name) {
        return server.services().nameToIdCache().get(name).map(Compat11::of);
    }

    @Override
    public Optional<Profile> cached(MinecraftServer server, UUID id) {
        return server.services().nameToIdCache().get(id).map(Compat11::of);
    }

    @Override
    public Collection<Profile> profileArgs(CommandContext<CommandSourceStack> c, String arg) throws CommandSyntaxException {
        return GameProfileArgument.getGameProfiles(c, arg).stream().map(Compat11::of).toList();
    }

    @Override
    public BlockPos spawnPos(ServerLevel level) {
        return level.getRespawnData().pos();
    }
}
