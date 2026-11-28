package com.tac5studios.elementsclaims.integration;

import com.tac5studios.elementsclaims.ElementsClaims;
import com.tac5studios.elementsclaims.claim.Claim;
import com.tac5studios.elementsclaims.claim.ClaimStore;
import com.tac5studios.elementsclaims.claim.Claiming;
import com.tac5studios.elementsclaims.config.ClaimsConfig;
import com.tac5studios.elementsclaims.config.Features;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Team support for claims (team claims, the Team claim / Personal claim choice, /trustteam).
 * Works with Elements: Teams, FTB Teams or Argonauts guilds, whichever is installed (in that order).
 * Each is reached by reflection and has its own switch under [integrations.mods] in features.toml, which only
 * exists when that mod is installed. Without any of them, players simply have no team and nothing here runs.
 */
@EventBusSubscriber(modid = ElementsClaims.MOD_ID, value = Dist.DEDICATED_SERVER)
public final class TeamsHook {

    /** Team permission that lets a member claim and unclaim land for the team. */
    public static final String CLAIM_FOR_TEAM = "claim_for_team";

    /** What Claims needs from a team mod. */
    private interface Provider {
        UUID teamOf(UUID player) throws ReflectiveOperationException;

        String name(UUID team) throws ReflectiveOperationException;

        /** Null when the team no longer exists. */
        UUID leader(UUID team) throws ReflectiveOperationException;

        int size(UUID team) throws ReflectiveOperationException;

        boolean isMember(UUID team, UUID player) throws ReflectiveOperationException;

        boolean canClaim(UUID player) throws ReflectiveOperationException;

        UUID teamByName(String name) throws ReflectiveOperationException;

        List<String> teamNames() throws ReflectiveOperationException;

        /** -1 = the team mod doesn't set one; claims.toml [teams] chunks_per_member is used. */
        default int allowance(UUID team) throws ReflectiveOperationException {
            return -1;
        }
    }

    private static MinecraftServer server;
    private static Provider provider;
    private static String providerMod;
    private static boolean tried;
    private static int timer;

    private TeamsHook() {}

    /** Mod ids Claims has team support for, in the order they're used. */
    public static final List<String> MODS = List.of("elements_teams", "ftbteams", "argonauts");

    private static Provider provider() {
        if (!tried) {
            tried = true;
            for (String id : MODS) {
                if (!ModList.get().isLoaded(id)) continue;
                try {
                    provider = switch (id) {
                        case "elements_teams" -> new ElementsTeams();
                        case "ftbteams" -> new FtbTeams();
                        default -> new Argonauts();
                    };
                    providerMod = id;
                    ElementsClaims.LOGGER.info("[Claims] Team claims use {}.", id);
                    break;
                } catch (ReflectiveOperationException | LinkageError ex) {
                    ElementsClaims.LOGGER.warn("[Claims] Team link to {} failed: {}", id, ex.toString());
                }
            }
        }
        return provider;
    }

    /** True when a team mod is installed and its switch under [integrations.mods] is on. */
    public static boolean on() {
        Provider p = provider();
        return p != null && server != null && Features.mod(providerMod);
    }

    /** True when a supported team mod is installed (commands are only registered then). */
    public static boolean installed() {
        for (String id : MODS) if (ModList.get().isLoaded(id)) return true;
        return false;
    }

    private interface Call<T> {
        T run(Provider p) throws ReflectiveOperationException;
    }

    private static <T> T call(Call<T> c, T fallback) {
        if (!on()) return fallback;
        try {
            T v = c.run(provider);
            return v == null ? fallback : v;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return fallback;
        }
    }

    // ---------- what the rest of Claims uses ----------

    /** The player's team, or null. */
    public static UUID teamOf(UUID player) {
        return call(p -> p.teamOf(player), null);
    }

    public static String name(UUID team) {
        return call(p -> p.name(team), "Team");
    }

    public static UUID leader(UUID team) {
        return call(p -> p.leader(team), null);
    }

    public static int size(UUID team) {
        return call(p -> p.size(team), 0);
    }

    public static boolean isMember(UUID team, UUID player) {
        return call(p -> p.isMember(team, player), false);
    }

