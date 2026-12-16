package com.tac5studios.elementsclaims.admin;

import com.mojang.brigadier.context.CommandContext;
import com.tac5studios.elementsclaims.ElementsClaims;
import com.tac5studios.elementsclaims.claim.Claim;
import com.tac5studios.elementsclaims.claim.ClaimStore;
import com.tac5studios.elementsclaims.claim.Claiming;
import com.tac5studios.elementsclaims.config.ClaimsConfig;
import com.tac5studios.elementsclaims.messages.Msg;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * /claims lag [page]: the busiest claims by entities and ticking block entities in loaded chunks.
 * With Elements: Utilities installed (and its lag report on), its busiest chunks are shown on the same pages.
 */
public final class LagReport {

    private static final int PER_PAGE = 3;
    /** A page number reuses the last scan for this long, so paging shows the same list. */
    private static final long REUSE_MS = 120_000;
    private static final String UTILITIES = "elements_utilities";

    /** One claim's counts, with the busiest chunk to teleport to. */
    private static final class Stat {
        final Claim claim;
        int entities, ticking, hoppers;
        final Object2IntOpenHashMap<String> types = new Object2IntOpenHashMap<>();
        final Map<String, Long2IntOpenHashMap> perChunk = new HashMap<>();

        Stat(Claim claim) {
            this.claim = claim;
        }

        int score() {
            return entities + ticking;
        }

        void add(String dim, long chunk) {
            perChunk.computeIfAbsent(dim, k -> new Long2IntOpenHashMap()).addTo(chunk, 1);
        }

        String topEntity() {
            String best = "";
            int most = 0;
            for (Object2IntMap.Entry<String> e : types.object2IntEntrySet()) {
                if (e.getIntValue() > most) {
                    most = e.getIntValue();
                    best = e.getKey();
                }
            }
            return most == 0 ? "" : best + " x" + most;
        }

        /** Dimension and chunk with the most entities + ticking block entities. */
        Map.Entry<String, Long> busiest() {
            String dim = claim.dimension();
            long chunk = claim.center().toLong();
            int most = -1;
            for (Map.Entry<String, Long2IntOpenHashMap> d : perChunk.entrySet()) {
                for (Long2IntOpenHashMap.Entry e : d.getValue().long2IntEntrySet()) {
                    if (e.getIntValue() > most) {
                        most = e.getIntValue();
                        dim = d.getKey();
                        chunk = e.getLongKey();
                    }
                }
            }
            return Map.entry(dim, chunk);
        }
    }

    /** One line of Elements: Utilities' busiest-chunk list. */
    private record ChunkLine(String dim, int x, int z, int entities, int blockEntities, int hoppers, String top) {}

    private record Report(long madeAt, List<Stat> claims, List<ChunkLine> chunks) {}

    private static final Map<String, Report> REPORTS = new HashMap<>();

    private LagReport() {}

    public static int run(CommandContext<CommandSourceStack> ctx, int page, boolean fresh) {
        CommandSourceStack source = ctx.getSource();
        String who = source.getTextName();
        long now = System.currentTimeMillis();
        Report report = REPORTS.get(who);
        if (fresh || report == null || now - report.madeAt() > REUSE_MS) {
            List<Stat> claims = scan(source.getServer());
            report = new Report(now, List.copyOf(claims.subList(0, Math.min(claims.size(), ClaimsConfig.lagTopClaims))),
                    utilities(source.getServer()));
            REPORTS.put(who, report);
        }
        List<Stat> claims = report.claims();
        List<ChunkLine> chunks = report.chunks();
        int pages = Math.max(pages(claims.size()), pages(chunks.size()));
        int p = Math.max(1, Math.min(page, pages));

        if (claims.isEmpty()) Msg.send(source, "lag.empty");
        else {
            Msg.send(source, "lag.header", "page", Math.min(p, pages(claims.size())), "pages", pages(claims.size()));
            for (int i = (p - 1) * PER_PAGE; i < Math.min(claims.size(), p * PER_PAGE); i++) {
                Component line = claimLine(source.getServer(), i + 1, claims.get(i));
                source.sendSuccess(() -> line, false);
            }
        }
        if (!chunks.isEmpty()) {
            Msg.send(source, "lag.chunks_header", "page", Math.min(p, pages(chunks.size())), "pages", pages(chunks.size()));
            for (int i = (p - 1) * PER_PAGE; i < Math.min(chunks.size(), p * PER_PAGE); i++) {
                Component line = chunkLine(i + 1, chunks.get(i));
                source.sendSuccess(() -> line, false);
            }
        }
        if (pages > 1) {
            Component pager = pager(p, pages);
            source.sendSuccess(() -> pager, false);
        }
        return 1;
    }

    private static int pages(int size) {
        return Math.max(1, (size + PER_PAGE - 1) / PER_PAGE);
    }

    // ---------- scan ----------

