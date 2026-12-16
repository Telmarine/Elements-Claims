package com.tac5studios.elementsclaims.claim;

import com.tac5studios.elementsclaims.util.Players;
import com.tac5studios.elementsclaims.compat.Profile;
import com.tac5studios.elementsclaims.compat.V;
import com.tac5studios.elementsclaims.log.ActionLog;
import com.tac5studios.elementsclaims.config.ClaimsConfig;
import com.tac5studios.elementsclaims.config.Features;
import com.tac5studios.elementsclaims.integration.TeamsHook;
import com.tac5studios.elementsclaims.messages.Msg;
import com.tac5studios.elementsclaims.perms.Perm;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.UUID;

/** Claiming and unclaiming chunks, with every rule checked in one place. */
public final class Claiming {

    private Claiming() {}

    // ---------- allowance ----------

    /** How many chunks this player may claim: claims.limit node, else the starter value. */
    public static int allowance(ServerPlayer player) {
        int v = Perm.limit(player);
        return v >= 0 ? v : ClaimsConfig.starterAllowance;
    }

    public static int allowance(UUID player) {
        int v = Perm.limit(player);
        return v >= 0 ? v : ClaimsConfig.starterAllowance;
    }

    // ---------- properties ----------

    /** How many separate claims this player may have: claims.properties node, else properties.max. Never above 5. */
    public static int maxProperties(ServerPlayer player) {
        int v = Perm.properties(player);
        return ClaimsConfig.clampProperties(v >= 0 ? v : ClaimsConfig.maxProperties);
    }

    /** Properties this player owns right now. Admin claims don't count. */
    public static int propertiesUsed(UUID player) {
        return ClaimStore.ownedBy(player).size();
    }

    /** True when the property limit is in use. */
    public static boolean propertyLimitOn() {
        return Features.on(Features.CLAIM_PROPERTY_LIMIT);
    }

    /** Property limit for a player who may be offline. */
    public static int maxProperties(UUID player) {
        int v = Perm.properties(player);
        return ClaimsConfig.clampProperties(v >= 0 ? v : ClaimsConfig.maxProperties);
    }

    /**
     * The property the player is actively managing: new chunks next to it join it. If the saved one is gone,
     * their oldest property takes over. Null when they own nothing.
     */
    public static Claim activeProperty(UUID player) {
        PlayerData d = ClaimStore.player(player);
        Claim c = d.activeProperty == null ? null : ClaimStore.byId(d.activeProperty);
        if (c != null && !c.isAdmin() && c.ownedBy(player)) return c;
        Claim oldest = null;
        for (Claim o : ClaimStore.ownedBy(player)) if (oldest == null || o.created() < oldest.created()) oldest = o;
        d.activeProperty = oldest == null ? null : oldest.id();
        return oldest;
    }

    public static void setActive(UUID player, Claim c) {
        ClaimStore.player(player).activeProperty = c == null ? null : c.id();
        ClaimStore.markDirty();
    }

    /** One of the player's properties by name (not case sensitive), or null. */
    public static Claim propertyNamed(UUID player, String name) {
        for (Claim c : ClaimStore.ownedBy(player)) if (c.name().equalsIgnoreCase(name)) return c;
        return null;
    }

    /** A name for a new property that the owner isn't using yet: "Steve's Claim", then "Steve's Claim 2"... */
    private static String freeName(UUID owner, String base) {
        if (propertyNamed(owner, base) == null) return base;
        for (int n = 2; ; n++) if (propertyNamed(owner, base + " " + n) == null) return base + " " + n;
    }

    // ---------- claim ----------

    /** Claim the chunk the player stands in for their active property. Returns true when claimed. */
    public static boolean claimHere(ServerPlayer player) {
        return claimHere(player, null);
    }

    /**
     * Claim the chunk the player stands in. Messages the player either way. Returns true when claimed.
     * @param newProperty null = add it to the active property (or start the first property). A name = start a new
     *                    property with that name here (/claim create), which then becomes the active one.
     */
    public static boolean claimHere(ServerPlayer player, String newProperty) {
        return claimAt(player, ClaimStore.dim(player.level()), player.chunkPosition(), newProperty, false);
    }

