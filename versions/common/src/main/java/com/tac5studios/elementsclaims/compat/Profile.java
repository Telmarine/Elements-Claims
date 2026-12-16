package com.tac5studios.elementsclaims.compat;

import java.util.UUID;

/** A player's id and name, the same on every Minecraft version. */
public record Profile(UUID id, String name) {

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}
