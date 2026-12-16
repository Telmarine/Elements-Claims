package com.tac5studios.elementsclaims.compat;

/** Picks the {@link Compat} for the Minecraft version the server runs. */
public final class V {

    public static final Compat C = load();

    private V() {}

    private static boolean has(String cls) {
        try {
            Class.forName(cls, false, V.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static Compat load() {
        String impl;
        if (has("net.minecraft.server.permissions.PermissionSet")) impl = "v11.Compat11";          // 1.21.11
        else if (has("net.minecraft.server.players.NameAndId")) impl = "v9.Compat9";               // 1.21.9 - 1.21.10
        else if (has("net.minecraft.world.level.storage.ValueOutput")) impl = "v6.Compat6";        // 1.21.6 - 1.21.8
        else if (has("net.minecraft.world.entity.animal.sheep.Sheep")) impl = "v5.Compat5";        // 1.21.5
        else impl = "v3.Compat3";                                                                   // 1.21.3 - 1.21.4
        try {
            return (Compat) Class.forName("com.tac5studios.elementsclaims.compat." + impl, true, V.class.getClassLoader())
                    .getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("[Claims] No support for this Minecraft version (" + impl + ")", e);
        }
    }
}