    /** True when the player may claim and unclaim land for their team. */
    public static boolean canClaim(UUID player) {
        return call(p -> p.canClaim(player), false);
    }

    /** Chunks the team may hold in team claims. Never takes from anyone's personal allowance. */
    public static int claimAllowance(UUID team) {
        int own = call(p -> p.allowance(team), -1);
        if (own >= 0) return own;
        long v = (long) ClaimsConfig.teamChunksPerMember * size(team);
        if (ClaimsConfig.teamMaxChunks > 0) v = Math.min(v, ClaimsConfig.teamMaxChunks);
        return (int) Math.min(Integer.MAX_VALUE, v);
    }

    public static UUID teamByName(String teamName) {
        return call(p -> p.teamByName(teamName), null);
    }

    public static List<String> teamNames() {
        return call(Provider::teamNames, List.of());
    }

    /** The player's team when it has at least two members and the player may claim for it, else null. */
    public static UUID claimingTeam(UUID player) {
        UUID team = teamOf(player);
        if (team == null || size(team) < 2 || !canClaim(player)) return null;
        return team;
    }

    // ---------- disbanded teams ----------

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        server = e.getServer();
        if (!on()) return;
        if (provider instanceof ElementsTeams et) {
            et.onDisband(team -> server.execute(() -> Claiming.teamDisbanded(team)));
        }
        removeGoneTeams();
    }

    /** Other team mods don't say when a team is gone, so team claims are checked once a minute. */
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post e) {
        if (++timer < 1200) return;
        timer = 0;
        if (on()) removeGoneTeams();
    }

    /** Team claims whose team no longer exists go back to wilderness. */
    private static void removeGoneTeams() {
        Set<UUID> gone = new HashSet<>();
        for (Claim c : ClaimStore.all()) {
            if (!c.isTeam()) continue;
            try {
                if (provider.leader(c.owner()) == null) gone.add(c.owner());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // can't tell right now: keep the claim
            }
        }
        gone.forEach(Claiming::teamDisbanded);
    }

    // ---------- Elements: Teams ----------

    private static final class ElementsTeams implements Provider {
        private final Method teamOf, name, leader, size, isMember, can, allowance, onDisband, byName, names, active;

        ElementsTeams() throws ReflectiveOperationException {
            Class<?> c = Class.forName("com.tac5studios.elementsteams.api.TeamsAPI");
            active = c.getMethod("active");
            teamOf = c.getMethod("teamOf", UUID.class);
            name = c.getMethod("name", UUID.class);
            leader = c.getMethod("leader", UUID.class);
            size = c.getMethod("size", UUID.class);
            isMember = c.getMethod("isMember", UUID.class, UUID.class);
            can = c.getMethod("can", UUID.class, String.class);
            allowance = c.getMethod("claimAllowance", UUID.class);
            onDisband = c.getMethod("onDisband", Consumer.class);
            byName = c.getMethod("teamByName", String.class);
            names = c.getMethod("teamNames");
        }

        private boolean active() throws ReflectiveOperationException {
            return (boolean) active.invoke(null);
        }

        @Override
        public UUID teamOf(UUID player) throws ReflectiveOperationException {
            return active() ? (UUID) teamOf.invoke(null, player) : null;
        }

        @Override
        public String name(UUID team) throws ReflectiveOperationException {
            return (String) name.invoke(null, team);
        }

        @Override
        public UUID leader(UUID team) throws ReflectiveOperationException {
            return (UUID) leader.invoke(null, team);
        }

        @Override
        public int size(UUID team) throws ReflectiveOperationException {
            return (int) size.invoke(null, team);
        }

        @Override
        public boolean isMember(UUID team, UUID player) throws ReflectiveOperationException {
            return active() && (boolean) isMember.invoke(null, team, player);
        }

        @Override
        public boolean canClaim(UUID player) throws ReflectiveOperationException {
            return active() && (boolean) can.invoke(null, player, CLAIM_FOR_TEAM);
        }

        @Override
        public int allowance(UUID team) throws ReflectiveOperationException {
            return (int) allowance.invoke(null, team);
        }

        @Override
        public UUID teamByName(String n) throws ReflectiveOperationException {
            return (UUID) byName.invoke(null, n);
        }

        @Override
        @SuppressWarnings("unchecked")
        public List<String> teamNames() throws ReflectiveOperationException {
            return (List<String>) names.invoke(null);
        }

        void onDisband(Consumer<UUID> listener) {
            try {
                onDisband.invoke(null, listener);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                ElementsClaims.LOGGER.warn("[Claims] Elements: Teams disband link failed: {}", ex.toString());
            }
        }
    }

    // ---------- FTB Teams (party teams only; everyone's personal team is ignored) ----------

    private static final class FtbTeams implements Provider {
        private final Method api, manager, forPlayer, byId, byNameM, teams, getId, getOwner, getMembers, shortName, isParty, rankFor,
                officerOrBetter;

        FtbTeams() throws ReflectiveOperationException {
            Class<?> apiCls = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI");
            Class<?> apiInner = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API");
            Class<?> mgr = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager");
            Class<?> team = Class.forName("dev.ftb.mods.ftbteams.api.Team");
            Class<?> rank = Class.forName("dev.ftb.mods.ftbteams.api.TeamRank");
            api = apiCls.getMethod("api");
            manager = apiInner.getMethod("getManager");
            forPlayer = mgr.getMethod("getTeamForPlayerID", UUID.class);
            byId = mgr.getMethod("getTeamByID", UUID.class);
            byNameM = mgr.getMethod("getTeamByName", String.class);
            teams = mgr.getMethod("getTeams");
            getId = team.getMethod("getId");
            getOwner = team.getMethod("getOwner");
            getMembers = team.getMethod("getMembers");
            shortName = team.getMethod("getShortName");
            isParty = team.getMethod("isPartyTeam");
            rankFor = team.getMethod("getRankForPlayer", UUID.class);
            officerOrBetter = rank.getMethod("isOfficerOrBetter");
        }

        private Object mgr() throws ReflectiveOperationException {
            return manager.invoke(api.invoke(null));
        }

        /** The party team from an Optional the team mod returned, or null. */
        private Object party(Object result) throws ReflectiveOperationException {
            if (!(result instanceof Optional<?> o) || o.isEmpty()) return null;
            Object team = o.get();
            return (boolean) isParty.invoke(team) ? team : null;
        }

        private Object team(UUID id) throws ReflectiveOperationException {
            return party(byId.invoke(mgr(), id));
        }

        @Override
        public UUID teamOf(UUID player) throws ReflectiveOperationException {
            Object t = party(forPlayer.invoke(mgr(), player));
            return t == null ? null : (UUID) getId.invoke(t);
        }

        @Override
        public String name(UUID id) throws ReflectiveOperationException {
            Object t = team(id);
            return t == null ? null : (String) shortName.invoke(t);
        }

        @Override
        public UUID leader(UUID id) throws ReflectiveOperationException {
            Object t = team(id);
            return t == null ? null : (UUID) getOwner.invoke(t);
        }

        @Override
        public int size(UUID id) throws ReflectiveOperationException {
            Object t = team(id);
            return t == null ? 0 : ((Collection<?>) getMembers.invoke(t)).size();
        }

        @Override
        public boolean isMember(UUID id, UUID player) throws ReflectiveOperationException {
            Object t = team(id);
            return t != null && ((Collection<?>) getMembers.invoke(t)).contains(player);
        }

        @Override
        public boolean canClaim(UUID player) throws ReflectiveOperationException {
            Object t = party(forPlayer.invoke(mgr(), player));
            if (t == null) return false;
            return switch (ClaimsConfig.teamWhoCanClaim) {
                case "leader" -> player.equals(getOwner.invoke(t));
                case "officers" -> (boolean) officerOrBetter.invoke(rankFor.invoke(t, player));
                default -> true;
            };
        }

        @Override
        public UUID teamByName(String n) throws ReflectiveOperationException {
            Object t = party(byNameM.invoke(mgr(), n));
            return t == null ? null : (UUID) getId.invoke(t);
        }

        @Override
        public List<String> teamNames() throws ReflectiveOperationException {
            List<String> out = new ArrayList<>();
            for (Object t : (Collection<?>) teams.invoke(mgr())) if ((boolean) isParty.invoke(t)) out.add((String) shortName.invoke(t));
            return out;
        }
    }

    // ---------- Argonauts (guilds) ----------

    private static final class Argonauts implements Provider {
        private final Object api;
        private final Method get, forPlayer, all, id, members, displayName, hasPermission, status, isMemberStatus, isOwner;

        Argonauts() throws ReflectiveOperationException {
            Class<?> apiCls = Class.forName("earth.terrarium.argonauts.api.teams.guild.GuildApi");
            Class<?> team = Class.forName("earth.terrarium.argonauts.api.teams.Team");
            Class<?> member = Class.forName("earth.terrarium.argonauts.api.teams.Member");
            Class<?> memberStatus = Class.forName("earth.terrarium.argonauts.api.teams.MemberStatus");
            api = apiCls.getField("API").get(null);
            get = apiCls.getMethod("get", Level.class, UUID.class);
            forPlayer = apiCls.getMethod("getPlayerGuild", Level.class, UUID.class);
            all = apiCls.getMethod("getAll", Level.class);
            id = team.getMethod("id");
            members = team.getMethod("members");
            displayName = team.getMethod("displayName");
            hasPermission = team.getMethod("hasPermission", UUID.class, String.class);
            status = member.getMethod("status");
            isMemberStatus = memberStatus.getMethod("isMember");
            isOwner = member.getMethod("isOwner");
        }

        private Level level() {
            return server.overworld();
        }

        private Object guild(UUID guildId) throws ReflectiveOperationException {
            return ((Optional<?>) get.invoke(api, level(), guildId)).orElse(null);
        }

        private Map<?, ?> memberMap(Object g) throws ReflectiveOperationException {
            return (Map<?, ?>) members.invoke(g);
        }

        private boolean realMember(Object m) throws ReflectiveOperationException {
            return m != null && (boolean) isMemberStatus.invoke(status.invoke(m));
        }

        @Override
        public UUID teamOf(UUID player) throws ReflectiveOperationException {
            Object g = ((Optional<?>) forPlayer.invoke(api, level(), player)).orElse(null);
            return g == null ? null : (UUID) id.invoke(g);
        }

        @Override
        public String name(UUID guildId) throws ReflectiveOperationException {
            Object g = guild(guildId);
            return g == null ? null : ((Component) displayName.invoke(g)).getString();
        }

        @Override
        public UUID leader(UUID guildId) throws ReflectiveOperationException {
            Object g = guild(guildId);
            if (g == null) return null;
            for (Map.Entry<?, ?> e : memberMap(g).entrySet()) if ((boolean) isOwner.invoke(e.getValue())) return (UUID) e.getKey();
            return null;
        }

        @Override
        public int size(UUID guildId) throws ReflectiveOperationException {
            Object g = guild(guildId);
            if (g == null) return 0;
            int n = 0;
            for (Object m : memberMap(g).values()) if (realMember(m)) n++;
            return n;
        }

        @Override
        public boolean isMember(UUID guildId, UUID player) throws ReflectiveOperationException {
            Object g = guild(guildId);
            return g != null && realMember(memberMap(g).get(player));
        }

        @Override
        public boolean canClaim(UUID player) throws ReflectiveOperationException {
            UUID gid = teamOf(player);
            Object g = gid == null ? null : guild(gid);
            if (g == null) return false;
            return switch (ClaimsConfig.teamWhoCanClaim) {
                case "leader" -> player.equals(leader(gid));
                case "officers" -> (boolean) hasPermission.invoke(g, player, "manageMembers");
                default -> realMember(memberMap(g).get(player));
            };
        }

        @Override
        public UUID teamByName(String n) throws ReflectiveOperationException {
            for (Object g : (Collection<?>) all.invoke(api, level())) {
                if (((Component) displayName.invoke(g)).getString().equalsIgnoreCase(n)) return (UUID) id.invoke(g);
            }
            return null;
        }

        @Override
        public List<String> teamNames() throws ReflectiveOperationException {
            List<String> out = new ArrayList<>();
            for (Object g : (Collection<?>) all.invoke(api, level())) out.add(((Component) displayName.invoke(g)).getString());
            return out;
        }
    }
}
