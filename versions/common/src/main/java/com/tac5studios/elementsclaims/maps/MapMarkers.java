package com.tac5studios.elementsclaims.maps;

import com.tac5studios.elementsclaims.ElementsClaims;
import com.tac5studios.elementsclaims.claim.Claim;
import com.tac5studios.elementsclaims.claim.ClaimStore;
import com.tac5studios.elementsclaims.claim.Claiming;
import com.tac5studios.elementsclaims.config.ClaimsConfig;
import com.tac5studios.elementsclaims.config.Features;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Claims on web maps: BlueMap and squaremap (both reached by reflection; nothing happens without them).
 * Each claim is drawn as one outline around its chunks (land it surrounds but doesn't own is cut out), with the
 * claim name and owner on hover. Options are under [maps] in claims.toml.
 */
@EventBusSubscriber(modid = ElementsClaims.MOD_ID, value = Dist.DEDICATED_SERVER)
public final class MapMarkers {

    private static final String SET_ID = "elements_claims";
    private static int lastVersion = -1;
    private static int timer;
    private static MinecraftServer server;
    private static Object blueMapApi;
    private static boolean blueMapHooked;

    /** One piece of a claim: its outer outline and the outlines of the holes in it (block corners, x/z pairs). */
    private record Part(List<double[]> outline, List<List<double[]>> holes) {}

    private MapMarkers() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        server = e.getServer();
        if (!Features.on(Features.MAPS)) return;
        if (Features.on(Features.MAP_BLUEMAP) && ModList.get().isLoaded("bluemap")) hookBlueMap();
        lastVersion = -1;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post e) {
        if (!Features.on(Features.MAPS) || ++timer < ClaimsConfig.mapRefreshSeconds * 20) return;
        timer = 0;
        if (ClaimStore.version() == lastVersion) return;
        lastVersion = ClaimStore.version();
        redraw();
    }

    private static void redraw() {
        if (server == null) return;
        if (Features.on(Features.MAP_SQUAREMAP) && ModList.get().isLoaded("squaremap")) squaremap();
        if (blueMapApi != null) blueMap(blueMapApi);
    }

    private static boolean hidden(Claim c, String dim) {
        if (!c.chunksByDim().containsKey(dim)) return true;
        return ClaimsConfig.mapHidePrivate && c.isPrivate();
    }

    // ---------- outlines ----------

    /**
     * The claim's chunks in one dimension as outlines: one part per group of touching chunks, each with
     * its outer edge and any holes. Corners are in block coordinates.
     */
    private static List<Part> parts(Claim c, String dim) {
        Set<Long> cells = new HashSet<>(c.chunks(dim));
        List<Part> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (long start : cells) {
            if (!seen.add(start)) continue;
            // One group of chunks touching side by side.
            Set<Long> group = new HashSet<>();
            ArrayDeque<Long> todo = new ArrayDeque<>();
            todo.add(start);
            group.add(start);
            while (!todo.isEmpty()) {
                long l = todo.poll();
                int x = ChunkPos.getX(l), z = ChunkPos.getZ(l);
                for (long n : new long[]{ChunkPos.asLong(x + 1, z), ChunkPos.asLong(x - 1, z), ChunkPos.asLong(x, z + 1), ChunkPos.asLong(x, z - 1)}) {
                    if (cells.contains(n) && seen.add(n)) {
                        group.add(n);
                        todo.add(n);
                    }
                }
            }
            List<List<double[]>> loops = loops(group);
            if (loops.isEmpty()) continue;
            // The biggest loop is the outline; the rest are holes.
            List<double[]> outer = loops.getFirst();
            for (List<double[]> loop : loops) if (Math.abs(area(loop)) > Math.abs(area(outer))) outer = loop;
            List<List<double[]>> holes = new ArrayList<>();
            for (List<double[]> loop : loops) if (loop != outer) holes.add(loop);
            out.add(new Part(outer, holes));
        }
        return out;
    }

    /** Closed edge loops around a group of chunks (corners in block coordinates, straight runs merged). */
    private static List<List<double[]>> loops(Set<Long> group) {
        // Edges with the claimed chunk on their left, keyed by start corner.
        Map<Long, List<long[]>> from = new HashMap<>();
        int edges = 0;
        for (long l : group) {
            int x = ChunkPos.getX(l), z = ChunkPos.getZ(l);
            if (!group.contains(ChunkPos.asLong(x, z - 1))) edges += add(from, x + 1, z, x, z);         // north
            if (!group.contains(ChunkPos.asLong(x - 1, z))) edges += add(from, x, z, x, z + 1);         // west
            if (!group.contains(ChunkPos.asLong(x, z + 1))) edges += add(from, x, z + 1, x + 1, z + 1); // south
            if (!group.contains(ChunkPos.asLong(x + 1, z))) edges += add(from, x + 1, z + 1, x + 1, z); // east
        }
        List<List<double[]>> out = new ArrayList<>();
        int guard = edges + 4;
        while (!from.isEmpty() && guard-- > 0) {
            long startKey = from.keySet().iterator().next();
            long[] e = take(from, startKey, null);
            if (e == null) break;
            List<int[]> pts = new ArrayList<>();
            pts.add(new int[]{(int) e[0], (int) e[1]});
            for (int steps = 0; steps <= edges; steps++) {
                long end = ChunkPos.asLong((int) e[2], (int) e[3]);
                if (end == startKey) break;
                long[] next = take(from, end, e);
                if (next == null) break;
                pts.add(new int[]{(int) next[0], (int) next[1]});
                e = next;
            }
            List<double[]> loop = simplify(pts);
            if (loop.size() >= 3) out.add(loop);
        }
        return out;
    }

    private static int add(Map<Long, List<long[]>> from, int x1, int z1, int x2, int z2) {
        from.computeIfAbsent(ChunkPos.asLong(x1, z1), k -> new ArrayList<>()).add(new long[]{x1, z1, x2, z2});
        return 1;
    }

    /** Takes an edge starting at this corner; where two leave the same corner, the sharpest left turn wins. */
    private static long[] take(Map<Long, List<long[]>> from, long key, long[] incoming) {
        List<long[]> list = from.get(key);
        if (list == null || list.isEmpty()) return null;
        long[] pick = list.getFirst();
        if (incoming != null && list.size() > 1) {
            long dx = incoming[2] - incoming[0], dz = incoming[3] - incoming[1];
            for (long[] cand : list) {
                long cx = cand[2] - cand[0], cz = cand[3] - cand[1];
                if (dx * cz - dz * cx < 0) { // left turn (z grows southwards)
                    pick = cand;
                    break;
                }
            }
        }
        list.remove(pick);
        if (list.isEmpty()) from.remove(key);
        return pick;
    }

    /** Corners in block coordinates without the points in the middle of straight runs. */
    private static List<double[]> simplify(List<int[]> pts) {
        List<double[]> out = new ArrayList<>();
        int n = pts.size();
        for (int i = 0; i < n; i++) {
            int[] a = pts.get((i + n - 1) % n), b = pts.get(i), c = pts.get((i + 1) % n);
            long cross = (long) (b[0] - a[0]) * (c[1] - b[1]) - (long) (b[1] - a[1]) * (c[0] - b[0]);
            if (cross != 0) out.add(new double[]{b[0] * 16.0, b[1] * 16.0});
        }
        return out;
    }

    private static double area(List<double[]> loop) {
        double a = 0;
        for (int i = 0; i < loop.size(); i++) {
            double[] p = loop.get(i), q = loop.get((i + 1) % loop.size());
            a += p[0] * q[1] - q[0] * p[1];
        }
        return a / 2;
    }

    private static int color(Claim c) {
        return c.isAdmin() ? ClaimsConfig.colorAdmin : ClaimsConfig.colorOther;
    }

    /** Hover text: the claim name, and the owner when show_owner is on. */
    private static String label(Claim c) {
        if (!ClaimsConfig.mapShowOwner) return c.name();
        return c.name() + " (" + Claiming.ownerName(server, c) + ")";
    }

    // ---------- squaremap ----------

    private static void squaremap() {
        try {
            Class<?> provider = Class.forName("xyz.jpenilla.squaremap.api.SquaremapProvider");
            Object api = provider.getMethod("get").invoke(null);
            Class<?> worldId = Class.forName("xyz.jpenilla.squaremap.api.WorldIdentifier");
            Class<?> keyCls = Class.forName("xyz.jpenilla.squaremap.api.Key");
            Class<?> layerCls = Class.forName("xyz.jpenilla.squaremap.api.SimpleLayerProvider");
            Class<?> markerCls = Class.forName("xyz.jpenilla.squaremap.api.marker.Marker");
            Class<?> multiCls = Class.forName("xyz.jpenilla.squaremap.api.marker.MultiPolygon");
            Class<?> partCls = Class.forName("xyz.jpenilla.squaremap.api.marker.MultiPolygon$MultiPolygonPart");
            Class<?> pointCls = Class.forName("xyz.jpenilla.squaremap.api.Point");
            Class<?> optsCls = Class.forName("xyz.jpenilla.squaremap.api.marker.MarkerOptions");
            Class<?> squaremapCls = Class.forName("xyz.jpenilla.squaremap.api.Squaremap");
            Class<?> mapWorldCls = Class.forName("xyz.jpenilla.squaremap.api.MapWorld");
            Class<?> registryCls = Class.forName("xyz.jpenilla.squaremap.api.Registry");
            Class<?> optsBuilderCls = Class.forName("xyz.jpenilla.squaremap.api.marker.MarkerOptions$Builder");
            Class<?> layerBuilderCls = Class.forName("xyz.jpenilla.squaremap.api.SimpleLayerProvider$Builder");
            Method pointOf = pointCls.getMethod("of", double.class, double.class);
            Method partOf = multiCls.getMethod("part", List.class, List.class);
            Method multiOf = markerCls.getMethod("multiPolygon", List.class);
            Method keyOf = keyCls.getMethod("of", String.class);
            Object setKey = keyOf.invoke(null, SET_ID);
            for (ServerLevel level : server.getAllLevels()) {
                var loc = level.dimension().location();
                Object wid = worldId.getMethod("create", String.class, String.class).invoke(null, loc.getNamespace(), loc.getPath());
                Optional<?> world = (Optional<?>) squaremapCls.getMethod("getWorldIfEnabled", worldId).invoke(api, wid);
                if (world.isEmpty()) continue;
                Object registry = mapWorldCls.getMethod("layerRegistry").invoke(world.get());
                Method has = registryCls.getMethod("hasEntry", keyCls);
                if ((boolean) has.invoke(registry, setKey)) registryCls.getMethod("unregister", keyCls).invoke(registry, setKey);
                Object builder = layerCls.getMethod("builder", String.class).invoke(null, ClaimsConfig.mapLayerName);
                layerBuilderCls.getMethod("showControls", boolean.class).invoke(builder, true);
                Object layer = layerBuilderCls.getMethod("build").invoke(builder);
                Method addMarker = layerCls.getMethod("addMarker", keyCls, markerCls);
                String dim = ClaimStore.dim(level);
                for (Claim c : ClaimStore.all()) {
                    if (hidden(c, dim)) continue;
                    List<Object> parts = new ArrayList<>();
                    for (Part p : parts(c, dim)) {
                        List<Object> outer = points(pointOf, p.outline());
                        List<List<Object>> holes = new ArrayList<>();
                        for (List<double[]> h : p.holes()) holes.add(points(pointOf, h));
                        parts.add(partOf.invoke(null, outer, holes));
                    }
                    if (parts.isEmpty()) continue;
                    java.awt.Color col = new java.awt.Color(color(c));
                    Object ob = optsCls.getMethod("builder").invoke(null);
                    optsBuilderCls.getMethod("strokeColor", java.awt.Color.class).invoke(ob, col);
                    optsBuilderCls.getMethod("strokeWeight", int.class).invoke(ob, ClaimsConfig.mapStrokeWeight);
                    optsBuilderCls.getMethod("fillColor", java.awt.Color.class).invoke(ob, col);
                    optsBuilderCls.getMethod("fillOpacity", double.class).invoke(ob, ClaimsConfig.mapFillOpacity);
                    optsBuilderCls.getMethod("hoverTooltip", String.class).invoke(ob, escape(label(c)));
                    Object opts = optsBuilderCls.getMethod("build").invoke(ob);
                    Object marker = multiOf.invoke(null, parts);
                    markerCls.getMethod("markerOptions", optsCls).invoke(marker, opts);
                    addMarker.invoke(layer, keyOf.invoke(null, "c" + c.id().toString().replace("-", "")), marker);
                }
                registryCls.getMethod("register", keyCls, Object.class).invoke(registry, setKey, layer);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            ElementsClaims.LOGGER.warn("[Claims] squaremap markers failed: {}", ex.toString());
        }
    }

    private static List<Object> points(Method pointOf, List<double[]> loop) throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>(loop.size());
        for (double[] xz : loop) out.add(pointOf.invoke(null, xz[0], xz[1]));
        return out;
    }

    // ---------- BlueMap ----------

    private static void hookBlueMap() {
        if (blueMapHooked) return;
        blueMapHooked = true;
        try {
            Class<?> apiCls = Class.forName("de.bluecolored.bluemap.api.BlueMapAPI");
            Consumer<Object> onEnable = api -> {
                blueMapApi = api;
                if (server != null) server.execute(() -> blueMap(api));
            };
            apiCls.getMethod("onEnable", Consumer.class).invoke(null, onEnable);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            ElementsClaims.LOGGER.warn("[Claims] BlueMap link failed: {}", ex.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static void blueMap(Object api) {
        try {
            Class<?> setCls = Class.forName("de.bluecolored.bluemap.api.markers.MarkerSet");
            Class<?> shapeCls = Class.forName("de.bluecolored.bluemap.api.math.Shape");
            Class<?> colorCls = Class.forName("de.bluecolored.bluemap.api.math.Color");
            Class<?> markerCls = Class.forName("de.bluecolored.bluemap.api.markers.ShapeMarker");
            Class<?> baseMarker = Class.forName("de.bluecolored.bluemap.api.markers.Marker");
            Class<?> vecCls = Class.forName("com.flowpowered.math.vector.Vector2d");
            Constructor<?> vecNew = vecCls.getConstructor(double.class, double.class);
            Constructor<?> setNew = setCls.getConstructor(String.class, boolean.class, boolean.class);
            Constructor<?> shapeNew = shapeCls.getConstructor(Array.newInstance(vecCls, 0).getClass());
            Constructor<?> colorNew = colorCls.getConstructor(int.class, int.class, int.class, float.class);
            Constructor<?> markerNew = markerCls.getConstructor(String.class, shapeCls, float.class);
            Method setColors = markerCls.getMethod("setColors", colorCls, colorCls);
            Method setLineWidth = markerCls.getMethod("setLineWidth", int.class);
            Method getHoles = markerCls.getMethod("getHoles");
            Method setDetail = markerCls.getMethod("setDetail", String.class);
            Method put = setCls.getMethod("put", String.class, baseMarker);
            Class<?> apiCls = Class.forName("de.bluecolored.bluemap.api.BlueMapAPI");
            Class<?> worldCls = Class.forName("de.bluecolored.bluemap.api.BlueMapWorld");
            Class<?> mapCls = Class.forName("de.bluecolored.bluemap.api.BlueMapMap");
            for (ServerLevel level : server.getAllLevels()) {
                Optional<?> world = (Optional<?>) apiCls.getMethod("getWorld", Object.class).invoke(api, level);
                if (world.isEmpty()) continue;
                Object set = setNew.newInstance(ClaimsConfig.mapLayerName, true, false);
                String dim = ClaimStore.dim(level);
                for (Claim c : ClaimStore.all()) {
                    if (hidden(c, dim)) continue;
                    int rgb = color(c);
                    Object line = colorNew.newInstance((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 1f);
                    Object fill = colorNew.newInstance((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, (float) ClaimsConfig.mapFillOpacity);
                    int n = 0;
                    for (Part p : parts(c, dim)) {
                        Object marker = markerNew.newInstance(label(c), shape(shapeNew, vecNew, vecCls, p.outline()), (float) level.getSeaLevel());
                        Collection<Object> holes = (Collection<Object>) getHoles.invoke(marker);
                        for (List<double[]> h : p.holes()) holes.add(shape(shapeNew, vecNew, vecCls, h));
                        setColors.invoke(marker, line, fill);
                        setLineWidth.invoke(marker, ClaimsConfig.mapStrokeWeight);
                        setDetail.invoke(marker, escape(label(c)));
                        put.invoke(set, "c" + c.id().toString().replace("-", "") + "_" + (n++), marker);
                    }
                }
                Collection<?> maps = (Collection<?>) worldCls.getMethod("getMaps").invoke(world.get());
                for (Object map : maps) {
                    Map<String, Object> sets = (Map<String, Object>) mapCls.getMethod("getMarkerSets").invoke(map);
                    sets.put(SET_ID, set);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            ElementsClaims.LOGGER.warn("[Claims] BlueMap markers failed: {}", ex.toString());
        }
    }

    private static Object shape(Constructor<?> shapeNew, Constructor<?> vecNew, Class<?> vecCls, List<double[]> loop) throws ReflectiveOperationException {
        Object arr = Array.newInstance(vecCls, loop.size());
        for (int i = 0; i < loop.size(); i++) Array.set(arr, i, vecNew.newInstance(loop.get(i)[0], loop.get(i)[1]));
        return shapeNew.newInstance(arr);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
