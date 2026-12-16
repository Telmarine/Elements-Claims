package com.tac5studios.elementsclaims.compat.v6;

import com.tac5studios.elementsclaims.compat.v5.Compat5;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.TagValueInput;

/** Minecraft 1.21.6 - 1.21.8: entities load through ValueInput. */
@SuppressWarnings("unused") // loaded by name in V
public class Compat6 extends Compat5 {

    @Override
    public void loadEntity(Entity e, CompoundTag tag, HolderLookup.Provider registries) {
        e.load(TagValueInput.create(ProblemReporter.DISCARDING, registries, tag));
    }
}
