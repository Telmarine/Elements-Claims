package com.tac5studios.elementsclaims.config;

import com.tac5studios.elementsclaims.ElementsClaims;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;

/** config/elements_claims/claims.toml — numbers, items and colours. Read at start and by /claims reload. */
@EventBusSubscriber(modid = ElementsClaims.MOD_ID, value = Dist.DEDICATED_SERVER)
public final class ClaimsConfig {

    private static final TomlFile FILE = new TomlFile("claims.toml");
    private static final Pattern OLD_WEBHOOK = Pattern.compile("https://(?:ptb\\.|canary\\.)?discord(?:app)?\\.com/api/webhooks/(\\d+)/([A-Za-z0-9_-]+)/?");

    public static int starterAllowance = 100;
    /** Hard cap on separate claims per player. Neither the config nor a permission node can go above this. */
    public static final int PROPERTIES_HARD_MAX = 5;
    public static int maxProperties = 1;
    public static Item deedItem = Items.PAPER;
    public static int deedCooldownMinutes = 30;
    public static int subAreaLeaveDays = 7;
    public static int backupsKeepHourly = 5, backupsKeepDaily = 7, logKeepDays = 30;
    public static int lagTopClaims = 30, lagTopChunks = 30;
    public static String alertWebhookId = "";
    public static String alertWebhookToken = "";
    public static String alertRoleId = "";
    public static Item stickItem = Items.STICK;
    public static int maxSubAreas = 20;
    public static int minDistance = 2;
    public static String defaultName = "{player}'s Claim";
    public static Set<String> disabledDimensions = new HashSet<>();
    public static int claimNameMax = 32;
    public static int maxRanks = 10;
    public static int rankNameMax = 16;

    public static int borderRadius = 2;
    public static int borderMaxSegments = 300;
    public static Block blockOwn = Blocks.LIME_CONCRETE, blockTrusted = Blocks.LIGHT_BLUE_CONCRETE, blockOther = Blocks.RED_CONCRETE,
            blockAdmin = Blocks.ORANGE_CONCRETE, blockSubArea = Blocks.YELLOW_CONCRETE, blockPreview = Blocks.WHITE_CONCRETE;
    public static int colorOther, colorAdmin;
    /** [maps] - BlueMap and squaremap. */
    public static boolean mapShowOwner = true, mapHidePrivate;
    public static double mapFillOpacity = 0.25;
    public static int mapStrokeWeight = 2, mapRefreshSeconds = 30;
    public static String mapLayerName = "Claims";
    /** [cartography] - claims sent to Codex: Cartography. */
    public static int mapRange = 16, mapClaimRange = 32, mapMarksPerClaim = 10, mapRequestsPerSecond = 4;
    public static boolean mapShowPrivateNames;
    /** [teams] - Elements: Teams. */
    public static String teamClaimRank = "member", teamClaimName = "{team}";
    public static int teamChoiceSeconds = 60, teamChunksPerMember = 100, teamMaxChunks;
    public static String teamWhoCanClaim = "all";

    private ClaimsConfig() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    @SuppressWarnings("unused") // the event is only the trigger
    public static void onAboutToStart(ServerAboutToStartEvent e) {
        load();
    }