    /**
     * Claim one chunk for a player: the one place every claiming rule is checked (Deed, /claim and the map).
     * Messages the player when something is refused; with quiet, the "claimed" line is left to the caller.
     */
    public static boolean claimAt(ServerPlayer player, String dim, ChunkPos pos, String newProperty, boolean quiet) {
        return claimAt(player, dim, pos, newProperty, quiet, null);
    }

    /**
     * @param forTeam null = ask when the player can claim for a team (Elements: Teams), true = team claim,
     *                false = personal claim
     */
    public static boolean claimAt(ServerPlayer player, String dim, ChunkPos pos, String newProperty, boolean quiet, Boolean forTeam) {
        if (forTeam == null && askTeamOrPersonal(player, dim, java.util.List.of(pos.toLong()), newProperty, quiet)) return false;
        if (Boolean.TRUE.equals(forTeam)) return claimForTeam(player, dim, pos, quiet);
        if (!Features.on(Features.CLAIMS)) {
            Msg.send(player, "general.disabled");
            return false;
        }
        if (!ClaimsConfig.dimensionAllowed(dim)) {
            Msg.send(player, "claim.dimension_blocked");
            return false;
        }
        Claim existing = ClaimStore.at(dim, pos);
        if (existing != null) {
            if (existing.isOwner(player.getUUID())) Msg.send(player, "claim.already_yours", "claim", existing.name());
            else Msg.send(player, "claim.taken", "claim", existing.name(), "owner", ownerName(Players.server(player), existing));
            return false;
        }
        UUID id = player.getUUID();
        int used = ClaimStore.chunksUsed(id);
        int max = allowance(player);
        if (used >= max) {
            Msg.send(player, "claim.full", "used", used, "max", max);
            return false;
        }

        // Which property does this chunk go to? Always the active one, wherever the chunk is.
        // A new property is only ever started on purpose with /claim create (or when the player has none yet).
        Claim target = null;
        String name;
        if (newProperty == null) {
            // The active property can have chunks in any dimension.
            target = activeProperty(id);
            name = freeName(id, ClaimsConfig.defaultName.replace("{player}", player.getScoreboardName()));
        } else {
            name = Manage.clip(newProperty, ClaimsConfig.claimNameMax);
            if (name.isBlank()) {
                Msg.send(player, "claim.bad_name");
                return false;
            }
            if (propertyNamed(id, name) != null) {
                Msg.send(player, "menu.name_taken", "claim", name);
                return false;
            }
        }
        if (target == null && propertyLimitOn()) {
            int owned = propertiesUsed(id);
            int maxProperties = maxProperties(player);
            if (owned >= maxProperties) {
                Msg.send(player, "claim.properties_full", "used", owned, "max", maxProperties);
                return false;
            }
        }
        if (com.tac5studios.elementsclaims.integration.Integrations.inColony(player.level(), pos.getMiddleBlockPosition(player.getBlockY()))) {
            Msg.send(player, "claim.colony");
            return false;
        }
        if (Features.on(Features.CLAIM_MIN_DISTANCE) && ClaimsConfig.minDistance > 0) {
            Claim near = nearbyOther(dim, pos, id, ClaimsConfig.minDistance);
            if (near != null) {
                Msg.send(player, "claim.too_close", "claim", near.name(), "distance", ClaimsConfig.minDistance);
                return false;
            }
        }
        boolean isNew = target == null;
        Claim c = ClaimStore.addChunk(target, id, false, dim, pos, name);
        if (isNew) {
            setActive(id, c);
            if (propertiesUsed(id) > 1) Msg.send(player, "claim.new_property", "claim", c.name());
        }
        if (!quiet) Msg.send(player, "claim.claimed", "claim", c.name(), "used", used + 1, "max", max);
        if (isNew) ActionLog.log(ActionLog.Category.CLAIMING, player, c, "property made", c.name());
        ActionLog.log(ActionLog.Category.CLAIMING, player, c, "claimed", ActionLog.chunk(dim, pos.x, pos.z) + (quiet ? " (map)" : ""));
        return true;
    }