    private static List<Stat> scan(MinecraftServer server) {
        Map<UUID, Stat> stats = new LinkedHashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            String dim = ClaimStore.dim(level);
            for (Entity e : level.getAllEntities()) {
                long chunk = ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4);
                Claim c = ClaimStore.at(dim, chunk);
                if (c == null) continue;
                Stat s = stats.computeIfAbsent(c.id(), k -> new Stat(c));
                s.entities++;
                s.types.addTo(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), 1);
                s.add(dim, chunk);
            }
            for (Claim c : ClaimStore.all()) {
                java.util.Set<Long> mine = c.chunksByDim().get(dim);
                if (mine == null) continue;
                for (long chunk : mine) {
                    LevelChunk lc = level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
                    if (lc == null) continue;
                    for (BlockEntity be : lc.getBlockEntities().values()) {
                        if (be.isRemoved() || be.getBlockState().getTicker(level, be.getType()) == null) continue;
                        Stat s = stats.computeIfAbsent(c.id(), k -> new Stat(c));
                        s.ticking++;
                        if (be instanceof HopperBlockEntity) s.hoppers++;
                        s.add(dim, chunk);
                    }
                }
            }
        }
        List<Stat> out = new ArrayList<>(stats.values());
        out.sort(Comparator.comparingInt(Stat::score).reversed());
        return out;
    }

    /** Elements: Utilities' busiest chunks, read by reflection. Empty when it isn't installed or its lag report is off. */
    private static List<ChunkLine> utilities(MinecraftServer server) {
        if (!ModList.get().isLoaded(UTILITIES)) return List.of();
        try {
            ClassLoader cl = LagReport.class.getClassLoader();
            Class<?> feature = Class.forName("com.tac5studios.elementsutilities.config.Feature", false, cl);
            Object lagReport = feature.getField("LAG_REPORT").get(null);
            Method on = Class.forName("com.tac5studios.elementsutilities.config.Features", true, cl).getMethod("on", feature);
            if (!(boolean) on.invoke(null, lagReport)) return List.of();
            Object result = Class.forName("com.tac5studios.elementsutilities.features.LagScan", true, cl)
                    .getMethod("scan", MinecraftServer.class).invoke(null, server);
            List<ChunkLine> out = new ArrayList<>();
            if (!(result instanceof List<?> list)) return out;
            for (Object s : list) {
                if (out.size() >= ClaimsConfig.lagTopChunks) break;
                Class<?> t = s.getClass();
                ResourceKey<?> dim = (ResourceKey<?>) t.getField("dimension").get(s);
                out.add(new ChunkLine(dim.location().toString(),
                        t.getField("chunkX").getInt(s) * 16 + 8, t.getField("chunkZ").getInt(s) * 16 + 8,
                        t.getField("entities").getInt(s), t.getField("blockEntities").getInt(s), t.getField("hoppers").getInt(s),
                        (String) t.getMethod("topEntity").invoke(s)));
            }
            return out;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            ElementsClaims.LOGGER.warn("[Claims] Could not add the Elements: Utilities lag report: {}", e.toString());
            return List.of();
        }
    }

    // ---------- lines ----------

    private static Component claimLine(MinecraftServer server, int rank, Stat s) {
        Map.Entry<String, Long> at = s.busiest();
        int x = ChunkPos.getX(at.getValue()) * 16 + 8;
        int z = ChunkPos.getZ(at.getValue()) * 16 + 8;
        String top = s.topEntity().isEmpty() ? Msg.raw("lag.none") : s.topEntity();
        return teleport(Msg.text("lag.line", "rank", rank, "claim", s.claim.name(), "owner", Claiming.ownerName(server, s.claim),
                "chunks", s.claim.chunkCount(), "entities", s.entities, "ticking", s.ticking, "hoppers", s.hoppers, "top", top),
                at.getKey(), x, z);
    }

    private static Component chunkLine(int rank, ChunkLine c) {
        String top = c.top().isEmpty() ? Msg.raw("lag.none") : c.top();
        return teleport(Msg.text("lag.chunk_line", "rank", rank, "dim", c.dim(), "x", c.x(), "z", c.z(),
                "entities", c.entities(), "block_entities", c.blockEntities(), "hoppers", c.hoppers(), "top", top), c.dim(), c.x(), c.z());
    }

    private static Component teleport(MutableComponent line, String dim, int x, int z) {
        String tp = "/execute in " + dim + " run tp @s " + x + " ~ " + z;
        return line.withStyle(st -> st.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, tp))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Msg.text("lag.teleport_hover").withStyle(ChatFormatting.GRAY))));
    }

    private static Component pager(int page, int pages) {
        MutableComponent out = Component.empty();
        if (page > 1) out.append(Msg.button("lag.prev", "lag.prev_hover", "/claims lag " + (page - 1)));
        if (page > 1 && page < pages) out.append(" ");
        if (page < pages) out.append(Msg.button("lag.next", "lag.next_hover", "/claims lag " + (page + 1)));
        return out;
    }
}