    public static void load() {
        FILE.load();
        starterAllowance = Math.max(0, FILE.num("allowance.starter", 100));
        maxProperties = clampProperties(FILE.num("properties.max", 1));
        deedItem = item(FILE.str("deed.item", "minecraft:paper"), Items.PAPER);
        deedCooldownMinutes = Math.max(0, FILE.num("deed.cooldown_minutes", 30));
        stickItem = item(FILE.str("sub_areas.item", "minecraft:stick"), Items.STICK);
        maxSubAreas = Math.max(1, FILE.num("sub_areas.max_per_claim", 20));
        subAreaLeaveDays = Math.max(1, Math.min(60, FILE.num("sub_areas.leave_days", 7)));
        backupsKeepHourly = Math.max(1, Math.min(48, FILE.num("backups.keep_hourly", 5)));
        backupsKeepDaily = Math.max(1, Math.min(60, FILE.num("backups.keep_daily", 7)));
        logKeepDays = Math.max(1, Math.min(365, FILE.num("log.keep_days", 30)));
        lagTopClaims = Math.max(3, Math.min(300, FILE.num("lag.top_claims", 30)));
        lagTopChunks = Math.max(3, Math.min(300, FILE.num("lag.top_chunks", 30)));
        alertWebhookId = FILE.str("alerts.discord_webhook_id", "").trim();
        alertWebhookToken = FILE.str("alerts.discord_webhook_token", "").trim();
        oldWebhook(FILE.str("alerts.discord_webhook", "").trim());
        alertRoleId = FILE.str("alerts.discord_role_id", "");
        minDistance = Math.max(0, FILE.num("distance.chunks", 2));
        defaultName = FILE.str("claims.default_name", "{player}'s Claim");
        disabledDimensions = new HashSet<>(FILE.strings("claims.disabled_dimensions"));
        claimNameMax = Math.max(8, Math.min(64, FILE.num("claims.name_max_length", 32)));
        maxRanks = Math.max(3, Math.min(20, FILE.num("ranks.max", 10)));
        rankNameMax = Math.max(4, Math.min(32, FILE.num("ranks.name_max_length", 16)));

        borderRadius = Math.max(1, Math.min(2, FILE.num("borders.radius", 2)));
        borderMaxSegments = Math.max(16, Math.min(300, FILE.num("borders.max_segments", 300)));
        blockOwn = block(FILE.str("borders.blocks.own", "minecraft:lime_concrete"), Blocks.LIME_CONCRETE);
        blockTrusted = block(FILE.str("borders.blocks.trusted", "minecraft:light_blue_concrete"), Blocks.LIGHT_BLUE_CONCRETE);
        blockOther = block(FILE.str("borders.blocks.other", "minecraft:red_concrete"), Blocks.RED_CONCRETE);
        blockAdmin = block(FILE.str("borders.blocks.admin", "minecraft:orange_concrete"), Blocks.ORANGE_CONCRETE);
        blockSubArea = block(FILE.str("borders.blocks.sub_area", "minecraft:yellow_concrete"), Blocks.YELLOW_CONCRETE);
        blockPreview = block(FILE.str("borders.blocks.preview", "minecraft:white_concrete"), Blocks.WHITE_CONCRETE);
        colorOther = color(FILE.str("maps.colors.other", "#FF5555"), 0xFF5555);
        colorAdmin = color(FILE.str("maps.colors.admin", "#FFAA00"), 0xFFAA00);
        mapShowOwner = FILE.bool("maps.show_owner", true);
        mapHidePrivate = FILE.bool("maps.hide_private", false);
        mapFillOpacity = Math.max(0, Math.min(100, FILE.num("maps.fill_opacity", 25))) / 100.0;
        mapStrokeWeight = Math.max(0, Math.min(10, FILE.num("maps.stroke_weight", 2)));
        mapLayerName = FILE.str("maps.layer_name", "Claims");
        mapRefreshSeconds = Math.max(5, Math.min(600, FILE.num("maps.refresh_seconds", 30)));
        mapRange = Math.max(4, Math.min(64, FILE.num("cartography.range", 16)));
        mapClaimRange = Math.max(1, Math.min(256, FILE.num("cartography.claim_range", 32)));
        mapShowPrivateNames = FILE.bool("cartography.show_private_names", false);
        mapMarksPerClaim = Math.max(0, Math.min(50, FILE.num("cartography.marks_per_claim", 10)));
        mapRequestsPerSecond = Math.max(1, Math.min(20, FILE.num("cartography.requests_per_second", 4)));
        teamClaimRank = FILE.str("teams.member_rank", "member");
        teamClaimName = FILE.str("teams.claim_name", "{team}");
        teamChoiceSeconds = Math.max(10, Math.min(600, FILE.num("teams.choice_seconds", 60)));
        teamChunksPerMember = Math.max(0, FILE.num("teams.chunks_per_member", 100));
        teamMaxChunks = Math.max(0, FILE.num("teams.max_chunks", 0));
        String who = FILE.str("teams.who_can_claim", "all").toLowerCase(java.util.Locale.ROOT);
        teamWhoCanClaim = who.equals("leader") || who.equals("officers") ? who : "all";
    }

    /** Keeps a property count between 1 and the hard cap of 5. */
    public static int clampProperties(int n) {
        return Math.max(1, Math.min(PROPERTIES_HARD_MAX, n));
    }

    public static boolean dimensionAllowed(String dimension) {
        return !disabledDimensions.contains(dimension);
    }

    /** Claims 1.0.2 and older kept the whole webhook link. Only its ID and token are taken from it. */
    private static void oldWebhook(String link) {
        if (link.isEmpty() || !alertWebhookId.isEmpty() || !alertWebhookToken.isEmpty()) return;
        Matcher m = OLD_WEBHOOK.matcher(link);
        if (m.matches()) {
            alertWebhookId = m.group(1);
            alertWebhookToken = m.group(2);
            ElementsClaims.LOGGER.warn("[Claims] claims.toml [alerts] discord_webhook is replaced by discord_webhook_id and discord_webhook_token. Using the ID and token from the old link for now; move them to the new keys.");
        } else {
            ElementsClaims.LOGGER.warn("[Claims] claims.toml [alerts] discord_webhook is no longer used and isn't a Discord webhook link. Set discord_webhook_id and discord_webhook_token instead.");
        }
    }

    private static Item item(String id, Item def) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            ElementsClaims.LOGGER.warn("[Claims] claims.toml: unknown item '{}', using {}.", id, BuiltInRegistries.ITEM.getKey(def));
            return def;
        }
        return BuiltInRegistries.ITEM.getValue(rl);
    }

    private static Block block(String id, Block def) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) {
            ElementsClaims.LOGGER.warn("[Claims] claims.toml: unknown block '{}', using {}.", id, BuiltInRegistries.BLOCK.getKey(def));
            return def;
        }
        return BuiltInRegistries.BLOCK.getValue(rl);
    }

    private static int color(String hex, int def) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        try {
            return Integer.parseInt(h, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            ElementsClaims.LOGGER.warn("[Claims] claims.toml: '{}' is not a colour like #55FF55.", hex);
            return def;
        }
    }
}