    /** Admin Deed: claim the chunk as an admin claim. Admin claims don't count against anything and never expire. */
    public static boolean claimAdminHere(ServerPlayer player) {
        String dim = ClaimStore.dim(player.level());
        ChunkPos pos = player.chunkPosition();
        Claim existing = ClaimStore.at(dim, pos);
        if (existing != null) {
            Msg.send(player, "claim.taken", "claim", existing.name(), "owner", ownerName(Players.server(player), existing));
            return false;
        }
        // Joins the oldest admin claim it touches. Admin claims are never merged either.
        Claim target = null;
        if (Features.on(Features.CLAIM_MERGE)) {
            for (Claim t : ClaimStore.touching(dim, pos, Claim::isAdmin)) {
                if (target == null || t.created() < target.created()) target = t;
            }
        }
        Claim c = ClaimStore.addChunk(target, null, true, dim, pos, Msg.raw("admin.default_name"));
        Msg.send(player, "admin.claimed", "claim", c.name(), "chunks", c.chunkCount());
        ActionLog.log(ActionLog.Category.STAFF, player, c, "admin claimed", ActionLog.chunk(dim, pos.x, pos.z));
        return true;
    }

    // ---------- transfer ----------

    /** Can the receiver take the claim's chunks? The total chunk allowance always applies. */
    public static boolean hasRoom(UUID receiver, Claim c) {
        return ClaimStore.chunksUsed(receiver) + c.chunkCount() <= allowance(receiver);
    }

    /** The receiver's active property, which the claim can be added to, or null when they own none. */
    public static Claim joinTarget(UUID receiver, Claim c) {
        Claim active = activeProperty(receiver);
        return active != null && active != c ? active : null;
    }

    /** Can the receiver keep the claim as a property of its own? */
    public static boolean canKeepSeparate(UUID receiver) {
        return !propertyLimitOn() || propertiesUsed(receiver) < maxProperties(receiver);
    }

    /** Why this player can't take over the claim, as a message key, or null when they can. */
    public static String cantReceive(UUID receiver, Claim c) {
        if (!hasRoom(receiver, c)) return "transfer.no_chunks";
        if (joinTarget(receiver, c) == null && !canKeepSeparate(receiver)) return "transfer.no_property_slot";
        return null;
    }

    /** Message pairs for a receiver's chunk room: used, max and free. */
    public static Object[] room(UUID receiver) {
        int used = ClaimStore.chunksUsed(receiver), max = allowance(receiver);
        return new Object[]{"used", used, "max", max, "free", Math.max(0, max - used)};
    }

    /** Join message pairs. */
    public static Object[] pairs(Object[] a, Object... b) {
        Object[] out = new Object[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Give a claim to another player and add its chunks (and sub-areas) to their active property. */
    public static void transferInto(Claim c, Claim into) {
        UUID old = c.owner();
        if (old != null && c.id().equals(ClaimStore.player(old).activeProperty)) ClaimStore.player(old).activeProperty = null;
        ClaimStore.moveInto(c, into);
    }

    /** Give a claim to another player. Their own active property stays active. */
    public static void transfer(Claim c, UUID receiver) {
        UUID old = c.owner();
        c.setOwner(receiver);
        c.members().remove(receiver);
        c.bans().remove(receiver);
        c.abandonedSince = 0;
        if (old != null && c.id().equals(ClaimStore.player(old).activeProperty)) ClaimStore.player(old).activeProperty = null;
        if (activeProperty(receiver) == null) setActive(receiver, c);
        ClaimStore.markDirty();
    }

    /** Another owner's claim (or an admin claim) within this many chunks, or null. */
    private static Claim nearbyOther(String dim, ChunkPos pos, UUID player, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Claim c = ClaimStore.at(dim, ChunkPos.asLong(pos.x + dx, pos.z + dz));
                if (c != null && !c.isOwner(player) && !(c.isTeam() && TeamsHook.isMember(c.owner(), player))) return c;
            }
        }
        return null;
    }

    // ---------- unclaim ----------

    /** Unclaim the chunk the player stands in. Owners, and staff with claims.bypass. */
    public static boolean unclaimHere(ServerPlayer player) {
        return unclaimAt(player, ClaimStore.dim(player.level()), player.chunkPosition(), false);
    }

