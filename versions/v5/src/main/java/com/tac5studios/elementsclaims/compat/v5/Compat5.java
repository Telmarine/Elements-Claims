package com.tac5studios.elementsclaims.compat.v5;

import com.tac5studios.elementsclaims.compat.v3.Compat3;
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
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.TriState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TooltipDisplay;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Minecraft 1.21.5. */
@SuppressWarnings("unused") // loaded by name in V
public class Compat5 extends Compat3 {

    /** The lines that hiding the extra tooltip used to cover. */
    private static final List<DataComponentType<?>> EXTRA = List.of(
            DataComponents.ATTRIBUTE_MODIFIERS, DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS,
            DataComponents.UNBREAKABLE, DataComponents.DYED_COLOR, DataComponents.TRIM, DataComponents.CAN_BREAK,
            DataComponents.CAN_PLACE_ON, DataComponents.JUKEBOX_PLAYABLE, DataComponents.POTION_CONTENTS,
            DataComponents.BANNER_PATTERNS, DataComponents.CONTAINER, DataComponents.BUNDLE_CONTENTS,
            DataComponents.FIREWORKS, DataComponents.FIREWORK_EXPLOSION);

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
    public String itemToSnbt(ItemStack stack, HolderLookup.Provider registries) {
        return ItemStack.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow().toString();
    }

    @Override
    public ItemStack itemFromSnbt(String snbt, HolderLookup.Provider registries) throws Exception {
        return ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), TagParser.parseCompoundFully(snbt)).getOrThrow();
    }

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
}