    /** Unclaim one chunk: owners, and staff with claims.bypass (claims.admin for admin claims). Same rules as the Deed. */
    public static boolean unclaimAt(ServerPlayer player, String dim, ChunkPos pos, boolean quiet) {
        if (!Features.on(Features.CLAIMS, Features.CLAIM_UNCLAIM)) {
            Msg.send(player, "general.disabled");
            return false;
        }
        Claim c = ClaimStore.at(dim, pos);
        if (c == null) {
            Msg.send(player, "claim.not_claimed");
            return false;
        }
        boolean own = c.isOwner(player.getUUID()) || teamClaimer(player.getUUID(), c);
        if (!own) {
            boolean staff = c.isAdmin() ? Perm.has(player, Perm.ADMIN) : Perm.has(player, Perm.BYPASS);
            if (!staff) {
                Msg.send(player, "claim.not_yours", "claim", c.name());
                return false;
            }
        }
        ClaimStore.removeChunk(dim, pos);
        boolean gone = ClaimStore.byId(c.id()) == null;
        ActionLog.log(c.isAdmin() ? ActionLog.Category.STAFF : ActionLog.Category.CLAIMING, player, c,
                c.isAdmin() ? "admin unclaimed" : "unclaimed",
                ActionLog.chunk(dim, pos.x, pos.z) + (gone ? " (last chunk, property removed)" : "") + (own || c.isAdmin() ? "" : " (staff)")
                        + (quiet ? " (map)" : ""));
        if (quiet) return true;
        if (own && c.isTeam()) {
            Msg.send(player, "team.unclaimed", "claim", c.name(), "used", ClaimStore.chunksUsed(c.owner()), "max", TeamsHook.claimAllowance(c.owner()));
        } else if (own) {
            int used = ClaimStore.chunksUsed(player.getUUID());
            Msg.send(player, "claim.unclaimed", "claim", c.name(), "used", used, "max", allowance(player));
        } else {
            Msg.send(player, "claim.unclaimed_other", "claim", c.name(), "owner", ownerName(Players.server(player), c));
        }
        return true;
    }

    // ---------- team claims (Elements: Teams) ----------

    /** A claim waiting for the player to pick Team claim or Personal claim. */
    private record Pending(String dim, java.util.List<Long> chunks, String newProperty, boolean quiet, long until) {}

    private static final java.util.Map<UUID, Pending> PENDING = new java.util.HashMap<>();

    /** True when this player may claim and unclaim this team claim's land (team permission Claim for Team). */
    public static boolean teamClaimer(UUID player, Claim c) {
        return c.isTeam() && TeamsHook.isMember(c.owner(), player) && TeamsHook.canClaim(player);
    }

    /**
     * When the player is in a team of two or more and may claim for it, ask Team claim or Personal claim and
     * keep the chunks until they answer. Returns true when the question was asked (nothing claimed yet).
     */
    public static boolean askTeamOrPersonal(ServerPlayer player, String dim, java.util.List<Long> chunks, String newProperty, boolean quiet) {
        if (!Features.on(Features.CLAIMS) || TeamsHook.claimingTeam(player.getUUID()) == null) return false;
        PENDING.put(player.getUUID(), new Pending(dim, java.util.List.copyOf(chunks), newProperty, quiet,
                System.currentTimeMillis() + ClaimsConfig.teamChoiceSeconds * 1000L));
        player.sendSystemMessage(Msg.text("team.choose", "count", chunks.size()));
        player.sendSystemMessage(Msg.join(
                Msg.button("team.button_team", "team.button_team_hover", "/claim choose team"),
                Msg.button("team.button_personal", "team.button_personal_hover", "/claim choose personal")));
        return true;
    }

    /** The answer to {@link #askTeamOrPersonal}. Returns the number of chunks claimed. */
    public static int choose(ServerPlayer player, boolean forTeam) {
        Pending p = PENDING.remove(player.getUUID());
        if (p == null || p.until() < System.currentTimeMillis()) {
            Msg.send(player, "team.nothing_to_choose");
            return 0;
        }
        int done = 0;
        for (long ch : p.chunks()) {
            boolean quiet = p.quiet() || p.chunks().size() > 1;
            if (claimAt(player, p.dim(), new ChunkPos(ch), p.newProperty(), quiet, forTeam)) done++;
        }
        if (done > 0 && p.chunks().size() > 1) {
            if (forTeam) {
                UUID team = TeamsHook.teamOf(player.getUUID());
                if (team != null) Msg.send(player, "team.claimed_many", "count", done, "team", TeamsHook.name(team),
                        "used", ClaimStore.chunksUsed(team), "max", TeamsHook.claimAllowance(team));
            } else {
                Msg.send(player, "map.claimed", "count", done, "used", ClaimStore.chunksUsed(player.getUUID()), "max", allowance(player));
            }
        }
        return done;
    }

    /** Claim one chunk for the player's team. The team's allowance is used, never the player's own. */
    private static boolean claimForTeam(ServerPlayer player, String dim, ChunkPos pos, boolean quiet) {
        if (!Features.on(Features.CLAIMS)) {
            Msg.send(player, "general.disabled");
            return false;
        }
        UUID team = TeamsHook.claimingTeam(player.getUUID());
        if (team == null) {
            Msg.send(player, "team.cant_claim");
            return false;
        }
        if (!ClaimsConfig.dimensionAllowed(dim)) {
            Msg.send(player, "claim.dimension_blocked");
            return false;
        }
        Claim existing = ClaimStore.at(dim, pos);
        if (existing != null) {
            if (existing.isTeam() && existing.ownedBy(team)) Msg.send(player, "claim.already_yours", "claim", existing.name());
            else Msg.send(player, "claim.taken", "claim", existing.name(), "owner", ownerName(Players.server(player), existing));
            return false;
        }
        int used = ClaimStore.chunksUsed(team);
        int max = TeamsHook.claimAllowance(team);
        if (used >= max) {
            // Members leaving never shrink what's claimed; new team chunks wait until the allowance covers it again.
            Msg.send(player, "team.full", "used", used, "max", max);
            return false;
        }
        if (com.tac5studios.elementsclaims.integration.Integrations.inColony(player.level(), pos.getMiddleBlockPosition(player.getBlockY()))) {
            Msg.send(player, "claim.colony");
            return false;
        }
        if (Features.on(Features.CLAIM_MIN_DISTANCE) && ClaimsConfig.minDistance > 0) {
            Claim near = nearbyOther(dim, pos, player.getUUID(), ClaimsConfig.minDistance);
            if (near != null) {
                Msg.send(player, "claim.too_close", "claim", near.name(), "distance", ClaimsConfig.minDistance);
                return false;
            }
        }
        // One team claim per team; it can have chunks in every dimension.
        java.util.List<Claim> owned = ClaimStore.ownedBy(team);
        Claim target = owned.isEmpty() ? null : owned.getFirst();
        boolean isNew = target == null;
        Claim c = ClaimStore.addChunk(target, team, false, dim, pos,
                Manage.clip(ClaimsConfig.teamClaimName.replace("{team}", TeamsHook.name(team)), ClaimsConfig.claimNameMax));
        if (isNew) {
            c.setTeam(true);
            ClaimStore.markDirty();
            ActionLog.log(ActionLog.Category.CLAIMING, player, c, "team claim made", c.name());
        }
        if (!quiet) Msg.send(player, "team.claimed", "claim", c.name(), "used", used + 1, "max", max);
        ActionLog.log(ActionLog.Category.CLAIMING, player, c, "claimed for team", ActionLog.chunk(dim, pos.x, pos.z));
        return true;
    }

    /** A team was disbanded: its team claims go back to wilderness. */
    public static void teamDisbanded(UUID team) {
        int removed = ClaimStore.removeTeam(team);
        if (removed > 0) com.tac5studios.elementsclaims.ElementsClaims.LOGGER.info("[Claims] Team disbanded: {} team claim(s) removed.", removed);
    }

    // ---------- names ----------

    public static String ownerName(MinecraftServer server, Claim c) {
        if (c.isAdmin() || c.owner() == null) return Msg.raw("general.server_name");
        if (c.isTeam()) return TeamsHook.name(c.owner());
        return name(server, c.owner());
    }

    public static String name(MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getScoreboardName();
        Profile p = V.C.cached(server, id).orElse(null);
        if (p != null && p.name() != null) return p.name();
        PlayerData d = ClaimStore.players().get(id);
        if (d != null && d.lastName != null) return d.lastName;
        return id.toString().substring(0, 8);
    }
}
