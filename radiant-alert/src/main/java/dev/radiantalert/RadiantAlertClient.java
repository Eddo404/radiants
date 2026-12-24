package dev.radiantalert;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.google.common.collect.Multimap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.Item;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.screen.slot.Slot;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Radiant Alert: tells you about radiants, shinies, Lunala/Solgaleo and Ultra Wormholes, and can
 * go and deal with them for you.
 *
 *  /radiantalert ultraspace   switch on everything that runs by itself: auto-catch, wormholes, auto-clean, auto-Hoopa and rejoin
 *  /radiantalert areazero [go|still]  (with nothing after it: whatever it did last) rides Ursaluna in Area Zero (Zygarde Cube in the inventory), plus auto-clean; go (the default) rides
 *                             around until it finds a dowsing spot, still sits still until one shows up; both run to it and wait there;
 *                             no radiant / shiny catching; after a clean-up you warp back with /warp center<N>
 *  /radiantalert center <1-6> which centre Area Zero warps back to (starts as 4, so /warp center4)
 *  /radiantalert ad <text>    runs /ad <text> now and every 5 minutes, and checks that it shows up in the global chat;
 *                             /radiantalert ad (no text) stops it, or starts the remembered ad again
 *  (while any automatic feature is on: /feed when hunger is low, /healpokemon when a Pokémon has fainted)
 *  /radiantalert wt           wonder trades one Pokémon (not shiny, radiant, legendary or mythical) every 7.5 minutes; again to stop;
 *                             /radiantalert wt test tries the whole thing once but does NOT click the tick
 *  /radiantalert playermap    lists every player on the server with where they are (in range: live; else last seen) - also "playermap" in Discord
 *  /radiantalert track        records everything the hunt does (and where it is) in radiantalert-track.txt; again to stop; clear
 *  /radiantalert mention <user id>  that Discord user is @-ed when a shiny / radiant Pokémon spawns or Zygarde Cells / Cores appear
 *  /radiantalert update <channel id>  reports Zygarde Cells / Cores (and their catches) to that Discord channel through the bot;
 *                             /radiantalert update off stops, /radiantalert update alone: status or on again with the saved channel
 *  /radiantalert discord <token>  starts the Discord bot (balcheck [name], baltop) and remembers the token;
 *                             /radiantalert discord starts it with the remembered token, ... stop stops it
 *  /radiantalert scan         Area Zero dowsing: shows the bar as warmer / colder and points at the actual spawn spot (the
 *                             dowsing particle's exact coordinates, sent within about 20 blocks); log in radiantalert-scan.txt
 *  /radiantalert stop         switch everything off and cancel what it is doing
 *
 *  While any of the automatic features is on, a battle you didn't ask for (even while just waiting for a wormhole)
 *  gets Esc for the battle screen and then /endbattle.
 *
 *  /radiantalert auto         walk to radiants and shinies, throw balls, wait for each result, then go home
 *                             (Alphas / Paradoxes are hit until the battle starts; Esc out of the battle menu, then balls)
 *  /radiantalert rejoin       if the server closes on you (nightly restart) keep trying to join again, then go home
 *
 *  /radiantalert home <name>  which home the automatic trips use (e.g. guzzlord for /home guzzlord; starts as us)
 *  /radiantalert status       what is switched on and what it is doing
 */
public class RadiantAlertClient implements ClientModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("radiantalert");

    // ======================= Settings: change these to taste =======================

    // --- Alerts ---
    private static final boolean ALERT_RADIANT = true;
    private static final boolean ALERT_SHINY = true;
    private static final boolean ALERT_SPECIES = true;
    private static final boolean ALERT_WORMHOLE = true;

    /** Aspect names that mark a Pokémon as Radiant. */
    private static final Set<String> RADIANT_ASPECTS = Set.of("radiant");

    /** Species to alert on (lowercase). Alert only: these are NOT caught automatically. */
    private static final Set<String> WATCHED_SPECIES = Set.of("lunala", "solgaleo");

    /** Shiny Pokémon of these species are ignored completely (no alert, no catching): they can't be caught. */
    private static final Set<String> IGNORED_SHINY_SPECIES = Set.of("nihilego");

    /** Wormhole as an entity: alert if the entity type id contains one of these words. */
    private static final Set<String> WORMHOLE_ENTITY_WORDS = Set.of("wormhole");

    /**
     * Wormhole as a server packet (particle effect etc.): alert if a packet's id or any of its
     * text/identifier values contains one of these words (lowercase).
     * "us_portal_rift" is Delta's wormhole effect; it comes in several colours
     * (us_portal_rift_red, ..._blue, etc.) and this matches all of them.
     */
    private static final Set<String> WORMHOLE_PACKET_WORDS = Set.of("wormhole", "us_portal_rift");

    /** One wormhole sends many packets: ignore repeats within this distance (blocks) and time (ms). */
    private static final double DEDUPE_RADIUS = 12;
    private static final long DEDUPE_MS = 30000;

    // --- Catching ---
    /** Command sent after a catch (or when a Pokémon can't be captured). No slash. */
    private static final String DEFAULT_HOME_NAME = "us";   // the home used until you change it with /radiantalert home <name>
    /** After sending the home command, don't start anything new for this long (ms), so you don't walk off mid-teleport. */
    private static final long HOME_COOLDOWN_MS = 15000;

    /** Balls for a RADIANT, best first. Must be in your hotbar. Master / Ancient Origin are allowed here. */
    private static final List<String> BALLS_RADIANT = List.of(
        "cobblemon:master_ball", "cobblemon:ancient_origin_ball",
        "cobblemon:ultra_ball", "cobblemon:great_ball", "cobblemon:poke_ball");
    /** Balls for a plain SHINY, best first. Never Master or Ancient Origin. */
    private static final List<String> BALLS_SHINY = List.of(
        "cobblemon:ultra_ball", "cobblemon:great_ball", "cobblemon:poke_ball");

    /** Throwing zone, in horizontal blocks from the Pokémon. Once inside, the wider "stay" band applies so it doesn't flip-flop. */
    private static final double ZONE_MIN_ENTER = 3.0;
    private static final double ZONE_MAX_ENTER = 5.5;
    private static final double ZONE_MIN_STAY = 2.3;
    private static final double ZONE_MAX_STAY = 6.5;
    /** The route planner aims for a spot this far (horizontal blocks) from the Pokémon, with a clear view of it. */
    private static final double GOAL_MIN = 3.3;
    private static final double GOAL_MAX = 5.0;

    /** A plain SHINY is given up on after this many balls (then it goes home). Radiants have no ball limit. */
    private static final int MAX_BALLS_SHINY = 20;

    /**
     * Shinies of these species (names without spaces, lowercase) get no ball limit and a Master Ball - but only
     * once every other ball (not counting Beast Balls) has been used up. Ralts only (not its evolutions), plus all
     * the starters and their evolution lines.
     */
    private static final Set<String> MASTER_BALL_SPECIES = Set.of(
        "ralts",
        "bulbasaur", "ivysaur", "venusaur", "charmander", "charmeleon", "charizard", "squirtle", "wartortle", "blastoise",
        "chikorita", "bayleef", "meganium", "cyndaquil", "quilava", "typhlosion", "totodile", "croconaw", "feraligatr",
        "treecko", "grovyle", "sceptile", "torchic", "combusken", "blaziken", "mudkip", "marshtomp", "swampert",
        "turtwig", "grotle", "torterra", "chimchar", "monferno", "infernape", "piplup", "prinplup", "empoleon",
        "snivy", "servine", "serperior", "tepig", "pignite", "emboar", "oshawott", "dewott", "samurott",
        "chespin", "quilladin", "chesnaught", "fennekin", "braixen", "delphox", "froakie", "frogadier", "greninja",
        "rowlet", "dartrix", "decidueye", "litten", "torracat", "incineroar", "popplio", "brionne", "primarina",
        "grookey", "thwackey", "rillaboom", "scorbunny", "raboot", "cinderace", "sobble", "drizzile", "inteleon",
        "sprigatito", "floragato", "meowscarada", "fuecoco", "crocalor", "skeledirge", "quaxly", "quaxwell", "quaquaval");

    /** Paradox Pokémon (names without spaces, lowercase). Like Alphas, they must be beaten down in melee before the battle starts. */
    private static final Set<String> PARADOX_SPECIES = Set.of(
        "greattusk", "screamtail", "brutebonnet", "fluttermane", "slitherwing", "sandyshocks", "roaringmoon",
        "walkingwake", "gougingfire", "ragingbolt", "irontreads", "ironbundle", "ironhands", "ironjugulis",
        "ironmoth", "ironthorns", "ironvaliant", "ironleaves", "ironboulder", "ironcrown", "koraidon", "miraidon");

    /** In a battle catch, wait at most this long (ticks) after a throw for the turn to finish before throwing again. */
    private static final int TURN_TIMEOUT_TICKS = 20 * 10;
    /** Give up on any catch after this long in total (ticks, 20 = 1 second): 10 minutes. */
    private static final int MAX_CATCH_TICKS = 20 * 60 * 10;
    /** Don't chase anything further away than this (blocks). */
    private static final double MAX_APPROACH_DISTANCE = 80;

    // How the result is worked out after a throw
    private static final int BALL_APPEAR_TIMEOUT_TICKS = 40;
    private static final int FALLBACK_WAIT_TICKS = 100;
    private static final int ESCAPE_CONFIRM_TICKS = 3;
    private static final int MISS_CONFIRM_TICKS = 10;
    private static final int MAX_RESULT_TICKS = 20 * 30;
    private static final int ESCAPE_DELAY_TICKS = 20;
    private static final int FAILED_THROW_DELAY_TICKS = 40;

    // --- Route planner ---
    /** How many map squares the route planner may look at before settling for the closest it found. */
    private static final int PLAN_MAX_NODES = 15000;
    /** Minimum gap between route plans (ticks). */
    private static final int REPLAN_COOLDOWN_TICKS = 5;
    /** Alphas (and anything that has hit you) are avoided: routes cost extra within this many blocks of them. */
    private static final double AVOID_RADIUS = 7.0;
    private static final double AVOID_COST = 10.0;

    // --- Wormhole run ---
    /** Key pressed after the first teleport to send out a Pokémon (Cobblemon's default is R). */
    private static final String SEND_OUT_KEY = "key.keyboard.r";
    /** The route planner aims for a spot this close (horizontal blocks) to the wormhole's centre. */
    private static final double WORMHOLE_GOAL_RADIUS = 1.5;
    /** Counts as "at the wormhole" within this distance; from there it walks straight into the centre. */
    private static final double WORMHOLE_ARRIVE_RADIUS = 1.8;
    /** The wormhole hangs above the ground, so jump ONCE when this close (blocks) to its centre. */
    private static final double WORMHOLE_JUMP_DISTANCE = 1.3;
    private static final double WORMHOLE_MAX_DISTANCE = 150;
    private static final int WORMHOLE_WALK_TIMEOUT_TICKS = 20 * 90;
    private static final int WORMHOLE_PUSH_TICKS = 400;   // 20 s: a wormhole that is still opening can take a while
    /** Wait after a teleport before acting, so the new world has loaded. */
    private static final int AFTER_TELEPORT_WAIT_TICKS = 60;
    /** Give up waiting for the second teleport after this long. */
    private static final int ENCOUNTER_TIMEOUT_TICKS = 20 * 60 * 20;

    // --- Ultra Beast at the end of a wormhole ---
    /** Species that count as Ultra Beasts (lowercase). */
    private static final Set<String> ULTRA_BEASTS = Set.of(
        "nihilego", "buzzwole", "pheromosa", "xurkitree", "celesteela", "kartana",
        "guzzlord", "poipole", "naganadel", "stakataka", "blacephalon");
    /** The only ball used on them. No limit on how many. */
    private static final String BEAST_BALL_ID = "cobblemon:beast_ball";
    /**
     * The wormhole battle is automatic; once it's won you land on the spawn server and an Ultra Beast MAY appear
     * (not every time). Wait this long (ticks, 20 = 1 second) there, checking for one, before going home.
     * 15 seconds; raise it if they tend to show up later (the action log lists what was nearby each 2 seconds).
     */
    private static final int ULTRA_BEAST_WAIT_TICKS = 20 * 15;
    private static final double ULTRA_BEAST_SEARCH_RADIUS = 128;

    // --- Inventory clean-up (auto-clean, or /radiantalert clean) ---
    /** Command that takes you to the drop-off spot. No slash. */
    private static final String DEPOSIT_COMMAND = "home deposit";
    /** Clean up when this many inventory slots (or fewer) are free. */
    private static final int INVENTORY_FREE_THRESHOLD = 5;
    /** Send the home command ("home us") again after everything has been dropped. */
    private static final boolean RETURN_HOME_AFTER_CLEAN = true;
    /** Ticks between each drop (20 = 1 second). */
    private static final int DROP_DELAY_TICKS = 10;
    /** After the last drop, wait this long (ticks) before going home, so the hoppers can take everything in. */
    private static final int DEPOSIT_WAIT_TICKS = 20 * 8;
    /** Don't start another clean-up for this long (ms) after one. */
    private static final long CLEAN_COOLDOWN_MS = 120000;

    /** Keep at most this many of these items (by id); extras are dropped. */
    private static final Map<String, Integer> KEEP_AT_MOST = Map.of(
        "cobblemon:beast_ball", 64,
        "cobblemon:max_revive", 64);

    /** Dropped by exact item id. */
    private static final Set<String> JUNK_ITEM_IDS = Set.of(
        "minecraft:golden_apple", "minecraft:enchanted_golden_apple", "minecraft:echo_shard",
        "cobblemon:protein", "cobblemon:calcium", "cobblemon:iron", "cobblemon:zinc", "cobblemon:carbos",
        "cobblemon:hp_up", "cobblemon:pp_up", "cobblemon:pp_max",
        "cobblemon:rare_candy", "cobblemon:life_orb", "cobblemon:mirror_herb",
        "cobblemon:exp_candy_xl", "cobblemon:hyper_potion",
        "cobblemon:sweet_herba_mystica", "cobblemon:salty_herba_mystica", "cobblemon:spicy_herba_mystica",
        "cobblemon:sour_herba_mystica", "cobblemon:bitter_herba_mystica");

    /** Dropped when the item's display name is EXACTLY one of these (lowercase). */
    private static final Set<String> JUNK_EXACT_NAMES = Set.of(
        "protein", "calcium", "iron", "zinc", "carbos", "hp up", "pp up", "pp max",
        "rare candy", "life orb", "mirror herb", "exp. candy xl", "exp candy xl", "hyper potion");

    /** Dropped when the item's display name matches one of these (case-insensitive). */
    private static final List<Pattern> JUNK_NAME_PATTERNS = List.of(
        namePattern("\\bmemory\\b"),                          // memories
        namePattern("\\bmeteorite\\b"),                       // meteorites
        namePattern("\\bempty ring\\b"),                      // empty rings
        namePattern("\\bpots?\\b"),                           // pots (not potions)
        namePattern("^[a-z]{5,}ite( [xy])?$"),                  // mega stones, e.g. "Venusaurite", "Charizardite X"
        namePattern("nihilego jelly"),
        namePattern("gimmighoul.*pearl|pearl.*gimmighoul"),     // gimmighoul pearls
        namePattern("\\bflutes?\\b"),                         // flutes
        namePattern("eternal flower"),
        namePattern("echo shard"),
        namePattern("hyper.*berr(y|ies)"),                      // hyper berries
        namePattern("\\w+ium z$|\\bz-?crystal"),                // z crystals, e.g. "Normalium Z"
        namePattern("\\bfragments?\\b"),
        namePattern("herba mystica"),
        namePattern("sandwich"),
        namePattern("\\bfossils?\\b"),                          // fossils
        namePattern("charged apri"),                            // charged apri juice
        namePattern("golden apple"),
        namePattern("pottery (shard|sherd)s?"));                // pottery shards

    /** Dropped when the item's registry id matches one of these (fossils and the vanilla ores / minerals). */
    private static final List<Pattern> JUNK_ID_PATTERNS = List.of(
        Pattern.compile("^cobblemon:.*fossil.*$"),                                                        // fossils
        Pattern.compile("^minecraft:(deepslate_)?(coal|iron|copper|gold|diamond|emerald|lapis|redstone)_ore$"), // ores
        Pattern.compile("^minecraft:(nether_gold_ore|nether_quartz_ore|ancient_debris)$"),
        Pattern.compile("^minecraft:raw_(iron|copper|gold)(_block)?$"),                                   // raw metal
        Pattern.compile("^minecraft:(iron|gold|copper|netherite)_ingot$"),                                // ingots
        Pattern.compile("^minecraft:(iron|gold)_nugget$"),
        Pattern.compile("^minecraft:(coal|iron|gold|copper|diamond|emerald|lapis|redstone|netherite)_block$"), // mineral blocks
        Pattern.compile("^minecraft:.*_pottery_(sherd|shard)$"),                                          // pottery shards
        Pattern.compile("^minecraft:(coal|diamond|emerald|lapis_lazuli|redstone|quartz|netherite_scrap)$"));  // gems and dusts

    /** Never dropped, even though they look like a pattern above. */
    private static final Set<String> JUNK_NAME_EXCEPTIONS = Set.of("eviolite", "ender pearl");

    // --- Hoopa on your shoulder (auto-Hoopa, or /radiantalert hoopa) ---
    private static final String HOOPA_SPECIES = "hoopa";
    /** Area Zero: the Pokémon that is ridden while hunting dowsing spots. */
    private static final String RIDE_SPECIES = "ursaluna";
    /** Terapagos goes on the shoulder only while you are inside a wormhole (right after the first teleport). */
    private static final String TERAPAGOS_SPECIES = "terapagos";
    private static final boolean TERAPAGOS_IN_WORMHOLES = true;
    /** A "normal" Hoopa may only have these aspects; anything else (delta, omega, unbound, ...) is not normal. */
    private static final Set<String> NORMAL_HOOPA_ASPECTS = Set.of("confined", "shiny", "genderless", "male", "female");
    /** ...and its form name must be one of these (lowercase). */
    private static final Set<String> NORMAL_HOOPA_FORMS = Set.of("normal", "confined");
    /** After arriving somewhere, wait this long (ms) before the automatic Hoopa check. */
    private static final long HOOPA_AFTER_ARRIVAL_MS = 6000;
    /** After a successful Hoopa mount, don't run the automatic check again for this long (ms). */
    private static final long HOOPA_RECHECK_MS = 15000;

    // ===============================================================================

    private static final int MAX_WAIT_TICKS = 60;
    private static final int MAX_REMEMBERED = 500;
    private static final int RECORD_CHAT_LINES = 25;
    private static final int RECORD_FILE_LINES = 10000;
    private static final int AUTO_LOG_MAX_LINES = 3000;
    private static final int LISTEN_MAX_LINES = 8000;
    /** The listener leaves these out because they are just noise (their packets / entities). */
    private static final List<String> LISTEN_IGNORED_PACKET_PREFIXES = List.of(
        "chunky:", "cobblemon:set_pc_box", "cobblemon:set_party", "cobblemon:unvalidated_play_sound",
        "delta:update_balance", "delta:cosmetics", "vivecraft:", "voicechat:", "xercapaint:", "axiom:",
        "emotecraft:", "fabric:", "c:", "minecraft:register", "deltaclient:map_portraits", "deltaclient:client_settings");
    private static final Set<String> LISTEN_IGNORED_ENTITIES = Set.of(
        "minecraft:item_display", "minecraft:text_display", "minecraft:block_display", "minecraft:interaction",
        "minecraft:armor_stand", "minecraft:item_frame", "minecraft:glow_item_frame", "minecraft:painting",
        "minecraft:hopper_minecart", "minecraft:marker");
    private static final String SPY_NAME = "radiantalert_spy";
    private static final Pattern IDENTITY_OP = Pattern.compile("\"op\"\\s*:\\s*\"identity\"");
    private static final Pattern SERVER_NAME = Pattern.compile("\"server\"\\s*:\\s*\"([^\"]+)\"");

    private enum Task { IDLE, CATCH, WORMHOLE, CLEAN, HOOPA, DOWSE }
    private enum Phase { READY, WAIT_BALL, WAIT_RESULT }
    private enum WStage { WALK, PUSH, ARRIVED, ENCOUNTER, FINISHED }

    private record Pending(PokemonEntity entity, int[] ticks) {}
    private record Info(String id, List<String> strings, double[] pos, int count) {}
    private record Seen(double x, double y, double z, long time) {}

    // ---- shared state ----
    private Task task = Task.IDLE;
    private boolean autoCatchEnabled = false;
    private boolean autoWormholeEnabled = false;
    private long homeCooldownUntil = 0;
    private boolean keysHeld = false;
    private int sendOutKeyTicks = 0;

    // ---- alerts ----
    private final List<Pending> pending = new ArrayList<>();
    private final Set<UUID> alerted = cappedSet(MAX_REMEMBERED);
    private final List<Seen> wormholesSeen = new ArrayList<>();
    private long lastUnknownPosAlert = 0;

    // ---- packet watcher / recorder ----
    private volatile boolean spyInstalled = false;
    private volatile boolean recording = false;
    private final Set<String> recordSeen = new HashSet<>();
    private int recordShown = 0;
    private int recordWritten = 0;

    // ---- server hop detection ----
    private ClientWorld lastWorld = null;
    private String lastServerName = null;
    private long lastHopTime = 0;

    // ---- catching ----
    private PokemonEntity target = null;
    private String targetName = "";
    private boolean coreCatch = false;                   // catching a Zygarde Core (see startCoreCatch)
    private boolean allowPremiumBalls = false;
    private int catchTicks, throwsDone, throwCooldown, switchWait;
    private Phase phase = Phase.READY;
    private int phaseTicks, visibleTicks, ballGoneTicks, goneTicks;
    private Entity ball = null;
    private boolean captureStarted = false;
    private boolean zoneActive = false;
    private int zoneOverrideTicks = 0;

    // ---- wormhole run ----
    private WStage wStage = WStage.WALK;
    private Vec3d wormholePos = Vec3d.ZERO;
    private int wTicks = 0;
    private boolean wormholeJumped = false;
    private long wArrivedAt = 0;

    // ---- route following ----
    private List<BlockPos> path = List.of();
    private int pathIndex = 0;
    private Vec3d planTargetPos = null;
    private int replanCooldown = 0, failedPlans = 0, stuckTicks = 0, stuckStrikes = 0;
    private double stuckX, stuckY, stuckZ;
    private final Set<Long> blockedNodes = new HashSet<>();

    // ---- inventory clean-up ----
    private enum CStage { SEND_DEPOSIT, WAIT_ARRIVE, DROPPING, WAITING }
    private record DropAction(int slot, boolean wholeStack, String itemId, String name) {}
    private boolean autoCleanEnabled = false;
    private CStage cStage = CStage.SEND_DEPOSIT;
    private int cTicks = 0, cArrivedAt = -1, dropDelay = 0, dropsDone = 0;
    private Vec3d cStartPos = Vec3d.ZERO;
    private final Deque<DropAction> dropQueue = new ArrayDeque<>();
    private long cleanCooldownUntil = 0;
    private int idleCheckTicks = 0;

    // ---- Hoopa on the shoulder ----
    private enum HStage { SELECT, PRESS, WAIT_OUT, APPROACH, SHOULDER }
    private boolean autoHoopaEnabled = false;
    private HStage hStage = HStage.SELECT;
    private int hTicks = 0, hSlot = -1, hAttempts = 0, hPrevSlot = -1, hGuiTicks = 0;
    private PokemonEntity hEntity = null;
    private long hoopaDueAt = 0, hoopaCooldownUntil = 0, hoopaMountedAt = 0;
    private static final int SR_STARTED = 1, SR_BUSY = 2, SR_PARTY_UNREADABLE = 3, SR_NOT_IN_PARTY = 4, SR_ALREADY = 5;
    private int shoulderResult = 0;
    private boolean sneakHeld = false;
    private boolean hWheelClicked = false;
    private String shoulderSpecies = HOOPA_SPECIES;
    private boolean rideMode = false;      // the wheel step is "ride" instead of "shoulder"
    private String shoulderLabel = "Hoopa";
    private boolean hoopaReturn = false;       // the shoulder routine was started from inside a wormhole run
    private boolean terapagosTried = false;
    private int chestPauseTicks = 0;

    // ---- chestplate test (/radiantalert chestplate) ----
    private int chestTestStage = 0, chestTestTicks = 0, chestTestCalls = 0;

    // ---- Ultra Beast catch, death handling, route start ----
    private boolean ubCatch = false;
    private long lastHomeSentAt = 0;
    private final Set<UUID> ubHandled = cappedSet(50);
    private boolean respawnPending = false;
    private boolean respawnContinuesRun = false;
    private long lastRespawnAt = 0;
    private int chestAttempts = 0;
    private boolean chestGiveUp = false;
    private int hitGraceTicks = 0;
    private final List<int[]> ballSwaps = new ArrayList<>();   // {inventory slot, hotbar slot} of every ball we swapped into the hotbar
    private int chestSwapSlot = -1;                          // where the elytra was put when a chestplate went on
    private int catchPrevSlot = -1;                          // the hotbar slot that was selected before we started throwing
    private int noPokemonTicks = 0;
    private long pendingRecallAtMs = 0, pendingHomeAtMs = 0;
    private boolean autoRejoinEnabled = false;
    private volatile boolean areaZeroMode = false;
    private String areaZeroLast = "go";                // what /radiantalert areazero did last (kept in a file): the bare command does the same again
    private volatile boolean areaZeroStill = false;      // /radiantalert areazero still: sit still until a dowsing spot shows up, then run to it
    // /radiantalert ad <text>: sends /ad <text> every 5 minutes and checks that it shows up in the chat
    private volatile boolean adEnabled = false, adWatching = false;
    private String adText = "", adKey = "";
    private long adNextAt = 0, adSentAt = 0;
    private int adCount = 0, adOk = 0, adFail = 0, adNotes = 0;
    private boolean adRetried = false;
    private static final long AD_INTERVAL_MS = 5 * 60 * 1000L;
    private final Set<UUID> paradoxSeen = new HashSet<>();   // wild Paradox Pokémon already dealt with
    private long lastSpoonAt = 0, noSpoonUntil = 0;       // noSpoonUntil: after a fight went badly, Paradox Pokémon are treated as if there were no spoon
    private boolean lastSpoonOk = false, fleeing = false;
    private final Map<UUID, PokemonEntity> dangerMons = new HashMap<>();   // wild Alphas / Paradox Pokémon that are not catch targets: they kill the rider
    private final Set<UUID> dangerSeen = new HashSet<>();
    private final Set<UUID> spoonHandled = new HashSet<>();
    private int dFleeIdx = 0, dSpotRadius = 3, dFwdTicks = 0, dSpotGiveUps = 0, dZygardeTries = 0, dOrbitTicks = 0;
    private long dTooHighSince = 0, userPausedUntil = 0, dWetLogAt = 0, dJumpHoldStart = 0, dJumpCooldownUntil = 0, dRouteBlockAt = 0;
    private boolean dJumpHold = false;                     // holding the jump key (the charged jump) to reach a dowsing spot
    private int dUnstickTicks = 0, dBlockedTicks = 0, dUnstickCount = 0, dUnstickPhase = 0, dUnstickGo = 0, dAheadTick = -10;      // the turn-on-the-spot manoeuvre
    private double dAheadD = -1, dAheadCached = -1, dCapNow = 99;      // how far it is clear straight ahead; the speed it may go at
    private boolean dCoast = false, dSprintOut = false;
    private long dSprintChangeAt = 0;
    private float dWaterBias = 0, dWaterDir = 1;
    private long dForgetAt = 0, radiantRecallAt = 0, pendingRadiantAt = 0;
    private PokemonEntity pendingRadiant = null;           // Area Zero: a radiant to get off Ursaluna and catch
    private boolean premiumOnly = false, pauseWasOn = false;   // only Master / Ancient Origin balls; the pause-on-lost-focus setting was on
    private static final java.util.concurrent.ExecutorService LOG_IO = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "radiantalert-logs");
        t.setDaemon(true);
        return t;
    });
    private float dObsDir = 0, dLockYaw = 0;
    private boolean dLockSet = false;                     // the straight line it has picked and is holding
    private static final double PICKUP_3D = 5.3;         // how far (blocks, in a straight line from the rider) a dowsing spot is picked up
    private final Map<UUID, double[]> playerSeen = new HashMap<>();       // /radiantalert playermap: x, y, z, when - last place each player was seen
    private final Map<UUID, String> playerSeenDim = new HashMap<>();
    private final java.util.concurrent.ExecutorService dPlanExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "radiantalert-planner");
        t.setDaemon(true);
        return t;
    });
    private java.util.concurrent.CompletableFuture<RideNav.Result> dNextFuture = null;      // the next route, being planned on another thread
    private Vec3d dNextFutureGoal = null;
    private long trackLastNs = 0;
    private Vec3d trackLastPos = null;
    private float dUnstickYaw = 0, dObsUrgency = 0;       // where the manoeuvre turns to; how close the thing ahead is (0..1)
    private long dUnstickWindow = 0, dNoPathSince = 0;
    private long dRouteScanOffUntil = 0, dRouteScanWindow = 0;
    private int dRouteScanHits = 0;
    private int dJumpTries = 0;
    private float dObsBias = 0;                           // swerve (degrees) away from something ahead
    private String mentionId = "";                        // /radiantalert mention: who is @-ed when a shiny / radiant spawns or Zygarde Cells / Cores appear
    private double dWinTravel = 0, dLongTravel = 0, dSpotBestRoute = 1e9;      // distances actually ridden (not just how far from the start)
    private Vec3d dTravelPrev = null;
    private int dLongFwd = 0, dLongTicks = 0, dEscapeFromStrikes = 0, dSpotCloser = 0;
    private volatile boolean dIgnoreNow = false;          // the server said the spot is claimed
    private float dYawFilt = Float.NaN;                    // the heading it wants, smoothed so turns start and end gently
    private String homeWhy = "";
    private boolean dLastExhausted = false;                // the last route search ran out of squares to try: the goal cannot be reached
    private double dSpotBestDist = 1e9;
    private long dSpotBestAt = 0;
    private final List<double[]> dIgnoredSpots = new ArrayList<>();      // spots that cannot be reached: {x, z}
    private static final String ZYGARDE_SPECIES = "zygarde";
    private boolean dAcceptPartial = true, dBigSearch = false, dFwdPressed = false, rideRecallFirst = false, rideRetriedSend = false;
    private double[] dFleeZone = null;                     // {x, z, radius, cost}: keeps routes away from the Alpha / Paradox being fled
    private double dSideBias = 0, dWinYaw = 0;
    private float dLastYaw = 0;
    private Vec3d dWinPos = null, dLongPos = null;
    private long dWinStart = 0, dLongStart = 0;
    private boolean dEscapeActive = false, dEscapeTrigger = false;     // climbing out of a hole
    private long dEscapeStart = 0, dEscapeAttemptAt = 0, dEscapeEndedAt = 0;
    private int dEscapeIdx = 0;
    private double dEscapeStartX = 0, dEscapeStartY = 0, dEscapeStartZ = 0;
    private List<Float> dEscapeYaws = new ArrayList<>();   // auto-catch only; after a catch (or any end) stay where you are - no home teleport
    private boolean wasInGame = false;
    private int rejoinAttempts = 0;
    private long nextRejoinAt = 0, rejoinHomeAtMs = 0;
    private String lastServerAddress = "play.cobblemondelta.com";
    private static final long REJOIN_FIRST_DELAY_MS = 20000, REJOIN_INTERVAL_MS = 60000, REJOIN_HOME_DELAY_MS = 10000;
    private Vec3d pendingWormhole = null;   // a wormhole we want to go to as soon as nothing important is going on
    private long pendingWormholeAt = 0;
    private int recallSlot = -1;
    private boolean noHomeOnStop = false;
    private int ownHitTicks = 0, strafeTicks = 0;
    private boolean killMode = false;        // an Alpha / Paradox: hit it until the battle starts
    private boolean battleFirst = false;     // about to be cleared: go into a battle with it (R) first
    private boolean battleStarted = false;   // a battle with the target is on: Esc out of the menu, then throw (one throw per turn)
    private boolean turnReady = true;
    private boolean sawBattleScreen = false;
    private boolean allowMasterLast = false; // Master Ball only after every other ball (starters, Ralts)
    private boolean weaponReady = false;
    private int turnWait = 0, battleRTicks = 0, attacksDone = 0;
    private long clearWarnAt = 0;
    private Screen lastUnblockScreen = null;
    private int screenOpenTicks = 0;
    private long lastEndBattleAt = 0;
    private int deathTicks = 0, respawnTicks = 0;
    private Vec3d routeStart = Vec3d.ZERO;

    // ---- avoiding Alphas, recovering from a bad route, server clean-ups ----
    private enum RetryKind { NONE, CATCH, WORMHOLE }
    private RetryKind retryKind = RetryKind.NONE;
    private PokemonEntity retryEntity = null;
    private boolean retryRadiant = false;
    private Vec3d retryPos = Vec3d.ZERO;
    private long retryAt = 0, retryDeadline = 0, wormholeDetectedAt = 0;
    private int retryAttempts = 0;
    private long clearBlockUntil = 0;
    private final Map<UUID, Long> aggressors = new HashMap<>();

    // ---- action log ----
    private int autoLogLines = 0;

    // ---- listener (/radiantalert listen) ----
    private volatile boolean listening = false;
    private long listenStart = 0;
    private int listenLines = 0;
    private String lastListenText = null;
    private int listenRepeats = 0;
    private String lastScreenName = "none";

    private static Set<UUID> cappedSet(int max) {
        return Collections.newSetFromMap(new LinkedHashMap<UUID, Boolean>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, Boolean> eldest) {
                return size() > max;
            }
        });
    }

    @Override
    public void onInitializeClient() {
        loadHomeName();
        loadCenterNumber();
        loadAreaZeroLast();
        loadUpdateFile();
        loadMention();
        loadAdFile();
        loadDiscordFile();

        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> onEntityLoad(entity));

        // Watch what the server sends (particle effects, custom packets); also notices server switches
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            installPacketSpy(handler);
            client.execute(() -> onServerHop("join"));
        });

        // Chat messages (system messages and player chat)
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChatMessage(message.getString());
        });
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, timestamp) ->
            onChatMessage(message.getString()));

        ClientTickEvents.START_CLIENT_TICK.register(this::autoTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("radiantalert")
                .then(ClientCommandManager.literal("auto").executes(ctx -> {
                    MinecraftClient c = MinecraftClient.getInstance();
                    areaZeroMode = false;
                    autoCatchEnabled = !autoCatchEnabled;
                    say(c, autoCatchEnabled
                        ? "Auto-catch ON: I'll walk to radiants and shinies, throw balls, and send /" + homeCommand() + " once caught. Cancel with /radiantalert stop."
                        : "Auto-catch OFF.");
                    return 1;
                }))
                .then(ClientCommandManager.literal("rejoin").executes(ctx -> {
                    MinecraftClient c = MinecraftClient.getInstance();
                    autoRejoinEnabled = !autoRejoinEnabled;
                    say(c, autoRejoinEnabled
                        ? "Auto-rejoin ON: if the server closes on you (the nightly restart) I'll try to join " + lastServerAddress
                            + " again - after 20 s, then once a minute - and go home when I'm back in."
                        : "Auto-rejoin OFF.");
                    return 1;
                }))
                .then(ClientCommandManager.literal("playermap").executes(ctx -> {
                    playerMapCommand(MinecraftClient.getInstance());
                    return 1;
                }))
                .then(ClientCommandManager.literal("track")
                    .executes(ctx -> {
                        trackCommand(MinecraftClient.getInstance(), null);
                        return 1;
                    })
                    .then(ClientCommandManager.literal("clear").executes(ctx -> {
                        trackCommand(MinecraftClient.getInstance(), "clear");
                        return 1;
                    })))
                .then(ClientCommandManager.literal("mention")
                    .executes(ctx -> {
                        mentionCommand(MinecraftClient.getInstance(), null);
                        return 1;
                    })
                    .then(ClientCommandManager.argument("user", StringArgumentType.greedyString()).executes(ctx -> {
                        mentionCommand(MinecraftClient.getInstance(), StringArgumentType.getString(ctx, "user"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("update")
                    .executes(ctx -> {
                        updateCommand(MinecraftClient.getInstance(), null);
                        return 1;
                    })
                    .then(ClientCommandManager.argument("channel", StringArgumentType.greedyString()).executes(ctx -> {
                        updateCommand(MinecraftClient.getInstance(), StringArgumentType.getString(ctx, "channel"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("wt")
                    .executes(ctx -> {
                        wtToggle(MinecraftClient.getInstance());
                        return 1;
                    })
                    .then(ClientCommandManager.literal("test").executes(ctx -> {
                        wtStartTest(MinecraftClient.getInstance());
                        return 1;
                    })))
                .then(ClientCommandManager.literal("discord")
                    .executes(ctx -> {
                        discordCommand(MinecraftClient.getInstance(), null);
                        return 1;
                    })
                    .then(ClientCommandManager.argument("token", StringArgumentType.greedyString()).executes(ctx -> {
                        discordCommand(MinecraftClient.getInstance(), StringArgumentType.getString(ctx, "token"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("ad")
                    .executes(ctx -> {
                        adStopOrStatus(MinecraftClient.getInstance());
                        return 1;
                    })
                    .then(ClientCommandManager.argument("text", StringArgumentType.greedyString()).executes(ctx -> {
                        adStart(MinecraftClient.getInstance(), StringArgumentType.getString(ctx, "text"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("scan").executes(ctx -> {
                    toggleScan(MinecraftClient.getInstance());
                    return 1;
                }))
                .then(ClientCommandManager.literal("center")
                    .executes(ctx -> {
                        say(MinecraftClient.getInstance(), "Area Zero warps back with /" + warpCommand()
                            + " after a clean-up. Change it with /radiantalert center <1-6>.");
                        return 1;
                    })
                    .then(ClientCommandManager.argument("number", IntegerArgumentType.integer(1, 6)).executes(ctx -> {
                        setCenterNumber(MinecraftClient.getInstance(), IntegerArgumentType.getInteger(ctx, "number"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("areazero")
                    .executes(ctx -> {
                        startAreaZero(MinecraftClient.getInstance(), "still".equals(areaZeroLast));   // whatever it did last
                        return 1;
                    })
                    .then(ClientCommandManager.literal("go").executes(ctx -> {
                        startAreaZero(MinecraftClient.getInstance(), false);
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("still").executes(ctx -> {
                        startAreaZero(MinecraftClient.getInstance(), true);
                        return 1;
                    })))
                .then(ClientCommandManager.literal("ultraspace").executes(ctx -> {
                    // everything for the Ultra Space area in one go
                    MinecraftClient c = MinecraftClient.getInstance();
                    resetAllFeatures(c, "Switching to Ultra Space.");  // whatever was running (e.g. Area Zero mode) is stopped first
                    autoCatchEnabled = true;
                    autoWormholeEnabled = true;
                    autoCleanEnabled = true;
                    autoHoopaEnabled = true;
                    autoRejoinEnabled = true;
                    hoopaDueAt = System.currentTimeMillis() + 2000;
                    say(c, "Ultra Space mode ON: auto-catch, auto-wormhole, auto-clean, auto-Hoopa and auto-rejoin are all running. "
                        + "Stop everything with /radiantalert stop.");
                    return 1;
                }))
                .then(ClientCommandManager.literal("stop").executes(ctx -> {
                    MinecraftClient c = MinecraftClient.getInstance();
                    resetAllFeatures(c, "Stopped.");
                    wtEnabled = false;
                    wtCancel(c);
                    adEnabled = false;
                    adWatching = false;
                    if (!adText.isEmpty()) saveAdFile();
                    say(c, "All automatic features are OFF.");
                    return 1;
                }))
                .then(ClientCommandManager.literal("home")
                    .executes(ctx -> {
                        say(MinecraftClient.getInstance(), "Automatic trips use /" + homeCommand()
                            + ". Change it with /radiantalert home <name> (for example /radiantalert home guzzlord).");
                        return 1;
                    })
                    .then(ClientCommandManager.argument("name", StringArgumentType.word()).executes(ctx -> {
                        setHomeName(MinecraftClient.getInstance(), StringArgumentType.getString(ctx, "name"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("status").executes(ctx -> {
                    MinecraftClient c = MinecraftClient.getInstance();
                    say(c, "auto-catch: " + autoCatchEnabled + " | auto-wormhole: " + autoWormholeEnabled
                        + " | auto-clean: " + autoCleanEnabled + " | auto-hoopa: " + autoHoopaEnabled
                        + " | wondertrade: " + wtEnabled + " | scan: " + scanning + " | auto-rejoin: " + autoRejoinEnabled + " | area zero: " + areaZeroMode + (areaZeroMode ? (areaZeroStill ? " still" : " go") : "") + " (/" + warpCommand() + ")"
                        + " | task: " + task + (task == Task.WORMHOLE ? " (" + wStage + ")" : "")
                        + " | home: /" + homeCommand() + " | server: " + lastServerName);
                    return 1;
                }))));
    }

    // ============================== Per-tick work ==============================

    /** End of every tick: server-hop check, Pokémon detection. */
    private void tick(MinecraftClient client) {
        try {
            tickInner(client);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "tick", t);
        }
    }

    private void tickInner(MinecraftClient client) {
        // a new world object means we were moved to another server/dimension
        if (client.world != null && client.world != lastWorld) {
            lastWorld = client.world;
            onServerHop("world");
        }

        if (listening) {
            String screen = screenName(client);
            if (!screen.equals(lastScreenName)) {
                lastScreenName = screen;
                listenLog("SCREEN " + screen);
            }
        }

        if (sendOutKeyTicks > 0 && --sendOutKeyTicks == 0) {
            KeyBinding.setKeyPressed(InputUtil.fromTranslationKey(SEND_OUT_KEY), false);
        }

        rejoinTick(client);

        if (client.player == null || client.world == null) { pending.clear(); return; }

        adTick(client);
        discordTick(client);
        wtTick(client);
        vitalsTick(client);
        playerMapTick(client);
        focusTick(client);
        if (scanning || areaZeroMode) scanTick(client);

        if (pendingWormhole != null) {
            if (!autoWormholeEnabled) pendingWormhole = null;
            else if (client.currentScreen == null) startPendingWormhole(client);
        }

        if (++idleCheckTicks >= 20) {
            idleCheckTicks = 0;
            idleChecks(client);
            chestCheck(client);
            reviveCheck(client);
        }
        if (chestTestStage != 0) chestTestTick(client);
        if (pendingRecallAtMs != 0 || pendingHomeAtMs != 0) {
            long nowMs = System.currentTimeMillis();
            client.player.setPitch(85.0f);                          // keep looking at the ground: R recalls instead of starting a battle
            if (pendingRecallAtMs != 0 && nowMs >= pendingRecallAtMs) {
                pendingRecallAtMs = 0;
                if (recallSlot >= 0) trySelectPartySlot(recallSlot);
                pressSendOutKey();
                autoLog("RECALL pressed R");
            }
            if (pendingHomeAtMs != 0 && nowMs >= pendingHomeAtMs) {
                pendingHomeAtMs = 0;
                sendHome(client);
            }
        }

        // Dying: respawn, put a chestplate back on, and
        //  - inside the wormhole (a life is lost, the run goes on): send your first Pokémon out again with R;
        //  - anywhere else during a wormhole run: the run is over, so go home.
        if (client.currentScreen instanceof DeathScreen && (task == Task.WORMHOLE || autoWormholeEnabled || areaZeroMode)) {
            if (++deathTicks >= 20) {
                deathTicks = 0;
                if (task == Task.HOOPA && hoopaReturn) stopHoopa(client, "You died - respawning."); // back to the wormhole run
                boolean insideWormhole = task == Task.WORMHOLE && (wStage == WStage.ARRIVED || wStage == WStage.ENCOUNTER);
                respawnContinuesRun = insideWormhole;
                autoLog("DEATH detected - respawning (task=" + task + ", insideWormhole=" + insideWormhole + ")");
                if (insideWormhole) {
                    say(client, "You died in the wormhole - respawning, then sending your first Pokémon out again.");
                } else {
                    ubCatch = false;
                    noHomeOnStop = true;
                    abortCurrent(client, "You died - respawning.");
                    noHomeOnStop = false;
                    if (areaZeroMode) {                          // start the hunt again from scratch after the warp
                        homeCooldownUntil = System.currentTimeMillis() + 40000;   // nothing starts (no Ursaluna thrown out) before the warp
                        dowseRideRetryAt = 0;
                        dowseStarted = false;
                        dNextPath = null;
                        dNextGoal = null;
                    }
                }
                lastRespawnAt = System.currentTimeMillis();
                client.player.requestRespawn();
                client.setScreen(null);
                respawnPending = true;
                respawnTicks = 0;
            }
        } else {
            deathTicks = 0;
        }
        if (respawnPending && client.currentScreen == null && client.player.isAlive()) {
            if (++respawnTicks >= 40) {
                respawnPending = false;
                lastRespawnAt = System.currentTimeMillis();
                if (!areaZeroMode) ensureChestplate(client);
                if (respawnContinuesRun && task == Task.WORMHOLE) {
                    lastSentOutSlot = firstHealthyPartySlot();
                    trySelectPartySlot(lastSentOutSlot); // the first Pokémon that hasn't fainted
                    pressSendOutKey();                           // R
                    wStage = WStage.ENCOUNTER;    // keep waiting for the battle to finish
                    wTicks = 0;
                    autoLog("DEATH recovered: sent out the first Pokémon again");
                    say(client, "Sent your first Pokémon out again.");
                } else if (areaZeroMode) {
                    autoLog("DEATH recovered - warping to /" + warpCommand() + " to start the hunt again");
                    say(client, "Respawned - warping to /" + warpCommand() + ", then Ursaluna and the hunt again.");
                    sendWarpCenter(client, "I died and respawned");
                } else {
                    sendHome(client);
                }
            }
        }

        // inside a wormhole nothing else is hunted: no shinies, radiants or alerts for them
        if (inWormholeEncounter()) {
            pending.clear();
            return;
        }

        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            PokemonEntity e = p.entity();

            if (e.isRemoved() || ++p.ticks()[0] > MAX_WAIT_TICKS) { it.remove(); continue; }
            if (e.getOwnerUuid() != null) { it.remove(); continue; } // someone's own Pokémon

            Pokemon pokemon = e.getPokemon();
            String species = pokemon.getSpecies().getName().toLowerCase(Locale.ROOT);

            // Shiny Nihilego etc.: can't be caught, ignore completely
            if (pokemon.getShiny() && IGNORED_SHINY_SPECIES.contains(species)) {
                it.remove();
                alerted.add(e.getUuid());
                continue;
            }

            // Ultra Beasts don't spawn naturally in Ultra Space (the ones there can't be caught): ignore them there
            if (ULTRA_BEASTS.contains(species) && inUltraSpace(client)) {
                it.remove();
                alerted.add(e.getUuid());
                continue;
            }

            // a wild Paradox Pokémon: right-click with the Alakazam spoon if one is in a hand (once per Pokémon)
            boolean catchTarget = (autoCatchEnabled && (pokemon.getShiny() || hasAspect(pokemon, "radiant"))) || (areaZeroMode && hasAspect(pokemon, "radiant"));
            if ((areaZeroMode || autoCatchEnabled) && !catchTarget && isAlphaOrParadox(e) && dangerSeen.add(e.getUuid())) {
                dangerMons.put(e.getUuid(), e);                              // a danger to the rider: it is kept away from
                autoLog("DANGER a wild " + pokemon.getSpecies().getName() + " (" + (PARADOX_SPECIES.contains(normalizedName(pokemon)) ? "Paradox" : "Alpha")
                    + ") spawned at " + String.format("%.0f, %.0f", e.getX(), e.getZ()));
            }
            if ((areaZeroMode || autoCatchEnabled) && PARADOX_SPECIES.contains(normalizedName(pokemon)) && paradoxSeen.add(e.getUuid())) {
                if (useAlakazamSpoon(client, "a wild " + pokemon.getSpecies().getName() + " spawned")) spoonHandled.add(e.getUuid());
            }
            // Species is known immediately; aspects/shiny may take a few ticks to sync.
            // Keep waiting until the radiant tag shows up or time runs out, so a
            // Radiant Lunala isn't announced as just "Lunala" before the tag arrives.
            boolean radiant = ALERT_RADIANT && isRadiant(pokemon);
            boolean shiny = ALERT_SHINY && pokemon.getShiny();
            boolean watched = ALERT_SPECIES && WATCHED_SPECIES.contains(species);

            boolean waitedLongEnough = p.ticks()[0] >= 10;
            if (radiant || (waitedLongEnough && (shiny || watched))) {
                it.remove();
                if (alerted.add(e.getUuid())) {
                    announce(client, e, radiant, shiny, watched);
                    if (areaZeroMode && radiant) {                       // Area Zero: get off Ursaluna and catch it
                        pendingRadiant = e;
                        pendingRadiantAt = System.currentTimeMillis();
                        radiantRecallAt = 0;
                        say(client, "A Radiant showed up - getting off Ursaluna to catch it with a Master / Ancient Origin Ball.");
                    } else if ((radiant || shiny) && canStartTask()) {
                        if (autoCatchEnabled && System.currentTimeMillis() >= clearBlockUntil) {
                            retryAttempts = 0;
                            if (task == Task.DOWSE) stopDowse(client, "A shiny / radiant showed up - catching it first.");
                            startCatch(client, e, radiant);
                        }
                    }
                }
            }
        }
    }

    /** After the first teleport of a wormhole run (the encounter itself) - including the Terapagos shoulder step. */
    private boolean inWormholeEncounter() {
        return (task == Task.WORMHOLE && wStage != WStage.WALK && wStage != WStage.PUSH) || (task == Task.HOOPA && hoopaReturn);
    }

    private boolean canStartTask() {
        return (task == Task.IDLE || task == Task.DOWSE) && System.currentTimeMillis() >= homeCooldownUntil && wtStage == 0;
    }

    /** Start of every tick: drives whatever the bot is currently doing. */
    private void autoTick(MinecraftClient client) {
        try {
            autoTickInner(client);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "autoTick", t);
        }
    }

    private void autoTickInner(MinecraftClient client) {
        if (task == Task.IDLE) {
            releaseKeys(client);
            idleBattleWatch(client);   // even while just waiting (e.g. for a wormhole): a battle we didn't ask for gets Esc, then /endbattle
            return;
        }
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) { releaseKeys(client); return; }
        if (client.currentScreen != null) {
            // crouch + right-click on your Pokémon opens Cobblemon's interaction wheel: handle it instead of freezing behind it
            if (task == Task.HOOPA && hStage == HStage.SHOULDER && hAttempts >= 2 && isCobblemonInteractScreen(client.currentScreen)) {
                hoopaScreen(client);
                return;
            }
            // the party menu Cobblemon opens when a revive is used: click the fainted Pokémon in it
            if (reviveStage == 3 && !client.currentScreen.getClass().getName().startsWith("net.minecraft.")
                    && !client.currentScreen.getClass().getName().toLowerCase(Locale.ROOT).contains("battle")) {
                reviveScreen(client);
                return;
            }
            if (task == Task.DOWSE && areaZeroStill && !dowseNeedsToMove(client)) return;   // sitting still: menus are fine until it has to move
            releaseKeys(client);
            unblockScreen(client); // close chat / menus, or end a battle, that would stop us from moving
            return;
        }
        lastUnblockScreen = null;
        lastUnblockClass = "";
        screenOpenTicks = 0;
        if (sawBattleScreen) {        // the battle menu has just been dismissed: the turn is over, we may throw
            sawBattleScreen = false;
            turnReady = true;
        }

        // standing still while the chestplate goes on (inventory clicks while moving can be rejected by the server)
        if (chestPauseTicks > 0) {
            chestPauseTicks--;
            releaseKeys(client);
            if (chestPauseTicks == 6) ensureChestplate(client);
            return;
        }

        // already in a battle (e.g. an Alpha started one) and we need to walk: /endbattle
        // (never for the Ultra Beast catch - there you just back out of the battle screen)
        if (!ubCatch && !killMode && !battleFirst && !battleStarted && wantsToMove()) endBattleIfNeeded(client);

        switch (task) {
            case CATCH -> catchTick(client, player);
            case WORMHOLE -> wormholeTick(client, player);
            case CLEAN -> cleanTick(client, player);
            case HOOPA -> hoopaTick(client, player);
            case DOWSE -> dowseTick(client, player);
            default -> { }
        }
    }

    /**
     * The route has gone badly wrong (fell, got far off course, stuck, no route): stop, go to /home us, and - if the
     * Pokémon / wormhole is still there afterwards - try again (at most twice).
     */
    private void recoverAndRetry(MinecraftClient client, String reason) {
        if (task == Task.HOOPA) {                 // no need to go home just because we can't get to a Pokémon on the shoulder
            stopHoopa(client, "Couldn't get to " + shoulderLabel + " (" + reason + ").");
            return;
        }
        long now = System.currentTimeMillis();
        autoLog("RECOVER (" + reason + ") task=" + task + " attempts=" + retryAttempts);
        retryKind = RetryKind.NONE;
        if (retryAttempts < 2) {
            if (task == Task.CATCH && !ubCatch && target != null) {
                retryKind = RetryKind.CATCH;
                retryEntity = target;
                retryRadiant = allowPremiumBalls;
                retryAt = now + 12000;
                retryDeadline = now + 90000;
            } else if (task == Task.WORMHOLE && (wStage == WStage.WALK || wStage == WStage.PUSH)) {
                retryKind = RetryKind.WORMHOLE;
                retryPos = wormholePos;
                retryAt = now + 12000;
                retryDeadline = wormholeDetectedAt + 90000;
            }
            if (retryKind != RetryKind.NONE) retryAttempts++;
        }
        ubCatch = false; // we send the home command ourselves
        abortCurrent(client, "Off course (" + reason + ") - going to /" + homeCommand()
            + (retryKind != RetryKind.NONE ? " and trying again." : "."));
        sendHome(client);
    }

    /** You were just hit: remember the nearest wild Pokémon (other than the one we're after) as someone to keep away from. */
    private void markAggressor(MinecraftClient client, ClientPlayerEntity player) {
        PokemonEntity nearest = null;
        double best = 8.0 * 8.0;
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class, player.getBoundingBox().expand(8),
                x -> x.getOwnerUuid() == null && !x.isRemoved() && x != target)) {
            double d = pe.squaredDistanceTo(player);
            if (d < best) { best = d; nearest = pe; }
        }
        if (nearest != null) {
            aggressors.put(nearest.getUuid(), System.currentTimeMillis());
            autoLog("HIT by " + nearest.getPokemon().getSpecies().getName() + " - keeping away from it");
        }
    }

    /** Places to route around: Alphas, and anything that has hit you in the last minute. */
    private List<double[]> dangerZones(MinecraftClient client) {
        List<double[]> zones = new ArrayList<>();
        if (client.world == null || client.player == null) return zones;
        long now = System.currentTimeMillis();
        aggressors.values().removeIf(t -> now - t > 60000);
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class,
                client.player.getBoundingBox().expand(60),
                x -> x.getOwnerUuid() == null && !x.isRemoved() && x != target)) {
            boolean alpha = false;
            for (String aspect : pe.getPokemon().getAspects()) {
                if (aspect.toLowerCase(Locale.ROOT).contains("alpha")) { alpha = true; break; }
            }
            if (alpha || aggressors.containsKey(pe.getUuid())) {
                zones.add(new double[]{pe.getX(), pe.getZ(), AVOID_RADIUS, AVOID_COST});   // keep well away
            } else {
                // any other wild Pokémon is something to walk around, not into (bumping into one makes you stall)
                zones.add(new double[]{pe.getX(), pe.getZ(), Math.max(1.6, pe.getWidth() * 0.5 + 0.9), 3.0});
            }
        }
        return zones;
    }

    private long lastErrorShownAt = 0;

    /** A bug in this mod must never crash the game: log it, stop whatever was running, and tell the player (at most every 10 s). */
    private void onTickError(MinecraftClient client, String where, Throwable t) {
        LOG.error("RadiantAlert: error in " + where, t);
        try {
            StackTraceElement[] trace = t.getStackTrace();
            autoLog("ERROR in " + where + ": " + t + (trace.length > 0 ? " at " + trace[0] : ""));
            task = Task.IDLE;
            ubCatch = false;
            hoopaReturn = false;
            path = List.of();
            pathIndex = 0;
            phase = Phase.READY;
            target = null;
            hEntity = null;
            releaseKeys(client);
            long now = System.currentTimeMillis();
            if (now - lastErrorShownAt > 10000) {
                lastErrorShownAt = now;
                say(client, "Something went wrong (" + t.getClass().getSimpleName() + " in " + where
                    + ") - I stopped what I was doing. Details are in radiantalert-auto.txt.");
            }
        } catch (Throwable ignored) {
            // nothing more we can do
        }
    }

    private void abortCurrent(MinecraftClient client, String message) {
        switch (task) {
            case CATCH -> stopAuto(client, message);
            case WORMHOLE -> stopWormhole(client, message);
            case CLEAN -> stopClean(client, message);
            case HOOPA -> stopHoopa(client, message);
            case DOWSE -> stopDowse(client, message);
            default -> { }
        }
    }

    // ============================== Alerts ==============================

    private static boolean isRadiant(Pokemon pokemon) {
        for (String aspect : pokemon.getAspects()) {
            if (RADIANT_ASPECTS.contains(aspect.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private void announce(MinecraftClient client, PokemonEntity e, boolean radiant, boolean shiny, boolean species) {
        List<String> tags = new ArrayList<>();
        if (radiant) tags.add("Radiant");
        if (shiny) tags.add("Shiny");
        if (species) tags.add("Legendary");

        Formatting color = radiant ? Formatting.AQUA : shiny ? Formatting.YELLOW : Formatting.LIGHT_PURPLE;
        long dist = Math.round(client.player.distanceTo(e));

        MutableText msg = Text.literal("✦ " + String.join(" + ", tags) + " spawned! ").formatted(color, Formatting.BOLD)
            .append(Text.empty().append(e.getPokemon().getSpecies().getTranslatedName()).formatted(Formatting.WHITE))
            .append(Text.literal(String.format(" at %d, %d, %d (%d blocks away)",
                    e.getBlockX(), e.getBlockY(), e.getBlockZ(), dist)).formatted(Formatting.GRAY));
        client.player.sendMessage(msg, false);
        client.player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f, 1.5f);
        discordUpdate("A " + String.join(" + ", tags) + " " + e.getPokemon().getSpecies().getName() + " spawned at "
            + e.getBlockX() + ", " + e.getBlockY() + ", " + e.getBlockZ() + " (" + dist + " blocks away)!", true);
    }

    private static String entityId(Entity entity) {
        return Registries.ENTITY_TYPE.getId(entity.getType()).toString();
    }

    private static boolean containsAny(String text, Set<String> words) {
        String s = text.toLowerCase(Locale.ROOT);
        for (String w : words) {
            if (s.contains(w)) return true;
        }
        return false;
    }

    private static boolean isBallId(String id) {
        return id.startsWith("cobblemon:") && id.contains("ball");
    }

    private void onEntityLoad(Entity entity) {
        try {
            onEntityLoadInner(entity);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "entity load", t);
        }
    }

    private void onEntityLoadInner(Entity entity) {
        if (listening) logEntityLoad(entity);
        if (entity instanceof PokemonEntity pe) {
            if (!alerted.contains(pe.getUuid()) && !inWormholeEncounter()) pending.add(new Pending(pe, new int[]{0}));
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        String id = entityId(entity);

        // The ball we just threw has appeared in the world
        if (task == Task.CATCH && phase == Phase.WAIT_BALL && ball == null && isBallId(id)
                && entity.squaredDistanceTo(client.player) < 100) {
            ball = entity;
            phase = Phase.WAIT_RESULT;
            phaseTicks = 0;
            say(client, "Ball #" + throwsDone + " is in the air.");
        }

        if (ALERT_WORMHOLE && containsAny(id, WORMHOLE_ENTITY_WORDS) && alerted.add(entity.getUuid())) {
            announceWormhole(client, entity.getX(), entity.getY(), entity.getZ(), id);
        }
    }

    private void announceWormhole(MinecraftClient client, double x, double y, double z, String source) {
        long dist = Math.round(Math.sqrt(client.player.squaredDistanceTo(x, y, z)));
        MutableText msg = Text.literal("✦ Wormhole spotted! ").formatted(Formatting.RED, Formatting.BOLD)
            .append(Text.literal(String.format("at %d, %d, %d (%d blocks away) ",
                    (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), dist)).formatted(Formatting.GRAY))
            .append(Text.literal("[" + source + "]").formatted(Formatting.DARK_GRAY));
        client.player.sendMessage(msg, false);
        client.player.playSound(SoundEvents.BLOCK_END_PORTAL_SPAWN, 0.6f, 1.2f);
    }

    /** Called on the game thread when a packet looked like a wormhole. */
    private void onWormholePacket(MinecraftClient client, Info info) {
        if (client.player == null) return;
        long now = System.currentTimeMillis();

        if (info.pos() == null) {
            if (now - lastUnknownPosAlert < 5000) return;
            lastUnknownPosAlert = now;
            MutableText msg = Text.literal("✦ Wormhole spotted! ").formatted(Formatting.RED, Formatting.BOLD)
                .append(Text.literal("(position unknown) ").formatted(Formatting.GRAY))
                .append(Text.literal("[" + describe(info) + "]").formatted(Formatting.DARK_GRAY));
            client.player.sendMessage(msg, false);
            client.player.playSound(SoundEvents.BLOCK_END_PORTAL_SPAWN, 0.6f, 1.2f);
            return;
        }

        double[] p = info.pos();
        wormholesSeen.removeIf(s -> now - s.time() > DEDUPE_MS);
        for (int i = 0; i < wormholesSeen.size(); i++) {
            Seen s = wormholesSeen.get(i);
            double dx = s.x() - p[0], dy = s.y() - p[1], dz = s.z() - p[2];
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) < DEDUPE_RADIUS) {
                // same wormhole still sending effects: refresh its timer, don't alert again
                wormholesSeen.set(i, new Seen(s.x(), s.y(), s.z(), now));
                if (pendingWormhole != null) pendingWormholeAt = now;   // still open
                return;
            }
        }
        wormholesSeen.add(new Seen(p[0], p[1], p[2], now));
        announceWormhole(client, p[0], p[1], p[2], describe(info));

        if (autoWormholeEnabled) {
            retryAttempts = 0;
            wormholeDetectedAt = now;
            pendingWormhole = new Vec3d(p[0], p[1], p[2]);
            pendingWormholeAt = now;
            startPendingWormhole(client);
            if (pendingWormhole != null) autoLog("WORMHOLE queued - busy right now (task=" + task + ")");
        }
    }

    /** Starts the wormhole we are waiting to go to as soon as nothing important is going on. */
    private void startPendingWormhole(MinecraftClient client) {
        if (pendingWormhole == null || client.player == null) return;
        long now = System.currentTimeMillis();
        if (now - pendingWormholeAt > 25000) {            // no sign of life for a while: it has closed
            autoLog("WORMHOLE closed before I could start");
            pendingWormhole = null;
            return;
        }
        if (task == Task.CLEAN || task == Task.HOOPA) {   // those can wait, a wormhole can't
            autoLog("WORMHOLE takes over from " + task);
            abortCurrent(client, "A wormhole opened - leaving that for later.");
        }
        if (!canStartTask()) return;
        Vec3d pos = pendingWormhole;
        pendingWormhole = null;
        startWormhole(client, pos);
    }

    /** Short label for the alert: the matching effect name, e.g. "us_portal_rift_red". */
    private static String describe(Info info) {
        for (String text : info.strings()) {
            if (containsAny(text, WORMHOLE_PACKET_WORDS)) {
                int eq = text.indexOf('=');
                String v = eq >= 0 ? text.substring(eq + 1) : text;
                int colon = v.indexOf(':');
                return colon >= 0 ? v.substring(colon + 1) : v;
            }
        }
        return info.id();
    }

    // ============================== Chat and server hops ==============================

    private void onChatMessage(String text) {
        try {
            onChatMessageInner(text);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "chat", t);
        }
    }

    private void onChatMessageInner(String text) {
        if (!text.startsWith("[RadiantAlert]") && !text.startsWith("[rec]")) listenLog("CHAT " + text);
        String lower = text.toLowerCase(Locale.ROOT);
        adCheckChat(text, lower);
        discordChatLine(text);
        if (areaZeroMode && !text.startsWith("[RadiantAlert]") && lower.contains("another party is fighting this pokemon")) {
            spoonHandled.clear();                       // the Paradox Pokémon is locked by someone else: ignore it, treat it as if there were no spoon
            autoLog("PARADOX locked by another party - ignoring it and keeping away from it: " + text);
        }
        if (areaZeroMode && !text.startsWith("[RadiantAlert]") && lower.contains("zygarde") && lower.contains("appeared")) {
            if (lower.contains("core")) {                                   // "<icon> A Blue / Red Zygarde Core has appeared! Catch it!"
                String color = lower.contains("blue") ? "Blue" : lower.contains("red") ? "Red" : "";
                rewardQueue.add("core:" + color);
                discordUpdate("A " + (color.isEmpty() ? "" : color + " ") + "Zygarde Core has spawned!", true);
            } else if (lower.contains("cell")) {                            // "x Zygarde Cells have appeared!"
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(lower);
                int n = m.find() ? Integer.parseInt(m.group(1)) : 0;
                rewardQueue.add("cells:" + n);
                discordUpdate("Zygarde Cells have spawned" + (n > 0 ? " (" + n + ")" : "") + "!", true);
            }
            autoLog("REWARD message: " + text);
        }
        if ((areaZeroMode || autoCatchEnabled) && !text.startsWith("[RadiantAlert]") && lower.contains("paradox") && lower.contains("spawned")) {
            MinecraftClient spoonClient = MinecraftClient.getInstance();
            spoonClient.execute(() -> useAlakazamSpoon(spoonClient, "the server said a Paradox Pokémon spawned"));
        }

        // "Ground items and wild Pokemon will be cleared in 20 seconds!" / "...have been cleared!":
        // don't chase Pokémon around a clean-up (wormholes are unaffected)
        if (lower.contains("ground items") && lower.contains("cleared")) {
            boolean warning = lower.contains("will be cleared");
            autoLog("CLEAR message (" + (warning ? "warning" : "it happened") + ")");
            if (warning) {
                // Pokémon are going to be cleared: go into a battle with the shiny / radiant we are after (R), then Esc and throw
                clearWarnAt = System.currentTimeMillis();
                if (task == Task.CATCH && !ubCatch && !killMode && !battleStarted && !battleFirst) {
                    battleFirst = true;
                    battleRTicks = 0;
                    say(MinecraftClient.getInstance(), "Pokémon are about to be cleared - going into a battle with " + targetName + " first.");
                }
            } else {
                clearWarnAt = 0;
                clearBlockUntil = System.currentTimeMillis() + 8000;
                // the clean-up has just happened: the Pokémon we were after are gone - unless we are already in a battle with it
                if (task == Task.CATCH && !ubCatch && !battleStarted) {
                    MinecraftClient client = MinecraftClient.getInstance();
                    stopAuto(client, "Wild Pokémon were just cleared - stopping the catch and going home.");
                    sendHome(client);
                }
            }
        }

        // our own ball hit one of our own Pokémon: make sure the next throw goes around it
        if (task == Task.CATCH && lower.contains("not a wild pok")) {
            ownHitTicks = 80;
            autoLog("CHAT a ball hit one of our own Pokémon: " + text);
        }

        if (task == Task.CATCH && lower.contains("cannot be captured")) {
            MinecraftClient client = MinecraftClient.getInstance();
            autoLog("CHAT uncapturable: " + text);
            stopAuto(client, targetName + " can't be captured - aborting.");
            sendHome(client);
        }
    }

    /** We were moved to a different server or dimension. */
    private void onServerHop(String reason) {
        try {
            onServerHopInner(reason);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "server hop", t);
        }
    }

    private void onServerHopInner(String reason) {
        listenLog("SIGNAL " + reason + " | " + contextString(MinecraftClient.getInstance()));
        long now = System.currentTimeMillis();
        if (now - lastHopTime < 3000) return; // several signals fire for one hop
        lastHopTime = now;
        autoLog("HOP (" + reason + ") task=" + task + (task == Task.WORMHOLE ? " stage=" + wStage : ""));

        MinecraftClient client = MinecraftClient.getInstance();
        if (autoHoopaEnabled) hoopaDueAt = now + HOOPA_AFTER_ARRIVAL_MS;
        if (task == Task.CLEAN && cStage == CStage.WAIT_ARRIVE) {
            cArrivedAt = cTicks;
            autoLog("CLEAN arrived at the drop-off");
        } else if (task == Task.HOOPA) {
            stopHoopa(client, "The server changed - stopping the Hoopa routine.");
        }
        if (task == Task.CATCH) {
            ubCatch = false;
            noHomeOnStop = true;
            stopAuto(client, "The server changed - stopping the catch.");
        } else if (task == Task.WORMHOLE && (respawnPending || now - lastRespawnAt < 6000)) {
            autoLog("HOP ignored (just respawned)");
        } else if (task == Task.WORMHOLE) {
            switch (wStage) {
                case WALK, PUSH -> {
                    wStage = WStage.ARRIVED;
                    terapagosTried = false;
                    wTicks = 0;
                    wArrivedAt = now;
                    releaseKeys(client);
                    say(client, "Teleported! Waiting a moment, then sending out a Pokémon...");
                }
                case ARRIVED, ENCOUNTER -> {
                    // left the wormhole: go home (ignore the tail end of the first teleport)
                    if (wStage == WStage.ENCOUNTER || now - wArrivedAt > 8000) {
                        wStage = WStage.FINISHED;
                        wTicks = 0;
                        say(client, "Left the wormhole - sending /" + homeCommand() + " shortly.");
                    }
                }
                default -> { }
            }
        }
    }

    private void onIdentityInfo(Info info) {
        boolean identity = false;
        String server = null;
        for (String s : info.strings()) {
            if (!s.startsWith("json=")) continue;
            if (IDENTITY_OP.matcher(s).find()) identity = true;
            Matcher m = SERVER_NAME.matcher(s);
            if (m.find()) server = m.group(1);
        }
        if (!identity || server == null) return;
        boolean changed = lastServerName != null && !lastServerName.equals(server);
        lastServerName = server;
        if (changed) onServerHop("identity:" + server);
    }

    private void sendHome(MinecraftClient client) {
        if (client.player == null) return;
        restoreSwaps(client);
        long now = System.currentTimeMillis();
        if (areaZeroMode) {                      // Area Zero: stay in the same spot
            autoLog("HOME skipped - area zero, staying here");
            return;
        }
        if (now - lastHomeSentAt < 5000) return; // already sent a moment ago
        lastHomeSentAt = now;
        homeCooldownUntil = now + HOME_COOLDOWN_MS;
        client.player.networkHandler.sendChatCommand(homeCommand());
        autoLog("SENT /" + homeCommand());
        say(client, "Sent /" + homeCommand());
        discordUpdate("Teleporting home (/" + homeCommand() + ")" + (homeWhy.isEmpty() ? "" : ": " + homeWhy));
        homeWhy = "";
    }

    // ============================== Catching ==============================

    private void startCatch(MinecraftClient client, PokemonEntity e, boolean radiant) {
        coreCatch = false;
        premiumOnly = false;
        beginCatch(client, e, radiant, false);
    }

    /**
     * A Zygarde Core that the dowsing spot spawned: any ball (not the Master Ball until every other one is used up), no ball limit;
     * but the Master / Ancient Origin balls straight away if a clear-up is about to happen or it is shiny / radiant.
     */
    private void startCoreCatch(MinecraftClient client, PokemonEntity e) {
        coreCatch = true;
        beginCatch(client, e, false, false);
        if (task == Task.CATCH && target == e) {
            Pokemon pk = e.getPokemon();
            allowPremiumBalls = true;                                  // a Core: a Master / Ancient Origin Ball, straight away
            allowMasterLast = false;
            premiumOnly = true;
            autoLog("CATCH Zygarde Core: premium balls now=" + allowPremiumBalls);
        } else {
            coreCatch = false;
        }
    }

    /** An Ultra Beast at the end of a wormhole: Beast Balls only, no ball limit, then home. */
    private void startUltraBeastCatch(MinecraftClient client, PokemonEntity e) {
        coreCatch = false;
        beginCatch(client, e, false, true);
    }

    private void beginCatch(MinecraftClient client, PokemonEntity e, boolean radiant, boolean ultraBeast) {
        if (client.player.distanceTo(e) > MAX_APPROACH_DISTANCE) {
            say(client, "Too far away to chase (more than " + (int) MAX_APPROACH_DISTANCE + " blocks).");
            if (ultraBeast) sendHome(client);
            return;
        }
        task = Task.CATCH;
        ubCatch = ultraBeast;
        target = e;
        targetName = e.getPokemon().getSpecies().getName();
        allowPremiumBalls = radiant;
        Pokemon pk = e.getPokemon();
        allowMasterLast = pk.getShiny() && !radiant && !ultraBeast && MASTER_BALL_SPECIES.contains(normalizedName(pk));
        killMode = !ultraBeast && isAlphaOrParadox(e);
        battleFirst = !ultraBeast && !killMode && clearWarningActive();
        battleStarted = ultraBeast;              // the Ultra Beast battle is already on
        turnReady = false;
        turnWait = 0;
        battleRTicks = 0;
        attacksDone = 0;
        sawBattleScreen = false;
        weaponReady = false;
        catchTicks = 0;
        throwsDone = 0;
        throwCooldown = 0;
        switchWait = 0;
        phase = Phase.READY;
        ball = null;
        zoneActive = false;
        zoneOverrideTicks = 0;
        resetRoute(client);
        autoLog("CATCH start " + targetName + " radiant=" + radiant + " ultraBeast=" + ultraBeast);
        if (ultraBeast) {
            client.player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f, 0.8f);
            say(client, "ULTRA BEAST! Heading to " + targetName + " - Beast Balls until it's caught.");
        } else if (coreCatch) {
            say(client, "Heading to the Zygarde Core to catch it.");
        } else {
            say(client, "Heading to " + (radiant ? "Radiant " : "Shiny ") + targetName
                + (radiant ? " (Master/Ancient Origin balls allowed)." : " (no Master/Ancient Origin balls).")
                + " Open chat and run /radiantalert stop to cancel.");
            if (killMode) say(client, "It's an Alpha/Paradox: I'll hit it until the battle starts, then Esc out of the menu and throw balls.");
            if (allowMasterLast) say(client, "No ball limit for this one; a Master Ball only once every other ball is used up.");
            if (battleFirst) say(client, "Pokémon are about to be cleared: I'll go into a battle with it first.");
        }
    }

    private void catchTick(MinecraftClient client, ClientPlayerEntity player) {
        if (++catchTicks > MAX_CATCH_TICKS) { stopAuto(client, "Timed out."); return; }

        // The same Pokémon entity stays in the world the whole time (it just turns invisible
        // inside the ball), so we follow that one entity. Removed = gone.
        PokemonEntity current = target == null || target.isRemoved() ? null : target;

        // A ball is out: hold still and wait to see what happens to it
        if (phase != Phase.READY) {
            releaseKeys(client);
            resolveTick(client, player, current);
            return;
        }

        if (current == null) {
            stopAuto(client, throwsDone > 0
                ? targetName + " is no longer here after " + throwsDone + " ball(s) (caught, fled or despawned)."
                : targetName + " disappeared before I could throw.");
            return;
        }

        if (player.distanceTo(current) > MAX_APPROACH_DISTANCE) { stopAuto(client, "Too far away - stopping."); return; }

        if (throwCooldown > 0) throwCooldown--;
        if (zoneOverrideTicks > 0) zoneOverrideTicks--;

        // Alpha / Paradox: hit it until the battle starts. About to be cleared: go into a battle with it first (R).
        if ((killMode || battleFirst) && !battleStarted) {
            boolean tried = (killMode && attacksDone > 0) || (battleFirst && battleRTicks > 0);
            if (tried && battleActive()) {
                battleStarted = true;
                turnReady = false;
                turnWait = 0;
                autoLog("CATCH a battle with " + targetName + " is on");
                say(client, "In battle with " + targetName + ".");
            } else {
                if (killMode) killTick(client, player, current); else battleFirstTick(client, player, current);
                return;
            }
        }

        if (inThrowZone(player, current) || zoneOverrideTicks > 0) {
            // close enough, not too close, and in view: stand still and throw
            releaseKeys(client);
            path = List.of();
            aimAt(player, current);
            throwTick(client, player, current);
        } else {
            followPath(client, player, current.getPos(), current.getEyeY(), true);
        }
    }

    /** Horizontal distance in the throwing band, roughly level with the Pokémon, and in view. */
    private boolean inThrowZone(ClientPlayerEntity player, PokemonEntity t) {
        double dx = t.getX() - player.getX();
        double dz = t.getZ() - player.getZ();
        double hd = Math.sqrt(dx * dx + dz * dz);
        double lo = zoneActive ? ZONE_MIN_STAY : ZONE_MIN_ENTER;
        double hi = zoneActive ? ZONE_MAX_STAY : ZONE_MAX_ENTER;
        zoneActive = hd >= lo && hd <= hi && Math.abs(t.getY() - player.getY()) <= 3.5 && player.canSee(t);
        return zoneActive;
    }

    private void throwTick(MinecraftClient client, ClientPlayerEntity player, PokemonEntity current) {
        if (throwCooldown > 0) return;
        if (!allowPremiumBalls && !ubCatch && !allowMasterLast && throwsDone >= MAX_BALLS_SHINY) {
            // a plain shiny only gets MAX_BALLS_SHINY balls; then give up and go home
            stopAuto(client, "Used " + MAX_BALLS_SHINY + " balls on " + targetName + " - giving up.");
            sendHome(client);
            return;
        }
        // in a battle the Pokémon uses moves too: only throw once the turn has finished (the battle menu coming back = a new turn)
        if (battleCatch() && !turnReady) {
            if (++turnWait < TURN_TIMEOUT_TICKS) return;
            autoLog("CATCH waited long enough for the turn - throwing anyway");
            turnReady = true;
        }
        if (switchWait > 0) { switchWait--; return; }
        if (angleError(player, current) > 4.0f) return; // wait until we're aimed at it

        // never throw through one of our own Pokémon ("That Koraidon is not a wild Pokémon."): sidestep until the line is clear
        PokemonEntity blocker = blockerOnLine(client, player, current);
        if (blocker == null && ownHitTicks > 0) blocker = nearestOwnPokemon(client, player);
        if (ownHitTicks > 0) ownHitTicks--;
        if (blocker != null && strafeTicks < 120) {
            strafeAround(client, player, current, blocker);
            strafeTicks++;
            return;
        }
        strafeTicks = 0;

        int slot = findBallIndex(player);
        if (slot < 0) {
            stopAuto(client, ubCatch
                ? "No Beast Ball anywhere in your inventory!"
                : allowMasterLast
                    ? "No ball of any kind left in your inventory."
                : allowPremiumBalls
                    ? "No usable ball anywhere in your inventory."
                    : "No usable ball anywhere in your inventory (Master/Ancient Origin balls are not used for shinies).");
            return;
        }
        if (client.interactionManager == null) return;
        if (catchPrevSlot < 0) catchPrevSlot = player.getInventory().selectedSlot;
        if (slot >= 9) {
            // the ball is in the main inventory: swap it into the selected hotbar slot (and remember, to put it back later)
            ballSwaps.add(new int[]{slot, player.getInventory().selectedSlot});
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slot,
                player.getInventory().selectedSlot, SlotActionType.SWAP, player);
            autoLog("Moved a ball from inventory slot " + slot + " to the hotbar");
            switchWait = 5; // give the inventory change a moment to register
            return;
        }
        if (player.getInventory().selectedSlot != slot) {
            player.getInventory().selectedSlot = slot;
            switchWait = 4; // give the game a moment to register the new slot
            return;
        }
        if (client.interactionManager == null) return;

        client.interactionManager.interactItem(player, Hand.MAIN_HAND);
        player.swingHand(Hand.MAIN_HAND);
        throwsDone++;

        // now wait for the result instead of throwing again on a timer
        phase = Phase.WAIT_BALL;
        phaseTicks = 0;
        visibleTicks = 0;
        ballGoneTicks = 0;
        goneTicks = 0;
        ball = null;
        captureStarted = false;
        ownHitTicks = 0;
        turnReady = false;
        turnWait = 0;
        autoLog("THROW #" + throwsDone);
        say(client, "Threw ball #" + throwsDone + " at " + targetName + ". Waiting for the result...");
    }

    /** Inventory index (0-8 hotbar, 9-35 main inventory) of the best allowed ball, or -1. The hotbar is checked first. */
    private int findBallIndex(ClientPlayerEntity player) {
        if (ubCatch) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (!s.isEmpty() && itemIdOf(s).equals(BEAST_BALL_ID)) return i;
            }
            return -1;
        }
        boolean premium = allowPremiumBalls || (coreCatch && clearWarningActive());   // (a clear-up announced during the catch: use the big balls now)
        if (premiumOnly) {                                              // only Master / Ancient Origin (a radiant in Area Zero, a Core)
            for (String wanted : BALLS_RADIANT.subList(0, 2)) {
                for (int i = 0; i < 36; i++) {
                    ItemStack s = player.getInventory().getStack(i);
                    if (!s.isEmpty() && Registries.ITEM.getId(s.getItem()).toString().equals(wanted)) return i;
                }
            }
            premiumOnly = false;
            discordUpdate("No Master or Ancient Origin Ball left - using the next best ball.", true);
        }
        List<String> order = premium ? BALLS_RADIANT : BALLS_SHINY;
        for (String wanted : order) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (!s.isEmpty() && Registries.ITEM.getId(s.getItem()).toString().equals(wanted)) return i;
            }
        }
        // fallback: any other Cobblemon ball (premium balls only if allowed)
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            String id = Registries.ITEM.getId(s.getItem()).toString();
            if (!id.startsWith("cobblemon:") || !id.endsWith("_ball")) continue;
            if (id.endsWith("beast_ball")) continue;                       // Beast Balls are for Ultra Beasts only
            if (id.endsWith("master_ball") || id.endsWith("ancient_origin_ball")) continue; // premium balls: handled below
            return i;
        }
        // premium balls: a radiant may use them; a starter / Ralts shiny only falls back to the Master Ball, last of all
        if (premium) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (s.isEmpty()) continue;
                String id = Registries.ITEM.getId(s.getItem()).toString();
                if (id.endsWith("master_ball") || id.endsWith("ancient_origin_ball")) return i;
            }
        } else if (allowMasterLast) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (!s.isEmpty() && Registries.ITEM.getId(s.getItem()).toString().endsWith("master_ball")) return i;
            }
        }
        return -1;
    }

    /** Runs every tick while a ball is out. Decides: still going, caught, broke free, or missed. */
    private void resolveTick(MinecraftClient client, ClientPlayerEntity player, PokemonEntity current) {
        phaseTicks++;
        boolean gone = current == null;
        boolean hidden = !gone && current.isInvisible();
        if (!gone && !hidden) aimAt(player, current);

        if (phase == Phase.WAIT_BALL) {
            // we threw, but haven't seen a ball entity yet
            if (phaseTicks > BALL_APPEAR_TIMEOUT_TICKS) {
                say(client, "Couldn't see the ball - waiting " + (FALLBACK_WAIT_TICKS / 20) + "s before the next throw instead.");
                autoLog("RESULT no ball entity seen, using fallback wait");
                phase = Phase.READY;
                throwCooldown = FALLBACK_WAIT_TICKS;
            }
            return;
        }

        // phase == WAIT_RESULT
        boolean ballGone = ball == null || ball.isRemoved();

        // The Pokémon turns invisible while it is inside the ball
        if (hidden && !captureStarted) {
            captureStarted = true;
            autoLog("RESULT " + targetName + " went into the ball");
            say(client, targetName + " went into the ball...");
        }

        // Caught: the Pokémon entity is removed after it went into the ball
        if (gone) {
            goneTicks++;
            if (captureStarted || (ballGone && goneTicks >= 20)) { onCaught(client); return; }
        } else {
            goneTicks = 0;
        }

        // Broke free: visible again and the ball has disappeared
        if (captureStarted && !gone && !hidden) {
            visibleTicks++;
            if (ballGone && visibleTicks >= ESCAPE_CONFIRM_TICKS) { onEscaped(client, true); return; }
        } else {
            visibleTicks = 0;
        }

        // Missed: the ball is gone and the Pokémon never went into it
        if (ballGone) ballGoneTicks++; else ballGoneTicks = 0;
        if (!captureStarted && !gone && ballGone && ballGoneTicks >= MISS_CONFIRM_TICKS) { onEscaped(client, false); return; }

        if (phaseTicks > MAX_RESULT_TICKS) {
            if (gone) onCaught(client);
            else if (!hidden) onEscaped(client, captureStarted);
            else stopAuto(client, "Couldn't tell what happened to the ball - stopping.");
        }
    }

    /** It broke free, or the ball missed. It simply tries again (there is no ball limit). */
    private void onEscaped(MinecraftClient client, boolean brokeFree) {
        autoLog("RESULT " + (brokeFree ? "broke free" : "missed"));
        say(client, targetName + (brokeFree ? " broke free!" : " wasn't captured (the ball missed or was discarded).")
            + " Balls used so far: " + throwsDone + ".");
        phase = Phase.READY;
        throwCooldown = brokeFree ? ESCAPE_DELAY_TICKS : FAILED_THROW_DELAY_TICKS;
        ball = null;
        zoneActive = false; // it will probably be right next to us now: re-check the distance from scratch
    }

    /** It was caught: tell the player and go home. */
    private void onCaught(MinecraftClient client) {
        autoLog("RESULT caught");
        String name = targetName;
        int balls = throwsDone;
        int outSlot = outPartySlot(client);   // a Pokémon of ours is out (a battle catch): it has to be brought back
        if (outSlot >= 0) noHomeOnStop = true; // stopAuto must not send /home before the recall
        ubCatch = false;                      // we send the home command ourselves, after the recall
        stopAuto(client, "✔ Caught " + name + " with ball #" + balls + "!");
        if (client.player != null) client.player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
        if (outSlot >= 0 && client.player != null) {
            long now = System.currentTimeMillis();
            recallSlot = outSlot;
            pendingRecallAtMs = now + 300;    // look at the ground first, then press R
            pendingHomeAtMs = now + 1800;
            homeCooldownUntil = areaZeroMode ? now + 3000 : now + 20000;  // nothing else starts meanwhile
            client.player.setPitch(85.0f);
            autoLog("RECALL will bring back party slot " + (outSlot + 1) + " before going home");
            say(client, "Recalling your Pokémon before going home.");
        } else {
            sendHome(client);
        }
    }

    /** Party slot of the Pokémon of ours that is out (not a shoulder one), or -1. */
    private int outPartySlot(MinecraftClient client) {
        if (client.player == null || client.world == null) return -1;
        try {
            List<Pokemon> party = readParty();
            for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class,
                    client.player.getBoundingBox().expand(48),
                    x -> client.player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved() && !isShoulderSpecies(x.getPokemon()))) {
                for (int i = 0; i < party.size(); i++) {
                    Pokemon p = party.get(i);
                    if (p != null && p.getUuid().equals(pe.getPokemon().getUuid())) return i;
                }
            }
        } catch (Throwable ignored) {
            // can't tell
        }
        return -1;
    }

    private void stopAuto(MinecraftClient client, String message) {
        final boolean wasCore = coreCatch;
        boolean goHome = !noHomeOnStop;   // a catch always ends by going home, however it ended - except when stopped by hand / by a server change
        noHomeOnStop = false;
        ubCatch = false;
        coreCatch = false;
        premiumOnly = false;
        killMode = false;
        battleFirst = false;
        battleStarted = false;
        turnReady = true;
        allowMasterLast = false;
        sawBattleScreen = false;
        weaponReady = false;
        attacksDone = 0;
        task = Task.IDLE;
        target = null;
        phase = Phase.READY;
        ball = null;
        path = List.of();
        zoneActive = false;
        releaseKeys(client);
        restoreSwaps(client);
        autoLog("CATCH stop: " + message);
        say(client, message);
        if (wasCore) discordUpdate("Zygarde Core catch finished: " + message);
        homeWhy = message;
        if (goHome) sendHome(client);
    }

    // ============================== Wormhole run ==============================

    private void startWormhole(MinecraftClient client, Vec3d pos) {
        if (Math.sqrt(client.player.squaredDistanceTo(pos.x, pos.y, pos.z)) > WORMHOLE_MAX_DISTANCE) {
            say(client, "That wormhole is too far away to walk to.");
            return;
        }
        task = Task.WORMHOLE;
        wStage = WStage.WALK;
        wormholePos = pos;
        wTicks = 0;
        resetRoute(client);
        chestGiveUp = false;
        chestAttempts = 0;
        ensureChestplate(client);
        autoLog(String.format("WORMHOLE start at %.1f, %.1f, %.1f", pos.x, pos.y, pos.z));
        say(client, "Walking to the wormhole. Open chat and run /radiantalert stop to cancel.");
    }

    private void wormholeTick(MinecraftClient client, ClientPlayerEntity player) {
        wTicks++;

        switch (wStage) {
            case WALK -> {
                if (wTicks > WORMHOLE_WALK_TIMEOUT_TICKS) { stopWormhole(client, "Couldn't reach the wormhole in time."); return; }
                double hd = Math.hypot(player.getX() - wormholePos.x, player.getZ() - wormholePos.z);
                if (hd <= WORMHOLE_ARRIVE_RADIUS && Math.abs(player.getY() - wormholePos.y) <= 4.5) {
                    wStage = WStage.PUSH;
                    wTicks = 0;
                    wormholeJumped = false;
                    path = List.of();
                    autoLog("WORMHOLE arrived, pushing in");
                    return;
                }
                followPath(client, player, wormholePos, wormholePos.y, false);
            }
            case PUSH -> {
                if (wTicks > WORMHOLE_PUSH_TICKS) {
                    stopWormhole(client, "Reached the wormhole but wasn't teleported.");
                    return;
                }
                // walk toward the centre and jump when we're right at it; if nothing happens (it may still be opening) jump again every 2 s
                if (wormholeJumped && wTicks % 40 == 0) wormholeJumped = false;
                double hd = Math.hypot(player.getX() - wormholePos.x, player.getZ() - wormholePos.z);
                float yaw = (float) Math.toDegrees(Math.atan2(wormholePos.z - player.getZ(), wormholePos.x - player.getX())) - 90.0f;
                player.setYaw(MathHelper.lerpAngleDegrees(0.5f, player.getYaw(), yaw));

                boolean jump = false;
                if (!wormholeJumped && player.isOnGround() && hd <= WORMHOLE_JUMP_DISTANCE) {
                    jump = true;
                    wormholeJumped = true;
                    autoLog("WORMHOLE jump");
                }
                client.options.forwardKey.setPressed(hd > 0.35);
                client.options.sprintKey.setPressed(false);
                client.options.jumpKey.setPressed(jump);
                keysHeld = true;
            }
            case ARRIVED -> {
                releaseKeys(client);
                // 1) chestplate: keep trying (twice a second) until it is on
                boolean needChest = !chestGiveUp && !chestplateWorn(player) && findChestplateSlot(player) >= 0;
                if (needChest && wTicks >= 5 && wTicks < 100 && wTicks % 10 == 5) ensureChestplate(client);
                // 2) Terapagos onto the shoulder (once), if there is one in the party
                if (TERAPAGOS_IN_WORMHOLES && !terapagosTried && wTicks >= 20) {
                    terapagosTried = true;
                    if (startShoulder(client, false, TERAPAGOS_SPECIES, false, true)) return;
                }
                // 3) send out the first Pokémon (R) once the chestplate is on
                if (wTicks >= AFTER_TELEPORT_WAIT_TICKS && (!needChest || wTicks >= 100)) {
                    lastSentOutSlot = firstHealthyPartySlot();
                    trySelectPartySlot(lastSentOutSlot);
                    pressSendOutKey();
                    wStage = WStage.ENCOUNTER;
                    wTicks = 0;
                    autoLog("WORMHOLE sent out Pokémon (key)");
                    say(client, "Sent out a Pokémon. Waiting for the encounter to finish...");
                }
            }
            case ENCOUNTER -> {
                releaseKeys(client);
                if (wTicks > ENCOUNTER_TIMEOUT_TICKS) { stopWormhole(client, "Timed out waiting for the encounter to finish."); return; }
                // a revive is needed (the Pokémon that was sent out has fainted)
                if (reviveWanted && reviveStage == 0) {
                    reviveStage = 1;
                    reviveTicks = 0;
                    reviveRetries = 0;
                    reviveGuiTicks = 0;
                    autoLog("REVIVE starting for party slot " + (reviveSlot + 1));
                    say(client, "Your Pokémon fainted - using a revive on it.");
                }
                if (reviveStage != 0) { reviveTick(client, player); return; }

                // keep a Pokémon out: if none of yours has been out for 5 seconds (you died, it fainted, or it was
                // recalled), send the first one that hasn't fainted out again
                if (wTicks % 20 == 0) {
                    if (ownPokemonOut(client)) noPokemonTicks = 0; else noPokemonTicks += 20;
                    if (noPokemonTicks >= 100) {
                        noPokemonTicks = 0;
                        int slot = firstHealthyPartySlot();
                        autoLog("ENCOUNTER no Pokémon out: sending out party slot " + (slot + 1));
                        say(client, "No Pokémon out - sending out party slot " + (slot + 1) + ".");
                        lastSentOutSlot = slot;
                        trySelectPartySlot(slot);
                        pressSendOutKey();
                    }
                }
            }
            case FINISHED -> {
                releaseKeys(client);
                if (wTicks == 1) {
                    say(client, "Checking for an Ultra Beast (up to " + (ULTRA_BEAST_WAIT_TICKS / 20) + " seconds)...");
                }
                if (wTicks % 40 == 0) logNearbyPokemon(client);
                // an Ultra Beast may appear on the spawn server: it MUST be caught (Beast Balls) before going home
                PokemonEntity beast = findUltraBeast(client);
                if (beast != null) {
                    ubHandled.add(beast.getUuid());
                    task = Task.IDLE;
                    path = List.of();
                    startUltraBeastCatch(client, beast);
                    return;
                }
                if (wTicks >= ULTRA_BEAST_WAIT_TICKS) {
                    stopWormhole(client, "Wormhole run finished (no Ultra Beast showed up).");
                    sendHome(client);
                }
            }
        }
    }

    /** The nearest wild Ultra Beast around you that we haven't already handled. */
    private PokemonEntity findUltraBeast(MinecraftClient client) {
        if (client.player == null || client.world == null) return null;
        if (inUltraSpace(client)) return null; // they don't spawn naturally there
        PokemonEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class,
                client.player.getBoundingBox().expand(ULTRA_BEAST_SEARCH_RADIUS),
                x -> x.getOwnerUuid() == null && !x.isRemoved() && !ubHandled.contains(x.getUuid())
                    && ULTRA_BEASTS.contains(x.getPokemon().getSpecies().getName().toLowerCase(Locale.ROOT)))) {
            double d = pe.squaredDistanceTo(client.player);
            if (d < bestDist) { bestDist = d; best = pe; }
        }
        return best;
    }

    /** Inventory index (0-35) of a chestplate, or -1: things called "chestplate" first, then any chest armour that isn't an elytra. */
    private int findChestplateSlot(ClientPlayerEntity player) {
        // the elytra-chestplate (e.g. "Aether Elytra Chestplate") first: it is both
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            String name = itemNameOf(s).toLowerCase(Locale.ROOT);
            if (name.contains("chestplate") && (name.contains("elytra") || name.contains("aether"))) return i;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            if (itemIdOf(s).endsWith("_chestplate") || itemNameOf(s).toLowerCase(Locale.ROOT).contains("chestplate")) return i;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            if (s.getItem() instanceof ArmorItem armor && armor.getType() == ArmorItem.Type.CHESTPLATE) return i;
        }
        return -1;
    }

    /** A chestplate (or other chest armour that isn't an elytra) is on. An elytra counts as "not worn": it gets swapped out. */
    private static boolean chestplateWorn(ClientPlayerEntity player) {
        ItemStack chest = player.getEquippedStack(EquipmentSlot.CHEST);
        if (chest.isEmpty()) return false;
        if (!itemIdOf(chest).equals("minecraft:elytra")) return true;
        // an elytra that is also a chestplate (e.g. the "Aether Elytra Chestplate") counts as a chestplate
        return itemNameOf(chest).toLowerCase(Locale.ROOT).contains("chestplate");
    }

    /**
     * Makes sure a chestplate is worn. With an elytra on, the chestplate is swapped for it (the elytra goes where the
     * chestplate was, and is put back on later). Otherwise each call tries one thing and it is called again every
     * second during a wormhole run: (1) shift-click, (2) pick it up and drop it into the armour slot, (3) bring it
     * to the hotbar, (4) right-click it from the hotbar.
     */
    private void ensureChestplate(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null) return;
        if (chestplateWorn(player)) { chestAttempts = 0; return; }

        if (chestGiveUp) return;
        int found = findChestplateSlot(player);
        if (found >= 0 && chestAttempts >= 12) {
            chestGiveUp = true;
            autoLog("CHEST giving up after " + chestAttempts + " attempts");
            say(client, "I couldn't get the chestplate on after several tries - carrying on without it.");
            return;
        }
        if (found < 0) {
            if (chestAttempts++ % 10 == 0) {
                autoLog("CHEST no chestplate found in the inventory");
                say(client, "You're not wearing a chestplate and I couldn't find one in your inventory!");
            }
            return;
        }

        ItemStack stack = player.getInventory().getStack(found);
        int screenSlot = found < 9 ? 36 + found : found;
        int sync = player.playerScreenHandler.syncId;

        // an elytra is on: swap it with the chestplate (pick up the chestplate, click the chest slot, put the elytra down)
        if (!player.getEquippedStack(EquipmentSlot.CHEST).isEmpty()) {
            say(client, "Swapping your elytra for the chestplate (" + itemNameOf(stack) + ").");
            autoLog("CHEST swapping the elytra for " + itemIdOf(stack) + " from inventory slot " + found);
            client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player);
            client.interactionManager.clickSlot(sync, 6, 0, SlotActionType.PICKUP, player);
            client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player);
            chestSwapSlot = found;
            chestAttempts++;
            return;
        }

        int step = chestAttempts++ % 4;
        String[] labels = {"shift-click", "pick up and place", "move to hotbar", "right-click"};
        autoLog("CHEST step " + (step + 1) + "/4 (" + labels[step] + "): " + itemIdOf(stack) + " \"" + itemNameOf(stack)
            + "\" in inventory slot " + found);
        say(client, "Chestplate: " + labels[step] + " (" + itemNameOf(stack) + ").");

        switch (step) {
            case 0 -> client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.QUICK_MOVE, player);
            case 1 -> {
                client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player); // pick it up
                client.interactionManager.clickSlot(sync, 6, 0, SlotActionType.PICKUP, player);          // put it in the chest slot
                if (!player.currentScreenHandler.getCursorStack().isEmpty()) {                         // didn't go in: put it back
                    client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player);
                }
            }
            case 2 -> {
                if (found >= 9) {
                    client.interactionManager.clickSlot(sync, screenSlot, player.getInventory().selectedSlot,
                        SlotActionType.SWAP, player);
                } else {
                    player.getInventory().selectedSlot = found;
                }
            }
            default -> {
                ItemStack held = player.getMainHandStack();
                if (!held.isEmpty() && (itemIdOf(held).endsWith("_chestplate")
                        || itemNameOf(held).toLowerCase(Locale.ROOT).contains("chestplate")
                        || (held.getItem() instanceof ArmorItem armor && armor.getType() == ArmorItem.Type.CHESTPLATE))) {
                    client.interactionManager.interactItem(player, Hand.MAIN_HAND); // right-click to wear it
                } else if (found < 9) {
                    player.getInventory().selectedSlot = found;
                }
            }
        }
    }

    /** Puts things back the way they were: swapped balls to their inventory slots, the elytra back on, the hotbar selection. */
    private void restoreSwaps(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null) {
            ballSwaps.clear();
            chestSwapSlot = -1;
            catchPrevSlot = -1;
            return;
        }
        int sync = player.playerScreenHandler.syncId;
        for (int i = ballSwaps.size() - 1; i >= 0; i--) {
            int[] swap = ballSwaps.get(i);
            int screenSlot = swap[0] < 9 ? 36 + swap[0] : swap[0];
            client.interactionManager.clickSlot(sync, screenSlot, swap[1], SlotActionType.SWAP, player);
        }
        if (!ballSwaps.isEmpty()) autoLog("RESTORE put " + ballSwaps.size() + " swapped item(s) back");
        ballSwaps.clear();

        if (chestSwapSlot >= 0) {
            ItemStack inSlot = player.getInventory().getStack(chestSwapSlot);
            if (itemIdOf(inSlot).equals("minecraft:elytra") && !player.getEquippedStack(EquipmentSlot.CHEST).isEmpty()) {
                int screenSlot = chestSwapSlot < 9 ? 36 + chestSwapSlot : chestSwapSlot;
                client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player); // pick up the elytra
                client.interactionManager.clickSlot(sync, 6, 0, SlotActionType.PICKUP, player);          // swap it with the chestplate
                client.interactionManager.clickSlot(sync, screenSlot, 0, SlotActionType.PICKUP, player); // put the chestplate down
                autoLog("RESTORE elytra back on");
                say(client, "Put your elytra back on.");
            }
            chestSwapSlot = -1;
        }

        if (catchPrevSlot >= 0) {
            player.getInventory().selectedSlot = catchPrevSlot;
            catchPrevSlot = -1;
        }
    }

    /**
     * /radiantalert chestplate: tests the equipping. If you are wearing a chestplate it is taken off first,
     * then the same routine the wormhole run uses puts it back on, and the result is reported.
     */
    private void startChestTest(MinecraftClient client) {
        if (client.player == null || client.interactionManager == null) return;
        say(client, "Chestplate test starting (the chat window has to close first)...");
        chestAttempts = 0;
        chestGiveUp = false;
        chestTestCalls = 0;
        chestTestTicks = 0;
        chestTestStage = 3; // waiting for the chat screen to close, then it begins
    }

    private void chestTestTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null) { chestTestStage = 0; return; }

        // the command is typed in chat, so the chat screen is still open for a moment: wait for it
        if (client.currentScreen != null) {
            if (++chestTestTicks > 200) {
                say(client, "Chestplate test: a menu stayed open, giving up.");
                chestTestStage = 0;
            }
            return;
        }

        boolean worn = chestplateWorn(player);

        if (chestTestStage == 3) {                       // begin
            chestTestTicks = 0;
            if (worn) {
                say(client, "Chestplate test: taking your chestplate off first...");
                client.interactionManager.clickSlot(player.playerScreenHandler.syncId, 6, 0, SlotActionType.QUICK_MOVE, player);
                chestTestStage = 1;
            } else {
                say(client, "Chestplate test: no chestplate is worn - putting one on.");
                chestTestStage = 2;
            }
            return;
        }

        chestTestTicks++;
        if (chestTestStage == 1) {                       // waiting for it to come off
            if (!worn) {
                say(client, "Chestplate test: it's off. Now putting it back on...");
                chestTestStage = 2;
                chestTestTicks = 0;
                chestAttempts = 0;
            } else if (chestTestTicks > 40) {
                say(client, "Chestplate test: couldn't take the chestplate off (is your inventory full?).");
                chestTestStage = 0;
            }
            return;
        }

        // stage 2: putting it on, one step every half second
        if (worn) {
            say(client, "Chestplate test PASSED: the chestplate is on (after " + chestTestCalls + " step(s)).");
            autoLog("CHEST test passed after " + chestTestCalls + " step(s)");
            chestTestStage = 0;
            restoreSwaps(client); // an elytra that was swapped out goes back on
            return;
        }
        if (chestTestTicks % 10 == 1) {
            if (chestTestCalls >= 6) {
                say(client, "Chestplate test FAILED: it never went on. See the CHEST lines in radiantalert-auto.txt.");
                autoLog("CHEST test failed");
                chestTestStage = 0;
                return;
            }
            if (chestTestCalls > 0) {
                say(client, "  chest slot now: empty (that step didn't work)");
            }
            chestTestCalls++;
            ensureChestplate(client);
        }
    }

    /** Once a second during a wormhole run: if the chest slot is empty, try to put a chestplate on. */
    private void chestCheck(MinecraftClient client) {
        // works with a battle screen open too (the clicks are just messages to the server); not while a real inventory is open
        if (task != Task.WORMHOLE || client.player == null || chestGiveUp || client.currentScreen instanceof HandledScreen<?>) return;
        if (chestplateWorn(client.player)) { chestAttempts = 0; return; }
        if (findChestplateSlot(client.player) < 0) return; // nothing to put on: don't keep stopping
        if (wStage == WStage.WALK || wStage == WStage.PUSH) {
            chestPauseTicks = 14;          // stand still first: the equip happens in the middle of the pause (see autoTick)
        } else {
            ensureChestplate(client);
        }
    }

    private void stopWormhole(MinecraftClient client, String message) {
        task = Task.IDLE;
        path = List.of();
        releaseKeys(client);
        restoreSwaps(client);
        autoLog("WORMHOLE stop: " + message);
        say(client, message);
    }

    /** Presses the Pokémon send-out key (R by default) as if you had typed it. */
    private void pressSendOutKey() {
        InputUtil.Key key = InputUtil.fromTranslationKey(SEND_OUT_KEY);
        KeyBinding.setKeyPressed(key, true);
        KeyBinding.onKeyPressed(key);
        sendOutKeyTicks = 3;
    }

    // ============================== Route following ==============================

    private void resetRoute(MinecraftClient client) {
        path = List.of();
        pathIndex = 0;
        planTargetPos = null;
        replanCooldown = 0;
        failedPlans = 0;
        stuckTicks = 0;
        stuckStrikes = 0;
        stuckX = client.player.getX();
        stuckY = client.player.getY();
        stuckZ = client.player.getZ();
        blockedNodes.clear();
    }

    private void releaseKeys(MinecraftClient client) {
        if (!keysHeld) return;
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.backKey.setPressed(false);
        client.options.forwardKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        keysHeld = false;
    }

    /**
     * Walks along a planned route to the goal. ring = true: a spot a few blocks from the goal with a
     * clear view of it (for throwing). ring = false: right up to the goal point (for wormholes).
     */
    private void followPath(MinecraftClient client, ClientPlayerEntity player, Vec3d goal, double goalEyeY, boolean ring) {
        if (replanCooldown > 0) replanCooldown--;

        // just got hit (knockback): the old route is no good, plan a new one straight away
        if (player.hurtTime >= 8) {
            markAggressor(client, player);
            hitGraceTicks = 30;
            path = List.of();
            replanCooldown = 0;
            stuckTicks = 0;
            stuckStrikes = 0;
        }

        // falling a long way: give up on this route
        if (player.fallDistance > 5.0f && !player.isTouchingWater()) {
            recoverAndRetry(client, "falling");
            return;
        }

        if (path.isEmpty()) pathIndex = 0;
        boolean noPath = path.isEmpty() || pathIndex >= path.size();
        boolean goalMoved = planTargetPos == null || goal.squaredDistanceTo(planTargetPos) > 6.25;
        Vec3d segFrom = routeStart;
        if (!noPath && pathIndex > 0) segFrom = Vec3d.ofBottomCenter(path.get(pathIndex - 1));
        if (!noPath && offPathDistance(player, segFrom, path.get(pathIndex)) > 12.0) {
            recoverAndRetry(client, "far off course");
            return;
        }
        boolean offPath = !noPath && isOffPath(player, segFrom, path.get(pathIndex));

        if (noPath || goalMoved || offPath) {
            if (replanCooldown > 0) {
                // keep walking the old route until the next re-plan is allowed (stopping here made it move in short bursts)
                if (noPath) { releaseKeys(client); return; }
            } else {
                replanCooldown = REPLAN_COOLDOWN_TICKS;
                if (!replan(client, player, goal, goalEyeY, ring)) return; // gave up
                stuckTicks = 0;
                stuckX = player.getX();
                stuckY = player.getY();
                stuckZ = player.getZ();
            }
        }
        if (path.isEmpty() || pathIndex >= path.size()) { releaseKeys(client); return; }

        // move on to the next waypoint once we're standing on it, or if we've already run past it
        BlockPos wp = path.get(pathIndex);
        while (true) {
            double hdCur = horizontalDistance(player, wp);
            boolean reached = hdCur < 0.6 && Math.abs(wp.getY() - player.getY()) < 1.5;
            boolean passed = false;
            if (!reached && pathIndex + 1 < path.size()) {
                BlockPos next = path.get(pathIndex + 1);
                passed = next.getY() == wp.getY() && hdCur < 1.2 && horizontalDistance(player, next) < hdCur;
            }
            if (!reached && !passed) break;
            pathIndex++;
            if (pathIndex >= path.size()) { path = List.of(); releaseKeys(client); return; }
            wp = path.get(pathIndex);
        }

        // barely moving for half a second: re-plan; if it keeps happening, avoid the square just ahead of us
        if (hitGraceTicks > 0) {
            // knocked about by something: not making progress is expected, don't count it as being stuck
            hitGraceTicks--;
            stuckTicks = 0;
            stuckX = player.getX();
            stuckY = player.getY();
            stuckZ = player.getZ();
        } else if (++stuckTicks >= 10) {
            double moved = Math.abs(player.getX() - stuckX) + Math.abs(player.getY() - stuckY) + Math.abs(player.getZ() - stuckZ);
            stuckTicks = 0;
            stuckX = player.getX();
            stuckY = player.getY();
            stuckZ = player.getZ();
            if (moved < 0.25) {
                stuckStrikes++;
                if (stuckStrikes >= 8) { recoverAndRetry(client, "stuck"); return; }
                if (stuckStrikes >= 2) {
                    double sx = wp.getX() + 0.5 - player.getX();
                    double sz = wp.getZ() + 0.5 - player.getZ();
                    double len = Math.max(0.001, Math.hypot(sx, sz));
                    blockedNodes.add(BlockPos.asLong(MathHelper.floor(player.getX() + sx / len * 0.9),
                        MathHelper.floor(player.getY() + 0.05), MathHelper.floor(player.getZ() + sz / len * 0.9)));
                    say(client, "Stuck - trying a different route.");
                }
                path = List.of();
                replanCooldown = 0;
                releaseKeys(client);
                return;
            } else {
                stuckStrikes = 0;
            }
        }

        // The camera stays on the target (the Pokémon / the wormhole); we walk toward the waypoint with W/A/S/D
        // relative to where the camera points.
        double dx = wp.getX() + 0.5 - player.getX();
        double dz = wp.getZ() + 0.5 - player.getZ();
        double hd = Math.sqrt(dx * dx + dz * dz);
        double dy = wp.getY() - player.getY();

        lookAtPoint(player, goal.x, goalEyeY, goal.z, 0.35f);

        double yawRad = Math.toRadians(player.getYaw());
        double camFx = -Math.sin(yawRad), camFz = Math.cos(yawRad);   // where the camera points (x, z)
        double camRx = -Math.cos(yawRad), camRz = -Math.sin(yawRad);  // the camera's right-hand side
        double len = Math.max(0.001, hd);
        double fwd = (dx * camFx + dz * camFz) / len;                 // 1 = waypoint straight ahead of the camera
        double rgt = (dx * camRx + dz * camRz) / len;                 // 1 = waypoint to the right of the camera
        boolean forward = fwd > 0.35;
        boolean back = fwd < -0.35;
        boolean right = rgt > 0.35;
        boolean left = rgt < -0.35;
        boolean moving = forward || back || right || left;

        Vec3d vel = player.getVelocity();
        boolean barelyMoving = vel.x * vel.x + vel.z * vel.z < 0.0025;
        // jump for planned one-block steps, in water, or when pushing against something without moving
        boolean jump = player.isTouchingWater()
            || (player.isOnGround() && ((dy > 0.3 && hd < 1.6) || (player.horizontalCollision && barelyMoving && moving)));
        boolean sprint = forward && Math.abs(rgt) < 0.3 && hd > 2.5 && dy < 0.3;

        client.options.forwardKey.setPressed(forward);
        client.options.backKey.setPressed(back);
        client.options.rightKey.setPressed(right);
        client.options.leftKey.setPressed(left);
        client.options.sprintKey.setPressed(sprint);
        client.options.jumpKey.setPressed(jump);
        keysHeld = true;
    }

    /** Turns the camera toward a point (smoothly): factor is how much of the remaining turn is done each tick. */
    private static void lookAtPoint(ClientPlayerEntity player, double x, double y, double z, float factor) {
        Vec3d eye = player.getEyePos();
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 0.3) return;                       // right on top of it: keep the camera where it is
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        player.setYaw(MathHelper.lerpAngleDegrees(factor, player.getYaw(), yaw));
        player.setPitch(MathHelper.lerp(factor, player.getPitch(), MathHelper.clamp(pitch, -60.0f, 60.0f)));
    }

    private static double horizontalDistance(ClientPlayerEntity player, BlockPos p) {
        double dx = p.getX() + 0.5 - player.getX();
        double dz = p.getZ() + 0.5 - player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Off the route = far from the straight line between the previous waypoint and the current one. */
    private static double offPathDistance(ClientPlayerEntity player, Vec3d from, BlockPos wp) {
        double ax = from.x, az = from.z, bx = wp.getX() + 0.5, bz = wp.getZ() + 0.5;
        double abx = bx - ax, abz = bz - az;
        double len2 = abx * abx + abz * abz;
        double t = len2 < 1e-6 ? 0 : Math.max(0, Math.min(1, ((player.getX() - ax) * abx + (player.getZ() - az) * abz) / len2));
        return Math.hypot(player.getX() - (ax + abx * t), player.getZ() - (az + abz * t));
    }

    private static boolean isOffPath(ClientPlayerEntity player, Vec3d from, BlockPos wp) {
        return offPathDistance(player, from, wp) > 2.5 || Math.abs(wp.getY() - player.getY()) > 3.5;
    }

    /** Plans a new route. Returns false if the current task was given up. */
    private boolean replan(MinecraftClient client, ClientPlayerEntity player, Vec3d goal, double goalEyeY, boolean ring) {
        planTargetPos = goal;
        routeStart = player.getPos();
        Plan plan = new Pathfinder(client.world, player, goal, goalEyeY, ring, blockedNodes, dangerZones(client), 0, 2, null, false, WORMHOLE_GOAL_RADIUS).search();
        autoLog("PLAN " + plan.status() + " steps=" + plan.nodes().size());

        switch (plan.status()) {
            case AT_GOAL -> {
                // already standing in a good spot
                path = List.of();
                pathIndex = 0;
                zoneOverrideTicks = ring ? 40 : 0;
                failedPlans = 0;
            }
            case PATH, PARTIAL -> {
                path = plan.nodes();
                pathIndex = 0;
                failedPlans = 0;
            }
            default -> {
                path = List.of();
                pathIndex = 0;
                if (++failedPlans >= 3) {
                    recoverAndRetry(client, "no route");
                    return false;
                }
            }
        }
        return true;
    }

    // ============================== Route planner (A*) ==============================

    private enum Status { PATH, PARTIAL, AT_GOAL, FAIL }

    private record Plan(Status status, List<BlockPos> nodes) {}

    private record Move(int x, int y, int z, double cost) {}

    private static final class Node {
        final BlockPos pos;
        Node parent;
        double g;
        double f;
        boolean closed;

        Node(BlockPos pos, Node parent, double g) {
            this.pos = pos;
            this.parent = parent;
            this.g = g;
        }
    }

    private record Entry(Node node, double f) {}

    /**
     * Searches the loaded blocks for a way to the goal. Moves: walk, walk diagonally, step up one
     * block (jump), drop down up to three. Lava, fire, cactus, magma, berry bushes, cobwebs and
     * powder snow are no-go, and deep water doesn't count as ground. If the goal is too far for
     * one search, it returns a route to the closest point it found, and the next plan carries on
     * from there.
     */
    private static final class Pathfinder {
        private final ClientWorld world;
        private final ClientPlayerEntity player;
        private final double tx, ty, tz, goalEyeY;
        private final boolean ring;
        private final Set<Long> blocked;
        private final List<double[]> avoid;
        private final Map<Long, Boolean> standCache = new HashMap<>();
        private final Map<Long, Boolean> goalCache = new HashMap<>();
        private final Map<Long, Boolean> passCache = new HashMap<>();
        private final Map<Long, Double> openCache = new HashMap<>();
        private final boolean ride;             // a ridden Pokémon: no water at all, keep clear of walls and drops, prefer open ground
        private final double goalR;             // how close to the goal point a route has to get
        private final int margin, height;      // free blocks needed around / above a spot (a mount is wider and taller than a player)
        private final Vec3d startPos;           // where the route starts (null = where the player is)

        Pathfinder(ClientWorld world, ClientPlayerEntity player, Vec3d goal, double goalEyeY, boolean ring, Set<Long> blocked,
                   List<double[]> avoid, int margin, int height, Vec3d startPos, boolean ride, double goalRadius) {
            this.ride = ride;
            this.goalR = goalRadius;
            this.margin = margin;
            this.height = height;
            this.startPos = startPos;
            this.avoid = avoid;
            this.world = world;
            this.player = player;
            this.tx = goal.x;
            this.ty = goal.y;
            this.tz = goal.z;
            this.goalEyeY = goalEyeY;
            this.ring = ring;
            this.blocked = blocked;
        }

        Plan search() {
            BlockPos start = startPos != null ? BlockPos.ofFloored(startPos.x, startPos.y + 0.05, startPos.z)
                : BlockPos.ofFloored(player.getX(), player.getY() + 0.05, player.getZ());
            if (isGoal(start)) return new Plan(Status.AT_GOAL, List.of());

            PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(Entry::f));
            Map<Long, Node> nodes = new HashMap<>();
            Node first = new Node(start, null, 0);
            first.f = heuristic(start);
            nodes.put(start.asLong(), first);
            open.add(new Entry(first, first.f));

            double startH = heuristic(start);
            Node best = first;
            double bestH = startH;
            int expanded = 0;
            List<Move> moves = new ArrayList<>();

            while (!open.isEmpty() && expanded < PLAN_MAX_NODES) {
                Entry entry = open.poll();
                Node cur = entry.node();
                if (cur.closed || entry.f() > cur.f + 1e-9) continue; // outdated queue entry
                cur.closed = true;
                expanded++;

                if (cur != first && isGoal(cur.pos)) return new Plan(Status.PATH, smooth(start, build(cur)));

                double h = heuristic(cur.pos);
                if (h < bestH) { bestH = h; best = cur; }

                moves.clear();
                generateMoves(cur.pos, moves);
                for (Move m : moves) {
                    BlockPos np = new BlockPos(m.x(), m.y(), m.z());
                    long key = np.asLong();
                    double ng = cur.g + m.cost() + dangerCost(m.x(), m.z()) + wallCost(m.x(), m.y(), m.z());
                    Node nb = nodes.get(key);
                    if (nb == null) {
                        nb = new Node(np, cur, ng);
                        nb.f = ng + heuristic(np);
                        nodes.put(key, nb);
                        open.add(new Entry(nb, nb.f));
                    } else if (!nb.closed && ng < nb.g) {
                        nb.g = ng;
                        nb.parent = cur;
                        nb.f = ng + heuristic(np);
                        open.add(new Entry(nb, nb.f));
                    }
                }
            }

            // no complete route within the search limit: head for the closest point found
            if (best != first && bestH < startH - 1.0) return new Plan(Status.PARTIAL, smooth(start, build(best)));
            return new Plan(Status.FAIL, List.of());
        }

        /**
         * A* routes on a grid come out as zig-zags. This skips waypoints whenever a straight, level
         * line between two of them is clear (body-width wide), so the walk is smooth.
         */
        private List<BlockPos> smooth(BlockPos start, List<BlockPos> route) {
            List<BlockPos> out = new ArrayList<>();
            BlockPos from = start;
            int i = 0;
            while (i < route.size()) {
                int best = i;
                for (int j = i + 1; j < route.size() && j <= i + (ride ? 30 : 14); j++) {
                    if (route.get(j).getY() != from.getY() || route.get(j - 1).getY() != from.getY()) break;
                    if (!straightWalk(from, route.get(j))) break;
                    best = j;
                }
                out.add(route.get(best));
                from = route.get(best);
                i = best + 1;
            }
            return out;
        }

        /** True if you can walk in a straight line from a to b (same level): every point along it, body width included, is standable. */
        private boolean straightWalk(BlockPos a, BlockPos b) {
            double ax = a.getX() + 0.5, az = a.getZ() + 0.5, bx = b.getX() + 0.5, bz = b.getZ() + 0.5;
            int steps = (int) Math.ceil(Math.hypot(bx - ax, bz - az) / 0.3);
            int y = a.getY();
            for (int k = 1; k < steps; k++) {
                double t = (double) k / steps;
                double x = ax + (bx - ax) * t, z = az + (bz - az) * t;
                if (dangerCost(MathHelper.floor(x), MathHelper.floor(z)) > 0) return false; // never cut through a danger zone
                for (int sx = -1; sx <= 1; sx += 2) {
                    for (int sz = -1; sz <= 1; sz += 2) {
                        if (!standable(MathHelper.floor(x + sx * 0.3), y, MathHelper.floor(z + sz * 0.3))) return false;
                    }
                }
            }
            return true;
        }

        /** Extra cost for squares near an Alpha (or anything that has hit us), so routes go around them when they can. */
        private double dangerCost(int x, int z) {
            double cost = 0;
            for (double[] zone : avoid) {
                if (Math.hypot(x + 0.5 - zone[0], z + 0.5 - zone[1]) < zone[2]) cost += zone[3];
            }
            return cost;
        }

        private static List<BlockPos> build(Node end) {
            List<BlockPos> out = new ArrayList<>();
            for (Node n = end; n != null && n.parent != null; n = n.parent) out.add(n.pos);
            Collections.reverse(out);
            return out;
        }

        private double heuristic(BlockPos p) {
            double reach = ring ? GOAL_MAX : goalR;
            return Math.max(0.0, Math.hypot(p.getX() + 0.5 - tx, p.getZ() + 0.5 - tz) - reach);
        }

        private boolean isGoal(BlockPos p) {
            long key = p.asLong();
            Boolean cached = goalCache.get(key);
            if (cached != null) return cached;

            double hd = Math.hypot(p.getX() + 0.5 - tx, p.getZ() + 0.5 - tz);
            boolean ok = false;
            if (ring) {
                // a spot a few blocks from the Pokémon, roughly level with it, with nothing in the way
                if (hd >= GOAL_MIN && hd <= GOAL_MAX && Math.abs(p.getY() - ty) <= 3.0) {
                    Vec3d from = new Vec3d(p.getX() + 0.5, p.getY() + 1.62, p.getZ() + 0.5);
                    Vec3d to = new Vec3d(tx, goalEyeY, tz);
                    ok = world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, player)).getType() == HitResult.Type.MISS;
                }
            } else {
                // right next to the point itself
                ok = hd <= goalR && Math.abs(p.getY() - ty) <= (goalR > 5 ? 20.0 : 4.0);
            }
            goalCache.put(key, ok);
            return ok;
        }

        private void generateMoves(BlockPos p, List<Move> out) {
            int x = p.getX(), y = p.getY(), z = p.getZ();

            int[][] cardinals = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : cardinals) {
                int nx = x + d[0], nz = z + d[1];
                if (standable(nx, y, nz)) {
                    out.add(new Move(nx, y, nz, 1.0));                       // walk
                } else if (!passable(nx, y, nz)) {
                    // blocked at foot level: maybe a one-block step up (needs room to jump)
                    if (passable(x, y + 2, z) && standable(nx, y + 1, nz)) {
                        out.add(new Move(nx, y + 1, nz, ride ? 8.0 : 1.6));      // a ridden Pokémon would have to jump: avoid
                    }
                } else if (passable(nx, y + 1, nz)) {
                    // open, but nothing to stand on: maybe a drop of up to three blocks
                    for (int drop = 1; drop <= 3; drop++) {
                        int ny = y - drop;
                        if (standable(nx, ny, nz)) { out.add(new Move(nx, ny, nz, 1.0 + (ride ? 1.2 : 0.4) * drop)); break; }
                        if (!passable(nx, ny, nz)) break;
                    }
                }
            }

            int[][] diagonals = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
            for (int[] d : diagonals) {
                int nx = x + d[0], nz = z + d[1];
                if (standable(nx, y, nz)
                        && passable(nx, y, z) && passable(nx, y + 1, z)
                        && passable(x, y, nz) && passable(x, y + 1, nz)) {
                    out.add(new Move(nx, y, nz, 1.45));                      // walk diagonally (corners must be clear)
                }
            }
        }

        /** Can stand here: feet and head free, solid ground below, not a square we found to be a dead end. */
        private boolean standable(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Boolean cached = standCache.get(key);
            if (cached != null) return cached;
            boolean ok = y > world.getBottomY() + 1 && y < world.getTopY() - 3
                && !blocked.contains(key)
                && passable(x, y, z) && passable(x, y + 1, z) && hasGround(x, y - 1, z);
            if (ok && (margin > 0 || height > 2)) {       // room for something wider / taller than a player
                check:
                for (int ddx = -margin; ddx <= margin; ddx++) {
                    for (int ddz = -margin; ddz <= margin; ddz++) {
                        for (int ddy = 0; ddy < height; ddy++) {
                            if (!passable(x + ddx, y + ddy, z + ddz)) { ok = false; break check; }
                        }
                    }
                }
            }
            if (ok && ride) ok = floorNear(x, y, z);           // not on the edge of a drop
            standCache.put(key, ok);
            return ok;
        }

        /** Free to be in: nothing solid (carpets and the like are fine) and nothing harmful - and, riding, no water or other liquid at all. */
        private boolean passable(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Boolean cached = passCache.get(key);
            if (cached != null) return cached;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = world.getBlockState(pos);
            boolean ok;
            if (dangerous(state)) {
                ok = false;
            } else if (ride && !state.getFluidState().isEmpty()) {
                ok = false;
            } else {
                VoxelShape shape = state.getCollisionShape(world, pos);
                ok = shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.1;
            }
            passCache.put(key, ok);
            return ok;
        }

        /** Riding: there is ground within three blocks below on all four sides (so a spot is not on the edge of a cliff or hole). */
        private boolean floorNear(int x, int y, int z) {
            int r = Math.max(1, margin);
            int[][] dirs = {{r, 0}, {-r, 0}, {0, r}, {0, -r}};
            for (int[] d : dirs) {
                boolean floor = false;
                for (int dy = 1; dy <= 3 && !floor; dy++) {
                    if (hasGround(x + d[0], y - dy, z + d[1])) floor = true;
                }
                if (!floor) return false;
            }
            return true;
        }

        /** Riding: extra cost for squares with walls or trees a few blocks away, so routes keep to open ground. */
        private double wallCost(int x, int y, int z) {
            if (!ride) return 0;
            long key = BlockPos.asLong(x, y, z);
            Double cached = openCache.get(key);
            if (cached != null) return cached;
            int r = margin + 2;
            int[][] dirs = {{r, 0}, {-r, 0}, {0, r}, {0, -r}, {r, r}, {r, -r}, {-r, r}, {-r, -r}};
            int solid = 0;
            for (int[] d : dirs) {
                if (!passable(x + d[0], y + 1, z + d[1])) solid++;
            }
            double cost = solid * 0.6;
            openCache.put(key, cost);
            return cost;
        }

        /** Is there room for the mount (and ground under it, allowing for slopes) at this spot? Used to look ahead while riding. */
        boolean aheadOk(int x, int y, int z, int m) {
            for (int yy = y + 1; yy >= y - 2; yy--) {
                if (!hasGround(x, yy - 1, z)) continue;
                boolean free = true;
                for (int dx = -m; dx <= m && free; dx++) {
                    for (int dz = -m; dz <= m && free; dz++) {
                        for (int dy = 0; dy < height && free; dy++) {
                            if (!passable(x + dx, yy + dy, z + dz)) free = false;
                        }
                    }
                }
                if (free) return true;
            }
            return false;
        }

        /** Solid to stand on, at most a full block high (so not a fence or wall). */
        private boolean hasGround(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = world.getBlockState(pos);
            if (dangerous(state)) return false;
            VoxelShape shape = state.getCollisionShape(world, pos);
            return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) <= 1.0001;
        }

        private static boolean dangerous(BlockState state) {
            return state.getFluidState().isIn(FluidTags.LAVA)
                || state.isIn(BlockTags.FIRE)
                || state.isOf(Blocks.CACTUS)
                || state.isOf(Blocks.MAGMA_BLOCK)
                || state.isOf(Blocks.SWEET_BERRY_BUSH)
                || state.isOf(Blocks.COBWEB)
                || state.isOf(Blocks.POWDER_SNOW);
        }
    }

    // ============================== Aiming ==============================

    private static float[] desiredAngles(ClientPlayerEntity player, Entity t) {
        Vec3d eye = player.getEyePos();
        Vec3d to = new Vec3d(t.getX(), t.getY() + t.getHeight() * 0.5, t.getZ()).subtract(eye);
        double horizontal = Math.sqrt(to.x * to.x + to.z * to.z);
        float yaw = (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(to.y, horizontal));
        return new float[]{yaw, pitch};
    }

    private static void aimAt(ClientPlayerEntity player, Entity t) {
        float[] a = desiredAngles(player, t);
        player.setYaw(MathHelper.lerpAngleDegrees(0.4f, player.getYaw(), a[0]));
        player.setPitch(MathHelper.lerp(0.4f, player.getPitch(), a[1]));
    }

    private static float angleError(ClientPlayerEntity player, Entity t) {
        float[] a = desiredAngles(player, t);
        return Math.max(Math.abs(MathHelper.wrapDegrees(a[0] - player.getYaw())), Math.abs(a[1] - player.getPitch()));
    }

    // ============================== Packet watcher ==============================

    private void installPacketSpy(ClientPlayNetworkHandler handler) {
        spyInstalled = false;
        try {
            ClientConnection conn = findField(handler, ClientConnection.class);
            Channel channel = conn == null ? null : findField(conn, Channel.class);
            if (channel == null) { LOG.warn("RadiantAlert: could not find the network channel"); return; }
            if (channel.pipeline().get(SPY_NAME) != null) channel.pipeline().remove(SPY_NAME);
            channel.pipeline().addBefore("packet_handler", SPY_NAME, new PacketSpy());
            spyInstalled = true;
            LOG.info("RadiantAlert: packet watcher installed");
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not install packet watcher", t);
        }
    }

    /** Sits in the network pipeline, looks at incoming packets, and always passes them on untouched. */
    private class PacketSpy extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            try {
                Info info = null;
                if (msg instanceof CustomPayloadS2CPacket cp) {
                    info = inspectPayload(cp.payload());
                } else if (msg instanceof ParticleS2CPacket pp) {
                    Identifier type = Registries.PARTICLE_TYPE.getId(pp.getParameters().getType());
                    info = new Info("particle:" + type, List.of(), new double[]{pp.getX(), pp.getY(), pp.getZ()}, pp.getCount());
                }
                if (scanning || areaZeroMode) scanPacket(msg, info);
                if (info != null) {
                    boolean rec = recording;
                    boolean wormhole = ALERT_WORMHOLE && matchesWormhole(info);
                    boolean identity = info.id().equals("deltaclient:ultra_portal_state");
                    boolean listen = listening && !info.id().startsWith("particle:") && !isListenNoise(info.id());
                    if (rec || wormhole || identity || listen) {
                        final Info finalInfo = info;
                        MinecraftClient.getInstance().execute(() -> handleInfo(finalInfo, wormhole, identity));
                    }
                }
            } catch (Throwable ignored) {
                // never let our inspection interfere with the game's own packet handling
            }
            super.channelRead(ctx, msg);
        }
    }

    /** Reads the id plus every text / identifier / position value out of a custom packet. */
    private static Info inspectPayload(CustomPayload payload) {
        String id = payload.getId().id().toString();
        List<String> strings = new ArrayList<>();
        double[] pos = null;
        Pokemon pokemonValue = null;   // for party packets
        int slotValue = -1;
        boolean thisPlayersParty = true;
        for (Class<?> k = payload.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(payload);
                    if (v instanceof Pokemon pk) {
                        pokemonValue = pk;
                    } else if (v != null && v.getClass().getName().contains("PartyPosition")) {
                        slotValue = readSlot(v);
                    } else if (v instanceof Boolean flag && f.getName().toLowerCase(Locale.ROOT).contains("player")) {
                        thisPlayersParty = flag;
                    }
                    if (v instanceof Identifier || (v instanceof String s && s.length() <= 600)) {
                        strings.add(f.getName() + "=" + v);
                    } else if (v instanceof Vec3d vec && pos == null) {
                        pos = new double[]{vec.x, vec.y, vec.z};
                    } else if (v instanceof Vec3i vi && pos == null) {
                        pos = new double[]{vi.getX(), vi.getY(), vi.getZ()};
                    }
                } catch (Throwable ignored) {
                    // skip fields we can't read
                }
            }
        }
        capturePartyPacket(id, pokemonValue, slotValue, thisPlayersParty);
        return new Info(id, strings, pos, 0);
    }

    private static boolean matchesWormhole(Info info) {
        return containsAny(info.id() + " " + String.join(" ", info.strings()), WORMHOLE_PACKET_WORDS);
    }

    private void handleInfo(Info info, boolean wormhole, boolean identity) {
        try {
            handleInfoInner(info, wormhole, identity);
        } catch (Throwable t) {
            onTickError(MinecraftClient.getInstance(), "packet", t);
        }
    }

    private void handleInfoInner(Info info, boolean wormhole, boolean identity) {
        if (identity) onIdentityInfo(info);
        if (listening && !info.id().startsWith("particle:") && !isListenNoise(info.id())) {
            listenLog("PACKET " + info.id() + " " + info.strings()
                + (info.pos() == null ? "" : String.format(" pos=%.0f,%.0f,%.0f", info.pos()[0], info.pos()[1], info.pos()[2])));
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        if (recording) record(client, info);
        if (wormhole) onWormholePacket(client, info);
    }

    // ============================== Recording ==============================

    private void toggleRecord(MinecraftClient client) {
        if (client.player == null) return;
        if (recording) {
            recording = false;
            client.player.sendMessage(Text.literal("[RadiantAlert] Recording stopped. Results are in radiantalert-record.txt in your Minecraft folder."), false);
            return;
        }
        if (!spyInstalled) {
            client.player.sendMessage(Text.literal("[RadiantAlert] Packet watcher is not installed (rejoin the server). Check with /radiantalert status."), false);
            return;
        }
        recordSeen.clear();
        recordShown = 0;
        recordWritten = 0;
        recording = true;
        client.player.sendMessage(Text.literal("[RadiantAlert] Recording server packets until you stop it. "
            + "Everything is saved to radiantalert-record.txt in your Minecraft folder; the first " + RECORD_CHAT_LINES
            + " new kinds are also shown here. Run /radiantalert record again to stop."), false);
        writeRecord("---- new recording " + new Date() + " ----");
    }

    private void record(MinecraftClient client, Info info) {
        String key = info.id() + info.strings();
        if (!recordSeen.add(key)) return;
        String line = info.id() + " " + info.strings()
            + (info.pos() == null ? "" : String.format(" pos=%.0f,%.0f,%.0f", info.pos()[0], info.pos()[1], info.pos()[2]))
            + (info.count() > 0 ? " count=" + info.count() : "");
        writeRecord(line);
        if (recordShown++ < RECORD_CHAT_LINES) {
            client.player.sendMessage(Text.literal("[rec] " + line).formatted(Formatting.DARK_AQUA), false);
        }
    }

    private void writeRecord(String line) {
        if (recordWritten++ > RECORD_FILE_LINES) return;
        appendToFile("radiantalert-record.txt", line);
    }

    // ============================== Revives (inside a wormhole) ==============================

    private int lastSentOutSlot = -1;
    private boolean reviveWanted = false;
    private int reviveStage = 0;      // 0 idle, 1 get it into the hand, 2 use it, 3 waiting for the party menu, 4 clicked: waiting to see it work
    private int reviveTicks = 0, reviveSlot = -1, revivePrevSlot = -1, reviveRetries = 0, reviveGuiTicks = 0;
    private long reviveCooldownUntil = 0;

    private static boolean isShoulderSpecies(Pokemon p) {
        String name = p.getSpecies().getName();
        return name.equalsIgnoreCase(HOOPA_SPECIES) || name.equalsIgnoreCase(TERAPAGOS_SPECIES) || name.equalsIgnoreCase(RIDE_SPECIES);
    }

    /** Inventory index of a Max Revive (preferred) or Revive, or -1. */
    private int findReviveSlot(ClientPlayerEntity player) {
        for (String wanted : List.of("cobblemon:max_revive", "cobblemon:revive")) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (s.isEmpty()) continue;
                if (itemIdOf(s).equals(wanted)) return i;
                String name = itemNameOf(s);
                if (name.equalsIgnoreCase(wanted.endsWith("max_revive") ? "max revive" : "revive")) return i;
            }
        }
        return -1;
    }

    /** The party slot of the Pokémon that was sent out, if it has fainted; -1 otherwise. */
    private int faintedSentOutSlot() {
        try {
            List<Pokemon> party = readParty();
            int slot = lastSentOutSlot;
            if (slot < 0) {                                  // unknown: the first Pokémon that isn't a shoulder one
                for (int i = 0; i < party.size(); i++) {
                    Pokemon p = party.get(i);
                    if (p != null && !isShoulderSpecies(p)) { slot = i; break; }
                }
            }
            if (slot < 0 || slot >= party.size() || party.get(slot) == null) return -1;
            return party.get(slot).getCurrentHealth() <= 0 ? slot : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Once a second: inside a wormhole, has the Pokémon we sent out fainted, and do we have a revive for it? */
    private void reviveCheck(MinecraftClient client) {
        reviveWanted = false;
        if (task != Task.WORMHOLE || wStage != WStage.ENCOUNTER || reviveStage != 0 || client.player == null) return;
        long now = System.currentTimeMillis();
        if (now < reviveCooldownUntil) return;
        int slot = faintedSentOutSlot();
        if (slot < 0) return;
        if (findReviveSlot(client.player) < 0) {
            autoLog("REVIVE party slot " + (slot + 1) + " fainted but there is no revive in the inventory");
            reviveCooldownUntil = now + 30000;
            return;
        }
        reviveSlot = slot;
        reviveWanted = true;
    }

    private void reviveTick(MinecraftClient client, ClientPlayerEntity player) {
        reviveTicks++;
        long now = System.currentTimeMillis();
        switch (reviveStage) {
            case 1 -> {                                       // get the revive into your hand
                int item = findReviveSlot(player);
                if (item < 0 || client.interactionManager == null) { endRevive(client, "No revive found."); return; }
                if (revivePrevSlot < 0) revivePrevSlot = player.getInventory().selectedSlot;
                if (item >= 9) {
                    ballSwaps.add(new int[]{item, player.getInventory().selectedSlot}); // put back at the end of the run
                    client.interactionManager.clickSlot(player.playerScreenHandler.syncId, item,
                        player.getInventory().selectedSlot, SlotActionType.SWAP, player);
                } else {
                    player.getInventory().selectedSlot = item;
                }
                autoLog("REVIVE holding " + itemIdOf(player.getMainHandStack()));
                reviveStage = 2;
                reviveTicks = 0;
            }
            case 2 -> {                                       // right-click it: Cobblemon opens its party menu
                if (reviveTicks >= 6 && client.interactionManager != null) {
                    client.interactionManager.interactItem(player, Hand.MAIN_HAND);
                    reviveStage = 3;
                    reviveTicks = 0;
                    reviveGuiTicks = 0;
                }
            }
            case 3 -> {                                       // waiting for the party menu (reviveScreen() handles it)
                if (reviveTicks % 10 == 0 && reviveHealed()) {
                    endRevive(client, "Revived! Sending it out again.");
                    noPokemonTicks = 100;
                    reviveCooldownUntil = now + 5000;
                } else if (reviveTicks > 60) {
                    if (reviveRetries++ < 1) {
                        reviveStage = 2;
                        reviveTicks = 0;
                    } else {
                        reviveCooldownUntil = now + 30000;
                        endRevive(client, "The party menu never opened for the revive - see radiantalert-auto.txt (REVIVE lines).");
                    }
                }
            }
            case 4 -> {                                       // clicked: wait to see it work
                if (reviveHealed()) {
                    endRevive(client, "Revived! Sending it out again.");
                    noPokemonTicks = 100;
                    reviveCooldownUntil = now + 5000;
                } else if (reviveTicks > 80) {
                    if (reviveRetries++ < 1) {          // try the menu once more
                        reviveStage = 2;
                        reviveTicks = 0;
                    } else {
                        reviveCooldownUntil = now + 30000;
                        endRevive(client, "The revive didn't seem to work - see radiantalert-auto.txt (REVIVE and DUMP lines).");
                    }
                }
            }
            default -> { }
        }
    }

    private boolean reviveHealed() {
        try {
            List<Pokemon> party = readParty();
            return reviveSlot >= 0 && reviveSlot < party.size() && party.get(reviveSlot) != null
                && party.get(reviveSlot).getCurrentHealth() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private void endRevive(MinecraftClient client, String message) {
        reviveStage = 0;
        reviveWanted = false;
        reviveGuiTicks = 0;
        if (revivePrevSlot >= 0 && client.player != null) {
            client.player.getInventory().selectedSlot = revivePrevSlot;
        }
        revivePrevSlot = -1;
        autoLog("REVIVE end: " + message);
        say(client, message);
    }

    /** The party menu Cobblemon opens when a revive is used: write down its structure, click the fainted Pokémon, give up after 2 s. */
    private void reviveScreen(MinecraftClient client) {
        reviveGuiTicks++;
        Screen screen = client.currentScreen;
        if (screen == null) { reviveGuiTicks = 0; return; }
        if (reviveGuiTicks == 1) {
            dumpObject("PARTYMENU", screen, 0, Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()), new int[]{0});
        }
        if (reviveGuiTicks == 4 || reviveGuiTicks == 8 || reviveGuiTicks == 12 || reviveGuiTicks == 16) {
            boolean clicked = tryClickPartySlot(screen, reviveSlot);
            autoLog("REVIVE party menu: clicked slot " + (reviveSlot + 1) + " = " + clicked + " (tick " + reviveGuiTicks + ")");
            if (clicked) {
                reviveStage = 4;
                reviveTicks = 0;
                reviveGuiTicks = 0;
                return;
            }
        }
        if (reviveGuiTicks >= 40) {
            reviveGuiTicks = 0;
            client.setScreen(null);
            reviveCooldownUntil = System.currentTimeMillis() + 30000;
            endRevive(client, "Couldn't click the Pokémon in the party menu - see radiantalert-auto.txt (REVIVE and DUMP lines).");
        }
    }

    /** In the menu that asks which Pokémon to use the revive on: find the entry for that Pokémon and press it. */
    private boolean tryClickPartySlot(Screen screen, int slot) {
        try {
            List<Pokemon> party = readParty();
            Pokemon wanted = slot >= 0 && slot < party.size() ? party.get(slot) : null;
            if (wanted == null) return false;
            String species = wanted.getSpecies().getName().toLowerCase(Locale.ROOT);
            String nick = wanted.getNickname() != null ? wanted.getNickname().getString().toLowerCase(Locale.ROOT) : "";

            // 0) a button on the screen whose text is the Pokémon's name
            for (var child : screen.children()) {
                if (!(child instanceof net.minecraft.client.gui.widget.ClickableWidget cw)) continue;
                String text = cw.getMessage().getString().toLowerCase(Locale.ROOT);
                if (text.isEmpty()) continue;
                if (text.contains(species) || (!nick.isEmpty() && text.contains(nick))) {
                    autoLog("REVIVE button with text '" + text + "'");
                    if (pressMenuEntry(screen, cw)) return true;
                }
            }

            List<Object> objects = reachableObjects(screen, 5);

            // 1) the menu entry that holds this very Pokémon
            for (Object o : objects) {
                if (o == screen || !holdsPokemon(o, wanted)) continue;
                autoLog("REVIVE entry holding the Pokémon: " + o.getClass().getName());
                if (pressMenuEntry(screen, o)) return true;
            }
            // 2) an entry whose text mentions the Pokémon (its name)
            for (Object o : objects) {
                if (o == screen) continue;
                if (optionLabel(o).contains(species)) {
                    autoLog("REVIVE entry mentioning '" + species + "': " + o.getClass().getName());
                    if (pressMenuEntry(screen, o)) return true;
                }
            }
            // 3) an entry that knows its party slot number
            for (Object o : objects) {
                if (o == screen || !hasSlotNumber(o, slot)) continue;
                autoLog("REVIVE entry with slot number " + slot + ": " + o.getClass().getName());
                if (pressMenuEntry(screen, o)) return true;
            }
            // 4) a row of clickable things of the same kind - one per Pokémon (or one per fainted Pokémon): take the one in our slot's place
            Map<Class<?>, List<Object>> groups = new LinkedHashMap<>();
            for (Object o : objects) {
                if (o == screen || centerOf(o) == null) continue;
                groups.computeIfAbsent(o.getClass(), k -> new ArrayList<>()).add(o);
            }
            List<Integer> faintedSlots = new ArrayList<>();
            for (int i = 0; i < party.size(); i++) {
                if (party.get(i) != null && party.get(i).getCurrentHealth() <= 0) faintedSlots.add(i);
            }
            StringBuilder seen = new StringBuilder();
            for (Map.Entry<Class<?>, List<Object>> e : groups.entrySet()) {
                List<Object> g = e.getValue();
                seen.append(e.getKey().getSimpleName()).append('x').append(g.size()).append(' ');
                if (g.size() < 2) continue;
                int idx = g.size() == party.size() ? slot : g.size() == faintedSlots.size() ? faintedSlots.indexOf(slot) : -1;
                if (idx < 0 || idx >= g.size()) continue;
                autoLog("REVIVE group " + e.getKey().getName() + " x" + g.size() + ": taking entry " + (idx + 1));
                if (pressMenuEntry(screen, g.get(idx))) return true;
            }
            autoLog("REVIVE nothing matched. Clickable things on the screen: " + seen);
        } catch (Throwable t) {
            autoLog("REVIVE click failed: " + t);
        }
        return false;
    }

    /** Presses a menu entry: with the mouse in its middle if it has a position on screen, otherwise by running its click action. */
    private boolean pressMenuEntry(Screen screen, Object entry) {
        double[] c = centerOf(entry);
        if (c != null) {
            screen.mouseMoved(c[0], c[1]);
            screen.mouseClicked(c[0], c[1], 0);
            screen.mouseReleased(c[0], c[1], 0);
            return true;
        }
        return invokeOptionAction(entry);
    }

    /** Does this object have an int field called slot / index / position that equals the number? */
    private static boolean hasSlotNumber(Object o, int slot) {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            if (k.getName().startsWith("net.minecraft")) break;
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (!(n.contains("slot") || n.contains("index") || n.contains("position"))) continue;
                try {
                    f.setAccessible(true);
                    if (f.getInt(o) == slot) return true;
                } catch (Throwable ignored) {
                    // skip
                }
            }
        }
        return false;
    }

    /** Does this object hold that exact Pokémon in one of its fields (i.e. is it that Pokémon's slot in the menu)? */
    private static boolean holdsPokemon(Object o, Pokemon wanted) {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            if (k.getName().startsWith("net.minecraft")) break;
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == wanted) return true;
                    if (v instanceof Pokemon p && p.getUuid().equals(wanted.getUuid())) return true;
                } catch (Throwable ignored) {
                    // skip
                }
            }
        }
        return false;
    }

    /** The middle of a widget on screen (via its x / y / width / height getters), or null. */
    private static double[] centerOf(Object widget) {
        // a normal widget: ask it directly (looking up "getX" by name does not work on Minecraft's own classes in the real game)
        if (widget instanceof net.minecraft.client.gui.widget.ClickableWidget cw) {
            return new double[]{cw.getX() + cw.getWidth() / 2.0, cw.getY() + cw.getHeight() / 2.0};
        }
        try {
            double x = ((Number) invoke(widget, "getX")).doubleValue();
            double y = ((Number) invoke(widget, "getY")).doubleValue();
            double w = ((Number) invoke(widget, "getWidth")).doubleValue();
            double h = ((Number) invoke(widget, "getHeight")).doubleValue();
            return new double[]{x + w / 2.0, y + h / 2.0};
        } catch (Throwable ignored) {
            // fall through
        }
        // a mod's own object with plain x / y / width / height fields
        double x = numberField(widget, "x");
        double y = numberField(widget, "y");
        double w = numberField(widget, "width");
        double h = numberField(widget, "height");
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(w) || Double.isNaN(h) || w <= 0 || h <= 0) return null;
        return new double[]{x + w / 2.0, y + h / 2.0};
    }

    /** A number stored in a field with this name (searching the class and its parents), or NaN. */
    private static double numberField(Object o, String name) {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                if (Modifier.isStatic(f.getModifiers())) return Double.NaN;
                f.setAccessible(true);
                Object v = f.get(o);
                return v instanceof Number n ? n.doubleValue() : Double.NaN;
            } catch (NoSuchFieldException e) {
                // try the parent
            } catch (Throwable t) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }

    // ============================== Alphas, Paradoxes and clean-ups ==============================

    private static String normalizedName(Pokemon p) {
        return p.getSpecies().getName().toLowerCase(Locale.ROOT).replace(" ", "").replace("-", "");
    }

    /** An Alpha (has the "alpha" aspect) or a Paradox Pokémon: it has to be beaten down in melee before the battle starts. */
    private static boolean isAlphaOrParadox(PokemonEntity e) {
        Pokemon p = e.getPokemon();
        for (String aspect : p.getAspects()) {
            if (aspect.toLowerCase(Locale.ROOT).contains("alpha")) return true;
        }
        return PARADOX_SPECIES.contains(normalizedName(p));
    }

    /** A "will be cleared" warning came in recently and the clean-up hasn't happened yet. */
    private boolean clearWarningActive() {
        return clearWarnAt != 0 && System.currentTimeMillis() - clearWarnAt < 40000;
    }

    /** A battle is on with the Pokémon we are catching: Esc out of the menu, then throw (one throw per turn). */
    private boolean battleCatch() {
        return ubCatch || battleStarted;
    }

    /** Alpha / Paradox: walk up to it and hit it (camera on it) until the battle starts. */
    private void killTick(MinecraftClient client, ClientPlayerEntity player, PokemonEntity current) {
        lookAtPoint(player, current.getX(), current.getY() + current.getHeight() * 0.6, current.getZ(), 0.5f);
        double hd = Math.hypot(current.getX() - player.getX(), current.getZ() - player.getZ());
        if (hd > 2.6) {
            followPath(client, player, current.getPos(), current.getEyeY(), false); // get right next to it
            return;
        }
        releaseKeys(client);
        if (client.interactionManager == null) return;
        if (!weaponReady) {
            weaponReady = equipBestWeapon(client, player);
            return;
        }
        if (player.getAttackCooldownProgress(0.5f) >= 0.95f) {
            client.interactionManager.attackEntity(player, current);
            player.swingHand(Hand.MAIN_HAND);
            attacksDone++;
            if (attacksDone == 1) autoLog("KILL hitting " + targetName);
        }
    }

    /** Pokémon are about to be cleared: get close, aim at it and press R (send out) to start a battle with it. */
    private void battleFirstTick(MinecraftClient client, ClientPlayerEntity player, PokemonEntity current) {
        lookAtPoint(player, current.getX(), current.getEyeY(), current.getZ(), 0.5f);
        double hd = Math.hypot(current.getX() - player.getX(), current.getZ() - player.getZ());
        if (hd > 6.0 || !player.canSee(current)) {
            followPath(client, player, current.getPos(), current.getEyeY(), true);
            return;
        }
        releaseKeys(client);
        if (angleError(player, current) > 6.0f) return;
        if (battleRTicks++ % 60 == 0) {                // now, then every 3 seconds until the battle starts
            int slot = firstHealthyPartySlot();
            lastSentOutSlot = slot;
            autoLog("BATTLE-FIRST pressing R (party slot " + (slot + 1) + ") at " + targetName);
            say(client, "Sending out party slot " + (slot + 1) + " to start a battle with " + targetName + ".");
            trySelectPartySlot(slot);
            pressSendOutKey();
        }
    }

    private static int weaponScore(ItemStack s) {
        if (s.isEmpty()) return 0;
        String id = itemIdOf(s);
        String name = itemNameOf(s).toLowerCase(Locale.ROOT);
        int material = id.contains("netherite") ? 6 : id.contains("diamond") ? 5 : id.contains("iron") ? 4
            : id.contains("stone") ? 3 : id.contains("golden") ? 2 : id.contains("wooden") ? 1 : 0;
        if (id.endsWith("_sword")) return 100 + material;
        if (id.equals("minecraft:mace")) return 98;
        if (id.equals("minecraft:trident")) return 90;
        if (id.endsWith("_axe")) return 80 + material;
        if (name.contains("sword") || name.contains("blade")) return 70;
        return 0;
    }

    /** Puts the best melee weapon in your hand (swapped in from the inventory if needed; put back at the end). */
    private boolean equipBestWeapon(MinecraftClient client, ClientPlayerEntity player) {
        int best = -1;
        int bestScore = 0;
        for (int i = 0; i < 36; i++) {
            int score = weaponScore(player.getInventory().getStack(i));
            if (score > bestScore) { bestScore = score; best = i; }
        }
        if (best < 0) {
            autoLog("KILL no weapon found - hitting with whatever is in hand");
            return true;
        }
        if (catchPrevSlot < 0) catchPrevSlot = player.getInventory().selectedSlot;
        if (best >= 9) {
            ballSwaps.add(new int[]{best, player.getInventory().selectedSlot});
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, best,
                player.getInventory().selectedSlot, SlotActionType.SWAP, player);
        } else {
            player.getInventory().selectedSlot = best;
        }
        autoLog("KILL equipped " + itemIdOf(player.getInventory().getStack(best)) + " (inventory slot " + best + ")");
        return true;
    }

    // ============================== A clear shot ==============================

    /** One of our own Pokémon (not a shoulder one) that is in the way of a throw from you to the target, or null. */
    private PokemonEntity blockerOnLine(MinecraftClient client, ClientPlayerEntity player, Entity target) {
        Vec3d from = player.getEyePos();
        Vec3d to = new Vec3d(target.getX(), target.getY() + target.getHeight() * 0.5, target.getZ());
        Vec3d seg = to.subtract(from);
        double len2 = seg.lengthSquared();
        if (len2 < 1e-6) return null;
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class, player.getBoundingBox().expand(12),
                x -> player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved() && !isShoulderSpecies(x.getPokemon()))) {
            Vec3d c = new Vec3d(pe.getX(), pe.getY() + pe.getHeight() * 0.5, pe.getZ());
            double t = Math.max(0, Math.min(1, c.subtract(from).dotProduct(seg) / len2));
            Vec3d closest = from.add(seg.multiply(t));
            if (closest.distanceTo(c) < pe.getWidth() * 0.5 + 0.7) return pe;
        }
        return null;
    }

    private PokemonEntity nearestOwnPokemon(MinecraftClient client, ClientPlayerEntity player) {
        PokemonEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class, player.getBoundingBox().expand(12),
                x -> player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved() && !isShoulderSpecies(x.getPokemon()))) {
            double d = pe.squaredDistanceTo(player);
            if (d < bestDist) { bestDist = d; best = pe; }
        }
        return best;
    }

    /** Steps sideways (away from the blocker's side) while staying aimed at the target. */
    private void strafeAround(MinecraftClient client, ClientPlayerEntity player, Entity target, PokemonEntity blocker) {
        double fx = target.getX() - player.getX();
        double fz = target.getZ() - player.getZ();
        double len = Math.max(0.001, Math.hypot(fx, fz));
        fx /= len;
        fz /= len;
        double rx = -fz, rz = fx;                                                   // your right-hand side
        double side = (blocker.getX() - player.getX()) * rx + (blocker.getZ() - player.getZ()) * rz; // > 0: blocker is on the right
        boolean goRight = side <= 0;
        client.options.rightKey.setPressed(goRight);
        client.options.leftKey.setPressed(!goRight);
        client.options.forwardKey.setPressed(false);
        keysHeld = true;
    }

    // ============================== Battles ==============================

    /** True if Cobblemon says you are in a battle right now (found by name; false if that can't be read). */
    private static boolean battleActive() {
        try {
            Class<?> c = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            return invoke(c.getField("INSTANCE").get(null), "getBattle") != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** True while the current task needs you to be able to walk or act. */
    private boolean wantsToMove() {
        return (task == Task.CATCH && phase == Phase.READY)
            || (task == Task.WORMHOLE && (wStage == WStage.WALK || wStage == WStage.PUSH))
            || task == Task.HOOPA || task == Task.DOWSE;
    }

    private long lastBattleCheck = 0;

    /** Already in a battle when we need to walk somewhere: end it with /endbattle (at most once every 4 seconds). */
    /**
     * Nothing is going on (for example waiting for a wormhole), but if a battle starts anyway - something attacked us,
     * or a Pokémon was bumped - get out of it: Esc for the battle screen, then /endbattle. Only while an automatic
     * feature is switched on, so a battle you start yourself with everything off is left alone.
     */
    private void idleBattleWatch(MinecraftClient client) {
        if (!(autoCatchEnabled || autoWormholeEnabled || autoCleanEnabled || autoHoopaEnabled || areaZeroMode)) return;
        if (client.player == null || client.world == null) return;
        Screen screen = client.currentScreen;
        if (screen != null) {
            String cls = screen.getClass().getName();
            if (cls.startsWith("com.cobblemon") && cls.toLowerCase(Locale.ROOT).contains("battle")) {
                unblockScreen(client);          // Esc after 3 ticks, /endbattle after 10 (at most every 4 s)
            }
            return;
        }
        lastUnblockClass = "";
        screenOpenTicks = 0;
        endBattleIfNeeded(client);              // no screen, but a battle is still on: /endbattle (checked twice a second)
    }

    private void endBattleIfNeeded(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if (now - lastBattleCheck < 500 || client.player == null) return;
        lastBattleCheck = now;
        if (now - lastEndBattleAt < 4000 || !battleActive()) return;
        lastEndBattleAt = now;
        client.player.networkHandler.sendChatCommand("endbattle");
        autoLog("BATTLE already in a battle while walking: sent /endbattle (task=" + task + ")");
        say(client, "You're in a battle - sending /endbattle so I can walk.");
    }

    // ============================== Menus in the way ==============================

    /**
     * While a task is running and a screen is open: close chat (only if nothing is typed in it) and menus like
     * the inventory or Cobblemon's screens, as if pressing Esc; for a Cobblemon battle screen send /endbattle.
     * Loading screens and the like are left alone. While waiting for the automatic wormhole battle, nothing is touched.
     */
    private String lastUnblockClass = "";

    private void unblockScreen(MinecraftClient client) {
        Screen screen = client.currentScreen;
        if (screen == null) {
            lastUnblockClass = "";
            screenOpenTicks = 0;
            return;
        }
        String cls = screen.getClass().getName();
        if (!cls.equals(lastUnblockClass)) {   // a different kind of screen (some, like the battle one, are re-created all the time)
            lastUnblockClass = cls;
            screenOpenTicks = 0;
        }
        screenOpenTicks++;

        // waiting for the hoppers after the item drop: leave every screen alone so you can use your inventory
        if (task == Task.CLEAN && cStage == CStage.WAITING) return;

        if (task == Task.WORMHOLE && wStage == WStage.ENCOUNTER) {
            // normally the battle screen is left alone; get it out of the way when a revive is needed, or a revive menu is stuck open
            if ((reviveWanted && reviveStage == 0) || (reviveStage == 4 && screenOpenTicks > 30)) dismiss(client, screen, 5);
            return;
        }

        boolean vanilla = cls.startsWith("net.minecraft.");
        boolean cobblemon = cls.startsWith("com.cobblemon");
        boolean battle = cobblemon && cls.toLowerCase(Locale.ROOT).contains("battle");

        if (battle) {
            // Ultra Beast (catching it, or looking for it at the end of a wormhole): only back out of the battle
            // screen - then you can walk around and throw the ball
            // a battle with the Pokémon we are after has started (an Alpha / Paradox beaten down, or going in before a clean-up)
            if (task == Task.CATCH && (killMode || battleFirst) && !battleStarted) {
                battleStarted = true;
                turnReady = false;
                turnWait = 0;
                autoLog("CATCH the battle has started");
                say(client, "The battle has started - backing out of the menu to throw balls.");
            }
            boolean catchBattle = task == Task.CATCH && (ubCatch || battleStarted);
            if (catchBattle) sawBattleScreen = true;
            boolean escOnly = catchBattle || (task == Task.WORMHOLE && wStage == WStage.FINISHED);
            if (escOnly) {
                dismiss(client, screen, 5);
                return;
            }
            boolean mayEnd = task != Task.WORMHOLE || wStage == WStage.WALK || wStage == WStage.PUSH;
            long now = System.currentTimeMillis();
            if (mayEnd && screenOpenTicks >= 10 && now - lastEndBattleAt > 4000 && client.player != null) {
                lastEndBattleAt = now;
                client.player.networkHandler.sendChatCommand("endbattle");
                autoLog("MENU battle screen in the way: sent /endbattle (" + cls + ")");
                say(client, "In a battle - sending /endbattle so I can carry on.");
            }
            if (mayEnd) dismiss(client, screen, 3);   // Esc first to get rid of the battle screen, then /endbattle (above)
            return;
        }

        if (screen instanceof ChatScreen chat) {
            String typed = chatScreenText(chat);
            if (typed == null || typed.isEmpty()) dismiss(client, screen, typed == null ? 60 : 40);
            return;
        }

        // everything else that isn't a loading / connecting screen: inventories, the pause menu, and any screen from a mod
        if (screen instanceof HandledScreen<?> || screen instanceof GameMenuScreen || !vanilla) {
            dismiss(client, screen, 10);
        }
    }

    /** Gets rid of a screen the way a player would: press Esc, then close it, then force it shut (repeating every 1.5 s). */
    private void dismiss(MinecraftClient client, Screen screen, int startTick) {
        if (screenOpenTicks < startTick) return;
        int step = (screenOpenTicks - startTick) % 30;
        String cls = screen.getClass().getName();
        if (step == 0) {
            autoLog("MENU Esc on " + cls);
            screen.keyPressed(256, 1, 0);   // 256 = the Esc key
            screen.keyReleased(256, 1, 0);
        } else if (step == 12) {
            autoLog("MENU close() on " + cls);
            screen.close();
        } else if (step == 24) {
            autoLog("MENU forcing " + cls + " shut");
            client.setScreen(null);
        }
    }

    /** What is typed in the chat box right now (null if it can't be read). */
    private static String chatScreenText(ChatScreen screen) {
        for (Field f : ChatScreen.class.getDeclaredFields()) {
            if (f.getType() != TextFieldWidget.class) continue;
            try {
                f.setAccessible(true);
                Object widget = f.get(screen);
                if (widget instanceof TextFieldWidget field) return field.getText();
            } catch (Throwable ignored) {
                // try the next field
            }
        }
        return null;
    }

    /** Writes the wild Pokémon around you (species @ distance) to the action log, to see what shows up at the end of a wormhole. */
    private void logNearbyPokemon(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        List<String> found = new ArrayList<>();
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class,
                client.player.getBoundingBox().expand(ULTRA_BEAST_SEARCH_RADIUS),
                x -> x.getOwnerUuid() == null && !x.isRemoved())) {
            found.add(pe.getPokemon().getSpecies().getName() + "@" + Math.round(pe.distanceTo(client.player)));
        }
        autoLog("UB CHECK +" + (wTicks / 20) + "s dim=" + client.world.getRegistryKey().getValue()
            + " wild Pokémon nearby: " + found);
    }

    // ============================== Rejoining after a restart ==============================

    /**
     * When the server closes on us (the nightly restart) the game shows a "disconnected" screen. While that screen is
     * up and auto-rejoin is on, try to join the same server again: first after 20 s, then once a minute until it works.
     * Once in, go home a few seconds later. Leaving on purpose (title screen, Disconnect button) is left alone.
     */
    private void rejoinTick(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if (client.world != null && client.player != null) {
            ServerInfo info = client.getCurrentServerEntry();
            if (info != null && info.address != null && !info.address.isBlank()) lastServerAddress = info.address;
            if (!wasInGame) {
                wasInGame = true;
                if (rejoinAttempts > 0) {                      // this is the rejoin working
                    autoLog("REJOIN back in the game after " + rejoinAttempts + " attempt(s)");
                    say(client, "Rejoined the server - going home in a few seconds.");
                    rejoinHomeAtMs = now + REJOIN_HOME_DELAY_MS;
                    homeCooldownUntil = rejoinHomeAtMs + 15000;   // nothing else starts meanwhile
                    rejoinAttempts = 0;
                }
            }
            if (rejoinHomeAtMs != 0 && now >= rejoinHomeAtMs && client.currentScreen == null) {
                rejoinHomeAtMs = 0;
                sendHome(client);
            }
            return;
        }

        if (!(client.currentScreen instanceof DisconnectedScreen)) return;   // not kicked: a normal load, or you left on purpose

        if (wasInGame) {                                   // we have just been thrown out
            wasInGame = false;
            nextRejoinAt = now + REJOIN_FIRST_DELAY_MS;
            rejoinHomeAtMs = 0;
            pendingWormhole = null;
            pendingRecallAtMs = 0;
            pendingHomeAtMs = 0;
            try {
                noHomeOnStop = true;
                abortCurrent(client, "Disconnected.");
            } catch (Throwable t) {
                task = Task.IDLE;
            }
            noHomeOnStop = false;
            ubCatch = false;
            killMode = false;
            battleFirst = false;
            battleStarted = false;
            autoLog("REJOIN disconnected from " + lastServerAddress + (autoRejoinEnabled ? " - will try to rejoin" : " (auto-rejoin is off)"));
        }
        if (!autoRejoinEnabled || now < nextRejoinAt) return;

        nextRejoinAt = now + REJOIN_INTERVAL_MS;
        rejoinAttempts++;
        autoLog("REJOIN attempt " + rejoinAttempts + " to " + lastServerAddress);
        try {
            ServerAddress address = ServerAddress.parse(lastServerAddress);
            ServerInfo info = new ServerInfo("Cobblemon Delta", lastServerAddress, ServerInfo.ServerType.OTHER);
            ConnectScreen.connect(new TitleScreen(), client, address, info, false, null);
        } catch (Throwable t) {
            autoLog("REJOIN could not start: " + t);
        }
    }

    // ============================== Switching modes ==============================

    /**
     * A clean slate: every automatic feature off and whatever is going on cancelled (without any trip home).
     * /radiantalert stop uses it, and so do areazero and ultraspace before they switch on their own set - so
     * running one while the other is active replaces it completely.
     */
    private static Path areaZeroLastFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-areazero.txt");
    }

    private void saveAreaZeroLast() {
        try {
            Files.writeString(areaZeroLastFile(), areaZeroLast + "\n");
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the Area Zero mode", e);
        }
    }

    private void loadAreaZeroLast() {
        try {
            Path f = areaZeroLastFile();
            if (!Files.exists(f)) return;
            List<String> lines = Files.readAllLines(f);
            if (!lines.isEmpty() && lines.get(0).trim().equalsIgnoreCase("still")) areaZeroLast = "still";
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved Area Zero mode", t);
        }
    }

    /** /radiantalert areazero [go|still]: go rides around looking for dowsing spots, still sits still until one shows up; both run to it. */
    private void startAreaZero(MinecraftClient c, boolean still) {
        resetAllFeatures(c, "Switching to Area Zero.");        // whatever was running (e.g. Ultra Space mode) is stopped first
        areaZeroMode = true;
        areaZeroStill = still;
        areaZeroLast = still ? "still" : "go";
        saveAreaZeroLast();
        autoCatchEnabled = false;                              // no radiant / shiny catching in Area Zero
        autoCleanEnabled = true;
        say(c, "Area Zero mode ON (" + (still ? "still: I sit still until a dowsing spot shows up, then run to it"
            : "go: I ride around until I find a dowsing spot, then run to it") + "; everything else is off, no catching). "
            + "After a clean-up I warp back with /" + warpCommand() + ". Stop with /radiantalert stop.");
    }

    private void resetAllFeatures(MinecraftClient c, String why) {
        areaZeroMode = false;
        rewardState = 0;
        rewardQueue.clear();
        cellsPending = false;
        coresPending = 0;
        areaZeroStill = false;
        autoCatchEnabled = false;
        autoWormholeEnabled = false;
        autoCleanEnabled = false;
        autoHoopaEnabled = false;
        autoRejoinEnabled = false;
        pendingWormhole = null;
        dowseStarted = false;
        dowseGoal = null;
        scanExact = null;
        scanEstimate = null;
        scanBarActive = false;
        scanBars.clear();
        scanExacts.clear();
        scanActiveBar = null;
        scanSamples = new ArrayList<>();
        hoopaDueAt = 0;
        retryKind = RetryKind.NONE;
        retryAt = 0;
        retryAttempts = 0;
        pendingRecallAtMs = 0;
        pendingHomeAtMs = 0;
        rejoinHomeAtMs = 0;
        ubCatch = false;
        hoopaReturn = false;
        noHomeOnStop = true;
        try {
            abortCurrent(c, why);
        } finally {
            noHomeOnStop = false;
        }
        if (c.player != null) restoreSwaps(c);
        autoLog("MODE reset: " + why);
    }

    // ============================== Scan (Area Zero dowsing spawn spot) ==============================
    //
    // What the scans showed:
    //  - A dowsing spawn spot is a ONE-TIME random spot: once you reach it (the bar goes away and you are paid out) it is gone and
    //    the next one is somewhere else. So nothing about a spot is remembered.
    //  - The server only sends the spot's coordinates inside the cobblemon:dowsing particle packet, and only when you are within
    //    about 20 blocks. A search of every packet and every entity found them nowhere else.
    //  - Before that the only information is the "getting closer" boss bar (appears within about 98 blocks of the spot; progress
    //    0.1, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 1.0 as you get closer).
    // So the pointer aims at the actual spawn spot (the particle position) and nothing else. The bar is shown as warmer / colder.
    // A rough position worked out from the bar is still computed, but only for the log (to measure how good it is against the
    // real spawn spot); set SCAN_POINT_AT_BAR_ESTIMATE to true to point at it as well.

    private volatile boolean scanning = false;
    private static final String SCAN_FILE = "radiantalert-scan.txt";
    private static final int SCAN_MAX_LINES = 5000;
    private static final boolean SCAN_POINT_AT_BAR_ESTIMATE = true;
    /**
     * The bar's levels and the distance range (in blocks) each is shown over, measured against the real spawn spots of four
     * different spots: the level changes at about 77, 66, 55.5, 47.8, 36.7, 18 and 3.5 blocks.
     */
    private static final double[] SCAN_LEVELS = {0.1, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 1.0};
    private static final double[] SCAN_OUTER = {100, 77, 66, 55.5, 47.8, 36.7, 18, 3.5};
    private static final double[] SCAN_INNER = {77, 66, 55.5, 47.8, 36.7, 18, 3.5, 0};

    private static int scanLevelIndex(double progress) {
        for (int i = 0; i < SCAN_LEVELS.length; i++) {
            if (Math.abs(SCAN_LEVELS[i] - progress) < 0.02) return i;
        }
        return -1;
    }

    private long scanActiveSince = 0;
    private long scanStart = 0, scanLastSnapAt = 0, scanFoundAt = 0, scanTrendAt = 0, scanLastEstimateAt = 0, scanLastDowsingLogAt = 0, scanExactSeenAt = 0;
    private int scanLines = 0;
    private final Map<String, Long> scanLastLogged = new HashMap<>();      // main thread only
    private final Map<String, int[]> scanCounts = new LinkedHashMap<>();   // main thread only
    private final Map<String, ScanBar> scanBars = new HashMap<>();         // main thread only
    private List<double[]> scanSamples = new ArrayList<>();                // the closest bar's readings {x, z, bar progress, 1 = edge of range, boundary}
    private ScanBar scanActiveBar = null;                                  // several dowsing bars can exist at once: only the closest one is used
    private final Map<String, double[]> scanExacts = new HashMap<>();      // every spawn spot whose particle has been seen {x, y, z, last seen}
    private Vec3d scanExact = null;                                        // the real spawn spot, from the dowsing particle
    private Vec3d scanEstimate = null;                                     // a rough spot from the bar (log only unless SCAN_POINT_AT_BAR_ESTIMATE)
    private double scanEstimateErr = 0;
    private double scanBarProgress = -1, scanBarPrevProgress = -1;
    private String scanBarColor = "";
    private boolean scanBarActive = false;
    private static final Pattern SCAN_UUID = Pattern.compile("\\{([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\s");
    private static final Pattern SCAN_BAR_ADD = Pattern.compile("^\"(.*)\" f([0-9.E-]+) ([A-Z_]+) ([A-Z_0-9]+)\\b.*$");
    private static final Pattern SCAN_BAR_NAME = Pattern.compile("^\"(.*)\"$");
    private static final Pattern SCAN_BAR_PROGRESS = Pattern.compile("^f([0-9.E-]+)$");
    private static final Pattern SCAN_BAR_STYLE = Pattern.compile("^([A-Z_]+) ([A-Z_0-9]+)$");

    private static final class ScanBar {
        String name = "";
        double progress = 1.0;
        String color = "";
        long addedAt = 0;
        boolean dowsing = false;      // the "getting closer" bar: its name is empty or only exclamation marks
        final List<double[]> samples = new ArrayList<>();   // this bar's own readings
        Vec3d estimate = null;                              // where this bar's spot is (from its readings)
        double estimateErr = 0;
        double prevProgress = -1;
        long trendAt = 0;
        long lastEstimateAt = 0;
        boolean ignored = false;      // its spot cannot be reached: never chosen
    }

    private void scanLog(String line) {
        if (!scanning || scanLines++ > SCAN_MAX_LINES) return;
        appendToFile(SCAN_FILE, String.format("[+%.2fs] %s", (System.currentTimeMillis() - scanStart) / 1000.0, line));
    }

    private void scanSay(MinecraftClient client, String message) {
        if (scanning) say(client, message);
    }

    private static String xyz(Vec3d v) {
        return String.format("%.1f, %.1f, %.1f", v.x, v.y, v.z);
    }

    /** /radiantalert scan: start or stop looking for the dowsing spawn spot. */
    private void toggleScan(MinecraftClient client) {
        if (!scanning) {
            scanCounts.clear();
            scanLastLogged.clear();
            scanBars.clear();
            scanExacts.clear();
            scanActiveBar = null;
            scanSamples = new ArrayList<>();
            scanExact = null;
            scanEstimate = null;
            scanEstimateErr = 0;
            scanBarProgress = -1;
            scanBarPrevProgress = -1;
            scanBarColor = "";
            scanBarActive = false;
            scanLines = 0;
            scanFoundAt = 0;
            scanTrendAt = 0;
            scanLastSnapAt = 0;
            scanLastEstimateAt = 0;
            scanLastDowsingLogAt = 0;
            scanExactSeenAt = 0;
            scanStart = System.currentTimeMillis();
            appendToFile(SCAN_FILE, "---- new scan " + new Date() + " ----");
            appendToFile(SCAN_FILE, "START " + contextString(client));
            scanning = true;
            say(client, "Scanning for the dowsing spawn spot. Ride around Area Zero: the bar is shown above your hotbar as warmer / colder, and "
                + "once you are within about 20 blocks the spawn spot shows up and I point at its exact coordinates. Run /radiantalert scan "
                + "again to stop; the log is " + SCAN_FILE + ".");
            return;
        }
        scanning = false;
        appendToFile(SCAN_FILE, "---- SUMMARY ----");
        List<Map.Entry<String, int[]>> sorted = new ArrayList<>(scanCounts.entrySet());
        sorted.sort((x, y) -> Integer.compare(y.getValue()[0], x.getValue()[0]));
        for (int i = 0; i < Math.min(30, sorted.size()); i++) {
            appendToFile(SCAN_FILE, "x" + sorted.get(i).getValue()[0] + "  " + sorted.get(i).getKey());
        }
        appendToFile(SCAN_FILE, "SPAWN SPOT " + (scanExact == null ? "never seen" : xyz(scanExact)));
        if (!areaZeroMode) {
            scanExact = null;
            scanEstimate = null;
        }
        say(client, "Scan stopped. Send me " + SCAN_FILE + " from your Minecraft folder.");
    }

    /** A one-line description of an object's values (numbers, text, vectors), going a couple of levels into Minecraft's own classes. */
    private static String describeObject(Object o, int depth) {
        StringBuilder sb = new StringBuilder();
        describeInto(sb, o, depth);
        return sb.length() > 400 ? sb.substring(0, 400) + "..." : sb.toString();
    }

    private static void describeInto(StringBuilder sb, Object o, int depth) {
        if (o == null) return;
        if (o instanceof Text t) { sb.append('"').append(t.getString()).append('"'); return; }
        if (o instanceof Float || o instanceof Double) { sb.append('f').append(o); return; }
        if (o instanceof Number) { sb.append('i').append(o); return; }
        if (o instanceof Boolean || o instanceof CharSequence || o instanceof UUID || o instanceof Enum<?>) { sb.append(o); return; }
        String cn = o.getClass().getName();
        if (cn.startsWith("org.joml.")) { sb.append(o); return; }
        if (depth < 0 || !cn.startsWith("net.minecraft.")) return;
        sb.append(o.getClass().getSimpleName()).append('{');
        boolean first = true;
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == null) continue;
                    int before = sb.length();
                    if (!first) sb.append(' ');
                    int mark = sb.length();
                    describeInto(sb, v, depth - 1);
                    if (sb.length() == mark) { sb.setLength(before); continue; }
                    first = false;
                } catch (Throwable ignored) {
                    // skip this field
                }
            }
        }
        sb.append('}');
    }

    /** Runs on the network thread: pick out what a scan cares about and hand it to the main thread. */
    private void scanPacket(Object msg, Info info) {
        if (msg instanceof CustomPayloadS2CPacket cps && areaZeroMode
                && cps.payload().getId().id().toString().equals("cobblemon:ride_stamina_update")) {
            readStaminaPacket(cps.payload());
        }
        String kind = null;
        String key = null;
        String text = null;
        double[] pos = null;
        if (msg instanceof BossBarS2CPacket bb) {
            kind = "BOSSBAR";
            text = describeObject(bb, 3);
            key = "bossbar";
        } else if (msg instanceof OverlayMessageS2CPacket om) {
            kind = "ACTIONBAR";
            text = describeObject(om, 1);
            key = text;
        } else if (msg instanceof TitleS2CPacket || msg instanceof SubtitleS2CPacket) {
            kind = "TITLE";
            text = describeObject(msg, 1);
            key = text;
        } else if (info != null && info.id().equals("cobblemon:spawn_snowstorm_particle")
                && String.join(" | ", info.strings()).contains("dowsing")) {
            kind = "DOWSING";
            key = "dowsing";
            text = "dowsing";
            pos = info.pos();
        }
        if (kind == null) return;
        final String k = kind, ke = key, t = text;
        final double[] p = pos;
        MinecraftClient.getInstance().execute(() -> {
            try {
                scanRecord(k, ke, t, p);
            } catch (Throwable ex) {
                scanLog("ERROR in scan: " + ex);
            }
        });
    }

    /** The ridden Pokémon's stamina (0..1), from the ride_stamina_update packet: sprinting uses it up. */
    private void readStaminaPacket(Object payload) {
        try {
            StringBuilder dump = new StringBuilder();
            double chosen = Double.NaN;
            double firstFloat = Double.NaN;
            for (Class<?> k = payload.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    Object v = f.get(payload);
                    dump.append(f.getName()).append('=').append(v).append(' ');
                    if (v instanceof Number n && !(v instanceof Integer) && !(v instanceof Long)) {
                        if (Double.isNaN(firstFloat)) firstFloat = n.doubleValue();
                        if (f.getName().toLowerCase(Locale.ROOT).contains("stamina")) chosen = n.doubleValue();
                    }
                }
            }
            double v = !Double.isNaN(chosen) ? chosen : firstFloat;
            if (!Double.isNaN(v)) {
                mountStamina = v > 1.5 ? v / 100.0 : v;
                mountStaminaAt = System.currentTimeMillis();
            }
            if (staminaLogs++ < 8) {
                final String text = dump + "-> " + v;
                MinecraftClient.getInstance().execute(() -> autoLog("STAMINA packet: " + text));
            }
        } catch (Throwable ignored) {
            // not readable
        }
    }

    /** Main thread: handle one thing the server sent. */
    private void scanRecord(String kind, String key, String text, double[] pos) {
        if (!scanning && !areaZeroMode) return;
        MinecraftClient client = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        scanCounts.computeIfAbsent(kind + " " + (key.length() > 120 ? key.substring(0, 120) : key), x -> new int[1])[0]++;
        switch (kind) {
            case "DOWSING" -> scanDowsing(client, pos, now);
            case "BOSSBAR" -> scanBarEvent(client, text, now);
            default -> {                              // action bar / title text
                Long last = scanLastLogged.get(kind + key);
                if (last == null || now - last > 300) {
                    scanLastLogged.put(kind + key, now);
                    scanLog(kind + " " + text);
                }
            }
        }
    }

    /** The dowsing particle itself: this is the actual spawn spot. With two spots about, each is remembered; the closest is used. */
    private void scanDowsing(MinecraftClient client, double[] pos, long now) {
        if (pos == null) return;
        String key = null;
        for (Map.Entry<String, double[]> en : scanExacts.entrySet()) {            // the particle's position jitters a little: still the same spot
            double[] ex = en.getValue();
            if (Math.hypot(ex[0] - pos[0], ex[2] - pos[2]) < 2.5 && Math.abs(ex[1] - pos[1]) < 4) { key = en.getKey(); break; }
        }
        boolean isNew = key == null;
        if (key == null) key = Math.round(pos[0]) + "," + Math.round(pos[1]) + "," + Math.round(pos[2]);
        scanExacts.put(key, new double[]{pos[0], pos[1], pos[2], now});
        Vec3d spot = new Vec3d(pos[0], pos[1], pos[2]);
        String dist = client.player == null ? "" : String.format(" (%.1f blocks away)", client.player.getPos().distanceTo(spot));
        if (isNew) {
            autoLog("DOWSE a spawn spot is at " + xyz(spot) + dist + " (" + scanExacts.size() + " known now)");
            scanLog("DOWSING spawn spot " + xyz(spot) + dist);
            ScanBar active = scanActiveBar;
            if (scanExacts.size() == 1 && active != null) {
                scanLog("The rough position from the bar was " + (active.estimate == null ? "not worked out yet"
                    : String.format("%.1f blocks off", Math.hypot(active.estimate.x - spot.x, active.estimate.z - spot.z))));
                for (double[] smp : active.samples) {          // what each bar level really meant at this spawn spot
                    scanLog(String.format("CAL progress=%.2f%s distance=%.1f", smp[2], smp[3] > 0 ? " (edge of range)" : "",
                        Math.hypot(smp[0] - spot.x, smp[1] - spot.z)));
                }
            }
        }
        scanPickExact(client, now);
    }

    /** The spawn spot to go for: the closest one whose particle was seen lately, and it keeps to it unless another is clearly closer. */
    private void scanPickExact(MinecraftClient client, long now) {
        if (client.player == null) return;
        Vec3d pp = client.player.getPos();
        // a spot that has stopped sending particles while we are close is gone
        scanExacts.values().removeIf(e -> (now - e[3] > 6000 && Math.hypot(pp.x - e[0], pp.z - e[2]) < 15) || now - e[3] > 40000
            || isIgnoredSpot(e[0], e[2]));
        double[] best = null;
        double bestD = Double.MAX_VALUE;
        double[] cur = null;
        for (double[] e : scanExacts.values()) {
            double d = Math.hypot(pp.x - e[0], pp.z - e[2]);
            if (d < bestD) { bestD = d; best = e; }
            if (scanExact != null && Math.hypot(e[0] - scanExact.x, e[2] - scanExact.z) < 1.0) cur = e;
        }
        double[] chosen = cur != null ? cur : best;                   // the spot we are going for stays the one, even if another is closer
        Vec3d old = scanExact;
        scanExact = chosen == null ? null : new Vec3d(chosen[0], chosen[1], chosen[2]);
        if (chosen != null) scanExactSeenAt = (long) chosen[3];
        if (scanExact != null && (old == null || old.distanceTo(scanExact) > 1.0) && scanExacts.size() > 1) {
            autoLog("DOWSE " + scanExacts.size() + " spawn spots about - going for the closest: " + xyz(scanExact));
        }
    }

    /** The distances (blocks from its spot) that each bar level stands for, as measured: {from, to}. */
    private static double[] barBand(double progress) {
        if (progress >= 0.95) return new double[]{0, 3.5};
        if (progress >= 0.75) return new double[]{3.5, 18};
        if (progress >= 0.65) return new double[]{18, 36.7};
        if (progress >= 0.55) return new double[]{36.7, 47.8};
        if (progress >= 0.45) return new double[]{47.8, 55.5};
        if (progress >= 0.35) return new double[]{55.5, 66};
        if (progress >= 0.2) return new double[]{66, 77};
        return new double[]{77, 98};
    }

    /** A bar went while its spot was still some way off: that spot has vanished. Forget the particle position that belongs to it. */
    private void scanForgetSpotOfBar(MinecraftClient client, ScanBar bar, boolean wasActive, long now) {
        double[] smp = bar.samples.isEmpty() ? null : bar.samples.get(bar.samples.size() - 1);   // {x, z, level, ...} where we last read it
        double[] band = barBand(bar.progress);
        double mid = (band[0] + band[1]) / 2;
        double[] pick = null;
        double pickScore = Double.MAX_VALUE;
        for (double[] e : scanExacts.values()) {
            boolean current = scanExact != null && Math.hypot(e[0] - scanExact.x, e[2] - scanExact.z) < 1.0;
            double score = Double.MAX_VALUE;
            if (wasActive && current) {
                score = -1;                                                  // the one we were chasing
            } else if (smp != null) {                                        // the one whose distance from where we read the bar fits its level
                double d = Math.hypot(smp[0] - e[0], smp[1] - e[2]);
                if (d >= band[0] - 8 && d <= band[1] + 8) score = Math.abs(d - mid);
            }
            if (score < pickScore) {
                pickScore = score;
                pick = e;
            }
        }
        if (pick == null || pickScore == Double.MAX_VALUE) {
            if (wasActive) scanExact = null;
            return;
        }
        final double[] gone = pick;
        dIgnoredSpots.add(new double[]{gone[0], gone[2], now + 180000});       // stale particles of it are not taken for a new spot
        scanExacts.values().removeIf(e -> Math.hypot(e[0] - gone[0], e[2] - gone[2]) < 3);
        autoLog("DOWSE the spot at " + xyz(new Vec3d(gone[0], gone[1], gone[2])) + " has vanished - forgetting it");
        if (scanExact != null && Math.hypot(scanExact.x - gone[0], scanExact.z - gone[2]) < 3) scanExact = null;
    }

    /** Several dowsing bars can exist at once (one per spot within range): only the closest one - the highest level - is used. */
    private void scanSelectActive() {
        ScanBar best = null;
        long nowSel = System.currentTimeMillis();
        boolean settled = scanActiveBar != null && nowSel - scanActiveSince > 2500;       // (bars that appear together get a moment to show their real levels)
        if (settled && scanActiveBar.dowsing && !scanActiveBar.ignored && scanBars.containsValue(scanActiveBar)) {
            best = scanActiveBar;                                     // already working on one: stay with it, even if another gets closer
        } else {
            for (ScanBar b : scanBars.values()) {
                if (!b.dowsing || b.ignored) continue;
                if (best == null || b.progress > best.progress + 1e-9
                        || (Math.abs(b.progress - best.progress) < 1e-9 && b.addedAt < best.addedAt)) best = b;
            }
        }
        if (best != scanActiveBar) scanActiveSince = nowSel;
        scanActiveBar = best;
        if (best == null) {
            scanBarActive = false;
            scanBarProgress = -1;
            scanBarPrevProgress = -1;
            scanEstimate = null;
            return;
        }
        scanBarActive = true;
        scanSamples = best.samples;
        scanEstimate = best.estimate;
        scanEstimateErr = best.estimateErr;
        scanBarProgress = best.progress;
        scanBarPrevProgress = best.prevProgress;
        scanTrendAt = best.trendAt;
        scanBarColor = best.color;
    }

    /** One boss bar packet (as text): keep track of the dowsing bars - each one's level is how close you are to its spot. */
    private void scanBarEvent(MinecraftClient client, String text, long now) {
        Matcher um = SCAN_UUID.matcher(text);
        if (!um.find()) { scanLog("BAR (could not read) " + text); return; }
        String id = um.group(1);
        String rest = text.substring(um.end());
        String body = rest.endsWith("}") ? rest.substring(0, rest.length() - 1) : rest;
        int open = body.indexOf('{');
        int close = body.lastIndexOf('}');
        if (open < 0 || close < open) { scanLog("BAR (could not read) " + text); return; }
        String inner = body.substring(open + 1, close);
        String shortId = id.substring(0, 8);
        ScanBar bar = scanBars.computeIfAbsent(id, k -> new ScanBar());
        Matcher m;
        if (inner.isEmpty()) {                                              // removed
            boolean was = bar.dowsing;
            boolean wasActive = bar == scanActiveBar;
            double lastP = bar.progress;
            double life = (now - bar.addedAt) / 1000.0;
            scanBars.remove(id);
            if (!was) return;
            // Reached: it went away close to the spot (level 0.8 or more = within about 18 blocks) - and, if a spawn spot is known,
            // while we really are next to one. Any other bar that goes while it still showed more than the lowest level (the spot
            // was within about 77 blocks) is a spot that has vanished: someone else took it, or it ran out. At the lowest level it
            // is only that we went out of range (about 98 blocks from the spot).
            Vec3d pp0 = client.player == null ? null : client.player.getPos();
            boolean exactNear = false;
            if (pp0 != null) {
                for (double[] e : scanExacts.values()) {
                    if (Math.hypot(pp0.x - e[0], pp0.z - e[2]) < 8 && Math.abs(pp0.y - e[1]) < 9) exactNear = true;
                }
            }
            boolean reached = lastP >= 0.8 && (scanExacts.isEmpty() || exactNear);
            boolean vanished = !reached && lastP > 0.15;
            scanLog(String.format("BAR %s removed after %.1fs %s", shortId, life,
                reached ? "- you reached the spot" : vanished ? "- its spot has vanished" : "- you went out of range (about 98 blocks from the spot)"));
            autoLog("DOWSE a bar is gone: " + (reached ? "reached the spot" : vanished ? "the spot has vanished (taken by someone else?)" : "out of range")
                + (wasActive ? "" : " [not the one we were following]"));
            if (reached) {
                scanFoundAt = now;                                          // the spot is used up: forget its particle position(s)
                if (pp0 != null) {                                          // how close it really has to be (for the numbers)
                    double[] near = null;
                    double nd = 1e9;
                    for (double[] e : scanExacts.values()) {
                        double dd = Math.hypot(Math.hypot(pp0.x - e[0], pp0.z - e[2]), pp0.y - e[1]);
                        if (dd < nd) { nd = dd; near = e; }
                    }
                    if (near != null) {
                        autoLog(String.format(Locale.ROOT, "DOWSE spot picked up: you %.1f,%.1f,%.1f spot %.1f,%.1f,%.1f horizontal %.1f vertical %.1f straight line %.1f",
                            pp0.x, pp0.y, pp0.z, near[0], near[1], near[2], Math.hypot(pp0.x - near[0], pp0.z - near[2]), near[1] - pp0.y, nd));
                    }
                }
                if (pp0 != null) scanExacts.values().removeIf(e -> Math.hypot(pp0.x - e[0], pp0.z - e[2]) < 9);
                scanSay(client, "The bar is gone - you've reached the spot.");
            } else if (vanished) {
                scanForgetSpotOfBar(client, bar, wasActive, now);
            }
            scanSelectActive();
            scanPickExact(client, now);
        } else if ((m = SCAN_BAR_ADD.matcher(inner)).matches()) {          // added: name, progress, colour, style
            bar.name = m.group(1);
            bar.color = m.group(3);
            bar.addedAt = now;
            bar.dowsing = bar.name.matches("!{0,3}");
            bar.progress = 0;                                               // the 1.0 in this packet is only a placeholder; the real level follows at once
            scanLog("BAR " + shortId + " added name=\"" + bar.name + "\" colour=" + bar.color + (bar.dowsing ? " (a dowsing bar)" : ""));
            if (bar.dowsing) {
                bar.samples.clear();                                        // a new run: forget this bar's old readings
                bar.estimate = null;
                bar.prevProgress = -1;
                scanFoundAt = 0;
                int count = 0;
                for (ScanBar b : scanBars.values()) if (b.dowsing) count++;
                autoLog("DOWSE a dowsing bar appeared (" + count + " bar(s) now)");
                scanSelectActive();
            }
        } else if ((m = SCAN_BAR_NAME.matcher(inner)).matches()) {          // name changed
            bar.name = m.group(1);
            if (bar.name.matches("!{1,3}")) {
                if (!bar.dowsing && bar.addedAt == 0) bar.addedAt = now;
                bar.dowsing = true;
                scanSelectActive();
            }
            scanLog("BAR " + shortId + " name=\"" + bar.name + "\"");
        } else if ((m = SCAN_BAR_PROGRESS.matcher(inner)).matches()) {      // progress changed: a reading
            double old = bar.progress;
            bar.progress = Double.parseDouble(m.group(1));
            if (bar.dowsing) {
                scanAddSample(client, bar, old, bar.progress, now);
                scanSelectActive();
                String trend = old <= 0 ? "" : bar.progress > old ? " warmer" : bar.progress < old ? " colder" : "";
                String at = client.player == null ? "" : String.format(" | you at %.1f, %.1f, %.1f", client.player.getX(), client.player.getY(), client.player.getZ());
                scanLog(String.format("BAR %s progress=%.2f%s colour=%s name=\"%s\"%s%s", shortId, bar.progress, trend, bar.color, bar.name, at,
                    bar == scanActiveBar ? " (closest)" : ""));
            }
        } else if ((m = SCAN_BAR_STYLE.matcher(inner)).matches()) {         // colour / style changed
            bar.color = m.group(1);
            if (bar.dowsing) scanSelectActive();
            scanLog("BAR " + shortId + " colour=" + bar.color + " style=" + m.group(2));
        }
    }

    /** One reading of one bar together with where you stood: one distance ring around that bar's spot. A change of level is a precise one. */
    private void scanAddSample(MinecraftClient client, ScanBar bar, double oldProgress, double progress, long now) {
        if (client.player == null) return;
        double px = client.player.getX();
        double pz = client.player.getZ();
        double boundary = 0;
        if (Math.abs(progress - oldProgress) > 1e-9) {
            if (oldProgress > 0) {
                int ia = scanLevelIndex(oldProgress);
                int ib = scanLevelIndex(progress);
                if (ia >= 0 && ib >= 0 && Math.abs(ia - ib) == 1) boundary = SCAN_INNER[Math.min(ia, ib)];
                bar.prevProgress = oldProgress;
            }
            bar.trendAt = now;
        }
        List<double[]> list = bar.samples;
        if (oldProgress <= 0 && list.isEmpty() && Math.abs(progress - 0.1) < 1e-9) {     // first level is the lowest: it appeared as we came into range, about 98 blocks from the spot
            list.add(new double[]{px, pz, 0.1, 1, 0});
        }
        double[] last = list.isEmpty() ? null : list.get(list.size() - 1);
        if (boundary > 0 || last == null || last[2] != progress || Math.hypot(last[0] - px, last[1] - pz) > 3) {
            list.add(new double[]{px, pz, progress, 0, boundary});
            if (list.size() > 80) list.remove(1);                          // keep the first one: the edge of the range
        }
        if (now - bar.lastEstimateAt > 700) {                              // keep working it out: every new reading sharpens it
            bar.lastEstimateAt = now;
            scanEstimateFromBar(client, bar);
        }
    }

    /** How far a reading is from what it should be at this distance (0 = fits). A reading taken the moment the level changed is a thin ring. */
    private static double scanBandCost(double[] sample, double d) {
        double e;
        if (sample[3] > 0) {                                              // appeared / went away: about 98 blocks
            e = Math.abs(d - 98) - 5;
        } else if (sample.length > 4 && sample[4] > 0) {                  // the level just changed: we are at that boundary
            e = Math.abs(d - sample[4]) - 4;
        } else {
            int i = scanLevelIndex(sample[2]);
            double lo;
            double hi;
            if (i >= 0) {
                lo = SCAN_INNER[i];
                hi = SCAN_OUTER[i];
            } else {                                                      // a level not seen yet: about 110 * (1 - progress)
                double c = 110 * (1 - sample[2]);
                lo = c - 8;
                hi = c + 8;
            }
            e = d < lo ? lo - d - 4 : d > hi ? d - hi - 4 : -1;
        }
        return e > 0 ? e * e : 0;
    }

    private static double scanCostAt(List<double[]> samples, double x, double z) {
        double cost = 0;
        for (double[] smp : samples) cost += scanBandCost(smp, Math.hypot(smp[0] - x, smp[1] - z));
        return cost;
    }

    private static double[] scanMean(List<double[]> pts) {
        double sx = 0;
        double sz = 0;
        for (double[] q : pts) { sx += q[0]; sz += q[1]; }
        return new double[]{sx / pts.size(), sz / pts.size()};
    }

    /**
     * Works out where the spot is from the distance rings the bar readings give. Every point near where the bar first appeared
     * is scored against all the readings; the best-fitting points are the answer. The rings of a few readings can cross in two
     * places (mirror images across your path): then it waits for more readings, or keeps to the one nearest the last estimate.
     */
    private void scanEstimateFromBar(MinecraftClient client, ScanBar bar) {
        List<double[]> samples = bar.samples;
        if (samples.size() < 2 || client.player == null) return;
        double ox = samples.get(0)[0];
        double oz = samples.get(0)[1];
        final double radius = 125;
        final double step = 3;
        int n = (int) (2 * radius / step) + 1;
        double[] cost = new double[n * n];
        double minCost = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                double c = scanCostAt(samples, ox - radius + i * step, oz - radius + j * step);
                cost[i * n + j] = c;
                if (c < minCost) minCost = c;
            }
        }
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (cost[i * n + j] <= minCost + 2.0) pts.add(new double[]{ox - radius + i * step, oz - radius + j * step});
            }
        }
        if (pts.isEmpty()) { bar.estimate = null; return; }

        // one lobe or two?
        double[] p0 = pts.get(0);
        double[] p1 = p0;
        double far = -1;
        for (double[] q : pts) {
            double d = Math.hypot(q[0] - p0[0], q[1] - p0[1]);
            if (d > far) { far = d; p1 = q; }
        }
        double ax = p0[0];
        double az = p0[1];
        double bx = p1[0];
        double bz = p1[1];
        List<double[]> la = new ArrayList<>();
        List<double[]> lb = new ArrayList<>();
        for (int it = 0; it < 4; it++) {
            la.clear();
            lb.clear();
            for (double[] q : pts) {
                if (Math.hypot(q[0] - ax, q[1] - az) <= Math.hypot(q[0] - bx, q[1] - bz)) la.add(q);
                else lb.add(q);
            }
            if (!la.isEmpty()) { double[] m = scanMean(la); ax = m[0]; az = m[1]; }
            if (!lb.isEmpty()) { double[] m = scanMean(lb); bx = m[0]; bz = m[1]; }
        }
        List<double[]> chosen = pts;
        boolean twoLobes = !la.isEmpty() && !lb.isEmpty() && Math.hypot(ax - bx, az - bz) > 22
            && Math.min(la.size(), lb.size()) >= 0.12 * pts.size();
        if (twoLobes) {
            if (bar.estimate == null) return;                               // cannot tell which yet
            chosen = Math.hypot(ax - bar.estimate.x, az - bar.estimate.z) <= Math.hypot(bx - bar.estimate.x, bz - bar.estimate.z) ? la : lb;
        }
        double[] mean = scanMean(chosen);
        double var = 0;
        for (double[] q : chosen) var += (q[0] - mean[0]) * (q[0] - mean[0]) + (q[1] - mean[1]) * (q[1] - mean[1]);
        double spread = Math.sqrt(var / chosen.size());
        if (spread > 40) { bar.estimate = null; return; }                  // still too many places fit: no estimate (and never a stale one)
        Vec3d old = bar.estimate;
        bar.estimate = new Vec3d(mean[0], client.player.getY(), mean[1]);
        bar.estimateErr = spread;
        if (old == null || Math.hypot(old.x - mean[0], old.z - mean[1]) > 8) {
            autoLog(String.format("DOWSE estimate from the bar %s (spread %.0f blocks, %d reading(s)%s)", xyz(bar.estimate), spread,
                samples.size(), twoLobes ? ", two places fit - kept the one nearest the last estimate" : ""));
            scanLog(String.format("ESTIMATE from the bar %s (spread %.0f blocks, %d reading(s))", xyz(bar.estimate), spread, samples.size()));
        }
    }

    private static String scanTurnWords(float diff) {
        float a = Math.abs(diff);
        String side = diff < 0 ? "left" : "right";
        if (a < 15) return "straight ahead";
        if (a < 60) return "slightly " + side;
        if (a < 120) return side;
        if (a < 165) return "behind you, " + side;
        return "behind you";
    }

    /** Every tick while scanning: point at the spawn spot above the hotbar and write a short snapshot now and then. */
    private void scanTick(MinecraftClient client) {
        if (client.player == null) return;
        long now = System.currentTimeMillis();
        if (scanFoundAt != 0 && now - scanFoundAt > 4000) scanFoundAt = 0;
        scanPickExact(client, now);                                         // the closest spawn spot (spots that stop sending particles while close are dropped)
        Vec3d target = scanExact != null ? scanExact : (SCAN_POINT_AT_BAR_ESTIMATE ? scanEstimate : null);
        String barText = "";
        if (scanBarActive && scanBarProgress >= 0) {
            String trend = now - scanTrendAt < 4000 && scanBarPrevProgress >= 0
                ? (scanBarProgress > scanBarPrevProgress ? ", warmer" : ", colder") : "";
            barText = String.format("  [bar %.1f %s%s]", scanBarProgress, scanBarColor.toLowerCase(Locale.ROOT), trend);
        }
        if (scanning && target != null) {
            double dx = target.x - client.player.getX();
            double dz = target.z - client.player.getZ();
            double dy = target.y - client.player.getY();
            double dist = client.player.getPos().distanceTo(target);
            float bearing = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float diff = MathHelper.wrapDegrees(bearing - client.player.getYaw());
            String what = scanExact != null ? "Spawn spot" : String.format("Rough spot (+-%.0f)", Math.max(scanEstimateErr, 5));
            client.inGameHud.setOverlayMessage(Text.literal(String.format("%s %.0f, %.0f, %.0f - %.0f blocks, %s (height %+.0f)%s",
                what, target.x, target.y, target.z, dist, scanTurnWords(diff), dy, barText)).formatted(Formatting.GREEN), false);
        } else if (scanning && !barText.isEmpty()) {
            client.inGameHud.setOverlayMessage(Text.literal("Dowsing" + barText + " - keep riding, the spawn spot shows up within about 20 blocks")
                .formatted(Formatting.YELLOW), false);
        }
        if (now - scanLastSnapAt >= 2000 && (target != null || scanBarActive)) {
            scanLastSnapAt = now;
            scanLog(String.format("SNAP you at %.1f, %.1f, %.1f | bar %s | spawn spot %s | rough %s", client.player.getX(), client.player.getY(),
                client.player.getZ(), scanBarProgress < 0 ? "none" : String.format("%.2f", scanBarProgress),
                scanExact == null ? "none" : xyz(scanExact), scanEstimate == null ? "none" : xyz(scanEstimate)));
        }
    }

    /**
     * Route planner for a ridden Pokémon. It works from the real blocks around it: a square is only usable if there is solid
     * ground under it, room for the mount all round it (a few blocks each side) and above it, no water or other liquid at all
     * near it, and ground under the sides too (so no edges). Squares next to trees and walls cost extra, so routes keep to open
     * ground. The route is searched all the way to the goal, so it goes round things instead of into them.
     */
    private static final class RideNav {
        record Result(int status, List<BlockPos> nodes) { }      // 0 = complete route, 1 = part of the way, 2 = none, 3 = already there

        private static final class N {
            final int x, y, z;
            final double g, f;
            final N parent;
            N(int x, int y, int z, double g, double f, N parent) {
                this.x = x; this.y = y; this.z = z; this.g = g; this.f = f; this.parent = parent;
            }
        }

        private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        private final ClientWorld world;
        private final int margin, height;
        private final List<double[]> avoid;
        private final Set<Long> blocked;
        private final Map<Long, Byte> kindCache = new HashMap<>();
        private final Map<Long, Boolean> nodeCache = new HashMap<>();
        private final Map<Long, Double> softCache = new HashMap<>();
        long budgetMs = 250;                                          // a search never takes longer than this (no long stalls)
        boolean startNotFound = false, startSnappedUp = false, exhausted = false;      // the mount is standing somewhere tight / down in a hole

        RideNav(ClientWorld world, int margin, int height, List<double[]> avoid, Set<Long> blocked) {
            this.world = world;
            this.margin = margin;
            this.height = height;
            this.avoid = avoid;
            this.blocked = blocked;
        }

        /** 0 = free to be in, 1 = solid ground (a full block), 2 = water / lava / fire / anything harmful, 3 = solid but not ground (fences...). */
        private byte kind(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Byte cached = kindCache.get(key);
            if (cached != null) return cached;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = world.getBlockState(pos);
            byte k;
            if (Pathfinder.dangerous(state) || !state.getFluidState().isEmpty()) {
                k = 2;
            } else {
                VoxelShape shape = state.getCollisionShape(world, pos);
                if (shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.1) k = 0;
                else if (shape.getMax(Direction.Axis.Y) <= 1.0001) k = 1;
                else k = 3;
            }
            kindCache.put(key, k);
            return k;
        }

        private final Map<Long, Boolean> wideCache = new HashMap<>();

        /** Can the mount be here (feet in this square)? */
        private boolean nodeOk(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Boolean cached = nodeCache.get(key);
            if (cached != null) return cached;
            boolean ok = nodeOkM(x, y, z, margin);
            nodeCache.put(key, ok);
            return ok;
        }

        /** The same with one block more room all round: used for steps up (hills), where a wide mount needs more space. */
        private boolean nodeOkWide(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Boolean cached = wideCache.get(key);
            if (cached != null) return cached;
            boolean ok = nodeOkM(x, y, z, margin + 1);
            wideCache.put(key, ok);
            return ok;
        }

        /**
         * A mount's body is a wide box that rests on the highest ground under it: so on a slope it is the uphill side that carries
         * it. A square is usable at this height if the ground carries the box at its edge or middle, and everything the box fills
         * (m blocks each side, the full height) is free.
         */
        private boolean nodeOkM(int x, int y, int z, int m) {
            boolean ok = !blocked.contains(BlockPos.asLong(x, y, z));
            if (ok) {                                                   // carried by ground somewhere under the box, not hanging over a hole
                boolean supported = false;
                for (int dx = -m; dx <= m && !supported; dx++) {
                    for (int dz = -m; dz <= m && !supported; dz++) {
                        if (kind(x + dx, y - 1, z + dz) == 1) supported = true;
                    }
                }
                boolean under = false;
                for (int dy = 1; dy <= 3 && !under; dy++) {
                    if (kind(x, y - dy, z) == 1) under = true;
                }
                ok = supported && under;
            }
            for (int dx = -m; dx <= m && ok; dx++) {
                for (int dz = -m; dz <= m && ok; dz++) {
                    for (int dy = 0; dy < height && ok; dy++) {
                        if (kind(x + dx, y + dy, z + dz) != 0) ok = false;
                    }
                }
            }
            int wr = m + 1;                                            // no water close by (keeps off shores), nothing harmful underneath
            for (int dx = -wr; dx <= wr && ok; dx++) {
                for (int dz = -wr; dz <= wr && ok; dz++) {
                    if (kind(x + dx, y - 1, z + dz) == 2 || kind(x + dx, y, z + dz) == 2) ok = false;
                }
            }
            int[][] sides = {{m + 1, 0}, {-(m + 1), 0}, {0, m + 1}, {0, -(m + 1)}};
            for (int[] d : sides) {                                    // ground close below on all four sides: not at the edge of a drop
                if (!ok) break;
                boolean floor = false;
                for (int dy = 0; dy <= 3 && !floor; dy++) {
                    if (kind(x + d[0], y - 1 - dy, z + d[1]) == 1) floor = true;
                }
                if (!floor) ok = false;
            }
            return ok;
        }

        /** Extra cost for squares near trees / walls (a few blocks away) and for squares near wild Pokémon. */
        private double soft(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Double cached = softCache.get(key);
            if (cached != null) return cached;
            int r = margin + 2;
            int[][] dirs = {{r, 0}, {-r, 0}, {0, r}, {0, -r}, {r, r}, {r, -r}, {-r, r}, {-r, -r}};
            int solid = 0;
            for (int[] d : dirs) {
                if (kind(x + d[0], y + 1, z + d[1]) != 0) solid++;
            }
            int r1 = margin + 1;                                       // squares right next to the room the mount needs cost more
            int[][] nearDirs = {{r1, 0}, {-r1, 0}, {0, r1}, {0, -r1}, {r1, r1}, {r1, -r1}, {-r1, r1}, {-r1, -r1}};
            int nearSolid = 0;
            for (int[] d : nearDirs) {
                if (kind(x + d[0], y + 1, z + d[1]) != 0 || kind(x + d[0], y, z + d[1]) != 0) nearSolid++;
            }
            double cost = solid * 1.3 + nearSolid * 3.2;                // (well clear of walls, trees and steps: it is wide and fast)
            for (double[] zone : avoid) {
                if (Math.hypot(x + 0.5 - zone[0], z + 0.5 - zone[1]) < zone[2] * 2.2) cost += zone[3] * 1.5;   // (a wider berth for Alphas and the like)
            }
            softCache.put(key, cost);
            return cost;
        }

        private boolean transitFree(int x, int y, int z) {
            for (int dy = 0; dy < height; dy++) {
                if (kind(x, y + dy, z) != 0) return false;
            }
            return true;
        }

        /** Where the route starts: the mount's square, or the nearest usable one if it is standing somewhere tight. */
        private int[] findStart(int sx, int sy, int sz) {
            if (nodeOk(sx, sy, sz)) return new int[]{sx, sy, sz};
            for (int r = 1; r <= 5; r++) {
                int[] best = null;
                double bestD = Double.MAX_VALUE;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        for (int dy = 1; dy >= -2; dy--) {
                            if (nodeOk(sx + dx, sy + dy, sz + dz)) {
                                double d = dx * dx + dz * dz + dy * dy;
                                if (d < bestD) { bestD = d; best = new int[]{sx + dx, sy + dy, sz + dz}; }
                                break;
                            }
                        }
                    }
                }
                if (best != null) return best;
            }
            return null;
        }

        Result search(Vec3d startPos, Vec3d goal, double goalR, int maxNodes) {
            int sy0 = MathHelper.floor(startPos.y + 0.05);
            int[] start = findStart(MathHelper.floor(startPos.x), sy0, MathHelper.floor(startPos.z));
            startNotFound = start == null;
            startSnappedUp = start != null && start[1] > sy0;           // the nearest usable square is higher than where it stands: it is in a hole
            exhausted = false;
            if (start == null) return new Result(2, List.of());
            double gx = goal.x;
            double gz = goal.z;
            double gy = goal.y;
            boolean far = goalR > 5;
            double h0 = Math.max(0, Math.hypot(start[0] + 0.5 - gx, start[2] + 0.5 - gz) - goalR);
            PriorityQueue<N> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
            Map<Long, Double> bestG = new HashMap<>();
            N first = new N(start[0], start[1], start[2], 0, 1.4 * h0, null);
            open.add(first);
            bestG.put(BlockPos.asLong(start[0], start[1], start[2]), 0.0);
            N best = first;
            double bestH = Math.hypot(first.x + 0.5 - gx, first.z + 0.5 - gz);
            double startH = bestH;
            int expanded = 0;
            long t0 = System.currentTimeMillis();
            while (!open.isEmpty() && expanded < maxNodes) {
                if ((expanded & 127) == 0 && System.currentTimeMillis() - t0 > budgetMs) break;
                N cur = open.poll();
                Double known = bestG.get(BlockPos.asLong(cur.x, cur.y, cur.z));
                if (known != null && cur.g > known + 1e-9) continue;
                expanded++;
                double hd = Math.hypot(cur.x + 0.5 - gx, cur.z + 0.5 - gz);
                if (hd <= goalR && Math.abs(cur.y - gy) <= (far ? 25 : 12)) {      // (a spot can be well below the ground it is on)
                    return new Result(cur.parent == null ? 3 : 0, simplify(build(cur)));
                }
                if (hd < bestH) { bestH = hd; best = cur; }
                for (int[] d : DIRS) {
                    int nx = cur.x + d[0];
                    int nz = cur.z + d[1];
                    boolean diag = d[0] != 0 && d[1] != 0;
                    if (diag && !(nodeOk(cur.x + d[0], cur.y, cur.z) && nodeOk(cur.x, cur.y, cur.z + d[1]))) continue;   // no cutting corners
                    int ny;
                    double extra = 0;
                    if (nodeOk(nx, cur.y, nz)) {
                        ny = cur.y;
                    } else if (kind(cur.x, cur.y + height, cur.z) == 0 && nodeOk(nx, cur.y + 1, nz) && nodeOkWide(nx, cur.y + 1, nz)) {
                        ny = cur.y + 1;                                   // a step up (a hill): needs more room, and costs more
                        extra = 3;
                    } else {
                        ny = Integer.MIN_VALUE;
                        for (int drop = 1; drop <= 3; drop++) {
                            if (nodeOk(nx, cur.y - drop, nz) && transitFree(nx, cur.y, nz)) { ny = cur.y - drop; extra = 1.5 * drop; break; }
                        }
                        if (ny == Integer.MIN_VALUE) continue;
                    }
                    double ng = cur.g + (diag ? 1.414 : 1.0) + extra + soft(nx, ny, nz);
                    long nk = BlockPos.asLong(nx, ny, nz);
                    Double kg = bestG.get(nk);
                    if (kg != null && kg <= ng) continue;
                    bestG.put(nk, ng);
                    double nh = Math.max(0, Math.hypot(nx + 0.5 - gx, nz + 0.5 - gz) - goalR);
                    open.add(new N(nx, ny, nz, ng, ng + 1.4 * nh, cur));
                }
            }
            exhausted = open.isEmpty() && expanded < maxNodes;           // every square that can be reached was tried: it really is out of reach
            if (best != first && startH - bestH > 12) return new Result(1, simplify(build(best)));   // not all the way, but clearly closer
            return new Result(2, List.of());
        }

        private static List<BlockPos> build(N end) {
            List<BlockPos> out = new ArrayList<>();
            for (N n = end; n != null; n = n.parent) out.add(new BlockPos(n.x, n.y, n.z));
            Collections.reverse(out);
            return out;
        }

        /** Keeps only the points where the route has to turn: a straight stretch is kept as one segment if the mount fits all along it. */
        private List<BlockPos> simplify(List<BlockPos> raw) {
            if (raw.size() <= 2) return raw;
            List<BlockPos> out = new ArrayList<>();
            out.add(raw.get(0));
            int i = 0;
            while (i < raw.size() - 1) {
                int furthest = i + 1;
                for (int j = i + 1; j < raw.size() && j <= i + 40; j++) {
                    if (raw.get(j).getY() != raw.get(i).getY()) break;
                    if (!segmentClear(raw.get(i), raw.get(j))) break;
                    furthest = j;
                }
                out.add(raw.get(furthest));
                i = furthest;
            }
            return out;
        }

        private boolean segmentClear(BlockPos a, BlockPos b) {
            double ax = a.getX() + 0.5;
            double az = a.getZ() + 0.5;
            double len = Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
            int steps = Math.max(1, (int) Math.ceil(len / 0.5));
            for (int k = 0; k <= steps; k++) {
                double t = (double) k / steps;
                int cx = MathHelper.floor(ax + (b.getX() + 0.5 - ax) * t);
                int cz = MathHelper.floor(az + (b.getZ() + 0.5 - az) * t);
                if (!nodeOk(cx, a.getY(), cz)) return false;
            }
            return true;
        }
    }

    private static boolean solidCell(ClientWorld world, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos);
        return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) > 0.1;
    }

    /**
     * Degrees to turn (positive = right) to keep away from walls, trees or water-side blocks that are close at either side of
     * where the mount is heading: A / D cannot be used, so it moves across by turning a little the other way.
     */
    private float dowseSideBias(MinecraftClient client, Vec3d base, float bodyYaw) {
        double yaw = Math.toRadians(bodyYaw);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = -Math.cos(yaw);                                 // the right-hand side
        double rz = -Math.sin(yaw);
        int y0 = MathHelper.floor(base.y + 0.05);
        double leftScore = 0;
        double rightScore = 0;
        double[] ahead = {0.0, 2.0, 4.0};
        double[] aheadW = {1.0, 0.8, 0.5};
        double[] side = {1.5, 2.3};
        double[] sideW = {1.0, 0.5};
        for (int a = 0; a < ahead.length; a++) {
            for (int sIdx = 0; sIdx < side.length; sIdx++) {
                double w = aheadW[a] * sideW[sIdx];
                int rxI = MathHelper.floor(base.x + fx * ahead[a] + rx * side[sIdx]);
                int rzI = MathHelper.floor(base.z + fz * ahead[a] + rz * side[sIdx]);
                int lxI = MathHelper.floor(base.x + fx * ahead[a] - rx * side[sIdx]);
                int lzI = MathHelper.floor(base.z + fz * ahead[a] - rz * side[sIdx]);
                if (solidCell(client.world, rxI, y0, rzI) || solidCell(client.world, rxI, y0 + 1, rzI)) rightScore += w;
                if (solidCell(client.world, lxI, y0, lzI) || solidCell(client.world, lxI, y0 + 1, lzI)) leftScore += w;
            }
        }
        double diff = leftScore - rightScore;
        if (leftScore > 0.7 && rightScore > 0.7 && Math.abs(diff) < 0.9) diff = 0;      // squeezed evenly from both sides: stay in the middle, ignore both
        if (Math.abs(diff) < 0.35) diff = 0;
        double target = MathHelper.clamp(10.0 * diff, -12.0, 12.0);
        dSideBias = dSideBias * 0.9 + target * 0.1;                                  // smoothed, so it never flicks left and right
        return (float) dSideBias;
    }

    // ============================== Wonder trade ==============================
    //
    // /radiantalert wt: every 7.5 minutes it looks at the party, picks a Pokémon that is not shiny, radiant, legendary, mythical (nor an
    // Ultra Beast, a Paradox or the Ursaluna the hunt rides), sends /wt, clicks that Pokémon's button (a piece of paper: found by the
    // Pokémon's name in its tooltip / properties, or by position), and then clicks the tick on the next page.
    // /radiantalert wt test does everything except clicking the tick. Everything it sees is written to radiantalert-auto.txt ("WT ...").
    // Optional radiantalert-wt.txt in the config folder:  slots=10,11,12,19,20,21  (the container slot numbers of the six buttons) and
    // tick=31 (the slot number of the tick), if the automatic search ever picks wrongly.

    private static final long WT_INTERVAL_MS = 450_000L;       // 7.5 minutes
    private volatile boolean wtEnabled = false;
    private volatile boolean wtTestRequested = false;
    private boolean wtTest = false;
    private int wtStage = 0;                                   // 0 nothing, 1 waiting for the menu, 2 waiting for the confirm page, 3 tick clicked
    private long wtNextAt = 0, wtStageAt = 0, wtOpenedAt = 0, wtRetryAt = 0;
    private int wtParty = -1, wtOccurrence = 0;
    private String wtSpecies = "", wtHow = "", wtSig1 = "";
    private UUID wtUuid = null;
    private boolean wtNameMatched = false;

    private void wtToggle(MinecraftClient client) {
        wtEnabled = !wtEnabled;
        if (wtEnabled) {
            wtNextAt = 0;
            wtRetryAt = 0;
            say(client, "Wonder trade ON: one Pokémon (not shiny, radiant, legendary or mythical) every 7.5 minutes, the first one now. "
                + "Run it again to stop, or /radiantalert wt test to try it without clicking the tick.");
        } else {
            wtCancel(client);
            say(client, "Wonder trade OFF.");
        }
    }

    private void wtStartTest(MinecraftClient client) {
        wtTestRequested = true;
        say(client, "Wonder trade TEST: I'll send /wt, click a Pokémon's button and find the tick - but NOT click the tick.");
    }

    private void wtCancel(MinecraftClient client) {
        if (wtStage != 0 && client.player != null && client.currentScreen instanceof HandledScreen<?>) client.player.closeHandledScreen();
        wtStage = 0;
        wtTestRequested = false;
    }

    private void wtAbort(MinecraftClient client, String why) {
        autoLog("WT stopped: " + why);
        if (client.player != null && client.currentScreen instanceof HandledScreen<?>) client.player.closeHandledScreen();
        wtStage = 0;
        wtRetryAt = System.currentTimeMillis() + 120000;       // try again in 2 minutes
        say(client, "Wonder trade" + (wtTest ? " test" : "") + ": " + why + " (details in radiantalert-auto.txt)");
    }

    private boolean inCobblemonBattle() {
        try {
            Class<?> c = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            Object inst = c.getField("INSTANCE").get(null);
            return c.getMethod("getBattle").invoke(inst) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The labels of a Pokémon (legendary, mythical, ...); null if they cannot be read. */
    private static Set<String> pokemonLabels(Pokemon p) {
        Set<String> out = new HashSet<>();
        boolean known = false;
        for (String getter : new String[]{"getForm", "getSpecies"}) {
            try {
                Object holder = Pokemon.class.getMethod(getter).invoke(p);
                Object labels = holder.getClass().getMethod("getLabels").invoke(holder);
                if (labels instanceof Iterable<?> it) {
                    known = true;
                    for (Object o : it) out.add(String.valueOf(o).toLowerCase(Locale.ROOT));
                }
            } catch (Throwable ignored) {
                // try the next one
            }
        }
        for (String m : new String[]{"isLegendary", "isMythical", "isUltraBeast"}) {
            try {
                Object r = Pokemon.class.getMethod(m).invoke(p);
                known = true;
                if (Boolean.TRUE.equals(r)) out.add(m.substring(2).toLowerCase(Locale.ROOT));
            } catch (Throwable ignored) {
                // not there in this version
            }
        }
        return known ? out : null;
    }

    /** null if this Pokémon may be wonder traded, otherwise why not. */
    private String wtReason(Pokemon p) {
        try {
            if (p.getShiny()) return "shiny";
            if (hasAspect(p, "radiant")) return "radiant";
            if (p.getSpecies().getName().toLowerCase(Locale.ROOT).contains(RIDE_SPECIES)) return "needed for riding";
            Set<String> labels = pokemonLabels(p);
            if (labels == null) return "its legendary / mythical labels could not be read";
            for (String l : labels) {
                if (l.contains("legendary")) return "legendary";
                if (l.contains("mythical")) return "mythical";
                if (l.contains("ultra")) return "ultra beast";
                if (l.contains("paradox")) return "paradox";
            }
            return null;
        } catch (Throwable t) {
            return "could not be checked";
        }
    }

    private List<Slot> wtSlots(HandledScreen<?> hs, ClientPlayerEntity player) {
        List<Slot> out = new ArrayList<>();
        for (Slot sl : hs.getScreenHandler().slots) {
            if (sl.inventory == player.getInventory()) continue;          // only the menu, not your own inventory
            if (!sl.getStack().isEmpty()) out.add(sl);
        }
        out.sort(java.util.Comparator.comparingInt((Slot a) -> a.y).thenComparingInt(a -> a.x));
        return out;
    }

    /** Everything readable about an item: its tooltip (name and lore), its custom data ("properties") and custom model data. */
    private String wtText(ItemStack st, MinecraftClient c) {
        StringBuilder sb = new StringBuilder();
        try {
            for (Text t : st.getTooltip(Item.TooltipContext.DEFAULT, c.player, TooltipType.BASIC)) sb.append(t.getString()).append(" | ");
        } catch (Throwable e) {
            sb.append(st.getName().getString()).append(" | ");
        }
        try {
            sb.append(" data=").append(st.get(DataComponentTypes.CUSTOM_DATA));
            sb.append(" model=").append(st.get(DataComponentTypes.CUSTOM_MODEL_DATA));
        } catch (Throwable ignored) {
            // no such component
        }
        return sb.toString();
    }

    private void wtDump(String label, HandledScreen<?> hs, List<Slot> slots, MinecraftClient c) {
        autoLog("WT " + label + ": screen=" + hs.getClass().getSimpleName() + " title=\"" + hs.getTitle().getString()
            + "\" syncId=" + hs.getScreenHandler().syncId + " items=" + slots.size());
        int n = 0;
        for (Slot sl : slots) {
            if (n++ >= 70) break;
            String t = wtText(sl.getStack(), c).replace('\n', ' ');
            if (t.length() > 260) t = t.substring(0, 260) + "...";
            autoLog("WT   slot " + hs.getScreenHandler().slots.indexOf(sl) + " (x=" + sl.x + ", y=" + sl.y + ") " + itemIdOf(sl.getStack()) + " x" + sl.getStack().getCount() + " : " + t);
        }
    }

    private String wtSignature(List<Slot> slots, HandledScreen<?> hs, MinecraftClient c) {
        StringBuilder sb = new StringBuilder();
        sb.append(hs.getScreenHandler().syncId).append(';');
        for (Slot sl : slots) sb.append(hs.getScreenHandler().slots.indexOf(sl)).append(':').append(wtText(sl.getStack(), c).hashCode()).append(',');
        return sb.toString();
    }

    private int[] wtOverride(String key) {
        try {
            Path f = FabricLoader.getInstance().getConfigDir().resolve("radiantalert-wt.txt");
            if (!Files.exists(f)) return null;
            for (String line : Files.readAllLines(f)) {
                String l = line.trim();
                if (!l.toLowerCase(Locale.ROOT).startsWith(key + "=")) continue;
                String[] parts = l.substring(key.length() + 1).split(",");
                int[] out = new int[parts.length];
                for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i].trim());
                return out;
            }
        } catch (Throwable t) {
            autoLog("WT could not read radiantalert-wt.txt: " + t);
        }
        return null;
    }

    /** The button of the chosen Pokémon: set in radiantalert-wt.txt, else the paper whose tooltip names the species, else by position. */
    private Slot wtFindButton(HandledScreen<?> hs, List<Slot> slots, MinecraftClient c) {
        wtNameMatched = false;
        int[] fixed = wtOverride("slots");
        if (fixed != null && wtParty < fixed.length) {
            for (Slot sl : slots) {
                if (hs.getScreenHandler().slots.indexOf(sl) == fixed[wtParty]) {
                    wtHow = "radiantalert-wt.txt";
                    return sl;
                }
            }
        }
        String sp = wtSpecies.toLowerCase(Locale.ROOT);
        List<Slot> named = new ArrayList<>();
        for (Slot sl : slots) {
            if (wtText(sl.getStack(), c).toLowerCase(Locale.ROOT).contains(sp)) named.add(sl);
        }
        if (named.size() > wtOccurrence) {                           // (the second Ralts of the party is the second paper that names Ralts)
            wtNameMatched = true;
            wtHow = "by its name";
            return named.get(wtOccurrence);
        }
        List<Slot> papers = new ArrayList<>();
        for (Slot sl : slots) {
            if (itemIdOf(sl.getStack()).toString().endsWith("paper")) papers.add(sl);
        }
        if (papers.size() > wtParty) {
            wtHow = "by position (no paper names " + wtSpecies + ")";
            return papers.get(wtParty);
        }
        return null;
    }

    /** The tick on the confirm page: set in radiantalert-wt.txt, else the one clear "confirm / tick / green" item that is not a cancel / cross. */
    private Slot wtFindTick(HandledScreen<?> hs, List<Slot> slots, MinecraftClient c) {
        int[] fixed = wtOverride("tick");
        if (fixed != null && fixed.length > 0) {
            for (Slot sl : slots) {
                if (hs.getScreenHandler().slots.indexOf(sl) == fixed[0]) return sl;
            }
        }
        String[] good = {"confirm", "accept", "✔", "✓", "✅", "tick", "check", "yes", "proceed", "agree", "lime", "green", "emerald"};
        String[] bad = {"cancel", "cross", "✘", "✗", "✖", "❌", "deny", "decline", "back", "close", "exit", "red"};
        Slot best = null;
        int bestScore = 0;
        boolean tie = false;
        for (Slot sl : slots) {
            String t = (wtText(sl.getStack(), c) + " " + itemIdOf(sl.getStack())).toLowerCase(Locale.ROOT);
            int score = 0;
            for (String w : good) if (t.contains(w)) score += 2;
            for (String w : bad) if (t.contains(w)) score -= 3;
            if (score > bestScore) {
                best = sl;
                bestScore = score;
                tie = false;
            } else if (score == bestScore && score > 0) {
                tie = true;
            }
        }
        return tie ? null : best;
    }

    private void wtTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;
        long now = System.currentTimeMillis();

        if (wtStage == 0) {
            boolean due = wtEnabled && now >= wtNextAt && now >= wtRetryAt;
            if (!due && !wtTestRequested) return;
            if (client.currentScreen != null || !player.isAlive() || inCobblemonBattle()) return;      // wait for a quiet moment
            if (!(task == Task.IDLE || task == Task.DOWSE) || now < homeCooldownUntil) return;
            wtTest = wtTestRequested;
            wtTestRequested = false;

            List<Pokemon> party;
            try {
                party = readParty();
            } catch (Throwable t) {
                party = List.of();
            }
            int idx = -1;
            StringBuilder skipped = new StringBuilder();
            if (party.size() > 1) {
                for (int i = 0; i < party.size(); i++) {
                    Pokemon p = party.get(i);
                    if (p == null) continue;
                    String why = wtReason(p);
                    if (why == null) {
                        idx = i;
                        break;
                    }
                    skipped.append(" slot ").append(i + 1).append(' ').append(p.getSpecies().getName()).append(" (").append(why).append(");");
                }
            }
            boolean testOnly = false;
            if (idx < 0 && wtTest && !party.isEmpty() && party.get(0) != null) {                     // a test still needs a button to click
                idx = 0;
                testOnly = true;
            }
            if (idx < 0) {
                autoLog("WT nothing to trade: " + (party.size() <= 1 ? "one Pokémon or none in the party" : "none is allowed:" + skipped));
                if (wtEnabled) wtNextAt = now + WT_INTERVAL_MS;
                say(client, "Wonder trade: nothing to trade right now - " + (party.size() <= 1 ? "you need at least two Pokémon in the party."
                    : "none of your Pokémon is allowed to go (" + skipped.toString().trim() + ")"));
                return;
            }
            Pokemon chosen = party.get(idx);
            wtParty = idx;
            wtSpecies = chosen.getSpecies().getName();
            wtUuid = chosen.getUuid();
            wtOccurrence = 0;
            for (int i = 0; i < idx; i++) {
                if (party.get(i) != null && party.get(i).getSpecies().getName().equalsIgnoreCase(wtSpecies)) wtOccurrence++;
            }
            autoLog("WT start" + (wtTest ? " (TEST: the tick will not be clicked)" : "") + ": party slot " + (idx + 1) + " " + wtSpecies
                + (testOnly ? " (not allowed to be traded for real)" : ""));
            if (task == Task.DOWSE) stopDowse(client, "");
            releaseKeys(client);
            player.networkHandler.sendChatCommand("wt");
            wtStage = 1;
            wtStageAt = now;
            wtOpenedAt = 0;
            return;
        }

        if (wtStage == 1) {                                        // waiting for the menu, then click the Pokémon's button
            if (now - wtStageAt > 10000) { wtAbort(client, "the /wt menu did not open"); return; }
            if (!(client.currentScreen instanceof HandledScreen<?> hs)) return;
            if (wtOpenedAt == 0) wtOpenedAt = now;
            if (now - wtOpenedAt < 700) return;                    // let the items arrive
            List<Slot> slots = wtSlots(hs, player);
            wtDump("page 1", hs, slots, client);
            Slot button = wtFindButton(hs, slots, client);
            if (button == null) { wtAbort(client, "could not find the button of your " + wtSpecies + " (party slot " + (wtParty + 1) + ")"); return; }
            int id = hs.getScreenHandler().slots.indexOf(button);
            autoLog("WT clicking the button of " + wtSpecies + ": slot " + id + " " + wtHow);
            wtSig1 = wtSignature(slots, hs, client);
            client.interactionManager.clickSlot(hs.getScreenHandler().syncId, id, 0, SlotActionType.PICKUP, player);
            wtStage = 2;
            wtStageAt = now;
            return;
        }

        if (wtStage == 2) {                                        // the confirm page: find the tick (and click it, unless it is a test)
            if (now - wtStageAt > 6000) { wtAbort(client, "the page did not change after clicking the Pokémon"); return; }
            if (!(client.currentScreen instanceof HandledScreen<?> hs)) {
                if (now - wtStageAt > 1500) wtAbort(client, "the menu closed after clicking the Pokémon");
                return;
            }
            List<Slot> slots = wtSlots(hs, player);
            if (wtSignature(slots, hs, client).equals(wtSig1)) return;           // still the first page
            if (wtOpenedAt != -1) {
                wtOpenedAt = -1;
                wtStageAt = now - 4500;                            // give the page 1.5 s to settle (the 6 s limit above still applies)
                return;
            }
            if (now - wtStageAt < 5500) return;
            wtDump("page 2", hs, slots, client);
            Slot tick = wtFindTick(hs, slots, client);
            boolean verified = wtNameMatched;
            if (!verified) {
                for (Slot sl : slots) {
                    if (wtText(sl.getStack(), client).toLowerCase(Locale.ROOT).contains(wtSpecies.toLowerCase(Locale.ROOT))) verified = true;
                }
            }
            String tickText = tick == null ? "?" : wtText(tick.getStack(), client).split("\\|")[0].trim();
            int tickId = tick == null ? -1 : hs.getScreenHandler().slots.indexOf(tick);
            if (wtTest) {
                say(client, "Wonder trade TEST done: " + wtSpecies + "'s button was found " + wtHow + "; the tick is "
                    + (tick == null ? "NOT clear (see the WT lines in radiantalert-auto.txt)" : "slot " + tickId + " \"" + tickText + "\"")
                    + "; the right Pokémon is " + (verified ? "confirmed" : "NOT confirmed (its name is not on either page)") + ". Nothing was traded.");
                autoLog("WT test finished: tick=" + tickId + " verified=" + verified);
                if (client.player != null) client.player.closeHandledScreen();
                wtStage = 0;
                return;
            }
            if (tick == null) { wtAbort(client, "could not tell which button is the tick"); return; }
            if (!verified) { wtAbort(client, "could not confirm that the selected Pokémon is your " + wtSpecies + " - not clicking the tick"); return; }
            autoLog("WT clicking the tick: slot " + tickId + " \"" + tickText + "\"");
            client.interactionManager.clickSlot(hs.getScreenHandler().syncId, tickId, 0, SlotActionType.PICKUP, player);
            wtStage = 3;
            wtStageAt = now;
            return;
        }

        if (wtStage == 3) {                                        // after the tick: close the menu, then see what happened
            if (now - wtStageAt > 1500 && client.currentScreen instanceof HandledScreen<?>) player.closeHandledScreen();
            if (now - wtStageAt < 4000) return;
            String result;
            try {
                List<Pokemon> party = readParty();
                Pokemon cur = party.size() > wtParty ? party.get(wtParty) : null;
                boolean changed = cur == null || !cur.getUuid().equals(wtUuid);
                result = changed ? "Wonder traded your " + wtSpecies + (cur != null ? " - you got a " + cur.getSpecies().getName() + "." : ".")
                    : "Clicked the tick, but party slot " + (wtParty + 1) + " still holds your " + wtSpecies + " - the trade may take a moment or was refused.";
            } catch (Throwable t) {
                result = "Clicked the tick for your " + wtSpecies + ".";
            }
            autoLog("WT " + result);
            say(client, result);
            wtNextAt = now + WT_INTERVAL_MS;
            wtStage = 0;
        }
    }

    /** While anything automatic is on, clicking away from the window must not open the game menu (that froze the mod). */
    private void focusTick(MinecraftClient client) {
        boolean automating = areaZeroMode || autoCatchEnabled || autoWormholeEnabled || autoCleanEnabled || autoHoopaEnabled || wtEnabled || adEnabled;
        if (automating && client.options.pauseOnLostFocus) {
            client.options.pauseOnLostFocus = false;
            pauseWasOn = true;
        } else if (!automating && pauseWasOn) {
            client.options.pauseOnLostFocus = true;
            pauseWasOn = false;
        }
    }

    // ============================== Player map ==============================
    //
    // /radiantalert playermap (and "playermap" in Discord) lists every player on the server with where they are. The game only tells a
    // client where players are while they are close enough to be loaded (about the render distance), so: players in range are shown live,
    // the others with the last place this client saw them (and how long ago), and the rest as online with no known place.

    private long playerMapAt = 0;

    private void playerMapTick(MinecraftClient client) {
        if (client.world == null || client.player == null) return;
        long now = System.currentTimeMillis();
        if (now - playerMapAt < 1000) return;
        playerMapAt = now;
        String dim = client.world.getRegistryKey().getValue().toString();
        for (AbstractClientPlayerEntity p : client.world.getPlayers()) {
            playerSeen.put(p.getUuid(), new double[]{p.getX(), p.getY(), p.getZ(), now});
            playerSeenDim.put(p.getUuid(), dim);
        }
    }

    private static String shortDim(String dim) {
        int i = dim == null ? -1 : dim.indexOf(':');
        return dim == null ? "?" : i >= 0 ? dim.substring(i + 1) : dim;
    }

    /** Must run on the game thread. */
    private String buildPlayerMap(MinecraftClient client) {
        if (client.player == null || client.world == null || client.getNetworkHandler() == null) return "Not in a world.";
        long now = System.currentTimeMillis();
        String server = client.getCurrentServerEntry() != null ? client.getCurrentServerEntry().address : "this server";
        String curDim = client.world.getRegistryKey().getValue().toString();
        Set<UUID> live = new HashSet<>();
        for (AbstractClientPlayerEntity p : client.world.getPlayers()) live.add(p.getUuid());
        List<String[]> rows = new ArrayList<>();                     // {group, name, text}
        int located = 0;
        for (PlayerListEntry e : client.getNetworkHandler().getPlayerList()) {
            UUID id = e.getProfile().getId();
            String name = e.getProfile().getName();
            double[] seen = playerSeen.get(id);
            if (id.equals(client.player.getUuid())) {
                Vec3d me = client.player.getPos();
                rows.add(new String[]{"0", name, String.format(Locale.ROOT, "%s (you): %.0f, %.0f, %.0f (%s)", name, me.x, me.y, me.z, shortDim(curDim))});
                located++;
            } else if (live.contains(id) && seen != null) {
                double d = Math.hypot(seen[0] - client.player.getX(), seen[2] - client.player.getZ());
                rows.add(new String[]{"1", name, String.format(Locale.ROOT, "%s: %.0f, %.0f, %.0f (%s) - %.0f blocks away", name, seen[0], seen[1], seen[2], shortDim(curDim), d)});
                located++;
            } else if (seen != null) {
                long mins = Math.max(0, (now - (long) seen[3]) / 60000);
                rows.add(new String[]{"2", name, String.format(Locale.ROOT, "%s: last seen %.0f, %.0f, %.0f (%s) %s ago", name, seen[0], seen[1], seen[2], shortDim(playerSeenDim.get(id)),
                    mins < 1 ? "under a minute" : mins + " min")});
                located++;
            } else {
                rows.add(new String[]{"3", name, name + ": online, no known place (never in range)"});
            }
        }
        rows.sort((a, b) -> a[0].equals(b[0]) ? a[1].compareToIgnoreCase(b[1]) : a[0].compareTo(b[0]));
        StringBuilder sb = new StringBuilder("PLAYER MAP - " + server + ": " + rows.size() + " online, " + located + " with a known place\n");
        for (String[] r : rows) sb.append(r[2]).append('\n');
        return sb.toString();
    }

    private static List<String> chunkLines(String text, int max) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : text.split("\n")) {
            if (cur.length() + line.length() + 1 > max && cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            cur.append(line).append('\n');
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private void playerMapCommand(MinecraftClient client) {
        String text = buildPlayerMap(client);
        if (updateEnabled && !updateChannel.isEmpty()) {
            for (String part : chunkLines(text, 1800)) discordUpdate(part);
            say(client, "Player map sent to Discord (" + text.split("\n")[0].replace("PLAYER MAP - ", "") + ").");
        } else {
            int n = 0;
            for (String line : text.split("\n")) {
                if (n++ >= 30) break;
                say(client, line);
            }
            say(client, "(Set /radiantalert update <channel id> and the Discord bot to have it sent to Discord.)");
        }
    }

    // ============================== Hunger and fainted Pokémon ==============================
    //
    // While any automatic feature is on: when the hunger bar gets low it sends /feed, and when a party Pokémon has fainted it sends
    // /healpokemon. If a Pokémon faints soon after the Alakazam spoon was used on a Paradox Pokémon, that fight went badly: Paradox
    // Pokémon are then treated as if there were no spoon (kept away from) for 10 minutes.

    private static final int FEED_BELOW = 12;                // food level (20 = full) at or under which it feeds you
    private long vitalsAt = 0, lastFeedAt = 0, lastHealAt = 0;

    private void vitalsTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;
        if (!(areaZeroMode || autoCatchEnabled || autoWormholeEnabled || autoCleanEnabled || autoHoopaEnabled)) return;
        long now = System.currentTimeMillis();
        if (now - vitalsAt < 2000) return;
        vitalsAt = now;
        if (!player.isAlive() || client.currentScreen != null) return;

        float hp = player.getHealth();
        int food = player.getHungerManager().getFoodLevel();
        if ((food <= 0 || hp < 10.0f) && now - lastFeedAt > 30000) {                // an empty hunger bar, or less than 5 hearts
            lastFeedAt = now;
            player.networkHandler.sendChatCommand("feed");
            autoLog(String.format(Locale.ROOT, "VITALS %s - sent /feed", food <= 0 ? "the hunger bar is empty" : "less than 5 hearts (" + hp / 2 + ")"));
        }

        if (now - lastHealAt > 20000 && reviveStage == 0 && !inCobblemonBattle()) {
            boolean fainted = false;
            try {
                for (Pokemon p : readParty()) {
                    if (p != null && p.getCurrentHealth() <= 0) { fainted = true; break; }
                }
            } catch (Throwable ignored) {
                // party not readable right now
            }
            if (fainted) {
                lastHealAt = now;
                player.networkHandler.sendChatCommand("healpokemon");
                autoLog("VITALS a Pokémon has fainted - sent /healpokemon");
                if (lastSpoonOk && now - lastSpoonAt < 300000) {          // it fainted not long after the spoon was used on a Paradox Pokémon
                    noSpoonUntil = now + 600000;
                    spoonHandled.clear();
                    autoLog("PARADOX a Pokémon fainted after using the spoon - treating Paradox Pokémon as if there were no spoon for 10 minutes");
                }
            }
        }
    }

    // ============================== Flight recorder: what the mod is doing and where it is ==============================
    //
    // While the Area Zero hunt rides, a sample is kept every second tick in memory (the last 400, about 40 seconds): position, heading,
    // speed, which keys are held, the mode, the route, the aim point, what is ahead. When something goes wrong (it hit something, it was
    // stuck, a restart) the last 120 samples and a map of the blocks round the mount are written to radiantalert-track.txt.
    // /radiantalert track writes every sample to that file as well (for a longer look). Send that file when it misbehaves.

    private volatile boolean trackOn = false;
    private final java.util.ArrayDeque<String> trackRing = new java.util.ArrayDeque<>();
    private long trackStart = 0, trackIncidentAt = 0, trackLines = 0;
    private float trackLastYaw = Float.NaN;
    private static final String TRACK_FILE = "radiantalert-track.txt";

    private void trackWrite(String line) {
        LOG_IO.execute(() -> trackWriteNow(line));
    }

    private void trackWriteNow(String line) {
        try {
            Path dir = FabricLoader.getInstance().getGameDir();
            Path f = dir.resolve(TRACK_FILE);
            if ((trackLines++ % 500) == 0 && Files.exists(f) && Files.size(f) > 6_000_000L) {
                Files.move(f, dir.resolve("radiantalert-track.old.txt"), StandardCopyOption.REPLACE_EXISTING);   // keeps the last 6 MB or so
            }
            Files.writeString(f, line + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            // not worth stopping for
        }
    }

    private synchronized void trackAdd(String line) {
        trackRing.addLast(line);
        while (trackRing.size() > 400) trackRing.pollFirst();
        if (trackOn) trackWrite(line);
    }

    private void trackSample(MinecraftClient client, Entity mover, Vec3d base, boolean fwd, boolean spr, boolean jmp, String extra) {
        if (client.world == null || client.player == null) return;
        long now = System.currentTimeMillis();
        if (trackStart == 0) trackStart = now;
        long ns = System.nanoTime();
        double dtMs = trackLastNs == 0 ? 100 : (ns - trackLastNs) / 1e6;                  // between two samples: about 100 when the game runs smoothly
        trackLastNs = ns;
        Vec3d v = mover.getVelocity();
        double spd = Math.hypot(v.x, v.z) * 20.0;
        double velDir = spd > 0.5 ? Math.toDegrees(Math.atan2(-v.x, v.z)) : Double.NaN;
        float myaw = mover.getYaw();
        double rate = Float.isNaN(trackLastYaw) ? 0 : MathHelper.wrapDegrees(myaw - trackLastYaw) * (1000.0 / Math.max(50.0, dtMs));    // degrees a second
        trackLastYaw = myaw;
        int ping = -1;
        try {
            PlayerListEntry pe = client.getNetworkHandler() == null ? null : client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
            if (pe != null) ping = pe.getLatency();
        } catch (Throwable ignored) {
            // no ping to show
        }
        if (trackLastPos != null) {                                                       // is the server pulling it back?
            double disp = Math.hypot(base.x - trackLastPos.x, base.z - trackLastPos.z);
            double expect = spd * dtMs / 1000.0;
            if (dtMs > 250) {
                trackAdd(String.format(Locale.ROOT, "EVENT LAG the game took %.0f ms between two samples (about 100 when smooth), ping %d", dtMs, ping));
            }
            if (disp > expect + 2.0 + spd * 0.03) {
                trackAdd(String.format(Locale.ROOT, "EVENT RUBBERBAND jumped %.1f blocks in %.0f ms at %.1f blocks a second (expected %.1f)", disp, dtMs, spd, expect));
            } else if (spd > 4 && !Double.isNaN(velDir) && disp > 1.0) {
                double moveDir = Math.toDegrees(Math.atan2(-(base.x - trackLastPos.x), base.z - trackLastPos.z));
                if (Math.abs(MathHelper.wrapDegrees((float) (moveDir - velDir))) > 120) {
                    trackAdd(String.format(Locale.ROOT, "EVENT RUBBERBAND moved %.1f blocks backwards against its speed of %.1f", disp, spd));
                }
            }
        }
        trackLastPos = base;
        trackAdd(String.format(Locale.ROOT, "T=%.1f mode=%s pos=%.2f,%.2f,%.2f yaw=%.0f cam=%.0f spd=%.1f vel=%s turn=%.0f/s gnd=%d hit=%d fwd=%d spr=%d jmp=%d back=%d path=%d/%d str=%d dt=%.0f ping=%d %s",
            (now - trackStart) / 1000.0, dMode, base.x, base.y, base.z, myaw, client.player.getYaw(), spd,
            Double.isNaN(velDir) ? "-" : String.format(Locale.ROOT, "%.0f", velDir), rate, mover.isOnGround() ? 1 : 0,
            mover.horizontalCollision ? 1 : 0, fwd ? 1 : 0, spr ? 1 : 0, jmp ? 1 : 0, dBackTicks > 0 ? 1 : 0, dPathIndex, dPath.size(),
            dStuckStrikes, dtMs, ping, extra));
    }

    /** Writes what happened just before (and a map of the blocks round the mount) to radiantalert-track.txt. At most once every 3 seconds. */
    private void trackIncident(MinecraftClient client, String why, Vec3d base, float yaw) {
        long now = System.currentTimeMillis();
        if (now - trackIncidentAt < 3000) return;
        trackIncidentAt = now;
        StringBuilder sb = new StringBuilder();
        sb.append("==== INCIDENT ").append(new SimpleDateFormat("HH:mm:ss").format(new Date())).append(": ").append(why)
            .append(String.format(Locale.ROOT, " at %.1f, %.1f, %.1f facing %.0f (mode %s, route %d/%d) ====", base.x, base.y, base.z, yaw, dMode, dPathIndex, dPath.size()));
        if (!trackOn) {                                                    // (with continuous recording these lines are in the file already)
            synchronized (this) {
                int skip = Math.max(0, trackRing.size() - 120);
                int i = 0;
                for (String l : trackRing) {
                    if (i++ >= skip) sb.append('\n').append(l);
                }
            }
        }
        if (client.world != null) sb.append('\n').append(trackWorldMap(client.world, base, yaw));
        sb.append("\n==== end of incident ====");
        trackWrite(sb.toString());
    }

    /** A top-down map of 17 x 17 blocks round the mount: # in the way, 1 a one-block step, 0 level, a-d lower, ~ water, . a deep drop. */
    private String trackWorldMap(ClientWorld world, Vec3d base, float yaw) {
        int cx = MathHelper.floor(base.x), cz = MathHelper.floor(base.z), fy = MathHelper.floor(base.y + 0.05);
        float yn = (yaw % 360 + 360) % 360;
        String facing = yn < 45 || yn >= 315 ? "south (down the page)" : yn < 135 ? "west (left)" : yn < 225 ? "north (up the page)" : "east (right)";
        StringBuilder sb = new StringBuilder("map (north up, east right; @ = the mount, facing " + facing
            + "; # = something in the way, 1 = a one-block step up, 0 = level, a-d = 1-4 lower, ~ = water, . = a deep drop):\n");
        for (int z = cz - 8; z <= cz + 8; z++) {
            for (int x = cx - 8; x <= cx + 8; x++) {
                char c;
                if (x == cx && z == cz) {
                    c = '@';
                } else if (!world.getFluidState(new BlockPos(x, fy, z)).isEmpty() || !world.getFluidState(new BlockPos(x, fy - 1, z)).isEmpty()) {
                    c = '~';
                } else if (solidish(world, x, fy + 1, z) || solidish(world, x, fy + 2, z) || solidish(world, x, fy + 3, z)) {
                    c = '#';
                } else if (solidish(world, x, fy, z)) {
                    c = '1';
                } else {
                    c = '.';
                    for (int d = 1; d <= 4; d++) {
                        if (solidish(world, x, fy - d, z)) {
                            c = d == 1 ? '0' : (char) ('a' + d - 2);
                            break;
                        }
                    }
                }
                sb.append(c);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private void trackCommand(MinecraftClient client, String arg) {
        String a = arg == null ? "" : arg.trim();
        if (a.equalsIgnoreCase("clear")) {
            try {
                Files.deleteIfExists(FabricLoader.getInstance().getGameDir().resolve(TRACK_FILE));
                Files.deleteIfExists(FabricLoader.getInstance().getGameDir().resolve("radiantalert-track.old.txt"));
            } catch (IOException ignored) {
                // fine
            }
            synchronized (this) {
                trackRing.clear();
            }
            say(client, "The recording is cleared.");
            return;
        }
        trackOn = !trackOn;
        if (trackOn) {
            trackStart = System.currentTimeMillis();
            trackWrite("==== recording started " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " (room " + RIDE_MARGIN + ", height " + RIDE_HEIGHT + ") ====");
            say(client, "Recording ON: every move of the hunt is written to radiantalert-track.txt (in the game folder). Run it until the problem shows up, "
                + "then /radiantalert track again to stop, and send me that file. (Even when this is off, problems are written to the file with the last 12 seconds.)");
        } else {
            say(client, "Recording OFF. The file is radiantalert-track.txt in the game folder.");
        }
    }

    /**
     * Hit something: turn round on the spot toward a free direction (the one closest to where it wants to go), then go that way and plan
     * again. No reversing: the mount turns on the spot at about 110 degrees a second, and it backs up at under 1 block a second.
     */
    private void startUnstick(MinecraftClient client, Vec3d base, float headYaw, float wantYaw, String why) {
        long now = System.currentTimeMillis();
        if (now - dUnstickWindow > 60000) {
            dUnstickWindow = now;
            dUnstickCount = 0;
        }
        dUnstickCount++;
        boolean water = rewardState != 2 && rewardState != 3;
        float want = Float.isNaN(wantYaw) ? headYaw : wantYaw;
        float bestYaw = headYaw + 180;
        double bestScore = -1e9;
        double bestFreeAny = -1;
        float anyYaw = headYaw + 180;
        for (int k = 0; k < 12; k++) {
            float yaw = MathHelper.wrapDegrees(headYaw + 30.0f * k + 30.0f);
            double d = client.world == null ? -1 : blockedDistance(client.world, base, yaw, 12, water);
            double free = d < 0 ? 13 : d;
            if (free > bestFreeAny) {
                bestFreeAny = free;
                anyYaw = yaw;
            }
            if (free < 4.0) continue;
            double score = Math.min(free, 12.0) - 0.035 * Math.abs(MathHelper.wrapDegrees(yaw - want));    // free, and toward where it wants to go
            if (score > bestScore) {
                bestScore = score;
                bestYaw = yaw;
            }
        }
        if (bestScore < -1e8) bestYaw = anyYaw;
        dUnstickYaw = MathHelper.wrapDegrees(bestYaw);
        dUnstickTicks = 90;
        dUnstickPhase = 0;
        dUnstickGo = 0;
        double a = Math.toRadians(headYaw);
        dBlocked.add(BlockPos.asLong(MathHelper.floor(base.x - Math.sin(a) * 1.5), MathHelper.floor(base.y + 0.05), MathHelper.floor(base.z + Math.cos(a) * 1.5)));
        dPath = List.of();
        dNeedReplan = true;
        dReplanIn = 0;
        dBlockedTicks = 0;
        if (!why.startsWith("water")) {                                            // (water is fine: not reported)
            autoLog(String.format(Locale.ROOT, "DOWSE %s - turning on the spot to %.0f (free for %.0f blocks), time %d", why, dUnstickYaw, Math.min(bestFreeAny, 13), dUnstickCount));
            trackIncident(client, why, base, headYaw);
        }
    }

    // ============================== Ad: remembered in a file ==============================

    private static Path adFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-ad.txt");
    }

    private void saveAdFile() {
        try {
            Files.writeString(adFile(), (adEnabled ? "on" : "off") + "\n" + adText + "\n");
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the ad", e);
        }
    }

    private void loadAdFile() {
        try {
            Path f = adFile();
            if (!Files.exists(f)) return;
            List<String> lines = Files.readAllLines(f);
            if (lines.size() < 2) return;
            String text = lines.get(1).trim();
            if (text.isEmpty()) return;
            adText = text;
            String norm = adNormalize(text);
            adKey = norm.length() > 26 ? norm.substring(0, 26) : norm;
            if (lines.get(0).trim().equals("on")) {                     // it was running when the game was closed: carry on
                adEnabled = true;
                adWatching = false;
                adNextAt = System.currentTimeMillis() + 30000;
            }
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved ad", t);
        }
    }

    // ============================== Discord bot ==============================
    //
    // /radiantalert discord <token> starts a Discord bot (no extra library: Discord's own gateway and REST API are spoken directly)
    // that answers, with no prefix and in any letter case, exactly like the Python bot did:
    //   balcheck [name]  ->  "<name> has a balance of <amount> pokédollar(s)"  (or "Error: Player Not Found"); name defaults to FCBKFC
    //   baltop           ->  "TOP BALANCES" and the entries, one per line
    // Instead of typing keys into the game and reading latest.log, the command is sent in the game and the reply is taken from the chat.

    private static final String DISCORD_API = "https://discord.com/api/v10";
    private static final String DISCORD_GATEWAY = "wss://gateway.discord.gg/?v=10&encoding=json";
    private static final int DISCORD_INTENTS = 1 | 512 | 4096 | 32768;   // guilds, guild messages, direct messages, message content

    private volatile DiscordBot discordBot = null;
    private String discordSavedToken = "";
    private final List<String> discordNotes = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean updateEnabled = false;             // /radiantalert update <channel id>: events go to that Discord channel
    private String updateChannel = "";
    private volatile Predicate<String> dcFilter = null;
    private final List<String> dcLines = Collections.synchronizedList(new ArrayList<>());
    private final ExecutorService discordWork = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "radiantalert-discord-commands");
        t.setDaemon(true);
        return t;
    });

    private static Path discordFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-discord.txt");
    }

    private void discordSaveFile(String token, boolean running) {
        try {
            Files.writeString(discordFile(), token + "\n" + (running ? "running" : "stopped") + "\n");
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the Discord token", e);
        }
    }

    private void loadDiscordFile() {
        try {
            Path f = discordFile();
            if (!Files.exists(f)) return;
            List<String> lines = Files.readAllLines(f);
            if (lines.isEmpty() || lines.get(0).trim().isEmpty()) return;
            discordSavedToken = lines.get(0).trim();
            if (lines.size() > 1 && lines.get(1).trim().equals("running")) discordStart(discordSavedToken, true);   // it was on when the game was closed
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved Discord token", t);
        }
    }

    /** Tells the player something about the bot (queued if they are not in a world yet). The token is never shown. */
    private void discordNotice(String message) {
        MinecraftClient c = MinecraftClient.getInstance();
        c.execute(() -> {
            autoLog("DISCORD " + message);
            if (c.player != null) say(c, "[Discord] " + message);
            else discordNotes.add(message);
        });
    }

    private void discordTick(MinecraftClient client) {
        if (client.player == null || discordNotes.isEmpty()) return;
        List<String> copy;
        synchronized (discordNotes) {
            copy = new ArrayList<>(discordNotes);
            discordNotes.clear();
        }
        for (String n : copy) say(client, "[Discord] " + n);
    }

    private static Path updateFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-update.txt");
    }

    private void saveUpdateFile() {
        try {
            Files.writeString(updateFile(), updateChannel + "\n" + (updateEnabled ? "on" : "off") + "\n");
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the update channel", e);
        }
    }

    private void loadUpdateFile() {
        try {
            Path f = updateFile();
            if (!Files.exists(f)) return;
            List<String> lines = Files.readAllLines(f);
            if (lines.isEmpty()) return;
            updateChannel = lines.get(0).trim();
            updateEnabled = !updateChannel.isEmpty() && lines.size() > 1 && lines.get(1).trim().equals("on");
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved update channel", t);
        }
    }

    private static Path mentionFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-mention.txt");
    }

    private void loadMention() {
        try {
            Path f = mentionFile();
            if (Files.exists(f)) {
                List<String> lines = Files.readAllLines(f);
                if (!lines.isEmpty() && lines.get(0).trim().matches("\\d{15,25}")) mentionId = lines.get(0).trim();
            }
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved mention", t);
        }
    }

    /** /radiantalert mention <Discord user id>: that person is @-ed when a shiny or radiant Zygarde spawns ("off" stops). */
    private void mentionCommand(MinecraftClient client, String arg) {
        String a = arg == null ? "" : arg.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<@!?(\\d+)>").matcher(a);
        if (m.matches()) a = m.group(1);                              // a pasted @mention works too
        if (a.equalsIgnoreCase("off") || a.equalsIgnoreCase("stop")) {
            mentionId = "";
            try {
                Files.deleteIfExists(mentionFile());
            } catch (IOException ignored) {
                // fine
            }
            say(client, "No one is @-ed any more.");
            return;
        }
        if (a.isEmpty()) {
            say(client, mentionId.isEmpty() ? "Usage: /radiantalert mention <Discord user ID> - that person is @-ed in the Discord update when a shiny or radiant Pokémon spawns, or Zygarde Cells / Cores appear."
                : "When a shiny or radiant Pokémon spawns, or Zygarde Cells / Cores, user " + mentionId + " is @-ed. /radiantalert mention off stops it.");
            return;
        }
        if (!a.matches("\\d{15,25}")) {
            say(client, "That doesn't look like a user ID (a long number: with Developer Mode on in Discord, right-click the person > Copy User ID).");
            return;
        }
        mentionId = a;
        try {
            Files.writeString(mentionFile(), a + "\n");
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the mention", e);
        }
        say(client, "User " + a + " will be @-ed in the Discord update when a shiny or radiant Pokémon spawns, or Zygarde Cells / Cores (needs /radiantalert update and the bot).");
    }

    /** /radiantalert update <channel id>: the channel the events are sent to ("off" stops; with nothing: status, or on again with the saved channel). */
    private void updateCommand(MinecraftClient client, String arg) {
        String a = arg == null ? "" : arg.trim();
        if (a.equalsIgnoreCase("off") || a.equalsIgnoreCase("stop")) {
            updateEnabled = false;
            saveUpdateFile();
            say(client, "Discord updates are OFF.");
            return;
        }
        if (a.isEmpty()) {
            if (updateEnabled) {
                say(client, "Discord updates are ON, going to channel " + updateChannel + ". /radiantalert update off stops them.");
            } else if (!updateChannel.isEmpty()) {
                updateEnabled = true;
                saveUpdateFile();
                say(client, "Discord updates are ON again, going to channel " + updateChannel + ".");
            } else {
                say(client, "Usage: /radiantalert update <Discord channel ID> - Zygarde Cells / Cores and their catches are reported there (needs /radiantalert discord).");
            }
            return;
        }
        if (!a.matches("\\d{15,25}")) {
            say(client, "That doesn't look like a channel ID (a long number: with Developer Mode on in Discord, right-click the channel > Copy Channel ID).");
            return;
        }
        updateChannel = a;
        updateEnabled = true;
        saveUpdateFile();
        DiscordBot b = discordBot;
        say(client, "Discord updates are ON, going to channel " + a + (b == null || b.stopped ? ". The Discord bot is not running yet: start it with /radiantalert discord." : "."));
        discordUpdate("Updates from " + client.getSession().getUsername() + " are now sent to this channel.");
    }

    /** Sends an event to the update channel (needs the bot to be running); never blocks the game. */
    private void discordUpdate(String text) {
        discordUpdate(text, false);
    }

    /** With mention = true the message also @-s the person set with /radiantalert mention (if there is one). */
    private void discordUpdate(String text, boolean mention) {
        if (!updateEnabled || updateChannel.isEmpty()) return;
        DiscordBot b = discordBot;
        if (b == null || b.stopped) {
            autoLog("UPDATE not sent (the Discord bot is not running): " + text);
            return;
        }
        final String channel = updateChannel;
        final String msg = (mention && !mentionId.isEmpty() ? "<@" + mentionId + "> " : "") + "[" + MinecraftClient.getInstance().getSession().getUsername() + "] " + text;
        discordWork.execute(() -> {
            try {
                b.send(channel, msg);
                autoLog("UPDATE sent: " + text);
            } catch (Throwable t) {
                autoLog("UPDATE failed: " + t);
            }
        });
    }

    private void discordCommand(MinecraftClient client, String arg) {
        String a = arg == null ? "" : arg.trim();
        if (a.length() >= 2 && ((a.startsWith("\"") && a.endsWith("\"")) || (a.startsWith("'") && a.endsWith("'")))) {
            a = a.substring(1, a.length() - 1).trim();
        }
        if (a.equalsIgnoreCase("stop")) {
            DiscordBot b = discordBot;
            if (b != null) b.stop();
            discordBot = null;
            if (!discordSavedToken.isEmpty()) discordSaveFile(discordSavedToken, false);
            say(client, "The Discord bot is stopped.");
            return;
        }
        if (a.isEmpty()) {
            DiscordBot b = discordBot;
            if (b != null && !b.stopped) {
                say(client, b.botName.isEmpty() ? "The Discord bot is starting..."
                    : "The Discord bot is online as " + b.botName + " (balcheck [name], baltop). /radiantalert discord stop stops it.");
                return;
            }
            if (!discordSavedToken.isEmpty()) {
                say(client, "Starting the Discord bot with the saved token...");
                discordStart(discordSavedToken, false);
                return;
            }
            say(client, "Usage: /radiantalert discord <bot token> - starts the bot and remembers the token for next time.");
            return;
        }
        say(client, "Checking the Discord token...");
        discordStart(a, false);
    }

    private void discordStart(String token, boolean fromFile) {
        DiscordBot old = discordBot;
        if (old != null) old.stop();
        DiscordBot bot = new DiscordBot(token, fromFile);
        discordBot = bot;
        bot.start();
    }

    /** Every chat line goes past here: the bot is waiting for the game's answer to a command it sent. */
    private void discordChatLine(String text) {
        Predicate<String> f = dcFilter;
        if (f != null && f.test(text)) dcLines.add(text);
    }

    private <T> T onGameThread(Callable<T> task, long timeoutMs) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        MinecraftClient c = MinecraftClient.getInstance();
        c.execute(() -> {
            try {
                f.complete(task.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /**
     * Sends a command in the game and returns the last chat line that passes the filter (null if none came, or you are not in a
     * world). It waits at least minWaitMs (the Python bot waited half a second) and up to maxWaitMs for the first one.
     */
    private String discordCollect(Predicate<String> filter, String command, long minWaitMs, long maxWaitMs) throws Exception {
        dcLines.clear();
        dcFilter = filter;
        try {
            boolean sent = onGameThread(() -> {
                MinecraftClient c = MinecraftClient.getInstance();
                if (c.player == null || c.world == null) return false;
                c.player.networkHandler.sendChatCommand(command);
                return true;
            }, 5000);
            if (!sent) return null;
            Thread.sleep(minWaitMs);
            long end = System.currentTimeMillis() + maxWaitMs;
            while (dcLines.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(50);
            if (!dcLines.isEmpty()) Thread.sleep(200);                 // let the rest of a burst of lines arrive
            synchronized (dcLines) {
                return dcLines.isEmpty() ? null : dcLines.get(dcLines.size() - 1);
            }
        } finally {
            dcFilter = null;
        }
    }

    /** The Discord gateway client (java.net.http, no library): heartbeats, identify, reconnects, and the two commands. */
    private final class DiscordBot {
        final String token;
        final boolean fromFile;
        final HttpClient http = HttpClient.newHttpClient();
        final ScheduledExecutorService sched = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "radiantalert-discord");
            t.setDaemon(true);
            return t;
        });
        volatile boolean stopped = false;
        volatile WebSocket ws;
        volatile Integer lastSeq = null;
        volatile boolean acked = true;
        volatile int generation = 0;
        volatile String botName = "";
        volatile boolean ready = false;
        boolean announcedStart = false;
        int msgCount = 0, lostCount = 0;
        private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);   // one send at a time (the socket allows no more)
        ScheduledFuture<?> heartbeat;

        DiscordBot(String token, boolean fromFile) {
            this.token = token;
            this.fromFile = fromFile;
        }

        void start() {
            sched.execute(this::begin);
        }

        void stop() {
            stopped = true;
            generation++;
            try {
                if (heartbeat != null) heartbeat.cancel(false);
                WebSocket w = ws;
                if (w != null) w.abort();
            } catch (Throwable ignored) {
                // closing anyway
            }
            sched.shutdownNow();
        }

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(URI.create(DISCORD_API + path)).header("Authorization", "Bot " + token)
                .header("User-Agent", "DiscordBot (radiantalert, 1.0)");
        }

        /** A fatal problem (the token, the intents): tell the player, stop, and do not try again. */
        private void fatal(String message) {
            stop();
            if (discordBot == this) discordBot = null;
            if (token.equals(discordSavedToken)) discordSaveFile(token, false);
            discordNotice(message);
        }

        private String userName(JsonObject u) {
            String name = u.has("username") ? u.get("username").getAsString() : "?";
            String disc = u.has("discriminator") && !u.get("discriminator").isJsonNull() ? u.get("discriminator").getAsString() : "0";
            return disc.equals("0") || disc.isEmpty() ? name : name + "#" + disc;
        }

        /** First check that the token works at all (Discord's answer to "who am I"), then connect. */
        private void begin() {
            try {
                HttpResponse<String> r = http.send(request("/users/@me").GET().build(), HttpResponse.BodyHandlers.ofString());
                int code = r.statusCode();
                if (code == 200) {
                    botName = userName(JsonParser.parseString(r.body()).getAsJsonObject());
                    discordSavedToken = token;
                    discordSaveFile(token, true);                      // remembered for next time
                    discordNotice("The token works: bot " + botName + ". Connecting...");
                    connect();
                } else if (code == 401 || code == 403) {
                    fatal("That Discord token is NOT working (Discord rejected it as invalid). In the Discord Developer Portal open your "
                        + "application > Bot > Reset Token, then run /radiantalert discord <the new token>.");
                } else {
                    fatal("Could not check the Discord token (Discord answered HTTP " + code + "). Try again in a moment.");
                }
            } catch (Throwable t) {
                fatal("Could not reach Discord to check the token: " + t.getMessage());
            }
        }

        private void connect() {
            if (stopped) return;
            final int gen = ++generation;
            lastSeq = null;
            acked = true;
            ready = false;
            msgCount = 0;
            autoLog("DISCORD connecting to the gateway");
            http.newWebSocketBuilder().buildAsync(URI.create(DISCORD_GATEWAY), new Listener(gen)).whenComplete((w, err) -> {
                if (err != null) closed(gen, -1, String.valueOf(err));
                else ws = w;
            });
            if (!sched.isShutdown()) {
                sched.schedule(() -> {                                   // connected but never logged in: say so and try again
                    if (!stopped && gen == generation && !ready) {
                        discordNotice("Discord's gateway did not log the bot in within 25 s. Details are in radiantalert-auto.txt - trying again.");
                        reconnectSoon("no READY after 25 s");
                    }
                }, 25, TimeUnit.SECONDS);
            }
        }

        private void reconnectSoon(String why) {
            if (stopped) return;
            generation++;                                              // anything still coming from the old connection is ignored
            try {
                if (heartbeat != null) heartbeat.cancel(false);
                WebSocket w = ws;
                if (w != null) w.abort();
            } catch (Throwable ignored) {
                // gone anyway
            }
            autoLog("DISCORD connection lost (" + why + ") - reconnecting in 5 s");
            if (!sched.isShutdown()) sched.schedule(this::connect, 5, TimeUnit.SECONDS);
        }

        private void closed(int gen, int code, String reason) {
            if (gen != generation || stopped) return;
            if (code == 4004) {
                fatal("That Discord token is NOT working (Discord closed the connection: authentication failed). Reset the token in the "
                    + "Developer Portal and run /radiantalert discord <the new token>.");
            } else if (code == 4013 || code == 4014) {
                fatal("Discord refused the connection (" + code + "): in the Developer Portal open your application > Bot and turn on "
                    + "\"Message Content Intent\" (Privileged Gateway Intents), then run /radiantalert discord again.");
            } else if (code == 4010 || code == 4011 || code == 4012) {
                fatal("Discord closed the connection (" + code + ": " + reason + "). The bot cannot start like this.");
            } else {
                autoLog("DISCORD gateway closed: " + code + " " + reason);
                if (lostCount++ % 5 == 0) {
                    discordNotice("Lost the connection to Discord's gateway (" + code + " " + reason + ") - trying again. Details are in radiantalert-auto.txt.");
                }
                reconnectSoon(code + " " + reason);
            }
        }

        private synchronized void sendGateway(JsonObject o) {
            WebSocket w = ws;
            if (w == null) {
                autoLog("DISCORD could not send: no socket yet");
                return;
            }
            String text = o.toString();
            sendChain = sendChain.handle((a, b) -> null).thenCompose(v -> w.sendText(text, true)).whenComplete((r, e) -> {
                if (e != null) autoLog("DISCORD send failed: " + e);
            });
        }

        private void sendHeartbeat() {
            if (stopped) return;
            if (!acked) {                                              // no answer to the last one: the connection is dead
                reconnectSoon("no heartbeat answer");
                return;
            }
            acked = false;
            JsonObject o = new JsonObject();
            o.addProperty("op", 1);
            Integer seq = lastSeq;
            if (seq == null) o.add("d", com.google.gson.JsonNull.INSTANCE);
            else o.addProperty("d", seq);
            sendGateway(o);
        }

        private void identify() {
            JsonObject props = new JsonObject();
            props.addProperty("os", "windows");
            props.addProperty("browser", "radiantalert");
            props.addProperty("device", "radiantalert");
            JsonObject d = new JsonObject();
            d.addProperty("token", token);
            d.addProperty("intents", DISCORD_INTENTS);
            d.add("properties", props);
            JsonObject o = new JsonObject();
            o.addProperty("op", 2);
            o.add("d", d);
            sendGateway(o);
        }

        private void handle(String message) {
            JsonObject o = JsonParser.parseString(message).getAsJsonObject();
            if (o.has("s") && !o.get("s").isJsonNull()) lastSeq = o.get("s").getAsInt();
            int op = o.get("op").getAsInt();
            if (msgCount++ < 8) autoLog("DISCORD gateway op " + op + (o.has("t") && !o.get("t").isJsonNull() ? " " + o.get("t").getAsString() : ""));
            switch (op) {
                case 10 -> {                                           // hello: start the heartbeat, say who we are
                    long interval = o.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                    if (heartbeat != null) heartbeat.cancel(false);
                    acked = true;
                    heartbeat = sched.scheduleAtFixedRate(this::sendHeartbeat, (long) (interval * Math.random()), interval, TimeUnit.MILLISECONDS);
                    identify();
                }
                case 11 -> acked = true;
                case 1 -> sendHeartbeat();
                case 7, 9 -> reconnectSoon("discord asked for a reconnect");
                case 0 -> dispatch(o);
                default -> { }
            }
        }

        private void dispatch(JsonObject o) {
            String t = o.has("t") && !o.get("t").isJsonNull() ? o.get("t").getAsString() : "";
            JsonObject d = o.has("d") && o.get("d").isJsonObject() ? o.getAsJsonObject("d") : new JsonObject();
            if (t.equals("READY")) {
                ready = true;
                lostCount = 0;
                if (d.has("user") && d.get("user").isJsonObject()) botName = userName(d.getAsJsonObject("user"));
                discordNotice("Logged in as " + botName + ". It answers balcheck [name] and baltop.");
                if (!announcedStart) {
                    announcedStart = true;
                    discordUpdate(mentionId.isEmpty()
                        ? "The Discord bot has started. No one is set to be mentioned yet (/radiantalert mention <user id>)."
                        : "The Discord bot has started. Mentioning <@" + mentionId + "> for shiny and radiant spawns and Zygarde Cells / Cores.");
                }
            } else if (t.equals("MESSAGE_CREATE")) {
                onMessage(d);
            }
        }

        /** Words of a message; "quoted words" stay together (like the command parser of the Python bot). */
        private List<String> splitArgs(String text) {
            List<String> out = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '"') {
                    quoted = !quoted;
                    any = true;
                } else if (Character.isWhitespace(c) && !quoted) {
                    if (any) { out.add(cur.toString()); cur.setLength(0); any = false; }
                } else {
                    cur.append(c);
                    any = true;
                }
            }
            if (any) out.add(cur.toString());
            return out;
        }

        private void onMessage(JsonObject d) {
            JsonObject author = d.has("author") && d.get("author").isJsonObject() ? d.getAsJsonObject("author") : null;
            if (author != null && author.has("bot") && !author.get("bot").isJsonNull() && author.get("bot").getAsBoolean()) return;   // never answers bots
            String content = d.has("content") && !d.get("content").isJsonNull() ? d.get("content").getAsString() : "";
            if (!d.has("channel_id")) return;
            String channel = d.get("channel_id").getAsString();
            List<String> parts = splitArgs(content.strip());
            if (parts.isEmpty()) return;
            String cmd = parts.get(0).toLowerCase(Locale.ROOT);                 // case-insensitive, no prefix
            if (cmd.equals("balcheck")) {
                String target = parts.size() > 1 ? parts.get(1) : "FCBKFC";
                discordWork.execute(() -> run("balcheck " + target, () -> {
                    balCheck(channel, target);
                    return null;
                }));
            } else if (cmd.equals("baltop")) {
                discordWork.execute(() -> run("baltop", () -> baltop(channel)));
            } else if (cmd.equals("playermap")) {
                discordWork.execute(() -> run("playermap", () -> {
                    String text = onGameThread(() -> buildPlayerMap(MinecraftClient.getInstance()), 5000);
                    for (String part : chunkLines(text, 1800)) send(channel, part);
                    return null;
                }));
            }
        }

        private void run(String what, Callable<Void> job) {
            try {
                autoLog("DISCORD command: " + what);
                job.call();
            } catch (Throwable t) {
                autoLog("DISCORD command failed: " + what + " - " + t);
            }
        }

        private void balCheck(String channel, String target) throws Exception {
            // the game says: "<name> has a balance of <amount> pokédollar(s)" after the small-caps "ʙᴀʟᴀɴᴄᴇ > "; or "Player not found!"
            String line = discordCollect(l -> {
                String lc = l.toLowerCase(Locale.ROOT);
                return lc.contains("ʙᴀʟᴀɴᴄᴇ > ") || lc.contains("player not found!");
            }, "balanceother " + target, 500, 3000);
            if (line == null) return;
            String lc = line.toLowerCase(Locale.ROOT);
            String balance;
            if (lc.contains("player not found!")) {
                balance = "Error: Player Not Found";
            } else {
                int i = lc.indexOf("has a balance of ");
                if (i < 0) return;
                String rest = lc.substring(i + "has a balance of ".length());
                int j = rest.indexOf(" pokédollar(s)");
                balance = j >= 0 ? rest.substring(0, j) : rest;
            }
            if (!balance.equals("Error: Player Not Found")) send(channel, target + " has a balance of " + balance + " pokédollar(s)");
            else send(channel, balance);
        }

        private Void baltop(String channel) throws Exception {
            String key = "top balances ▶ ";
            String line = discordCollect(l -> l.toLowerCase(Locale.ROOT).contains(key), "baltop", 500, 3000);
            if (line == null) return null;
            int i = line.toLowerCase(Locale.ROOT).indexOf(key);
            String after = line.substring(i + key.length());
            String[] entries = after.split("(?:\\\\n|\\n)● ", -1);      // the entries are separated by a new line and a bullet
            StringBuilder out = new StringBuilder("TOP BALANCES");
            for (int k = 0; k < entries.length - 1; k++) out.append(" \n").append(entries[k + 1]);
            send(channel, out.toString());
            return null;
        }

        private void send(String channel, String content) throws Exception {
            JsonObject body = new JsonObject();
            body.addProperty("content", content);
            for (int attempt = 0; attempt < 3; attempt++) {
                HttpResponse<String> r = http.send(request("/channels/" + channel + "/messages").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 429) {                           // rate limited: wait as long as Discord says
                    double wait = 1.0;
                    try {
                        wait = JsonParser.parseString(r.body()).getAsJsonObject().get("retry_after").getAsDouble();
                    } catch (Throwable ignored) {
                        // use 1 s
                    }
                    Thread.sleep((long) (wait * 1000) + 100);
                    continue;
                }
                if (r.statusCode() >= 300) autoLog("DISCORD could not send a message: HTTP " + r.statusCode() + " " + r.body());
                return;
            }
        }

        private final class Listener implements WebSocket.Listener {
            private final int gen;
            private final StringBuilder buf = new StringBuilder();

            Listener(int gen) {
                this.gen = gen;
            }

            @Override
            public void onOpen(WebSocket w) {
                ws = w;                                                  // before anything arrives: Discord's hello can come at once
                autoLog("DISCORD gateway open");
                w.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                buf.append(data);
                if (last) {
                    String msg = buf.toString();
                    buf.setLength(0);
                    if (gen == generation) {
                        try {
                            handle(msg);
                        } catch (Throwable t) {
                            autoLog("DISCORD error handling a message: " + t);
                        }
                    }
                }
                w.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                closed(gen, code, reason);
                return null;
            }

            @Override
            public void onError(WebSocket w, Throwable error) {
                closed(gen, -1, String.valueOf(error));
            }
        }
    }

    // ============================== /radiantalert ad ==============================

    private static String adNormalize(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i));
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    private void adStart(MinecraftClient client, String text) {
        String t = text.trim();
        if (t.startsWith("/")) t = t.substring(1).trim();
        if (t.regionMatches(true, 0, "ad ", 0, 3)) t = t.substring(3).trim();   // typing "ad ..." or "/ad ..." as well is fine
        if (t.isEmpty()) {
            say(client, "Usage: /radiantalert ad <the text of the ad>");
            return;
        }
        adText = t;
        String norm = adNormalize(t);
        adKey = norm.length() > 26 ? norm.substring(0, 26) : norm;
        adEnabled = true;
        adWatching = false;
        adNextAt = 0;
        adCount = 0;
        adOk = 0;
        adFail = 0;
        adRetried = false;
        saveAdFile();
        autoLog("AD started: /ad " + adText);
        say(client, "Ad on: I'll run /ad " + adText + " now and then every 5 minutes, and check that it shows in the global chat. "
            + "Stop with /radiantalert ad (no text) or /radiantalert stop.");
    }

    private void adStopOrStatus(MinecraftClient client) {
        if (!adEnabled) {
            if (!adText.isEmpty()) {                                  // the ad is remembered: start it again
                say(client, "Using the saved ad: /ad " + adText);
                adStart(client, adText);
                return;
            }
            say(client, "Usage: /radiantalert ad <the text of the ad> - runs /ad <text> every 5 minutes and checks it shows in the global chat.");
            return;
        }
        adEnabled = false;
        adWatching = false;
        saveAdFile();
        autoLog("AD stopped after " + adCount + " sent (" + adOk + " seen in chat, " + adFail + " not seen)");
        say(client, "Ad off. " + adCount + " sent: " + adOk + " seen in the global chat, " + adFail + " not seen.");
    }

    /** Every tick: send the ad when it is due, and say so if it did not show up in the chat. */
    private void adTick(MinecraftClient client) {
        if (!adEnabled || client.player == null || client.world == null || client.currentScreen instanceof DeathScreen) return;
        long now = System.currentTimeMillis();
        if (adWatching && now - adSentAt > 15000) {                 // sent, but nothing in the chat for 15 seconds
            adWatching = false;
            adFail++;
            autoLog("AD #" + adCount + " did NOT show in the chat within 15 s");
            say(client, "Ad #" + adCount + " did NOT show in the global chat (" + adOk + " seen, " + adFail + " not seen so far)."
                + (adRetried ? "" : " Trying once more in a minute."));
            if (!adRetried) {
                adRetried = true;
                adNextAt = now + 60000;
            } else {
                adRetried = false;
                adNextAt = adSentAt + AD_INTERVAL_MS;
            }
        }
        if (!adWatching && now >= adNextAt) {
            adCount++;
            adNotes = 0;
            adSentAt = now;
            adWatching = true;
            adNextAt = now + AD_INTERVAL_MS;
            client.player.networkHandler.sendChatCommand("ad " + adText);
            autoLog("AD #" + adCount + " sent: /ad " + adText);
            say(client, "Ad #" + adCount + " sent - checking that it shows in the global chat...");
        }
    }

    /** Every chat line: is it our ad coming back (it went through), or the server saying why not (a wait, not enough money...)? */
    private void adCheckChat(String text, String lower) {
        if (!adEnabled || !adWatching || text.startsWith("[RadiantAlert]")) return;
        long now = System.currentTimeMillis();
        if (adKey.length() >= 4 && adNormalize(text).contains(adKey)) {
            adWatching = false;
            adOk++;
            adRetried = false;
            final double secs = (now - adSentAt) / 1000.0;
            final int n = adCount;
            MinecraftClient c = MinecraftClient.getInstance();
            autoLog(String.format("AD #%d went through: seen in the chat after %.1f s", n, secs));
            c.execute(() -> say(c, String.format("Ad #%d went through - it showed in the global chat after %.1f s (%d seen, %d not).", n, secs, adOk, adFail)));
            return;
        }
        if (now - adSentAt < 15000 && adNotes < 4 && (lower.contains("advert") || lower.contains("cooldown") || lower.contains("wait")
                || lower.contains("afford") || lower.contains("not enough") || lower.contains("usage") || lower.contains("/ad")
                || lower.contains("unknown or incomplete") || lower.contains("permission"))) {
            adNotes++;
            autoLog("AD the server said: " + text);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b").matcher(lower);
            long wait = 0;
            while (m.find()) {                                         // "you must wait 3m 20s" -> try again after that
                long v = Long.parseLong(m.group(1));
                String u = m.group(2);
                wait += (u.startsWith("h") ? 3600 : u.startsWith("m") ? 60 : 1) * v;
            }
            if (wait > 0 && wait < 3600) {
                adWatching = false;
                adNextAt = now + wait * 1000 + 3000;
                adCount--;                                             // that one was not sent
                autoLog("AD cooldown: next try in " + wait + " s");
            }
        }
    }

    // ============================== Paradox Pokémon: the Alakazam spoon ==============================

    private static boolean isAlakazamSpoon(ItemStack s) {
        if (s.isEmpty()) return false;
        String id = itemIdOf(s);
        String name = itemNameOf(s).toLowerCase(Locale.ROOT);
        return (id.contains("alakazam") && id.contains("spoon")) || (name.contains("alakazam") && name.contains("spoon"));
    }

    /**
     * A Paradox Pokémon spawned: right-click with the Alakazam spoon. If it is not in a hand but in the inventory it is moved
     * into the off-hand first. Returns true if the spoon was used (false: there is none, so the Paradox Pokémon has to be avoided).
     */
    private boolean useAlakazamSpoon(MinecraftClient client, String why) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.interactionManager == null) return false;
        long now = System.currentTimeMillis();
        if (now < noSpoonUntil) {
            autoLog("PARADOX " + why + " - not using the spoon for now: keeping away from it");
            return false;
        }
        if (now - lastSpoonAt < 3000) return lastSpoonOk;
        Hand hand = null;
        if (isAlakazamSpoon(player.getMainHandStack())) hand = Hand.MAIN_HAND;
        else if (isAlakazamSpoon(player.getOffHandStack())) hand = Hand.OFF_HAND;
        if (hand == null) {
            int slot = -1;
            for (int i = 0; i < 36; i++) {
                if (isAlakazamSpoon(player.getInventory().getStack(i))) { slot = i; break; }
            }
            if (slot >= 0) {                                              // swap it into the off-hand (button 40 = off-hand)
                int handlerSlot = slot < 9 ? 36 + slot : slot;
                client.interactionManager.clickSlot(player.playerScreenHandler.syncId, handlerSlot, 40, SlotActionType.SWAP, player);
                autoLog("PARADOX moved the Alakazam spoon from inventory slot " + slot + " into the off-hand");
                hand = Hand.OFF_HAND;
            }
        }
        lastSpoonAt = now;
        if (hand == null) {
            lastSpoonOk = false;
            autoLog("PARADOX " + why + " - no Alakazam spoon in a hand or the inventory: keeping away from it");
            return false;
        }
        lastSpoonOk = true;
        client.interactionManager.interactItem(player, hand);
        player.swingHand(hand);
        autoLog("PARADOX " + why + " - right-clicked with the Alakazam spoon (" + hand + ")");
        say(client, "A Paradox Pokémon spawned - used the Alakazam spoon.");
        return true;
    }

    private static boolean hasAspect(Pokemon p, String word) {
        for (String a : p.getAspects()) {
            if (a.toLowerCase(Locale.ROOT).contains(word)) return true;
        }
        return false;
    }

    /** The closest Alpha / Paradox Pokémon that is close enough to be a danger (it keeps being one until it is well away). */
    private PokemonEntity nearestThreat(MinecraftClient client, Vec3d base) {
        if (!areaZeroMode) return null;
        PokemonEntity best = null;
        double bestD = Double.MAX_VALUE;
        Iterator<Map.Entry<UUID, PokemonEntity>> it = dangerMons.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PokemonEntity> entry = it.next();
            PokemonEntity e = entry.getValue();
            if (e.isRemoved() || !e.isAlive()) { it.remove(); continue; }
            boolean paradox = PARADOX_SPECIES.contains(normalizedName(e.getPokemon()));
            if (paradox && spoonHandled.contains(entry.getKey())) continue;     // the spoon deals with that one
            double d = Math.hypot(e.getX() - base.x, e.getZ() - base.z);
            if (d < (fleeing ? 125 : 90) && d < bestD) { bestD = d; best = e; }
        }
        if (best != null != fleeing) autoLog(best != null ? "DANGER an Alpha / Paradox Pokémon is close - getting away from it" : "DANGER it is far enough away now");
        fleeing = best != null;
        return best;
    }

    // ============================== Area Zero: ride Ursaluna and hunt dowsing spots ==============================
    //
    // /radiantalert areazero: send out Ursaluna and get on it (the "ride" button in the same wheel as "shoulder"), hold the
    // Zygarde Cube, then ride around Area Zero until the dowsing bar shows up, follow it to the spawn spot (the particle gives
    // the exact coordinates once you are within about 20 blocks) and ride onto it. Then on to the next one. The route planner
    // is told how much bigger Ursaluna with a rider is than a player, so it keeps to places that are wide and high enough.

    private static final double DOWSE_CELL = 120;       // the bar shows up within ~98 blocks, so cell centres this far apart cover everything
    private static final double DOWSE_RADIUS = 450;     // how far from where it started it explores
    private boolean dowseStarted = false;
    private double dowseOriginX = 0, dowseOriginZ = 0;
    private final Set<Long> dowseVisited = new HashSet<>();
    private final Set<Long> dowseBadCells = new HashSet<>();
    private Vec3d dowseGoal = null;                      // where it is wandering to
    private long dowseGoalAt = 0, dowseRideRetryAt = 0, dowseTrackStart = 0, dowseLastFound = 0, dowseForceUntil = 0, dowseSpotWaitSince = 0;
    private boolean dowseRideDisabled = false, dowseCubeWarned = false, dowseOutsideWarned = false;
    private int dowseRideNoSpecies = 0, dCubeMissing = 0, dFrozenWindows = 0;
    private boolean dRemountTrigger = false;
    private long dowseCubeAlertAt = 0;
    private int dowseCount = 0, dowseStuckResets = 0;
    private int dTicks = 0;
    private String dMode = "";
    private String dForceMode = "";
    // walking
    private List<BlockPos> dPath = List.of();
    private int dPathIndex = 0, dReplanIn = 0, dFailedPlans = 0, dStuckTicks = 0, dStuckStrikes = 0, dBackTicks = 0, dSteerTicks = 0, dPlanCount = 0;
    private int dProbeSign = 1;
    private Vec3d dPlanGoal = null;
    private double dStuckX = 0, dStuckZ = 0;
    private boolean dUseSteer = false;
    private int dAlignTicks = 0, dCollideTicks = 0, dMarginBonus = 0;
    private long dMarginBonusUntil = 0, dTrendHandled = 0, dHeadingChangedAt = 0, dLastStateLog = 0, dLostUntil = 0;
    private double dHeading = 0;            // chasing the bar: which way we are going (a yaw in radians; forward = (-sin, cos))
    private boolean dSprinting = false, dBarWasActive = false, dPlanTight = false, dPlanPartial = false, dNeedReplan = false, dRouteLocked = false;
    private List<Vec3d> dCands = new ArrayList<>();       // far points to try running to (one is planned per tick)
    private int dCandFails = 0, dBrakeTicks = 0;
    private boolean dSlow = false, dBarWasOn = false;
    private long dBarLastActiveAt = 0, dReturnUntil = 0;
    private Vec3d dLastBarPos = null, dLastEstimate = null, dReturnTo = null;
    private ScanBar dLastBarRef = null;
    private double dLegHeading = 0, dLegStartLevel = -1;
    private RideNav dNav = null;                           // the route planner for the hunt (and its cache of what the blocks are)
    private long dNavAt = 0, dNoRouteSince = 0, dDirectUntil = 0;
    private List<BlockPos> dNextPath = null;               // the next route, planned while still riding the current one
    private Vec3d dNextGoal = null;
    private List<Vec3d> dNextCands = new ArrayList<>();
    private int dNextTries = 0;
    private int dNavMargin = -1, dNavHeight = -1, dNavBlocked = -1, dRelaxLevel = 0;
    private int dLegFailRounds = 0;
    private Pathfinder dChecker = null;                    // the last route search: also used to look ahead for walls and water
    private Vec3d dSearchCenter = null;     // searching in circles round where the bar pointed to
    private long dSearchUntil = 0, dLowSince = 0;
    private int dSearchIdx = 0;
    private double dBestLevel = -1;
    private volatile double mountStamina = -1;       // 0..1 from the ride_stamina_update packet (-1 = not seen)
    private volatile long mountStaminaAt = 0;
    private int staminaLogs = 0;
    /** How much room a ridden Ursaluna needs (the size read from the entity was not reliable): free blocks each side / above the ground. */
    private static final int RIDE_MARGIN = 2, RIDE_HEIGHT = 4;
    private final Set<Long> dBlocked = new HashSet<>();

    private static boolean inAreaZero(MinecraftClient client) {
        return client.world != null && client.world.getRegistryKey().getValue().getNamespace().equals("areazero");
    }

    private static boolean isZygardeCube(ItemStack s) {
        if (s.isEmpty()) return false;
        return itemIdOf(s).contains("zygarde_cube") || itemNameOf(s).toLowerCase(Locale.ROOT).contains("zygarde cube");
    }

    private static boolean hasZygardeCube(ClientPlayerEntity player) {
        for (int i = 0; i < 36; i++) {
            if (isZygardeCube(player.getInventory().getStack(i))) return true;
        }
        return false;
    }

    /** Sends Ursaluna out and gets on it, using the same machinery as the shoulder routine (the wheel's "ride" button). */
    private boolean startRide(MinecraftClient client, boolean manual) {
        ClientPlayerEntity player = client.player;
        if (player == null || player.hasVehicle()) return false;
        if (task != Task.IDLE && task != Task.DOWSE) return false;
        List<Pokemon> party;
        try {
            party = readParty();
        } catch (Throwable t) {
            autoLog("RIDE could not read the party: " + t);
            return false;
        }
        if (party.isEmpty()) {                                    // right after a respawn / warp the party can be unread for a moment
            autoLog("RIDE the party is not readable yet - trying again shortly");
            return false;
        }
        int slot = -1;
        for (int i = 0; i < party.size(); i++) {
            Pokemon p = party.get(i);
            if (p != null && p.getSpecies().getName().toLowerCase(Locale.ROOT).contains(RIDE_SPECIES)) { slot = i; break; }
        }
        if (slot < 0) {
            autoLog("RIDE no Ursaluna in the party (try " + (dowseRideNoSpecies + 1) + " of 4)");
            if (++dowseRideNoSpecies >= 4) dowseRideDisabled = true;   // only after several looks, a few seconds apart
            return false;
        }
        dowseRideNoSpecies = 0;
        shoulderSpecies = RIDE_SPECIES;
        shoulderLabel = "Ursaluna";
        rideMode = true;
        hoopaReturn = false;
        hSlot = slot;
        hAttempts = 2;                 // no shortcut message for riding: straight to the wheel
        hTicks = 0;
        hPrevSlot = -1;
        hGuiTicks = 0;
        hWheelClicked = false;
        hEntity = findOwnHoopa(client);
        resetRoute(client);
        task = Task.HOOPA;
        // the send-out message is a toggle: if the party says it is already out but it is not near us, recall it first, then throw it out here
        boolean stateOut = pokemonState(party.get(slot)).toLowerCase(Locale.ROOT).contains("sent");
        rideRecallFirst = hEntity == null && stateOut;
        rideRetriedSend = false;
        hStage = hEntity != null ? HStage.APPROACH : HStage.SELECT;
        autoLog("RIDE start Ursaluna slot=" + (slot + 1) + " alreadyOut=" + (hEntity != null) + " partyStateOut=" + stateOut);
        return true;
    }

    /** The hunt needs a Zygarde Cube in the inventory: without one it does not start, and says so (at once, then every 30 seconds). */
    private boolean dowseCubeOk(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return false;
        if (hasZygardeCube(player)) {
            dCubeMissing = 0;
            dowseCubeAlertAt = 0;
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - dowseCubeAlertAt > 30000) {
            dowseCubeAlertAt = now;
            autoLog("DOWSE not starting: no Zygarde Cube in the inventory");
            say(client, "There is NO Zygarde Cube in your inventory - Area Zero hunting won't start without one. Put it in your inventory and it starts by itself.");
            player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f, 0.6f);
        }
        return false;
    }

    private void startDowse(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        if (!dowseStarted) {
            dowseStarted = true;
            dowseOriginX = player.getX();
            dowseOriginZ = player.getZ();
            dowseVisited.clear();
            dowseBadCells.clear();
            dowseCount = 0;
            dowseStuckResets = 0;
            dowseRideDisabled = false;
            dowseCubeWarned = false;
            dowseRideRetryAt = 0;
            resetDowseDeep();
            autoLog(String.format("DOWSE start: exploring around %.0f, %.0f (radius %.0f)", dowseOriginX, dowseOriginZ, DOWSE_RADIUS));
        }
        task = Task.DOWSE;
        dTicks = 0;
        dowseGoal = null;
        dMode = "";
        dPath = List.of();
        dPathIndex = 0;
        dPlanGoal = null;
        dReplanIn = 0;
        dFailedPlans = 0;
        dStuckTicks = 0;
        dStuckStrikes = 0;
        dBackTicks = 0;
        dStuckX = player.getX();
        dStuckZ = player.getZ();
        dBlocked.clear();
    }

    private void stopDowse(MinecraftClient client, String message) {
        task = Task.IDLE;
        releaseKeys(client);
        dPath = List.of();
        autoLog("DOWSE stop: " + message);
        if (message != null && !message.isEmpty()) say(client, message);
    }

    private static long cellKey(double x, double z) {
        long ix = (long) Math.floor(x / DOWSE_CELL);
        long iz = (long) Math.floor(z / DOWSE_CELL);
        return (ix << 32) ^ (iz & 0xffffffffL);
    }

    private double[] dowseBounds(MinecraftClient client) {
        double minX = dowseOriginX - DOWSE_RADIUS;
        double maxX = dowseOriginX + DOWSE_RADIUS;
        double minZ = dowseOriginZ - DOWSE_RADIUS;
        double maxZ = dowseOriginZ + DOWSE_RADIUS;
        try {
            var border = client.world.getWorldBorder();
            if (border.getSize() < 20000) {                          // a real border: stay inside it
                minX = Math.max(minX, border.getBoundWest() + 15);
                maxX = Math.min(maxX, border.getBoundEast() - 15);
                minZ = Math.max(minZ, border.getBoundNorth() + 15);
                maxZ = Math.min(maxZ, border.getBoundSouth() - 15);
            }
        } catch (Throwable ignored) {
            // no border information
        }
        return new double[]{minX, maxX, minZ, maxZ};
    }

    /**
     * Far points to run to (50 to 170 blocks away): first the nearest unexplored grid cells, then random directions.
     * Each is tried for a complete, clear route, one per tick.
     */
    private List<Vec3d> wanderCandidates(MinecraftClient client, Vec3d base) {
        double[] b = dowseBounds(client);
        List<double[]> cells = new ArrayList<>();                    // {score, x, z}
        for (double cx = (Math.floor(b[0] / DOWSE_CELL) + 0.5) * DOWSE_CELL; cx <= b[1]; cx += DOWSE_CELL) {
            for (double cz = (Math.floor(b[2] / DOWSE_CELL) + 0.5) * DOWSE_CELL; cz <= b[3]; cz += DOWSE_CELL) {
                long key = cellKey(cx, cz);
                if (dowseVisited.contains(key) || dowseBadCells.contains(key)) continue;
                double d = Math.hypot(cx - base.x, cz - base.z);
                if (d < 50 || d > 170) continue;
                cells.add(new double[]{d * (0.8 + 0.4 * Math.random()), cx, cz});
            }
        }
        cells.sort(Comparator.comparingDouble(c -> c[0]));
        List<Vec3d> out = new ArrayList<>();
        for (int i = 0; i < Math.min(4, cells.size()); i++) out.add(new Vec3d(cells.get(i)[1], base.y, cells.get(i)[2]));
        for (int i = 0; i < 5; i++) {
            double ang = Math.random() * Math.PI * 2;
            double dist = 80 + Math.random() * 50;
            double x = MathHelper.clamp(base.x + Math.cos(ang) * dist, b[0], b[1]);
            double z = MathHelper.clamp(base.z + Math.sin(ang) * dist, b[2], b[3]);
            if (Math.hypot(x - base.x, z - base.z) < 40) continue;
            out.add(new Vec3d(x, base.y, z));
        }
        if (cells.isEmpty() && dowseVisited.size() > 20) {          // everything has been seen: start over
            dowseVisited.clear();
            dowseBadCells.clear();
        }
        return out;
    }

    /**
     * The directions to try for climbing out of a hole, best first: a wall that is only one block high with room above it is a
     * way up; open ground at the same level may lead out too; a higher wall is not a way up. Directions are at least 40° apart.
     */
    private List<Float> escapeYaws(MinecraftClient client, Vec3d base) {
        int by = MathHelper.floor(base.y + 0.05);
        List<double[]> scored = new ArrayList<>();                    // {score, yaw}
        for (int k = 0; k < 16; k++) {
            float yaw = k * 22.5f;
            double fx = -Math.sin(Math.toRadians(yaw));
            double fz = Math.cos(Math.toRadians(yaw));
            double score = 5;                                         // nothing in the way at this level: it may lead out
            for (double d = 1.5; d <= 4.0; d += 0.5) {
                int cx = MathHelper.floor(base.x + fx * d);
                int cz = MathHelper.floor(base.z + fz * d);
                if (solidCell(client.world, cx, by, cz)) {            // a wall: a step of one block with room above is the way up
                    boolean freeAbove = !solidCell(client.world, cx, by + 1, cz) && !solidCell(client.world, cx, by + 2, cz)
                        && !solidCell(client.world, cx, by + 3, cz);
                    score = freeAbove ? 10 - d : 0.2;
                    break;
                }
            }
            scored.add(new double[]{score, yaw});
        }
        scored.sort((a, b) -> Double.compare(b[0], a[0]));
        List<Float> out = new ArrayList<>();
        for (double[] sc : scored) {
            if (sc[0] < 0.4) continue;
            boolean apart = true;
            for (float y : out) {
                if (Math.abs(MathHelper.wrapDegrees((float) sc[1] - y)) < 40) apart = false;
            }
            if (apart) out.add((float) sc[1]);
            if (out.size() >= 6) break;
        }
        return out;
    }

    /** Mounted but not able to move at all: press R (the same message: Ursaluna goes back into its ball), then the ride routine throws it out and gets on. */
    private void dowseRemount(MinecraftClient client, long now) {
        autoLog("DOWSE cannot move on Ursaluna - recalling it (R) and getting on again");
        if (client.player != null) trackIncident(client, "cannot move on Ursaluna", client.player.getVehicle() != null ? client.player.getVehicle().getPos() : client.player.getPos(), client.player.getYaw());
        releaseKeys(client);
        dPath = List.of();
        dowseGoal = null;
        dRouteLocked = false;
        dNextPath = null;
        dNextGoal = null;
        dStuckStrikes = 0;
        try {
            List<Pokemon> party = readParty();
            for (int i = 0; i < party.size(); i++) {
                Pokemon p = party.get(i);
                if (p != null && p.getSpecies().getName().toLowerCase(Locale.ROOT).contains(RIDE_SPECIES)) {
                    trySendOutPacket(i);
                    break;
                }
            }
        } catch (Throwable t) {
            autoLog("DOWSE could not recall Ursaluna: " + t);
        }
        dowseRideRetryAt = now + 2500;                               // time to go back into the ball; then the normal ride routine runs
    }

    // ============================== The dowsing spot's reward ==============================
    //
    // A little after a spot is collected the server says "x Zygarde Cells have appeared!" (stand near the spot, hold the Zygarde Cube
    // and right-click every cell) or "A Blue / Red Zygarde Core has appeared! Catch it!" (a real Pokémon: throw balls at it).

    private static final long REWARD_WAIT_MS = 5_000L;         // how long to wait at the spot for the first message
    private static final long REWARD_MORE_MS = 5_000L;         // and for more (more cells, another Core) after each reward
    private int rewardState = 0;                               // 0 none, 1 waiting for a message, 2 collecting cells, 3 catching Cores
    private long rewardStateAt = 0, rewardSpotAt = 0, rewardNextAt = 0, rewardWaitMs = REWARD_WAIT_MS;
    private Vec3d rewardSpot = null;
    private boolean rewardDumped = false, rewardRecalled = false, cellsPending = false;
    private int coresPending = 0, cellsSeen = 0;
    private final ConcurrentLinkedQueue<String> rewardQueue = new ConcurrentLinkedQueue<>();   // "cells:5", "core:Blue" from the chat
    private final Map<UUID, Integer> rewardTries = new HashMap<>();

    private void rewardFinish(String why) {
        autoLog("REWARD done: " + why);
        rewardState = 0;
        cellsPending = false;
        coresPending = 0;
        rewardQueue.clear();
        dowseGoal = null;
        dPath = List.of();
    }

    /** One reward is done: on to the next Core if there is one, otherwise wait a little for more before carrying on with the hunt. */
    private void rewardNext(long now) {
        rewardState = coresPending > 0 ? 3 : 1;
        rewardStateAt = now;
        rewardWaitMs = REWARD_MORE_MS;
        rewardRecalled = false;
        rewardTries.clear();
        dowseGoal = null;
        dPath = List.of();
    }

    /** Sends back into their balls any Pokémon of yours that is out and is not Ursaluna (the same message as pressing R for it). */
    private boolean recallStrays(MinecraftClient client) {
        if (client.player == null || client.world == null) return false;
        boolean any = false;
        try {
            List<Pokemon> party = readParty();
            for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class, client.player.getBoundingBox().expand(40),
                    x -> client.player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved())) {
                if (pe.getPokemon().getSpecies().getName().toLowerCase(Locale.ROOT).contains(RIDE_SPECIES)) continue;
                for (int i = 0; i < party.size(); i++) {
                    Pokemon p = party.get(i);
                    if (p != null && p.getUuid().equals(pe.getPokemon().getUuid())) {
                        trySendOutPacket(i);
                        autoLog("RIDE recalled " + pe.getPokemon().getSpecies().getName() + " (it was out and in the way)");
                        any = true;
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            autoLog("RIDE could not check for other Pokémon that are out: " + t);
        }
        return any;
    }

    /** Gets the Zygarde Cube out of your hands (it gets in the way of the shoulder and ride wheel). True if it moved something. */
    private boolean stowCube(MinecraftClient client, ClientPlayerEntity player) {
        boolean changed = false;
        if (isZygardeCube(player.getMainHandStack())) {
            int pick = -1;
            for (int i = 0; i < 9 && pick < 0; i++) if (player.getInventory().getStack(i).isEmpty()) pick = i;
            for (int i = 0; i < 9 && pick < 0; i++) if (!isZygardeCube(player.getInventory().getStack(i))) pick = i;
            if (pick >= 0) {
                player.getInventory().selectedSlot = pick;
                changed = true;
            }
        }
        if (isZygardeCube(player.getOffHandStack()) && client.interactionManager != null) {
            for (int i = 9; i < 36; i++) {
                if (player.getInventory().getStack(i).isEmpty()) {
                    client.interactionManager.clickSlot(player.playerScreenHandler.syncId, i, 40, SlotActionType.SWAP, player);
                    changed = true;
                    break;
                }
            }
        }
        return changed;
    }

    /** The same message as pressing R for Ursaluna: it goes back into its ball (and you are off it). */
    private void recallRideMon() {
        try {
            List<Pokemon> party = readParty();
            for (int i = 0; i < party.size(); i++) {
                Pokemon p = party.get(i);
                if (p != null && p.getSpecies().getName().toLowerCase(Locale.ROOT).contains(RIDE_SPECIES)) {
                    trySendOutPacket(i);
                    return;
                }
            }
        } catch (Throwable t) {
            autoLog("REWARD could not recall Ursaluna: " + t);
        }
    }

    /** Puts the Zygarde Cube in the main hand (swapping it out of the inventory if needed). True when it is held. */
    private boolean rewardHoldCube(MinecraftClient client, ClientPlayerEntity player) {
        if (isZygardeCube(player.getMainHandStack())) return true;
        for (int i = 0; i < 9; i++) {
            if (isZygardeCube(player.getInventory().getStack(i))) {
                player.getInventory().selectedSlot = i;
                return false;                                      // held from the next tick
            }
        }
        for (int i = 9; i < 36; i++) {
            if (isZygardeCube(player.getInventory().getStack(i)) && client.interactionManager != null) {
                client.interactionManager.clickSlot(player.playerScreenHandler.syncId, i, player.getInventory().selectedSlot, SlotActionType.SWAP, player);
                return false;
            }
        }
        return false;
    }

    /** The cells near the spot: wild Zygarde Pokémon, or anything whose type, name or item name says Zygarde / cell. */
    private List<Entity> rewardCells(MinecraftClient client, ClientPlayerEntity player, Vec3d center) {
        List<Entity> out = new ArrayList<>();
        Box box = new Box(center.x - 35, center.y - 15, center.z - 35, center.x + 35, center.y + 15, center.z + 35);
        for (Entity e : client.world.getOtherEntities(player, box)) {
            if (e.isRemoved() || e == player.getVehicle() || e instanceof PlayerEntity) continue;
            if (e instanceof PokemonEntity pe) {
                if (pe.getOwnerUuid() == null && pe.getPokemon().getSpecies().getName().toLowerCase(Locale.ROOT).contains("zygarde")) out.add(e);
                continue;
            }
            String type = Registries.ENTITY_TYPE.getId(e.getType()).toString().toLowerCase(Locale.ROOT);
            String name = e.hasCustomName() ? e.getCustomName().getString().toLowerCase(Locale.ROOT) : "";
            String item = e instanceof ItemEntity ie ? ie.getStack().getName().getString().toLowerCase(Locale.ROOT) : "";
            String all = type + " " + name + " " + item;
            if (all.contains("zygarde") || all.contains("cell")) out.add(e);
        }
        return out;
    }

    private void rewardDump(MinecraftClient client, ClientPlayerEntity player, Vec3d center) {
        autoLog("REWARD nothing that looks like a cell near " + xyz(center) + ". Entities within 25 blocks:");
        int n = 0;
        for (Entity e : client.world.getOtherEntities(player, new Box(center.x - 25, center.y - 12, center.z - 25, center.x + 25, center.y + 12, center.z + 25))) {
            if (e instanceof PlayerEntity) continue;
            if (n++ >= 40) break;
            autoLog("REWARD   " + Registries.ENTITY_TYPE.getId(e.getType()) + (e.hasCustomName() ? " \"" + e.getCustomName().getString() + "\"" : "")
                + (e instanceof PokemonEntity pe ? " (" + pe.getPokemon().getSpecies().getName() + ")" : "")
                + " at " + xyz(e.getPos()) + " dist " + String.format("%.1f", player.distanceTo(e)));
        }
    }

    private void rewardInteract(MinecraftClient client, ClientPlayerEntity player, Entity e) {
        if (client.interactionManager == null) return;
        client.interactionManager.interactEntityAtLocation(player, e, new EntityHitResult(e, e.getBoundingBox().getCenter()), Hand.MAIN_HAND);
        client.interactionManager.interactEntity(player, e, Hand.MAIN_HAND);
        player.swingHand(Hand.MAIN_HAND);
    }

    private void dowseReward(MinecraftClient client, ClientPlayerEntity player, Entity mount, Vec3d base, long now) {
        // what the server has said since the last tick (several messages can have come: more cells, more Cores)
        String msg;
        while ((msg = rewardQueue.poll()) != null) {
            if (rewardSpot == null || now - rewardSpotAt > 300000) rewardSpot = base;
            rewardSpotAt = now;
            if (msg.startsWith("core:")) {
                coresPending++;
            } else {
                cellsPending = true;
                try {
                    cellsSeen = Integer.parseInt(msg.substring(6));
                } catch (Throwable ignored) {
                    cellsSeen = 0;
                }
            }
            autoLog("REWARD queued " + msg + " (cores waiting " + coresPending + ")");
        }
        if (cellsPending) {                                             // cells first (they are collected while riding), then the Cores
            cellsPending = false;
            if (rewardState != 2) {
                rewardState = 2;
                rewardRecalled = false;
                rewardTries.clear();
                rewardDumped = false;
                say(client, "Zygarde Cells appeared" + (cellsSeen > 0 ? " (" + cellsSeen + ")" : "") + " - collecting them with the Zygarde Cube.");
            }
            rewardStateAt = now;
        } else if (coresPending > 0 && rewardState != 2 && rewardState != 3) {
            rewardState = 3;
            rewardStateAt = now;
            rewardRecalled = false;
            say(client, "A Zygarde Core appeared - going to catch it" + (coresPending > 1 ? " (" + coresPending + " of them)." : "."));
        }
        if (rewardState == 0) return;
        Vec3d spot = rewardSpot != null ? rewardSpot : base;

        if (rewardState == 1) {                                        // waiting at the spot for a message
            if (now - rewardStateAt > rewardWaitMs) {
                rewardFinish("nothing more came within " + (rewardWaitMs / 1000) + " s");
                return;
            }
            if (Math.hypot(base.x - spot.x, base.z - spot.z) > 6) {    // moved away from the spot (by you): that is the end of the wait
                rewardFinish("moved away from the spot");
                return;
            }
            releaseKeys(client);
            return;
        }

        if (rewardState == 3) {                                        // a Core: a real Pokémon, catch it
            if (now - rewardStateAt > 25000) {
                autoLog("REWARD a Zygarde Core never showed up");
                discordUpdate("A Zygarde Core was announced, but I never found it.");
                coresPending--;
                rewardNext(now);
                return;
            }
            if (mount != null) {                                       // catch it on foot: Ursaluna goes back into its ball first
                if (!rewardRecalled) {
                    rewardRecalled = true;
                    recallRideMon();
                    rewardNextAt = now + 1800;
                }
                releaseKeys(client);
                return;
            }
            PokemonEntity core = null;
            double best = 1e9;
            for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class, player.getBoundingBox().expand(60), x -> x.getOwnerUuid() == null && !x.isRemoved())) {
                if (!pe.getPokemon().getSpecies().getName().toLowerCase(Locale.ROOT).contains("zygarde")) continue;
                double d = Math.hypot(pe.getX() - spot.x, pe.getZ() - spot.z);
                if (d < best) { best = d; core = pe; }
            }
            if (core == null) {
                releaseKeys(client);
                return;
            }
            autoLog("REWARD catching a Zygarde Core at " + xyz(core.getPos()) + " (" + coresPending + " waiting)");
            coresPending--;
            rewardNext(now);                                           // (the hunt comes back to this: the next Core, or waiting for more)
            stopDowse(client, "");
            startCoreCatch(client, core);
            return;
        }

        // rewardState == 2: the cells - collected on foot (off Ursaluna), through water if need be: they are very valuable
        if (mount != null) {
            if (!rewardRecalled) {
                rewardRecalled = true;
                recallRideMon();
                rewardNextAt = now + 1800;
            }
            releaseKeys(client);
            return;
        }
        if (now - rewardStateAt > 90000) {
            discordUpdate("Stopped collecting the Zygarde Cells after 90 s.");
            rewardNext(now);
            return;
        }
        if (!rewardHoldCube(client, player)) {
            releaseKeys(client);
            if (now - rewardStateAt > 6000) {
                say(client, "I can't find the Zygarde Cube to collect the cells with.");
                discordUpdate("I could not collect the Zygarde Cells: no Zygarde Cube found.");
                rewardNext(now);
            }
            return;
        }
        Entity next = null;
        double bestD = 1e9;
        for (Entity e : rewardCells(client, player, spot)) {
            if (rewardTries.getOrDefault(e.getUuid(), 0) >= 4) continue;       // would not collect: leave it
            double d = player.distanceTo(e);
            if (d < bestD) { bestD = d; next = e; }
        }
        if (next == null) {
            if (rewardTries.isEmpty() && now - rewardStateAt < 9000) {          // none seen yet: they may take a moment to show
                releaseKeys(client);
                return;
            }
            if (rewardTries.isEmpty()) {
                if (!rewardDumped) {
                    rewardDumped = true;
                    rewardDump(client, player, spot);
                }
                say(client, "I can't find the Zygarde Cells near the spot (details in radiantalert-auto.txt).");
                discordUpdate("Zygarde Cells spawned but I could not find them to collect.");
            } else {
                autoLog("REWARD cells collected (" + rewardTries.size() + ")");
                discordUpdate("Collected the Zygarde Cells (" + rewardTries.size() + ").");
            }
            rewardNext(now);
            return;
        }
        Vec3d eye = player.getEyePos();
        double reach = eye.distanceTo(next.getBoundingBox().getCenter());
        if (reach <= 3.6) {                                            // in reach: right-click it (a few times a second)
            releaseKeys(client);
            if (now >= rewardNextAt) {
                rewardNextAt = now + 450;
                rewardTries.merge(next.getUuid(), 1, Integer::sum);
                rewardInteract(client, player, next);
                autoLog("REWARD right-clicked " + Registries.ENTITY_TYPE.getId(next.getType()) + " at " + xyz(next.getPos()));
            }
        } else {
            dowseWalk(client, player, next.getPos(), 1.2, 60.0, false, 3);        // straight at it (water or not)
        }
    }

    /** Sitting still in Area Zero: is there a reason to move now (a bar, a spot, a reward, something dangerous near)? */
    private boolean dowseNeedsToMove(MinecraftClient client) {
        if (client.player == null) return false;
        if (scanBarActive || scanExact != null || rewardState != 0 || !rewardQueue.isEmpty() || dRemountTrigger) return true;
        Entity v = client.player.getVehicle();
        try {
            return nearestThreat(client, v != null ? v.getPos() : client.player.getPos()) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Is the player holding a movement key on the keyboard (the bot never presses physical keys)? */
    private boolean userSteering(MinecraftClient client) {
        try {
            long window = client.getWindow().getHandle();
            for (KeyBinding kb : new KeyBinding[]{client.options.forwardKey, client.options.backKey, client.options.leftKey,
                    client.options.rightKey, client.options.jumpKey, client.options.sneakKey}) {
                int code = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey()).getCode();
                if (code > 0 && InputUtil.isKeyPressed(window, code)) return true;
            }
        } catch (Throwable ignored) {
            // cannot tell: carry on as normal
        }
        return false;
    }

    private static boolean solidish(ClientWorld world, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState st = world.getBlockState(pos);
        if (st.isAir()) return false;
        VoxelShape sh = st.getCollisionShape(world, pos);
        return !sh.isEmpty() && sh.getMax(Direction.Axis.Y) > 0.6;
    }

    /**
     * How far ahead (blocks) along a heading is there something the mount cannot just ride over: ground that rises two blocks or more
     * at once, or a wall, a tree or a low roof where its body goes (checked across its width)? Gentle slopes and one-block steps are
     * fine. -1 if the way is clear.
     */
    private static double obstacleDistance(ClientWorld world, Vec3d from, float yawDeg, double reach) {
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        double px = -fz, pz = fx;
        int y0 = MathHelper.floor(from.y + 0.05);
        double[] sides = {0.0, -1.3, 1.3};                          // the middle and the two sides of the mount
        int[] prev = {y0, y0, y0};
        for (double d = 1.0; d <= reach; d += 0.75) {
            for (int i = 0; i < 3; i++) {
                int x = MathHelper.floor(from.x + fx * d + px * sides[i]);
                int z = MathHelper.floor(from.z + fz * d + pz * sides[i]);
                int g = Integer.MIN_VALUE;                              // where the feet would be in this column: ground under it, and 4 free above
                for (int y = prev[i] - 2; y <= prev[i] + 3; y++) {
                    if (solidish(world, x, y - 1, z) && !solidish(world, x, y, z) && !solidish(world, x, y + 1, z)
                            && !solidish(world, x, y + 2, z) && !solidish(world, x, y + 3, z)) {
                        g = y;
                        break;
                    }
                }
                if (g == Integer.MIN_VALUE) {
                    // no room to stand: something solid where its body goes (a wall, a tree, a floating block, a roof) is an obstacle;
                    // a drop is not
                    if (solidish(world, x, prev[i], z) || solidish(world, x, prev[i] + 1, z) || solidish(world, x, prev[i] + 2, z)
                            || solidish(world, x, prev[i] + 3, z)) return d;
                    continue;
                }
                if (g - prev[i] >= 2) return d;                                                               // a step of two blocks or more
                prev[i] = g;
            }
        }
        return -1;
    }

    /**
     * Walks along the planned route ahead (about 30 blocks of it, not just straight on) and checks a corridor round it for anything the
     * mount cannot go through: {distance along the route, x, y, z of the route there}, or null if it is clear.
     */
    private double[] routeObstacle(ClientWorld world, Vec3d base, boolean waterCounts) {
        if (dPath.isEmpty()) return null;
        double halfW = Math.max(1.5, dNavMargin + 0.4);
        double[] sides = {0.0, -halfW * 0.5, halfW * 0.5, -halfW, halfW};
        double along = 0;
        Vec3d prev = base;
        int start = Math.max(0, Math.min(dPathIndex, dPath.size() - 1));
        for (int i = start; i < dPath.size() && along < 30; i++) {
            BlockPos n = dPath.get(i);
            Vec3d np = new Vec3d(n.getX() + 0.5, n.getY(), n.getZ() + 0.5);
            double seg = Math.hypot(np.x - prev.x, np.z - prev.z);
            if (seg < 0.05) {
                prev = np;
                continue;
            }
            double ux = (np.x - prev.x) / seg, uz = (np.z - prev.z) / seg;
            double px = -uz, pz = ux;
            for (double t = 0.4; t <= seg; t += 0.6) {
                double cx = prev.x + ux * t, cz = prev.z + uz * t;
                int y = n.getY();
                for (double side : sides) {
                    int x = MathHelper.floor(cx + px * side), z = MathHelper.floor(cz + pz * side);
                    if (solidish(world, x, y + 1, z) || solidish(world, x, y + 2, z) || solidish(world, x, y + 3, z)) {
                        return new double[]{along + t, cx, y, cz, 0};
                    }
                    if (waterCounts && (!world.getFluidState(new BlockPos(x, y, z)).isEmpty() || !world.getFluidState(new BlockPos(x, y - 1, z)).isEmpty())) {
                        return new double[]{along + t, cx, y, cz, 1};      // water
                    }
                }
            }
            along += seg;
            prev = np;
        }
        return null;
    }

    /** The nearest of water / lava and obstacles ahead (-1 = clear). */
    private static double blockedDistance(ClientWorld world, Vec3d from, float yawDeg, double reach, boolean waterCounts) {
        double o = obstacleDistance(world, from, yawDeg, reach);
        double w = waterCounts ? wetDistance(world, from, yawDeg, reach) : -1;
        if (o < 0) return w;
        if (w < 0) return o;
        return Math.min(o, w);
    }

    /** Swerve away from what is ahead (toward the freer side) without slowing down; it eases off again once the way is clear. */
    private float obstacleBias(ClientWorld world, Vec3d base, float headYaw, double bps, boolean waterCounts, double aheadD) {
        // Only something it cannot simply slow down for makes it steer; it picks a side once and keeps to it until the way is clear, so it
        // does not sweep left and right.
        double safe = 5.0 + bps * 0.5;
        if (aheadD > 0 && aheadD < safe) {
            if (Math.abs(dObsBias) < 3.0f) {
                double best = -1;
                float bestOff = 40;
                for (float off : new float[]{-40, 40, -80, 80}) {
                    double d = blockedDistance(world, base, headYaw + off, 14, waterCounts);
                    double free = d < 0 ? 15 : d;
                    if (free > best + 0.01) {
                        best = free;
                        bestOff = off;
                    }
                }
                dObsDir = Math.signum(bestOff);
            }
            float u = (float) MathHelper.clamp((safe - aheadD) / safe, 0.0, 1.0);
            dObsUrgency = Math.max(dObsUrgency * 0.9f, u);
            dObsBias = MathHelper.clamp(dObsBias + dObsDir * (2.0f + 4.0f * u), -35.0f, 35.0f);
        } else {
            dObsBias *= 0.8f;
            dObsUrgency *= 0.85f;
        }
        return dObsBias;
    }

    /** How fast (degrees a second) the mount can turn at this speed (blocks a second): 110 standing, still 85 at 15, only about 38 flat out. */
    private static double turnRateAt(double bps) {
        if (bps <= 10) return 110;
        if (bps <= 15) return 110 - 25 * (bps - 10) / 5.0;
        return Math.max(35.0, 85 - 47 * (bps - 15) / 4.5);
    }

    /** The speed (blocks a second) it can take a turn of this many degrees at: the faster it goes, the wider it turns. */
    private static double cornerCap(double angDeg) {
        if (angDeg <= 40) return 99;
        if (angDeg <= 90) return 19.5 - 6.5 * (angDeg - 40) / 50.0;
        if (angDeg <= 135) return 13.0 - 5.5 * (angDeg - 90) / 45.0;
        return 7.5 - 2.0 * Math.min(1.0, (angDeg - 135) / 45.0);
    }

    /** Water or lava in the square at the mount's feet (or just below)? */
    private static boolean wetAtFeet(ClientWorld world, Vec3d at) {
        int x = MathHelper.floor(at.x), z = MathHelper.floor(at.z), y = MathHelper.floor(at.y + 0.05);
        return !world.getFluidState(new BlockPos(x, y, z)).isEmpty() || !world.getFluidState(new BlockPos(x, y - 1, z)).isEmpty();
    }

    /**
     * How far ahead (blocks) along the heading is there water or lava - checking the squares at the mount's sides as well, and the
     * ground in front, a step down included? -1 if nothing wet is within reach.
     */
    private static double wetDistance(ClientWorld world, Vec3d from, float yawDeg, double reach) {
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        double px = -fz, pz = fx;                                  // sideways
        int y0 = MathHelper.floor(from.y + 0.05);
        for (double d = 1.0; d <= reach; d += 1.0) {
            for (double side : new double[]{0.0, -1.0, 1.0}) {
                int x = MathHelper.floor(from.x + fx * d + px * side);
                int z = MathHelper.floor(from.z + fz * d + pz * side);
                for (int dy = 0; dy >= -6; dy--) {                       // down to the first ground: water lower down counts too
                    if (!world.getFluidState(new BlockPos(x, y0 + dy, z)).isEmpty()) return d;
                    if (solidish(world, x, y0 + dy, z)) break;
                }
            }
        }
        return -1;
    }

    private boolean isIgnoredSpot(double x, double z) {
        long now = System.currentTimeMillis();
        dIgnoredSpots.removeIf(e -> e.length > 2 && e[2] < now);                  // (only for 3 minutes: a spot can come back at the same place)
        for (double[] e : dIgnoredSpots) {
            if (Math.hypot(x - e[0], z - e[1]) < 5) return true;
        }
        return false;
    }

    /** A spot that cannot be reached (out of reach, across water...): forget it and its bar, and look for a different one. */
    private void dowseIgnoreSpot(MinecraftClient client, String why) {
        Vec3d spot = scanExact;
        if (spot != null) {
            dIgnoredSpots.add(new double[]{spot.x, spot.z, System.currentTimeMillis() + 180000});
            if (dIgnoredSpots.size() > 30) dIgnoredSpots.remove(0);
        }
        ScanBar bar = scanActiveBar;
        if (bar != null) bar.ignored = true;
        scanExacts.values().removeIf(e -> isIgnoredSpot(e[0], e[2]));
        scanExact = null;
        scanSelectActive();                                         // another bar, if there is one
        dowseGoal = null;
        dPath = List.of();
        dNextPath = null;
        dNextGoal = null;
        dRouteLocked = false;
        dSpotRadius = 3;
        dSpotGiveUps = 0;
        dDirectUntil = 0;
        autoLog("DOWSE cannot get to the spot at " + (spot == null ? "?" : xyz(spot)) + " (" + why + ") - ignoring it and looking for another");
        discordUpdate("I could not reach the dowsing spot" + (spot == null ? "" : " at " + xyz(spot)) + ": " + why + ".", true);
    }

    /** Is the mount lower than the ground around it (most of the squares 2.5 blocks away are a block or more higher)? */
    private boolean inDepression(MinecraftClient client, Vec3d base) {
        int by = MathHelper.floor(base.y + 0.05);
        int higher = 0;
        for (int k = 0; k < 8; k++) {
            double ang = k * Math.PI / 4;
            int cx = MathHelper.floor(base.x + Math.cos(ang) * 2.5);
            int cz = MathHelper.floor(base.z + Math.sin(ang) * 2.5);
            int top = Integer.MIN_VALUE;                              // the height of the ground there (nearest to us)
            for (int y = by + 3; y >= by - 2; y--) {
                if (solidCell(client.world, cx, y, cz) && !solidCell(client.world, cx, y + 1, cz)) { top = y + 1; break; }
            }
            if (top >= by + 1) higher++;
        }
        return higher >= 5;
    }

    private void startEscape(MinecraftClient client, Vec3d base, long now) {
        dEscapeActive = true;
        dEscapeStart = now;
        dEscapeAttemptAt = 0;
        dEscapeIdx = 0;
        dEscapeStartX = base.x;
        dEscapeStartY = base.y;
        dEscapeStartZ = base.z;
        dEscapeYaws = escapeYaws(client, base);
        dPath = List.of();
        dowseGoal = null;
        dRouteLocked = false;
        releaseKeys(client);
        StringBuilder sb = new StringBuilder();
        for (float y : dEscapeYaws) sb.append(String.format("%.0f ", y));
        autoLog(String.format("DOWSE down in a hole at %.1f, %.1f, %.1f - trying to climb out, directions: %s", base.x, base.y, base.z, sb));
    }

    private void endEscape(MinecraftClient client, long now) {
        dEscapeActive = false;
        dEscapeEndedAt = now;
        dWinPos = null;
        dLongPos = null;
        dStuckStrikes = 0;
        releaseKeys(client);
    }

    /**
     * Climbs out of a hole by trying: a short back-up for a run-up, then forward + sprint + jump in one direction for about 3
     * seconds; if that does not get it up (a block higher) or out (5 blocks away), the next direction. Gives up after 20 s (warp).
     */
    private void dowseEscapeTick(MinecraftClient client, ClientPlayerEntity player, Entity mount, Vec3d base, long now) {
        if (mount == null) {
            endEscape(client, now);
            return;
        }
        double moved = Math.hypot(base.x - dEscapeStartX, base.z - dEscapeStartZ);
        if (base.y >= dEscapeStartY + 0.8 || moved > 5) {              // up, or out
            autoLog("DOWSE climbed out of the hole");
            endEscape(client, now);
            dNeedReplan = true;
            dReplanIn = 0;
            dPath = List.of();
            return;
        }
        if (now - dEscapeStart > 20000 || dEscapeYaws.isEmpty()) {
            endEscape(client, now);
            dowseTrapWarp(client, "could not climb out of a hole");
            return;
        }
        if (dEscapeAttemptAt == 0 || now - dEscapeAttemptAt > 3200) {
            if (dEscapeAttemptAt != 0) dEscapeIdx = (dEscapeIdx + 1) % dEscapeYaws.size();
            dEscapeAttemptAt = now;
            autoLog(String.format("DOWSE climbing attempt: yaw %.0f", dEscapeYaws.get(dEscapeIdx)));
        }
        float yaw = dEscapeYaws.get(dEscapeIdx);
        float delta = MathHelper.wrapDegrees(yaw - player.getYaw());
        player.setYaw(player.getYaw() + MathHelper.clamp(delta * 0.4f, -12.0f, 12.0f));
        player.setPitch(MathHelper.lerp(0.3f, player.getPitch(), 8.0f));
        boolean facing = Math.abs(delta) < 15;
        boolean runUp = now - dEscapeAttemptAt < 500;                  // first half a second: back off a little for a run-up
        client.options.backKey.setPressed(runUp);
        client.options.forwardKey.setPressed(!runUp && facing);
        client.options.sprintKey.setPressed(!runUp && facing);
        client.options.jumpKey.setPressed(!runUp && facing);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        keysHeld = true;
    }

    /** Forgets everything the hunt remembers about routes, blocks, escapes and goals (not the spots and bars it has found). */
    private void resetDowseDeep() {
        dowseGoal = null;
        dMode = "";
        dPath = List.of();
        dPathIndex = 0;
        dPlanGoal = null;
        dReplanIn = 0;
        dFailedPlans = 0;
        dStuckTicks = 0;
        dStuckStrikes = 0;
        dBackTicks = 0;
        dBlocked.clear();
        dNextPath = null;
        dNextGoal = null;
        dNextCands.clear();
        dNextTries = 0;
        dCands.clear();
        dCandFails = 0;
        dNav = null;
        dNavAt = 0;
        dNavMargin = -1;
        dNavHeight = -1;
        dNavBlocked = -1;
        dMarginBonus = 0;
        dMarginBonusUntil = 0;
        dRelaxLevel = 0;
        dNoRouteSince = 0;
        dRouteLocked = false;
        dNeedReplan = false;
        dSprinting = false;
        dAlignTicks = 0;
        dFwdTicks = 0;
        dFwdPressed = false;
        dEscapeActive = false;
        dEscapeTrigger = false;
        dEscapeEndedAt = 0;
        dFleeZone = null;
        dSpotRadius = 3;
        dSpotGiveUps = 0;
        dDirectUntil = 0;
        dSearchUntil = 0;
        dSearchIdx = 0;
        dSearchCenter = null;
        dReturnUntil = 0;
        dLegFailRounds = 0;
        dWinPos = null;
        dLongPos = null;
        dWinYaw = 0;
        dSideBias = 0;
        dBrakeTicks = 0;
        dSlow = false;
        dZygardeTries = 0;
        dowseSpotWaitSince = 0;
        dFrozenWindows = 0;
        dRemountTrigger = false;
        dLockSet = false;
        dNextFuture = null;
        dNextFutureGoal = null;
        dCoast = false;
        dObsBias = 0;
        dUnstickPhase = 0;
        dUnstickTicks = 0;
        dBlockedTicks = 0;
        dNoPathSince = 0;
        dObsUrgency = 0;
        dOrbitTicks = 0;
        dTooHighSince = 0;
        dYawFilt = Float.NaN;
        dJumpHold = false;
        dJumpTries = 0;
        dObsBias = 0;
    }

    /**
     * Trapped (spinning round, boxed in, stuck): start the hunt over from where it is, exactly like /radiantalert stop followed by
     * /radiantalert areazero - no teleport. Only if that did not help five times in three minutes does it warp to the centre.
     */
    private void dowseTrapWarp(MinecraftClient client, String why) {
        long nowT = System.currentTimeMillis();
        dTrapTimes.add(nowT);
        dTrapTimes.removeIf(t -> nowT - t > 180000);
        dowseRideRetryAt = 0;
        dowseRideDisabled = false;
        dowseRideNoSpecies = 0;
        stopDowse(client, "");
        if (dTrapTimes.size() >= 5) {
            dTrapTimes.clear();
            autoLog("DOWSE trapped again and again (" + why + ") - warping to /" + warpCommand());
            say(client, "Trapped again and again (" + why + ") - warping back to /" + warpCommand() + ".");
            resetDowseDeep();
            sendWarpCenter(client, "stuck again and again (" + why + ")");
            return;
        }
        autoLog("DOWSE trapped: " + why + " - starting the hunt over from here");
        if (client.player != null) trackIncident(client, "restart: " + why, client.player.getVehicle() != null ? client.player.getVehicle().getPos() : client.player.getPos(), client.player.getYaw());
        dowseStarted = false;                                        // a clean start, like /radiantalert areazero
        resetDowseDeep();
        homeCooldownUntil = nowT + 1500;
    }

    private void dowseTick(MinecraftClient client, ClientPlayerEntity player) {
        if (!areaZeroMode) { stopDowse(client, "Area Zero mode is off."); return; }
        if (!inAreaZero(client)) {
            if (!dowseOutsideWarned) {
                dowseOutsideWarned = true;
                say(client, "Not in Area Zero - not looking for dowsing spots here.");
            }
            stopDowse(client, "");
            return;
        }
        dowseOutsideWarned = false;
        dTicks++;
        long now = System.currentTimeMillis();
        Entity mount = player.getVehicle();
        Vec3d base = mount != null ? mount.getPos() : player.getPos();

        if (Math.hypot(base.x - dowseOriginX, base.z - dowseOriginZ) > DOWSE_RADIUS + 150) {   // warped somewhere else: explore around here
            dowseOriginX = base.x;
            dowseOriginZ = base.z;
            dowseVisited.clear();
            dowseBadCells.clear();
            dowseGoal = null;
            autoLog(String.format("DOWSE new exploring centre %.0f, %.0f", base.x, base.z));
        }
        if (dTicks % 20 == 0) dowseVisited.add(cellKey(base.x, base.z));
        if (now - dForgetAt > 180000) {                     // blocked squares and failed goals are only remembered for 3 minutes
            dForgetAt = now;
            dBlocked.clear();
            dowseBadCells.clear();
        }
        if (rewardState != 2) stowCube(client, player);     // the Zygarde Cube is only held to collect cells

        // the player is driving (a movement key is held): hands off for a few seconds, nothing is taken back
        if (userSteering(client)) {
            if (now >= userPausedUntil) autoLog("DOWSE the player is steering - hands off");
            userPausedUntil = now + 5000;
        }
        if (now < userPausedUntil) {
            KeyBinding.updatePressedStates();                              // the keys follow the keyboard again
            dowseTrackStart = now;
            dNoRouteSince = 0;
            dWinPos = null;
            dLongPos = null;
            return;
        }

        // cannot move at all on Ursaluna: press R (it goes back in its ball), then get on it again
        if (dRemountTrigger) {
            dRemountTrigger = false;
            if (mount != null) {
                dowseRemount(client, now);
                return;
            }
        }

        // down in a hole (even one block deep, a wide mount cannot always get out by planning): try ways up until one works
        if (dEscapeActive) {
            dowseEscapeTick(client, player, mount, base, now);
            return;
        }
        if (dEscapeTrigger) {
            dEscapeTrigger = false;
            if (mount != null && now - dEscapeEndedAt > 6000) {
                if (inDepression(client, base) || dEscapeFromStrikes >= 4) {        // stuck AND lower than the ground all round (a hole), or stuck again and again
                    startEscape(client, base, now);
                    return;
                }
                autoLog("DOWSE stuck, but not in a hole - just planning another way");
                dEscapeEndedAt = now;
            }
        }

        // trapped in a small space (spinning round and round, or getting nowhere for a long time): just warp back to the centre
        float yawNow = player.getYaw();
        dWinYaw += Math.abs(MathHelper.wrapDegrees(yawNow - dLastYaw));
        dLastYaw = yawNow;
        if (dTravelPrev != null) {                                     // how far it has really gone (circles count, standing and spinning does not)
            double step = Math.hypot(base.x - dTravelPrev.x, base.z - dTravelPrev.z);
            if (step < 20) {
                dWinTravel += step;
                dLongTravel += step;
            }
        }
        dTravelPrev = base;
        dLongTicks++;
        if (dFwdPressed) dLongFwd++;
        if (dWinPos == null) {
            dWinPos = base;
            dWinStart = now;
            dWinYaw = 0;
        }
        if (now - dWinStart >= 6000) {
            double moved = Math.hypot(base.x - dWinPos.x, base.z - dWinPos.z);
            boolean spinning = dWinYaw > 450 && moved < 6 && dWinTravel < 14;     // turned a turn and a quarter in 6 s without really going anywhere
            dWinPos = base;
            dWinStart = now;
            dWinYaw = 0;
            dWinTravel = 0;
            if (spinning) {
                dowseTrapWarp(client, "spinning round in a small space");
                return;
            }
        }
        if (dLongPos == null) {
            dLongPos = base;
            dLongStart = now;
        }
        if (now - dLongStart >= 40000) {
            double moved = Math.hypot(base.x - dLongPos.x, base.z - dLongPos.z);
            boolean waiting = dNoRouteSince != 0 || "spot".equals(dMode) || "search".equals(dMode) || "flee".equals(dMode) || "still".equals(dMode) || "reward".equals(dMode);
            boolean pushing = dLongFwd * 2 >= dLongTicks;                      // it was trying to move most of the time
            double travelled = dLongTravel;
            dLongPos = base;
            dLongStart = now;
            dLongTravel = 0;
            dLongFwd = 0;
            dLongTicks = 0;
            if (moved < 20 && travelled < 30 && pushing && !waiting) {        // pushing for 40 s and gone less than 30 blocks in all
                dowseTrapWarp(client, "getting nowhere in a small space");
                return;
            }
        }

        // the Zygarde Cube has to stay in the inventory: if it is gone for 3 seconds the hunt stops (and says so, see dowseCubeOk)
        if (dTicks % 20 == 0) {
            if (hasZygardeCube(player)) {
                dCubeMissing = 0;
            } else if (++dCubeMissing >= 3) {
                autoLog("DOWSE no Zygarde Cube in the inventory - stopping");
                stopDowse(client, "");
                dowseCubeAlertAt = 0;
                return;
            }
        }

        // Ursaluna: the hunt is never done on foot - throw it out nearby and get on, again and again until riding
        if (pendingRadiant != null) {                       // a radiant to catch: off Ursaluna first, then throw
            if (pendingRadiant.isRemoved() || now - pendingRadiantAt > 180000) {
                pendingRadiant = null;
            } else if (mount != null) {
                releaseKeys(client);
                if (now - radiantRecallAt > 3000) {
                    radiantRecallAt = now;
                    recallRideMon();
                }
                return;
            } else {
                PokemonEntity r = pendingRadiant;
                pendingRadiant = null;
                stopDowse(client, "");
                startCatch(client, r, true);
                if (task == Task.CATCH) premiumOnly = true;
                return;
            }
        }
        if (!dowseRideDisabled && mount == null && pendingRadiant == null && rewardState != 2 && rewardState != 3) {      // (not while Zygarde Cells / Cores are being dealt with: that is done on foot)
            releaseKeys(client);
            if (now >= dowseRideRetryAt) {
                dowseRideRetryAt = now + 4000;
                if (dZygardeTries < 2) {                             // Zygarde goes on the shoulder first (nothing happens if it is already there)
                    dZygardeTries++;
                    if (startShoulder(client, false, ZYGARDE_SPECIES, false, false)) return;
                }
                if (recallStrays(client)) {                          // another Pokémon of yours is out (e.g. Zygarde after a failed shoulder try): it blocks the wheel
                    dowseRideRetryAt = now + 1500;
                    return;
                }
                if (startRide(client, false)) return;                // runs as its own task; the hunt restarts when it is done
                if (dowseRideDisabled) say(client, "No Ursaluna in your party - going on foot.");
            }
            if (!dowseRideDisabled) return;
        }

        // a spot was just collected
        if (scanFoundAt != 0 && scanFoundAt != dowseLastFound) {
            dowseLastFound = scanFoundAt;
            dowseCount++;
            autoLog("DOWSE collected spot #" + dowseCount + " (the bar went away at the spot)");
            say(client, "Dowsing spot #" + dowseCount + " collected. Waiting here for its reward...");
            rewardSpot = base;                                        // the reward appears at the spot: stay here until it does
            rewardSpotAt = now;
            rewardState = 1;
            rewardStateAt = now;
            rewardWaitMs = REWARD_WAIT_MS;
            rewardTries.clear();
            dowseGoal = null;
            dowseSpotWaitSince = 0;
            dSearchUntil = 0;
        }

        // the bar can flicker at the edge of its range: it only counts as gone after 3 seconds
        if (scanActiveBar != dLastBarRef) {                       // a different spot's bar is now the closest: its estimate is a different one
            dLastBarRef = scanActiveBar;
            dLastEstimate = null;
            dSearchUntil = 0;
        }
        if (scanBarActive) {
            dBarLastActiveAt = now;
            dLastBarPos = base;
        }
        if (scanEstimate != null) dLastEstimate = scanEstimate;
        if (scanFoundAt != 0) {                                    // just collected one: nothing left to look for here, carry straight on
            dBarLastActiveAt = 0;
            dLastEstimate = null;
            dReturnUntil = 0;
            dSearchUntil = 0;
        }
        boolean barOn = scanBarActive || (scanFoundAt == 0 && now - dBarLastActiveAt < 3000);
        if (dBarWasOn && !barOn && scanFoundAt == 0 && scanExact == null && dLastBarPos != null) {
            dReturnTo = dLastBarPos;                               // it went out of range without reaching it: go back to where it was last seen
            dReturnUntil = now + 25000;
            autoLog(String.format("DOWSE the bar was lost - going back to %.0f, %.0f where it was last seen", dReturnTo.x, dReturnTo.z));
        }
        dBarWasOn = barOn;
        Vec3d est = scanEstimate != null ? scanEstimate : (barOn ? dLastEstimate : null);

        // what to head for: the closest exact spawn spot, else circling where the bar pointed to, else where the bar says it is,
        // else the bar's levels, else exploring. Whatever it was running to before is dropped at once.
        PokemonEntity threat0 = nearestThreat(client, base);       // an Alpha / a Paradox with no spoon for it: getting away comes first...
        boolean ignoreDanger = scanExact != null || (barOn && est != null) || rewardState != 0 || !rewardQueue.isEmpty();   // ...but not on the way to a dowsing spot or a Zygarde
        PokemonEntity threat = ignoreDanger ? null : threat0;
        if (ignoreDanger) fleeing = false;
        String mode;
        if (threat != null) mode = "flee";
        else if (rewardState != 0 || !rewardQueue.isEmpty()) mode = "reward";           // the spot's reward: cells to collect, a Core to catch
        else if (scanExact != null) mode = "spot";
        else if (barOn && now < dSearchUntil && dSearchCenter != null) mode = "search";
        else if (barOn && est != null) mode = "bar";
        else if (barOn) mode = "probe";
        else if (areaZeroStill) mode = "still";                    // nothing to go for: sit still
        else if (now < dReturnUntil && dReturnTo != null) mode = "return";
        else mode = "wander";
        boolean modeChanged = !mode.equals(dMode);
        if (modeChanged) {
            autoLog("DOWSE mode " + dMode + " -> " + mode + (dowseGoal != null ? " (dropping the point it was running to)" : ""));
            dMode = mode;
            dowseGoal = null;
            dPlanGoal = null;
            dPath = List.of();
            dReplanIn = 0;                      // plan straight away: never stand waiting
            dRouteLocked = false;
            dNeedReplan = false;
            dCands.clear();
            dNextPath = null;
            dNextGoal = null;
            dNextCands.clear();
            dNextTries = 0;
            dSpotRadius = 3;
            dUnstickTicks = 0;
            dLegFailRounds = 0;
            dowseTrackStart = now;
            dowseSpotWaitSince = 0;
        }

        if ("reward".equals(mode)) {
            dowseReward(client, player, mount, base, now);
            return;
        }
        if ("still".equals(mode)) {                                // sitting still, on Ursaluna: a bar or a spot showing up changes the mode
            releaseKeys(client);
            dowseTrackStart = now;
            dNoRouteSince = 0;
            dowseSpotWaitSince = 0;
            return;
        }

        dAcceptPartial = true;
        dBigSearch = false;
        if (!"flee".equals(mode)) dFleeZone = null;
        if (!"spot".equals(mode)) dJumpHold = false;
        Vec3d goal;
        double arrive;
        double direct = 0;
        boolean lock = false;
        boolean noRoute = false;
        double goalRadius = 6;
        dPlanTight = false;
        if ("flee".equals(mode)) {
            // an Alpha (or a Paradox with no spoon to deal with it) is close and would kill the rider: ride well away from it
            arrive = 3;
            goalRadius = 12;
            lock = true;
            dFleeZone = new double[]{threat.getX(), threat.getZ(), 55, 8};         // routes keep a wide berth of it
            double away = Math.atan2(base.z - threat.getZ(), base.x - threat.getX());
            if (dowseGoal != null) {                                  // a route that leads toward it: choose another
                double toGoalAng = Math.atan2(dowseGoal.z - base.z, dowseGoal.x - base.x);
                double toThreatAng = Math.atan2(threat.getZ() - base.z, threat.getX() - base.x);
                if (Math.abs(MathHelper.wrapDegrees((float) Math.toDegrees(toGoalAng - toThreatAng))) < 70) dowseGoal = null;
            }
            if (dowseGoal == null) {
                double[] offs = {0, 0.5, -0.5, 1.0, -1.0};
                double[] dists = {110, 80};
                boolean found = false;
                for (int tries = 0; tries < 3 && !found; tries++) {
                    if (dFleeIdx >= offs.length * dists.length) dFleeIdx = 0;
                    double off = offs[dFleeIdx % offs.length];
                    double dist = dists[(dFleeIdx / offs.length) % dists.length];
                    dFleeIdx++;
                    Vec3d cand = new Vec3d(base.x + Math.cos(away + off) * dist, base.y, base.z + Math.sin(away + off) * dist);
                    int st = dowsePlan(client, player, cand, base, mount, 12, true);
                    if (st == 0 && !dPlanPartial) {
                        dowseGoal = cand;
                        dRouteLocked = true;
                        found = true;
                        autoLog(String.format("DANGER riding away to %.0f, %.0f (%d points on the route)", cand.x, cand.z, dPath.size()));
                    } else {
                        dPath = List.of();
                    }
                }
            }
            if (dowseGoal != null) {
                goal = dowseGoal;
            } else {                                                  // no route yet: straight away from it rather than standing still
                goal = new Vec3d(base.x + Math.cos(away) * 40, base.y, base.z + Math.sin(away) * 40);
                direct = 1000;
                lock = false;
            }
        } else if ("spot".equals(mode)) {
            // a full route to the spot (less room asked for near it), followed all the way
            arrive = 1.8;
            direct = 8;                                          // the last 8 blocks: straight at it
            goalRadius = dSpotRadius;
            dAcceptPartial = false;                              // only a complete route: one that merely gets close can end in a dead end
            dBigSearch = true;                                   // and a big search, to find the way round whatever is in the way
            dPlanTight = true;
            dSearchUntil = 0;
            double dSpotNow = Math.hypot(base.x - scanExact.x, base.z - scanExact.z);
            // heights are measured from the rider (the pick-up is measured from you, who sit well above the mount's feet), not the mount
            double dyUp = scanExact.y - player.getY();                           // positive: the spot is above you
            double dSpotDy = Math.abs(dyUp);
            double d3 = Math.hypot(dSpotNow, dyUp);
            // The spot is above it and it cannot get up there: jump for it (about 2 blocks; the jump key is held until the mount leaves the
            // ground), even if it cannot stay up. Only for this.
            if (mount != null) {
                if (dJumpHold && (!mount.isOnGround() || now - dJumpHoldStart > 2200)) {
                    dJumpHold = false;
                    dJumpCooldownUntil = now + 2500;
                }
                if (!dJumpHold && now >= dJumpCooldownUntil && dJumpTries < 8 && mount.isOnGround() && scanBarActive
                        && dSpotNow < 5.5 && dyUp >= 1.5 && d3 > PICKUP_3D - 0.3) {
                    dJumpHold = true;
                    dJumpHoldStart = now;
                    dJumpTries++;
                    autoLog(String.format("DOWSE jumping for the spot (try %d): it is %.1f blocks above you, %.1f away, %.1f in a straight line", dJumpTries, dyUp, dSpotNow, d3));
                }
            }
            if (dSpotNow < 4 && dSpotDy > (dJumpTries < 8 && dyUp > 0 ? PICKUP_3D + 2.2 : PICKUP_3D)) {          // right under / over it, but too far up or down to pick it up
                if (dTooHighSince == 0) dTooHighSince = now;
                else if (now - dTooHighSince > 2500) {
                    dowseIgnoreSpot(client, "it is " + Math.round(dSpotDy) + " blocks " + (dyUp > 0 ? "above" : "below") + " me");
                    dTooHighSince = 0;
                    return;
                }
            } else {
                dTooHighSince = 0;
            }
            if (dowseGoal == null || dowseGoal.distanceTo(scanExact) > 3) {      // a new spot
                dSpotRadius = 3;
                dSpotGiveUps = 0;
                dSpotCloser = 0;
                dJumpTries = 0;
                dJumpHold = false;
                dSpotBestRoute = 1e9;
                dSpotBestDist = dSpotNow;
                dSpotBestAt = now;
                dowseGoal = scanExact;
                dPlanGoal = null;
                dPath = List.of();
                dReplanIn = 0;
            } else if (dSpotNow < dSpotBestDist - 4 || (!dPath.isEmpty() && remainingRoute() < dSpotBestRoute - 4)) {
                if (dSpotNow < dSpotBestDist) dSpotBestDist = dSpotNow;                   // (getting closer along the route counts too: a detour is fine)
                if (!dPath.isEmpty()) dSpotBestRoute = Math.min(dSpotBestRoute, remainingRoute());
                dSpotBestAt = now;
            } else if (now - dSpotBestAt > 75000 && dSpotNow > 9) {              // not getting any closer, by line or by route, for a long time
                dowseIgnoreSpot(client, "no closer to it after 75 s");
                return;
            }
            goal = dowseGoal;
        } else if ("search".equals(mode)) {
            // at the place the bar pointed to but no particle yet: ride circles round it (the particle shows up within ~18 blocks)
            arrive = 8;
            goalRadius = 8;
            if (est != null && Math.hypot(est.x - dSearchCenter.x, est.z - dSearchCenter.z) > 25) {
                dSearchCenter = est;                                // the estimate has moved: search round the new one
                dSearchIdx = 0;
                dowseGoal = null;
                dNextPath = null;
                dNextGoal = null;
            }
            if (dowseGoal == null) {
                double r = 12 + 12 * (dSearchIdx / 8);                // rings of 8 points round the estimate: 12 blocks, then 24...
                double ang = (dSearchIdx % 8) * Math.PI / 4.0;
                dowseGoal = new Vec3d(dSearchCenter.x + Math.cos(ang) * r, base.y, dSearchCenter.z + Math.sin(ang) * r);
                dowseGoalAt = now;
            }
            goal = dowseGoal;
            if (dowseGoal != null && dNextPath == null && !dPath.isEmpty() && dNextTries < 6 && remainingRoute() < 45) {
                planNextSearchRoute(client, player, mount);
            }
        } else if ("bar".equals(mode)) {
            // keep working out where it is: the route is only changed when the estimate has moved well away from where it leads
            arrive = 6;
            goalRadius = 8;
            if (dowseGoal == null || Math.hypot(est.x - dowseGoal.x, est.z - dowseGoal.z) > 20) {
                dowseGoal = new Vec3d(est.x, base.y, est.z);
                dPlanGoal = null;
                dPath = List.of();
                dReplanIn = 0;
                dowseGoalAt = now;
                autoLog(String.format("DOWSE heading for the bar's estimate %.0f, %.0f", est.x, est.z));
            }
            goal = dowseGoal;
        } else if ("probe".equals(mode)) {
            // the bar is there but no position yet: ride a straight leg, then a leg at a right angle, so the readings come from
            // different places. Each leg is a complete planned route that is ridden to its end.
            arrive = 8;
            goalRadius = 10;
            lock = true;
            if (modeChanged) {
                dLegHeading = Math.toRadians(mount != null ? mount.getYaw() : player.getYaw());
                dLegStartLevel = scanBarProgress;
            }
            if (dowseGoal == null) {
                if (dCands.isEmpty()) {
                    if (dLegFailRounds++ > 0) dLegHeading += 1.2 * dProbeSign;          // nothing worked in that direction: turn
                    for (double o : new double[]{0, 0.45, -0.45, 0.9, -0.9}) {
                        dCands.add(new Vec3d(base.x - Math.sin(dLegHeading + o) * 55, base.y, base.z + Math.cos(dLegHeading + o) * 55));
                    }
                }
                Vec3d cand = dCands.remove(0);
                int st = dowsePlan(client, player, cand, base, mount, 10, false);
                if (st == 0 && !dPlanPartial) {
                    dowseGoal = cand;
                    dRouteLocked = true;
                    dLegFailRounds = 0;
                    autoLog(String.format("DOWSE riding a leg to %.0f, %.0f (%d points on the route)", cand.x, cand.z, dPath.size()));
                } else {
                    dPath = List.of();
                }
            }
            if (dowseGoal != null) {
                goal = dowseGoal;
            } else {                           // no route to any of them yet: stay put (never ride blind), the next one is tried next tick
                goal = base;
                noRoute = true;
            }
        } else if ("return".equals(mode)) {
            // the bar went away without reaching the spot (out of range): one planned route back to where it was last seen
            arrive = 15;
            goalRadius = 12;
            lock = true;
            if (dowseGoal == null) {
                int st = dowsePlan(client, player, dReturnTo, base, mount, 12, true);
                if (st == 0 && !dPlanPartial) {
                    dowseGoal = dReturnTo;
                    dRouteLocked = true;
                } else {
                    dReturnUntil = 0;
                    dPath = List.of();
                }
            }
            goal = dowseGoal != null ? dowseGoal : dReturnTo;
        } else {
            // run to a far point along a complete, clear route, then on to the next one without stopping: the next route is planned
            // while the current one is still being ridden
            arrive = 3;                        // (the end of the route is the arrival)
            goalRadius = 14;
            lock = true;
            for (int tries = 0; tries < 2 && dowseGoal == null; tries++) {
                if (dCands.isEmpty()) dCands = wanderCandidates(client, base);
                if (dCands.isEmpty()) break;
                Vec3d cand = dCands.remove(0);
                int st = dowsePlan(client, player, cand, base, mount, 14, false);
                if (st == 0 && !dPlanPartial) {
                    dowseGoal = cand;
                    dowseGoalAt = now;
                    dRouteLocked = true;
                    dCandFails = 0;
                    dNextPath = null;
                    dNextGoal = null;
                    dNextTries = 0;
                    dNextCands.clear();
                    autoLog(String.format("DOWSE running to %.0f, %.0f (%d points on the route, %d cells visited)", cand.x, cand.z,
                        dPath.size(), dowseVisited.size()));
                } else {
                    dCandFails++;
                    dowseBadCells.add(cellKey(cand.x, cand.z));
                    dPath = List.of();
                }
            }
            if (dowseGoal != null && dNextPath == null && !dPath.isEmpty() && dNextTries < 30 && remainingRoute() < 90) {
                planNextRoute(client, player, mount);
            }
            if (dowseGoal != null) {
                goal = dowseGoal;
            } else {                           // no route to any of them yet: stay put (never ride blind), the next ones are tried next tick
                goal = base;
                noRoute = true;
            }
        }
        if (noRoute) {
            // nothing found: after a while allow less room, and if even that finds nothing warp back (it is probably boxed in)
            if (dNoRouteSince == 0) dNoRouteSince = now;
            long waited = now - dNoRouteSince;
            dRelaxLevel = waited > 8000 ? 2 : waited > 3000 ? 1 : 0;
            if (waited > 15000) {
                dNoRouteSince = 0;
                dRelaxLevel = 0;
                dowseTrapWarp(client, "no route anywhere from here");
                return;
            }
            releaseKeys(client);
            return;
        }
        dNoRouteSince = 0;
        dRelaxLevel = 0;
        if (now < dDirectUntil && "spot".equals(mode)) direct = 14;          // no route to the spot at all: the last stretch straight at it
        if (!"wander".equals(mode) && now - dowseTrackStart > 240000) {      // followed one for 4 minutes without result: forget it
            autoLog("DOWSE gave up following " + mode);
            if (scanActiveBar != null) {
                scanActiveBar.estimate = null;
                scanActiveBar.samples.clear();
            }
            scanExacts.clear();
            scanExact = null;
            dLastEstimate = null;
            dSearchUntil = 0;
            dowseTrackStart = now;
            return;
        }

        if (now - dLastStateLog > 2500 && (scanBarActive || scanExact != null)) {
            dLastStateLog = now;
            autoLog(String.format("DOWSE %s: bar %.1f, spot %s, estimate %s, %.0f blocks to the goal, stamina %.2f", mode, scanBarProgress,
                scanExact == null ? "none" : xyz(scanExact), est == null ? "none" : xyz(est),
                Math.hypot(goal.x - base.x, goal.z - base.z), mountStamina));
        }
        int result = dowseWalk(client, player, goal, arrive, direct, lock, goalRadius);
        switch (result) {
            case 1 -> {                                                      // arrived
                if ("wander".equals(mode)) {
                    if (dowseGoal != null) dowseVisited.add(cellKey(dowseGoal.x, dowseGoal.z));
                    if (dNextPath != null) {                                 // straight on to the route that was planned while riding this one
                        dowseGoal = dNextGoal;
                        dPath = dNextPath;
                        dPathIndex = 0;
                        dPlanGoal = dNextGoal;
                        dRouteLocked = true;
                        dNeedReplan = false;
                        dReplanIn = 25;
                        dNextPath = null;
                        dNextGoal = null;
                        dNextCands.clear();
                        dNextTries = 0;
                        autoLog(String.format("DOWSE carrying on to %.0f, %.0f without stopping", dowseGoal.x, dowseGoal.z));
                    } else {
                        dowseGoal = null;
                        dRouteLocked = false;
                    }
                } else if ("probe".equals(mode)) {                           // end of a leg: the next one at a right angle (further round if it got colder)
                    boolean colder = scanBarProgress >= 0 && dLegStartLevel >= 0 && scanBarProgress < dLegStartLevel - 1e-9;
                    dLegHeading += (colder ? 2.4 : 1.57) * dProbeSign;
                    dProbeSign = -dProbeSign;
                    dLegStartLevel = scanBarProgress;
                    dowseGoal = null;
                    dRouteLocked = false;
                    dCands.clear();
                } else if ("flee".equals(mode)) {
                    dowseGoal = null;                                        // far enough from where it was: pick again if it is still close
                    dRouteLocked = false;
                } else if ("return".equals(mode)) {
                    dReturnUntil = 0;
                    dowseGoal = null;
                    dRouteLocked = false;
                } else if ("search".equals(mode)) {
                    dSearchIdx++;                                            // on to the next point of the circle
                    if (dNextPath != null && dNextGoal != null) takeNextRoute();
                    else dowseGoal = null;
                } else if ("bar".equals(mode)) {
                    if (est != null && Math.hypot(est.x - goal.x, est.z - goal.z) > 8) {
                        dowseGoal = null;                                    // the estimate has moved while riding: carry on to the new one
                    } else {                                                 // at the estimate but no particle: ride circles round it
                        autoLog("DOWSE reached the bar estimate without seeing the spot - searching round it");
                        dSearchCenter = est != null ? est : goal;
                        dSearchIdx = 0;
                        dSearchUntil = now + 120000;
                        dowseGoal = null;
                    }
                } else {                                                     // at the spot: the pickup happens by itself
                    if (dowseSpotWaitSince == 0) dowseSpotWaitSince = now;
                    double hA = Math.hypot(base.x - goal.x, base.z - goal.z);
                    double dyA = goal.y - player.getY();
                    if (hA < 3.5 && dyA < -1.0 && Math.hypot(hA, dyA) > PICKUP_3D) {       // right over it, and too far down to pick it up
                        dowseIgnoreSpot(client, "it is " + Math.round(-dyA) + " blocks below me");
                        return;
                    }
                    if (now - dowseSpotWaitSince > 8000) {                                   // it would have been picked up by now
                        dowseSpotWaitSince = 0;
                        double hNow = Math.hypot(base.x - goal.x, base.z - goal.z);
                        if (hNow > 4.5 && ++dSpotCloser <= 2) {                              // not really there yet: get closer first
                            dDirectUntil = now + 8000;
                            autoLog(String.format("DOWSE not picked up and still %.1f blocks away - getting closer", hNow));
                        } else {
                            dowseIgnoreSpot(client, "waited at it and nothing happened");
                            return;
                        }
                    }
                }
            }
            case 2 -> {                                                      // no route found at all (it keeps heading for the goal meanwhile)
                autoLog("DOWSE no route to the " + mode + " goal");
                if ("spot".equals(mode)) {                            // no complete route that close: allow ending a little further away (up to 6 blocks)
                    if (dSpotRadius < 6) {
                        dSpotRadius++;
                    } else {
                        // The planner cannot find a way, but it is careful: only give up when water is in the way, or after riding straight
                        // at it three times (12 s each) did not get it there.
                        dSpotGiveUps++;
                        float toSpot = (float) Math.toDegrees(Math.atan2(-(goal.x - base.x), goal.z - base.z));
                        boolean waterBetween = client.world != null && wetDistance(client.world, base, toSpot, Math.min(Math.hypot(goal.x - base.x, goal.z - base.z), 40.0)) > 0;
                        if ((dLastExhausted && waterBetween) || dSpotGiveUps >= 3) {
                            dowseIgnoreSpot(client, waterBetween ? "across water" : "no way to it found");
                            return;
                        }
                        dDirectUntil = now + 12000;                       // straight at it (never through water)
                    }
                }
                if (!"spot".equals(mode) && !"bar".equals(mode) && !"search".equals(mode)) {
                    if ("wander".equals(mode) && dowseGoal != null) dowseBadCells.add(cellKey(dowseGoal.x, dowseGoal.z));
                    dowseGoal = null;
                    dRouteLocked = false;
                } else if ("search".equals(mode)) {
                    dSearchIdx++;
                    dowseGoal = null;
                }
            }
            case 3 -> {                                                      // stuck for good
                dowseStuckResets++;
                dowseGoal = null;
                dRouteLocked = false;
                autoLog("DOWSE stuck for good (" + dowseStuckResets + ")");
                if (dowseStuckResets >= 3) {
                    dowseStuckResets = 0;
                    dowseTrapWarp(client, "stuck again and again");
                    return;
                }
            }
            default -> { }
        }
    }

    /** The route planner for the current room needs (cached for a few seconds); the room comes from the mount, more after bumps, less if nothing can be found. */
    private RideNav rideNav(MinecraftClient client, ClientPlayerEntity player, Entity mount) {
        int margin = 0;
        int height = 2;
        if (mount != null) {
            long nowMs = System.currentTimeMillis();
            if (nowMs > dMarginBonusUntil) dMarginBonus = 0;
            int relaxByFails = dCandFails >= 6 ? 2 : dCandFails >= 2 ? 1 : 0;
            margin = MathHelper.clamp(Math.max(RIDE_MARGIN, (int) Math.ceil((mount.getWidth() - 1.0) / 2.0)) + dMarginBonus
                - Math.max(dRelaxLevel, relaxByFails), 0, 3);
            height = MathHelper.clamp(Math.max(RIDE_HEIGHT, (int) Math.ceil(player.getBoundingBox().maxY - mount.getY())), 2, 6);
            if (dPlanTight) margin = Math.min(margin, 1);
        }
        long nowMs2 = System.currentTimeMillis();
        if (dFleeZone != null) {                       // an emergency: a fresh planner that keeps well away from what is being fled
            List<double[]> zones = new ArrayList<>(dangerZones(client));
            zones.add(dFleeZone);
            dNav = new RideNav(client.world, margin, height, zones, new HashSet<>(dBlocked));
            dNavAt = nowMs2;
            dNavMargin = margin;
            dNavHeight = height;
            dNavBlocked = -1;
            return dNav;
        }
        if (dNav == null || nowMs2 - dNavAt > 8000 || margin != dNavMargin || height != dNavHeight || dBlocked.size() != dNavBlocked) {
            dNav = new RideNav(client.world, margin, height, dangerZones(client), new HashSet<>(dBlocked));
            dNavAt = nowMs2;
            dNavMargin = margin;
            dNavHeight = height;
            dNavBlocked = dBlocked.size();
        }
        return dNav;
    }

    /** How much of the current route is left (blocks). */
    private double remainingRoute() {
        double total = 0;
        for (int i = Math.max(0, dPathIndex); i + 1 < dPath.size(); i++) {
            BlockPos a = dPath.get(i);
            BlockPos b = dPath.get(i + 1);
            total += Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
        }
        return total;
    }

    /**
     * Plans the next route from the end of the current one, so it never has to stop at the end of a route. The search runs on another
     * thread (one candidate at a time) and is collected here a tick later: it must never hold up the game.
     */
    private void planNextRoute(MinecraftClient client, ClientPlayerEntity player, Entity mount) {
        if (dNextFuture != null) {                                    // collect a search that has finished
            if (!dNextFuture.isDone()) return;
            RideNav.Result r = null;
            try {
                r = dNextFuture.get();
            } catch (Throwable t) {
                autoLog("DOWSE next route search failed: " + t);
            }
            Vec3d g = dNextFutureGoal;
            dNextFuture = null;
            dNextFutureGoal = null;
            if (r != null && g != null && r.status() == 0) {
                dNextGoal = g;
                dNextPath = r.nodes();
                autoLog(String.format(Locale.ROOT, "DOWSE next route ready: on to %.0f, %.0f (%d points)", g.x, g.z, dNextPath.size()));
            } else if (g != null) {
                dowseBadCells.add(cellKey(g.x, g.z));
            }
            return;
        }
        BlockPos endBp = dPath.get(dPath.size() - 1);
        Vec3d end = new Vec3d(endBp.getX() + 0.5, endBp.getY(), endBp.getZ() + 0.5);
        if (dNextCands.isEmpty()) dNextCands = wanderCandidates(client, end);
        if (dNextTries >= 6 && dNextTries % 6 == 0) {                // the far ones keep failing: a nearer point in any direction will do
            for (int k = 0; k < 8; k++) {
                double a = k * Math.PI / 4;
                dNextCands.add(0, new Vec3d(end.x + Math.cos(a) * 35, end.y, end.z + Math.sin(a) * 35));
            }
        }
        if (dNextCands.isEmpty() || client.world == null) return;
        final Vec3d cand = dNextCands.remove(0);
        dNextTries++;
        final RideNav nav = new RideNav(client.world, dNavMargin >= 0 ? dNavMargin : RIDE_MARGIN, dNavHeight > 0 ? dNavHeight : RIDE_HEIGHT,
            new ArrayList<>(dangerZones(client)), new HashSet<>(dBlocked));
        nav.budgetMs = 350;
        dNextFutureGoal = cand;
        dNextFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return nav.search(end, cand, 14, 14000);
            } catch (Throwable t) {
                return new RideNav.Result(2, List.of());
            }
        }, dPlanExec);
    }

    /** Searching in circles: the route to the next point of the circle is planned while riding to the current one. */
    private void planNextSearchRoute(MinecraftClient client, ClientPlayerEntity player, Entity mount) {
        BlockPos endBp = dPath.get(dPath.size() - 1);
        Vec3d end = new Vec3d(endBp.getX() + 0.5, endBp.getY(), endBp.getZ() + 0.5);
        int idx = dSearchIdx + 1;
        double r = 12 + 12 * (idx / 8);
        double ang = (idx % 8) * Math.PI / 4.0;
        Vec3d pt = new Vec3d(dSearchCenter.x + Math.cos(ang) * r, end.y, dSearchCenter.z + Math.sin(ang) * r);
        dNextTries++;
        RideNav nav = rideNav(client, player, mount);
        nav.budgetMs = 25;
        RideNav.Result res = nav.search(end, pt, 8, 9000);
        if (res.status() == 0) {
            dNextGoal = pt;
            dNextPath = res.nodes();
        }
    }

    /** Straight on to the route that was planned while riding the last one. */
    private void takeNextRoute() {
        dowseGoal = dNextGoal;
        dPath = dNextPath;
        dPathIndex = 0;
        dPlanGoal = dNextGoal;
        dRouteLocked = true;
        dNeedReplan = false;
        dReplanIn = 25;
        dNextPath = null;
        dNextGoal = null;
        dNextCands.clear();
        dNextTries = 0;
        autoLog(String.format("DOWSE carrying on to %.0f, %.0f without stopping", dowseGoal.x, dowseGoal.z));
    }

    /**
     * Plans a route for the hunt: 0 = route found (dPlanPartial says whether it only goes part of the way), 1 = already there,
     * 2 = no route. The route is searched through the real blocks: it keeps clear of walls, trees, edges and ALL water. With
     * relax, a route that cannot be found is looked for again with less room (only when it is truly needed).
     */
    private int dowsePlan(MinecraftClient client, ClientPlayerEntity player, Vec3d goal, Vec3d base, Entity mount, double goalRadius,
                          boolean relax) {
        dPlanGoal = goal;
        dPlanPartial = false;
        RideNav nav = rideNav(client, player, mount);
        nav.budgetMs = dBigSearch ? 250 : relax ? 120 : 60;                       // (a search never holds up the game for long)
        int margin = dNavMargin;
        int height = dNavHeight;
        int maxNodes = dBigSearch ? 70000 : relax ? 22000 : 12000;      // a spot behind something needs a big search to find the way round
        RideNav.Result r = nav.search(base, goal, goalRadius, maxNodes);
        dLastExhausted = nav.exhausted;
        boolean holeSuspect = nav.startNotFound || nav.startSnappedUp;
        for (int m2 = margin - 1; relax && mount != null && r.status() == 2 && m2 >= Math.max(0, margin - 1); m2--) {   // one retry with less room
            RideNav tighter = new RideNav(client.world, m2, height, dangerZones(client), new HashSet<>(dBlocked));
            tighter.budgetMs = nav.budgetMs;
            r = tighter.search(base, goal, goalRadius, maxNodes);
            dLastExhausted = tighter.exhausted;
            holeSuspect |= tighter.startNotFound || tighter.startSnappedUp;
            autoLog("DOWSE no route with that much room - tried with " + m2 + " block(s) each side: status " + r.status());
        }
        if (r.status() == 1 && !dAcceptPartial) r = new RideNav.Result(2, List.of());   // a route that only gets close would end in a dead end
        dPlanPartial = r.status() == 1;
        if (dPlanCount++ % 10 == 0 || r.status() == 2) {
            autoLog("DOWSE plan status " + r.status() + " points=" + r.nodes().size() + " margin=" + margin + " height=" + height
                + String.format(" from %.0f, %.0f to %.0f, %.0f", base.x, base.z, goal.x, goal.z));
        }
        if (r.status() == 3) { dPath = List.of(); dPathIndex = 0; return 1; }
        if (r.status() == 0 || r.status() == 1) { dPath = r.nodes(); dPathIndex = 0; return 0; }
        dPath = List.of();
        dPathIndex = 0;
        return 2;
    }

    /** The point of the segment a-b (in x / z) closest to p. */
    private static double[] closestOnSegment(double px, double pz, double ax, double az, double bx, double bz) {
        double vx = bx - ax;
        double vz = bz - az;
        double len2 = vx * vx + vz * vz;
        if (len2 < 1e-9) return new double[]{ax, az};
        double t = MathHelper.clamp(((px - ax) * vx + (pz - az) * vz) / len2, 0.0, 1.0);
        return new double[]{ax + vx * t, az + vz * t};
    }

    /**
     * Rides (or walks) along a planned route. The camera follows a point a few blocks ahead ON the route, at a limited turning
     * speed; at a corner it aims at the corner itself, so it never cuts across it. It does not ride without a route: while one
     * is being found it stays put. It does not change its goal: it only plans the same route again if it is pushed well off the
     * route or bumps into something. A / D are never pressed (they do not steer a ridden Pokémon).
     * lockRoute: ride the route to its end (that is the arrival).
     * directRadius > 0: closer than that to the goal it drives straight at it (only the last stretch to a spot with no route).
     * Returns 0 = on the way, 1 = arrived, 2 = no route found at all, 3 = stuck for good.
     */
    private int dowseWalk(MinecraftClient client, ClientPlayerEntity player, Vec3d goal, double arriveRadius, double directRadius,
                          boolean lockRoute, double goalRadius) {
        Entity mount = player.getVehicle();
        Vec3d base = mount != null ? mount.getPos() : player.getPos();
        double toGoal = Math.hypot(goal.x - base.x, goal.z - base.z);
        if (toGoal < arriveRadius) {
            if (dNextPath == null && !lockRoute) releaseKeys(client);       // (on a locked route the next one is picked next tick: no stop)
            dPath = List.of();
            return 1;
        }

        // the manoeuvre after hitting something: turn round on the spot to the free direction, then go that way for a moment, then plan again
        if (dUnstickTicks > 0) {
            dUnstickTicks--;
            Entity mv = mount != null ? mount : player;
            float cy = player.getYaw();
            float dd = MathHelper.wrapDegrees(dUnstickYaw - cy);
            player.setYaw(cy + MathHelper.clamp(dd * 0.4f, -9.0f, 9.0f));          // quick turns here: it is not running now
            float align = Math.abs(MathHelper.wrapDegrees(dUnstickYaw - mv.getYaw()));
            if (dUnstickPhase == 0 && (align < 18.0f || dUnstickTicks < 40)) {        // facing the right way (or it took long enough): go
                dUnstickPhase = 1;
                dUnstickGo = 24;
            }
            boolean go = dUnstickPhase == 1;
            if (go && --dUnstickGo <= 0) dUnstickTicks = 0;
            if (go && client.world != null && wetDistance(client.world, base, mv.getYaw(), 3.0) > 0) {      // never on into water
                go = false;
                dUnstickTicks = 0;
            }
            client.options.forwardKey.setPressed(go);
            client.options.backKey.setPressed(false);
            client.options.leftKey.setPressed(false);
            client.options.rightKey.setPressed(false);
            client.options.sprintKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
            keysHeld = true;
            dFwdPressed = false;
            if ((dTicks & 1) == 0) trackSample(client, mv, base, go, false, false, String.format(Locale.ROOT, "phase=%s want=%.0f", go ? "unstick-go" : "unstick-turn", dUnstickYaw));
            if (dUnstickTicks == 0) {
                dNeedReplan = true;
                dReplanIn = 0;
                dPath = List.of();
                if (dUnstickCount >= 5) {                                          // it keeps happening: start the hunt over from here
                    dUnstickCount = 0;
                    return 3;
                }
            }
            return 0;
        }

        // backing out of a jam (only after a bump or being stuck)
        if (dBackTicks > 0) {
            dBackTicks--;
            dFwdPressed = false;
            client.options.forwardKey.setPressed(false);
            client.options.backKey.setPressed(true);
            client.options.leftKey.setPressed(false);
            client.options.rightKey.setPressed(false);
            client.options.sprintKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
            keysHeld = true;
            return 0;
        }

        int result = 0;
        boolean direct = directRadius > 0 && toGoal < directRadius;
        if (direct && client.world != null && rewardState != 2 && rewardState != 3) {      // never straight at the goal across water (Zygarde Cells / Cores excepted)
            float toGoalYaw = (float) Math.toDegrees(Math.atan2(-(goal.x - base.x), goal.z - base.z));
            if (!wetAtFeet(client.world, base) && wetDistance(client.world, base, toGoalYaw, Math.min(toGoal, 40.0)) > 0) direct = false;
        }
        if (direct) {
            dPath = List.of();
            dPathIndex = 0;
        } else {
            if (dReplanIn > 0) dReplanIn--;
            boolean noPath = dPath.isEmpty() || dPathIndex >= dPath.size();
            if (lockRoute && noPath && !dNeedReplan && dPlanGoal != null) {    // the route has run out: that was the point
                return 1;
            }
            boolean goalMoved = !lockRoute && (dPlanGoal == null || Math.hypot(goal.x - dPlanGoal.x, goal.z - dPlanGoal.z) > 20);
            if ((noPath || goalMoved || dNeedReplan) && dReplanIn <= 0) {
                dReplanIn = noPath ? 10 : 25;
                dNeedReplan = false;
                int status = dowsePlan(client, player, goal, base, mount, goalRadius, !lockRoute);
                if (status == 1) return 1;
                if (status == 2) {
                    dReplanIn = dBigSearch ? 4 : 40;                    // (another way of reaching a spot is tried at once; others wait a little)
                    if (++dFailedPlans >= (dBigSearch ? 1 : 3)) {
                        dFailedPlans = 0;
                        result = 2;
                    }
                } else {
                    dFailedPlans = 0;
                }
            }
        }

        // follow the route
        double tx = goal.x;
        double tz = goal.z;
        double ty = base.y;
        double nextHd = 99;
        double nextDy = 0;
        double crossTrack = 0;
        double cornerDist = 99;                                       // how far ahead the route turns sharply
        double farCornerDist = 99, farCornerAng = 0;                  // the first sharp turn of the route, however far: how far, how sharp
        boolean havePath = !direct && !dPath.isEmpty() && dPathIndex < dPath.size();
        if (havePath) {
            int n = dPath.size();
            int bestI = dPathIndex;
            double bestD = Double.MAX_VALUE;
            double[] bestProj = null;
            for (int i = dPathIndex; i < Math.min(n, dPathIndex + 6); i++) {          // the stretch of the route nearest the mount
                BlockPos pa = dPath.get(i);
                BlockPos pb = dPath.get(Math.min(n - 1, i + 1));
                double[] pr = closestOnSegment(base.x, base.z, pa.getX() + 0.5, pa.getZ() + 0.5, pb.getX() + 0.5, pb.getZ() + 0.5);
                double d = Math.hypot(base.x - pr[0], base.z - pr[1]);
                if (d < bestD) { bestD = d; bestI = i; bestProj = pr; }
            }
            if (bestI + 1 < n - 1) {                                  // at the corner already: on to the next stretch
                BlockPos v = dPath.get(bestI + 1);
                if (Math.hypot(base.x - (v.getX() + 0.5), base.z - (v.getZ() + 0.5)) < 1.5) {
                    bestI++;
                    BlockPos pa = dPath.get(bestI);
                    BlockPos pb = dPath.get(Math.min(n - 1, bestI + 1));
                    bestProj = closestOnSegment(base.x, base.z, pa.getX() + 0.5, pa.getZ() + 0.5, pb.getX() + 0.5, pb.getZ() + 0.5);
                    bestD = Math.hypot(base.x - bestProj[0], base.z - bestProj[1]);
                }
            }
            dPathIndex = bestI;
            crossTrack = bestD;
            BlockPos last = dPath.get(n - 1);
            if (bestI >= n - 1 && Math.hypot(base.x - (last.getX() + 0.5), base.z - (last.getZ() + 0.5)) < 2.0) {   // end of the route
                dPath = List.of();
                dPathIndex = 0;
                if (lockRoute && !dNeedReplan) return 1;
                havePath = false;
            } else {
                Entity speedOf = mount != null ? mount : player;
                double bps = Math.hypot(speedOf.getVelocity().x, speedOf.getVelocity().z) * 20.0;          // blocks per second
                double fcx = bestProj[0], fcz = bestProj[1], along = 0;
                for (int k = bestI; k + 2 < n && along < 60; k++) {          // the first sharp turn ahead on the route
                    BlockPos v1 = dPath.get(k + 1), v2 = dPath.get(k + 2);
                    double v1x = v1.getX() + 0.5, v1z = v1.getZ() + 0.5;
                    along += Math.hypot(v1x - fcx, v1z - fcz);
                    double ang = Math.abs(MathHelper.wrapDegrees((float) Math.toDegrees(
                        Math.atan2(v2.getZ() + 0.5 - v1z, v2.getX() + 0.5 - v1x) - Math.atan2(v1z - fcz, v1x - fcx))));
                    if (ang > 40) {
                        farCornerDist = along;
                        farCornerAng = ang;
                        break;
                    }
                    fcx = v1x;
                    fcz = v1z;
                }
                double rem = MathHelper.clamp(4.5 + bps * 0.7, 5.0, 10.0);                                  // the faster, the further ahead it aims
                if (farCornerDist > rem + 12) rem = Math.min(16.0, farCornerDist - 6.0);                     // a straight stretch: aim far ahead, no hunting about
                rem += Math.min(7.0, bps * 0.36);                                                            // beyond where it will be in a moment
                rem = Math.max(rem, Math.min(18.0, 0.6 * bps / Math.toRadians(turnRateAt(bps))));            // never inside its own turning circle
                if (crossTrack > 2.5) rem *= 0.6;
                double cx = bestProj[0];
                double cz = bestProj[1];
                tx = cx;
                tz = cz;
                double travelled = 0;
                int i = bestI;
                while (i + 1 < n) {
                    BlockPos nb = dPath.get(i + 1);
                    double vx = nb.getX() + 0.5;
                    double vz = nb.getZ() + 0.5;
                    double seg = Math.hypot(vx - cx, vz - cz);
                    boolean corner = false;
                    if (i + 2 < n) {                                   // does the route turn sharply at the end of this stretch?
                        BlockPos nn = dPath.get(i + 2);
                        double a1 = Math.atan2(vz - cz, vx - cx);
                        double a2 = Math.atan2(nn.getZ() + 0.5 - vz, nn.getX() + 0.5 - vx);
                        corner = Math.abs(MathHelper.wrapDegrees((float) Math.toDegrees(a2 - a1))) > 35.0;
                    }
                    if (corner) cornerDist = Math.min(cornerDist, travelled + seg);
                    if (seg >= rem && seg > 1e-6) {
                        if (corner && seg - rem < 1.5) { tx = vx; tz = vz; }          // the corner is right there: aim at it
                        else { tx = cx + (vx - cx) * rem / seg; tz = cz + (vz - cz) * rem / seg; }
                        break;
                    }
                    rem -= seg;
                    travelled += seg;
                    cx = vx;
                    cz = vz;
                    tx = vx;
                    tz = vz;
                    if (corner) break;                                   // never aim past a corner
                    i++;
                }
                BlockPos nextWp = dPath.get(Math.min(n - 1, bestI + 1));
                nextHd = Math.hypot(nextWp.getX() + 0.5 - base.x, nextWp.getZ() + 0.5 - base.z);
                nextDy = nextWp.getY() - base.y;
                ty = nextWp.getY();
                if (crossTrack > 5) dNeedReplan = true;                // pushed well off the route: plan the same route again from here
            }
        }
        if (!havePath && !direct) {                                    // no route (yet): do not ride blind - but do not stand there either
            dFwdPressed = false;
            long nowP = System.currentTimeMillis();
            if (dNoPathSince == 0) dNoPathSince = nowP;
            if (mount != null && nowP - dNoPathSince > 1500 && !"still".equals(dMode) && !"reward".equals(dMode)) {
                dNoPathSince = nowP;
                startUnstick(client, base, mount.getYaw(), Float.NaN, "no route from here");
                return result;
            }
            releaseKeys(client);
            return result;
        }
        dNoPathSince = 0;
        // Where it will be in a moment: it keeps its speed while it turns, so the heading is worked out from there. Then it starts turning
        // in time, and does not run away from its aim point.
        double predX = base.x, predZ = base.z;
        if (mount != null) {
            double pvx = mount.getVelocity().x * 20.0, pvz = mount.getVelocity().z * 20.0;
            double pspd = Math.hypot(pvx, pvz);
            if (pspd > 2.0) {
                double leadB = Math.min(12.0, pspd * 0.6);
                predX += pvx / pspd * leadB;
                predZ += pvz / pspd * leadB;
                if (Math.hypot(tx - base.x, tz - base.z) < leadB + 2.0) {          // the aim point is nearer than that: from where it is
                    predX = base.x;
                    predZ = base.z;
                }
            }
        }
        double dx = tx - predX;
        double dz = tz - predZ;
        if (Math.hypot(dx, dz) < 0.6) {                                // the aim point is right on top of the mount: aim at the goal, or keep the heading
            double gdx = goal.x - base.x;
            double gdz = goal.z - base.z;
            if (Math.hypot(gdx, gdz) > 0.6) {
                dx = gdx;
                dz = gdz;
            } else {
                double hy = Math.toRadians(mount != null ? mount.getYaw() : player.getYaw());
                dx = -Math.sin(hy);
                dz = Math.cos(hy);
            }
        }

        // pressing forward for most of 2.5 seconds and hardly moved: avoid the square ahead, plan the same route again; every second
        // time back up a little. (Standing still while planning, or turning, is not being stuck.)
        if (dFwdPressed) dFwdTicks++;
        if (++dStuckTicks >= 50) {
            double moved = Math.hypot(base.x - dStuckX, base.z - dStuckZ);
            boolean tried = dFwdTicks >= 40;
            dStuckTicks = 0;
            dFwdTicks = 0;
            dStuckX = base.x;
            dStuckZ = base.z;
            if (tried && moved < 0.3 && mount != null) {      // pushing forward and not moving at all: Ursaluna may be stuck "under" us
                int need = System.currentTimeMillis() - lastHomeSentAt < 30000 ? 1 : 2;      // right after a warp it is checked sooner
                if (++dFrozenWindows >= need) {
                    dFrozenWindows = 0;
                    dRemountTrigger = true;
                }
            } else if (tried) {
                dFrozenWindows = 0;
            }
            if (moved < 1.5 && tried) {
                dStuckStrikes++;
                autoLog(String.format("DOWSE stuck %d at %.1f, %.1f", dStuckStrikes, base.x, base.z));
                double len = Math.max(0.001, Math.hypot(dx, dz));
                dBlocked.add(BlockPos.asLong(MathHelper.floor(base.x + dx / len * 1.5), MathHelper.floor(base.y + 0.05),
                    MathHelper.floor(base.z + dz / len * 1.5)));
                dPath = List.of();
                dReplanIn = 0;
                dNeedReplan = true;
                releaseKeys(client);
                if (dStuckStrikes >= 2) {                      // there is not enough room here: ask for more room from now on
                    dMarginBonus = 1;
                    dMarginBonusUntil = System.currentTimeMillis() + 90000;
                }
                if (dStuckStrikes >= 3 && mount != null) {                          // still stuck: it may be in a hole, or boxed in
                    dEscapeTrigger = true;
                    dEscapeFromStrikes = dStuckStrikes;
                }
                startUnstick(client, base, mount != null ? mount.getYaw() : player.getYaw(), Float.NaN, "stuck (" + dStuckStrikes + ")");
                if (dStuckStrikes >= 6) {
                    dStuckStrikes = 0;
                    return 3;
                }
                return result;
            }
            dStuckStrikes = 0;
        }

        // the camera: toward the point ahead on the route, at a limited turning speed
        float desiredYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        boolean waterMatters = rewardState != 2 && rewardState != 3;            // (for Zygarde Cells and Cores it goes into water: they are very valuable)
        final float aimYawRaw = desiredYaw;                                      // straight toward the aim point on the route
        dAheadD = -1;
        if (mount != null && client.world != null && !direct) {
            long nowR = System.currentTimeMillis();
            if (dTicks - dAheadTick >= 2) {                                      // what is straight ahead: every other tick is enough
                dAheadCached = blockedDistance(client.world, base, mount.getYaw(), 20, waterMatters);
                dAheadTick = dTicks;
            }
            dAheadD = dAheadCached;
            // look along the planned route (not just straight on) for what the plan missed: block it and plan again (at most every 2.5 s)
            if (dTicks % 4 == 0 && !dPath.isEmpty() && nowR >= dRouteScanOffUntil && nowR - dRouteBlockAt > 2500) {
                double[] ahead = routeObstacle(client.world, base, waterMatters);
                if (ahead != null && ahead[0] >= 3.0) {
                    dRouteBlockAt = nowR;
                    dBlocked.add(BlockPos.asLong(MathHelper.floor(ahead[1]), MathHelper.floor(ahead[2]), MathHelper.floor(ahead[3])));
                    dNeedReplan = true;
                    dReplanIn = 0;
                    if (nowR - dRouteScanWindow > 20000) {
                        dRouteScanWindow = nowR;
                        dRouteScanHits = 0;
                    }
                    if (++dRouteScanHits > 6) dRouteScanOffUntil = nowR + 20000;
                    if (ahead[4] == 0) autoLog(String.format(Locale.ROOT, "DOWSE something to avoid %.0f blocks ahead on the route - planning round it", ahead[0]));
                }
            }
            double bps0 = Math.hypot(mount.getVelocity().x, mount.getVelocity().z) * 20.0;
            if (waterMatters && dTicks % 2 == 0) {                           // water: seen from far off, and steered away from hard
                double reachW = MathHelper.clamp(8.0 + bps0 * 1.3, 8.0, 34.0);
                if (wetDistance(client.world, base, mount.getYaw(), reachW) > 0) {
                    double wl = wetDistance(client.world, base, mount.getYaw() - 45, reachW);
                    double wr = wetDistance(client.world, base, mount.getYaw() + 45, reachW);
                    if (Math.abs(dWaterBias) < 3.0f) dWaterDir = (wr < 0 || (wl > 0 && wr > wl)) ? 1.0f : -1.0f;
                    dWaterBias = MathHelper.clamp(dWaterBias + dWaterDir * 8.0f, -60.0f, 60.0f);
                    dLockSet = false;
                } else {
                    dWaterBias *= 0.85f;
                }
            }
            desiredYaw += dWaterBias;
            desiredYaw += obstacleBias(client.world, base, mount.getYaw(), bps0, waterMatters, dAheadD);
        }
        if (mount != null && !direct) desiredYaw += dowseSideBias(client, base, mount.getYaw());   // too close to something at the side: move across a bit
        // One straight line at a time: the heading it goes in is only changed when the wanted one has moved well away from it (a turn), or
        // it has drifted off the route. Between turns it holds the line, so it does not turn all the time.
        double bpsK = mount != null ? Math.hypot(mount.getVelocity().x, mount.getVelocity().z) * 20.0 : 0;
        if (mount != null && !direct) {
            float thr = 8.0f + 0.6f * (float) bpsK;
            if (!dLockSet || Math.abs(MathHelper.wrapDegrees(desiredYaw - dLockYaw)) > thr || crossTrack > 3.0) {
                dLockYaw = desiredYaw;
                dLockSet = true;
            }
            desiredYaw = dLockYaw;
        } else {
            dLockSet = false;
        }
        float bodyYaw = mount != null ? mount.getYaw() : player.getYaw();
        float err = MathHelper.wrapDegrees(desiredYaw - bodyYaw);
        // The camera steers the mount, and the mount can only turn so fast: about 110 degrees a second standing still, much less at speed.
        // So the camera is only asked for what the mount can do at its speed - sharp turns only when it is nearly still.
        float curYaw = player.getYaw();
        boolean inPlace = bpsK < 3.0;
        float rate = inPlace ? 9.0f : (float) Math.max(1.5, turnRateAt(bpsK) / 20.0 * 1.1);        // degrees a tick the camera may turn
        float lead = inPlace ? 90.0f : (float) Math.max(18.0, turnRateAt(bpsK) * 0.45);            // how far ahead of the mount it may point
        float camTarget = mount != null ? bodyYaw + MathHelper.clamp(err, -lead, lead) : desiredYaw;
        float delta = MathHelper.wrapDegrees(camTarget - curYaw);
        player.setYaw(curYaw + MathHelper.clamp(delta * (mount != null ? 0.35f : 0.3f), mount != null ? -rate : -5.0f, mount != null ? rate : 5.0f));
        player.setPitch(MathHelper.lerp(0.3f, player.getPitch(), 8.0f));
        if (Math.abs(err) < 80) dAlignTicks = 0;
        else dAlignTicks++;
        // Only when it must get away from something or get to a dowsing spot does it stop and turn: otherwise it keeps its speed and
        // takes a big turn.
        // Riding around with nothing to go for drives like getting away from an Alpha: flat out, at a steady speed. Going for a dowsing
        // spot is the precise way (slowing down in time, stopping to turn when it has to).
        boolean cruise = fleeing || (mount != null && ("wander".equals(dMode) || "return".equals(dMode)));
        boolean freeFlow = mount != null && !fleeing && !direct && !"spot".equals(dMode) && !"reward".equals(dMode);
        boolean forward = freeFlow || Math.abs(err) < (cruise ? 110 : 80) || dAlignTicks > 10;
        if (toGoal < 9 && Math.abs(err) > 60 && !fleeing) dOrbitTicks++;                // going round and round close to the goal (the turn is wider than the distance)
        else dOrbitTicks = Math.max(0, dOrbitTicks - 2);
        if (dOrbitTicks > 40) {
            dOrbitTicks = 0;
            autoLog(String.format("DOWSE going round the goal at %.1f, %.1f - counting it as arrived", base.x, base.z));
            dPath = List.of();
            if (dNextPath == null && !lockRoute) releaseKeys(client);
            return 1;
        }

        Entity mover = mount != null ? mount : player;
        Vec3d vel = mover.getVelocity();
        boolean barely = vel.x * vel.x + vel.z * vel.z < 0.0025;

        // bumped into something anyway: avoid the squares ahead, back up a little and plan the same route again
        if (mover.horizontalCollision && forward && barely) dCollideTicks++;
        else dCollideTicks = Math.max(0, dCollideTicks - 1);
        if (dCollideTicks > 10) {
            dCollideTicks = 0;
            double len = Math.max(0.001, Math.hypot(dx, dz));
            for (double reach = 1.5; reach <= 3.5; reach += 1.0) {
                dBlocked.add(BlockPos.asLong(MathHelper.floor(base.x + dx / len * reach), MathHelper.floor(base.y + 0.05),
                    MathHelper.floor(base.z + dz / len * reach)));
            }
            dPath = List.of();
            dReplanIn = 0;
            dNeedReplan = true;
            dMarginBonus = 1;
            dMarginBonusUntil = System.currentTimeMillis() + 90000;
            autoLog(String.format("DOWSE bumped into something at %.1f, %.1f", base.x, base.z));
            startUnstick(client, base, bodyYaw, aimYawRaw, "bumped into something");
            return result;
        }

        // Pressed against something and hardly moving, whether or not the game calls it a collision: back out and turn away. It must never
        // stand there until someone moves it.
        boolean pressed = forward && ((mover.horizontalCollision && barely) || (mount != null && barely && dAheadD > 0 && dAheadD <= 2.0));
        if (pressed) dBlockedTicks++;
        else dBlockedTicks = Math.max(0, dBlockedTicks - 2);
        if (dBlockedTicks > 14 && mount != null) {
            dBlockedTicks = 0;
            startUnstick(client, base, bodyYaw, aimYawRaw, "pressed against something");
            return result;
        }

        // sprint all the time there is stamina (also through turns); only held back right before a sharp corner, when well off the
        // route, or when pointing the wrong way. Fleeing it keeps sprinting until the stamina is almost gone.
        boolean sprint = false;
        boolean running = cruise;
        boolean sprintOk = freeFlow
            ? (Math.abs(err) < 120 && crossTrack < 8 && !mover.horizontalCollision)
            : (Math.abs(err) < (running ? 60 : 35) && crossTrack < 6 && !mover.horizontalCollision && cornerDist > (running ? 3.0 : 6.0) && (running || toGoal > 10));
        if (mount != null && forward && sprintOk) {
            double st = mountStamina;
            if (st >= 0 && System.currentTimeMillis() - mountStaminaAt < 15000) {
                dSprinting = dSprinting ? st > (running ? 0.02 : 0.06) : st > (running ? 0.08 : 0.22);
            } else {
                dSprinting = running || (dTicks / 100) % 5 != 4;           // without stamina information: sprint 4 s in every 5
            }
            sprint = dSprinting;
        } else {
            dSprinting = false;
        }

        boolean jump = mover.isOnGround()
            && ((nextDy > 0.6 && nextHd < 2.5) || (mover.horizontalCollision && barely && forward && dCollideTicks < 1));
        if (dJumpHold && mount != null) jump = true;                       // the charged jump for a dowsing spot: held until it leaves the ground
        if (mount == null && mover.isTouchingWater()) jump = true;        // on foot in water (for a Zygarde Cell / Core): swim, do not sink

        // Look where it is going: water (or lava) ahead along its actual heading is not allowed. Slow down, and when it is close
        // stop, back off and plan another way. (Skipped when it already stands in water: it has to get out.)
        boolean waterNear = false;
        if (client.world != null && waterMatters && !wetAtFeet(client.world, base)) {
            double bpsNow = Math.hypot(mover.getVelocity().x, mover.getVelocity().z) * 20.0;
            double reachN = MathHelper.clamp(8.0 + bpsNow * 1.3, 8.0, 34.0);
            double wetD = wetDistance(client.world, base, bodyYaw, reachN);
            if (bpsNow > 3.0) {                                             // also the way it is actually sliding
                float velYaw = (float) Math.toDegrees(Math.atan2(-mover.getVelocity().x, mover.getVelocity().z));
                double w2 = wetDistance(client.world, base, velYaw, reachN);
                if (w2 > 0 && (wetD < 0 || w2 < wetD)) wetD = w2;
            }
            if (wetD > 0) {
                waterNear = true;
                sprint = false;
                dSprinting = false;
                // lose speed in good time (and the server hears the keys a quarter of a second late)
                if (bpsNow > Math.max(3.0, (wetD - 3.0 - bpsNow * 0.3) * 0.8)) forward = false;
                if (wetD <= 3.0 + bpsNow * 0.25 && System.currentTimeMillis() - dWetLogAt > 1500) {       // too close: turn away on the spot
                    dWetLogAt = System.currentTimeMillis();
                    dNeedReplan = true;
                    dReplanIn = 0;
                    startUnstick(client, base, bodyYaw, aimYawRaw, "water ahead");
                    return result;
                }
            }
        }

        // Close to something it could not swerve round in time: no sprint, so the turn is tighter - but it keeps moving.
        if (sprint && dObsUrgency > 0.75) {
            sprint = false;
            dSprinting = false;
        }

        // Speed: it turns slowly when it is fast (about 35 degrees a second at full speed, 110 standing still), so it slows down in good
        // time for what is ahead - a wall, a tree, a sharp turn of the route - instead of running into it. Fleeing is not slowed.
        boolean wantForward = forward;
        dCapNow = 99;
        if (mount != null && !cruise) {
            double bpsC = Math.hypot(mover.getVelocity().x, mover.getVelocity().z) * 20.0;
            double vCap = 99;
            if (dAheadD > 0) vCap = Math.min(vCap, 4.0 + 0.62 * dAheadD);                   // clear for 10 blocks: 10 blocks a second
            if (farCornerDist < 60) {
                double cap = cornerCap(farCornerAng);
                if (cap < bpsC && farCornerDist < (bpsC * bpsC - cap * cap) / 8.0 + 3.0) vCap = Math.min(vCap, cap);
            }
            dCapNow = vCap;
            if (bpsC > vCap + 0.8) dCoast = true;
            else if (bpsC < vCap - 1.2) dCoast = false;
            if (dCoast && forward && bpsC > 3.5) {
                forward = false;                                                             // let it run out of speed
                sprint = false;
                dSprinting = false;
            }
        } else {
            dCoast = false;
        }
        long nowS = System.currentTimeMillis();
        if (sprint != dSprintOut) {                                                          // sprint is kept on or off for at least 1.2 s: no flicker
            if (nowS - dSprintChangeAt < 1200 && forward && !dCoast && !waterNear) {
                sprint = dSprintOut;
            } else {
                dSprintOut = sprint;
                dSprintChangeAt = nowS;
            }
        }

        dFwdPressed = wantForward;
        client.options.forwardKey.setPressed(forward);
        client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.sprintKey.setPressed(sprint);
        client.options.jumpKey.setPressed(jump);
        keysHeld = true;
        if ((dTicks & 1) == 0) {
            trackSample(client, mover, base, forward, sprint, jump, String.format(Locale.ROOT, "err=%.0f want=%.0f cross=%.1f aim=%.1f,%.1f goal=%.1f,%.1f bias=%.0f urg=%.2f ahead=%.1f cap=%.1f coast=%d corner=%.0f@%.0f stam=%.2f rw=%d",
                err, desiredYaw, crossTrack, tx, tz, goal.x, goal.z, dObsBias, dObsUrgency, dAheadD, dCapNow, dCoast ? 1 : 0, farCornerDist, farCornerAng, mountStamina, rewardState));
        }
        return result;
    }

    // ============================== Area Zero centre ==============================

    private int centerNumber = 4;                       // /warp center4 unless changed with /radiantalert center <1-6>

    private String warpCommand() {
        return "warp center" + centerNumber;
    }

    private final List<Long> dTrapTimes = new ArrayList<>();

    private String warpCommandNow() {
        return warpCommand();                             // always the centre that was set
    }

    private static Path centerFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-center.txt");
    }

    private void loadCenterNumber() {
        try {
            Path file = centerFile();
            if (Files.exists(file)) {
                int n = Integer.parseInt(Files.readString(file).trim());
                if (n >= 1 && n <= 6) centerNumber = n;
            }
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved centre number", t);
        }
    }

    /** /radiantalert center <1-6>: which centre Area Zero warps back to after a clean-up. Remembered. */
    private void setCenterNumber(MinecraftClient client, int n) {
        centerNumber = n;
        try {
            Files.writeString(centerFile(), Integer.toString(n));
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the centre number", e);
        }
        autoLog("CENTER set to " + n);
        say(client, "Area Zero will warp back with /" + warpCommand() + " after a clean-up.");
    }

    /** Area Zero: after the clean-up, go back to the centre warp. */
    private void sendWarpCenter(MinecraftClient client, String why) {
        if (client.player == null) return;
        restoreSwaps(client);
        long now = System.currentTimeMillis();
        if (now - lastHomeSentAt < 5000) return;        // already sent a moment ago
        lastHomeSentAt = now;
        dIgnoredSpots.clear();                              // new place, new spots
        homeCooldownUntil = now + (areaZeroMode ? 5000 : HOME_COOLDOWN_MS);   // Area Zero: start again as soon as it has arrived
        String cmd = warpCommandNow();
        client.player.networkHandler.sendChatCommand(cmd);
        autoLog("SENT /" + cmd + " (" + why + ")");
        say(client, "Sent /" + cmd);
        discordUpdate("Going to the centre (/" + cmd + "): " + why);
    }

    // ============================== Which home ==============================

    private String homeName = DEFAULT_HOME_NAME;

    /** The command used for every automatic trip home, without the slash. */
    private String homeCommand() {
        return "home " + homeName;
    }

    private static Path homeFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("radiantalert-home.txt");
    }

    private void loadHomeName() {
        try {
            Path file = homeFile();
            if (Files.exists(file)) {
                String name = Files.readString(file).trim();
                if (name.matches("[A-Za-z0-9_-]{1,32}")) homeName = name;
            }
        } catch (Throwable t) {
            LOG.warn("RadiantAlert: could not read the saved home name", t);
        }
    }

    /** /radiantalert home <name>: changes which home automatic trips go to, and remembers it. */
    private void setHomeName(MinecraftClient client, String name) {
        if (!name.matches("[A-Za-z0-9_-]{1,32}")) {
            say(client, "That isn't a valid home name (letters, numbers, - and _ only).");
            return;
        }
        homeName = name;
        try {
            Files.writeString(homeFile(), name);
        } catch (IOException e) {
            LOG.warn("RadiantAlert: could not save the home name", e);
        }
        autoLog("HOME name set to " + name);
        say(client, "Automatic trips now use /" + homeCommand() + ". (Change it back any time with /radiantalert home "
            + DEFAULT_HOME_NAME + ".)");
    }

    // ============================== Idle checks ==============================

    private static Pattern namePattern(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    /** Once a second while idle: start a clean-up or the Hoopa routine if one is due. */
    /** The Ultra Space area: the servers called ultrawild1 / ultrawild2. */
    private boolean isUltraWildServer() {
        return lastServerName != null && lastServerName.toLowerCase(Locale.ROOT).startsWith("ultrawild");
    }

    private void idleChecks(MinecraftClient client) {
        if (!canStartTask() || client.currentScreen != null || client.player == null) return;
        long now = System.currentTimeMillis();
        if (retryKind != RetryKind.NONE && now >= retryAt) {
            RetryKind kind = retryKind;
            retryKind = RetryKind.NONE;
            if (now <= retryDeadline) {
                if (kind == RetryKind.CATCH && autoCatchEnabled && retryEntity != null && !retryEntity.isRemoved()
                        && client.player.distanceTo(retryEntity) <= MAX_APPROACH_DISTANCE && now >= clearBlockUntil) {
                    say(client, "Trying again: heading back to " + retryEntity.getPokemon().getSpecies().getName() + ".");
                    startCatch(client, retryEntity, retryRadiant);
                    return;
                }
                if (kind == RetryKind.WORMHOLE && autoWormholeEnabled) {
                    say(client, "Trying the wormhole again.");
                    startWormhole(client, retryPos);
                    return;
                }
            }
        }
        if (autoCleanEnabled && now >= cleanCooldownUntil && freeSlots(client.player) <= INVENTORY_FREE_THRESHOLD) {
            if (task == Task.DOWSE) stopDowse(client, "Inventory nearly full - cleaning up first.");
            startClean(client, true);
            return;
        }
        if (autoHoopaEnabled && hoopaDueAt != 0 && now >= hoopaDueAt) {
            if (now > hoopaDueAt + 120000) {
                hoopaDueAt = 0;
                autoLog("AUTOHOOPA gave up (nothing worked within 2 minutes of arriving)");
            } else if (now >= hoopaCooldownUntil && now - hoopaMountedAt > HOOPA_RECHECK_MS) {
                if (!isUltraWildServer() && !inUltraSpace(client)) {
                    hoopaDueAt = 0;
                    autoLog("AUTOHOOPA not in the Ultra Wild area (server=" + lastServerName + ")");
                } else {
                    startHoopa(client, false);
                    autoLog("AUTOHOOPA tried on " + lastServerName + ": result=" + shoulderResult);
                    // only keep trying (every 5 s) if the party couldn't be read - the server may still be sending it
                    hoopaDueAt = shoulderResult == SR_PARTY_UNREADABLE ? now + 5000 : 0;
                }
            }
        }
        // Area Zero: ride Ursaluna with the Zygarde Cube in hand and hunt dowsing spots whenever nothing else is going on
        if (areaZeroMode && task == Task.IDLE && inAreaZero(client) && dowseCubeOk(client)) startDowse(client);
    }

    // ============================== Party ==============================

    private static Object invoke(Object target, String... names) throws Exception {
        for (String name : names) {
            try {
                return target.getClass().getMethod(name).invoke(target);
            } catch (NoSuchMethodException ignored) {
                // try the next name
            }
        }
        throw new NoSuchMethodException(String.join("/", names) + " on " + target.getClass().getName());
    }

    /** Cobblemon's client-side storage object (holds your party). Found by name so a version change can't break the build. */
    private static Object partyStorage() throws Exception {
        Class<?> clientClass = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
        try {
            return invoke(clientClass.getField("INSTANCE").get(null), "getStorage");
        } catch (NoSuchFieldException | NoSuchMethodException e) {
            return clientClass.getField("storage").get(null);
        }
    }

    /** Your party in slot order; an empty slot is null. */
    private static List<Pokemon> readParty() throws Exception {
        Throwable firstError = null;

        // 1) Cobblemon's own client-side storage
        try {
            List<Pokemon> fromStorage = readPartyFromStorage();
            if (fromStorage.stream().anyMatch(Objects::nonNull)) {
                partySource = "Cobblemon's client storage";
                return fromStorage;
            }
        } catch (Throwable t) {
            firstError = t;
        }

        // 2) search the objects reachable from CobblemonClient for a list of Pokémon
        try {
            List<Pokemon> found = searchPartyList();
            if (found != null && found.stream().anyMatch(Objects::nonNull)) {
                partySource = "an object search";
                return found;
            }
        } catch (Throwable t) {
            if (firstError == null) firstError = t;
        }

        // 3) the party packets the server sent when you joined (always available)
        if (!PACKET_PARTY.isEmpty()) {
            List<Pokemon> out = new ArrayList<>();
            for (int i = 0; i < 6; i++) out.add(PACKET_PARTY.get(i));
            partySource = "the party packets the server sent";
            return out;
        }
        throw new IllegalStateException("couldn't find your party (" + firstError
            + "; no party packets seen yet - switch servers or rejoin, then try again)");
    }

    private static List<Pokemon> readPartyFromStorage() throws Exception {
        Object party = invoke(partyStorage(), "getMyParty");
        Object slots;
        try {
            slots = invoke(party, "getSlots");
        } catch (NoSuchMethodException e) {
            slots = party;
        }
        if (!(slots instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("the party is not a list: " + slots);
        }
        List<Pokemon> out = new ArrayList<>();
        for (Object o : iterable) out.add(o instanceof Pokemon p ? p : null);
        return out;
    }

    /** Selects a party slot (the one the send-out key throws). Returns false if Cobblemon's API wasn't found. */
    private static boolean trySelectPartySlot(int slot) {
        try {
            Object storage = partyStorage();
            storage.getClass().getMethod("setSelectedSlot", int.class).invoke(storage, slot);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The first party Pokémon that hasn't fainted (the shoulder ones don't count); slot 0 if that can't be worked out. */
    private int firstHealthyPartySlot() {
        try {
            List<Pokemon> party = readParty();
            for (int i = 0; i < party.size(); i++) {
                Pokemon p = party.get(i);
                if (p == null) continue;
                String name = p.getSpecies().getName();
                if (name.equalsIgnoreCase(HOOPA_SPECIES) || name.equalsIgnoreCase(TERAPAGOS_SPECIES)) continue;
                if (p.getCurrentHealth() > 0) return i;
            }
        } catch (Throwable ignored) {
            // fall back to the first slot
        }
        return 0;
    }

    /** One of your own Pokémon (not a shoulder one) is out near you. */
    private boolean ownPokemonOut(MinecraftClient client) {
        if (client.player == null || client.world == null) return false;
        return !client.world.getEntitiesByClass(PokemonEntity.class, client.player.getBoundingBox().expand(48),
            x -> client.player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved()
                && !x.getPokemon().getSpecies().getName().equalsIgnoreCase(HOOPA_SPECIES)
                && !x.getPokemon().getSpecies().getName().equalsIgnoreCase(TERAPAGOS_SPECIES)).isEmpty();
    }

    /** Ultra Beasts don't spawn naturally in Ultra Space (the dimension "ultraspace:ultraspace"). */
    private static boolean inUltraSpace(MinecraftClient client) {
        return client.world != null && client.world.getRegistryKey().getValue().getNamespace().equals("ultraspace");
    }

    /** Where the last successful party read came from. */
    private static volatile String partySource = "?";

    /** The party as the server sent it (slot -> Pokémon). Filled from the party packets as they arrive. */
    private static final Map<Integer, Pokemon> PACKET_PARTY = new ConcurrentHashMap<>();

    private static int readSlot(Object position) {
        for (Field f : position.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            try {
                f.setAccessible(true);
                return f.getInt(position);
            } catch (Throwable ignored) {
                // try the next field
            }
        }
        return -1;
    }

    private static void capturePartyPacket(String id, Pokemon pokemon, int slot, boolean thisPlayersParty) {
        switch (id) {
            case "cobblemon:initialize_party" -> {
                if (thisPlayersParty) PACKET_PARTY.clear();
            }
            case "cobblemon:set_party_pokemon" -> {
                if (pokemon == null) return;
                int target = slot;
                if (target < 0) {
                    target = 0;
                    while (PACKET_PARTY.containsKey(target)) target++;
                }
                PACKET_PARTY.put(target, pokemon);
            }
            case "cobblemon:remove_party_pokemon" -> {
                if (slot >= 0) PACKET_PARTY.remove(slot);
            }
            default -> { }
        }
    }

    /** Last resort: walks the objects reachable from CobblemonClient looking for a list that holds Pokémon, preferring ones named "party". */
    private static List<Pokemon> searchPartyList() throws Exception {
        Class<?> root = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
        Deque<Object[]> queue = new ArrayDeque<>(); // {object, path, depth}
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        try {
            queue.add(new Object[]{root.getField("INSTANCE").get(null), "CobblemonClient", 0});
        } catch (Throwable ignored) {
            // not a Kotlin object: static fields below
        }
        for (Field f : root.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(null);
                if (v != null) queue.add(new Object[]{v, "CobblemonClient." + f.getName(), 1});
            } catch (Throwable ignored) {
                // skip
            }
        }

        List<Pokemon> best = null;
        int bestScore = -1;
        int budget = 4000;
        while (!queue.isEmpty() && budget-- > 0) {
            Object[] item = queue.poll();
            Object obj = item[0];
            String path = (String) item[1];
            int depth = (Integer) item[2];
            if (obj == null || obj instanceof Pokemon || !visited.add(obj)) continue;

            Iterable<?> items = null;
            if (obj instanceof Iterable<?> it) items = it;
            else if (obj instanceof Map<?, ?> m) items = m.values();
            else if (obj instanceof Object[] arr) items = Arrays.asList(arr);

            if (items != null) {
                List<Pokemon> list = new ArrayList<>();
                boolean onlyPokemon = true;
                boolean any = false;
                int looked = 0;
                for (Object o : items) {
                    if (o instanceof Pokemon pk) { list.add(pk); any = true; }
                    else if (o == null) list.add(null);
                    else {
                        onlyPokemon = false;
                        if (depth < 5 && looked++ < 8) queue.add(new Object[]{o, path + "[]", depth + 1});
                    }
                }
                if (onlyPokemon && any) {
                    String lower = path.toLowerCase(Locale.ROOT);
                    int score = (lower.contains("party") ? 10 : 1) + (list.size() <= 6 ? 3 : 0) - (lower.contains("pc") ? 5 : 0);
                    if (score > bestScore) { bestScore = score; best = list; }
                }
                continue;
            }

            if (depth >= 4 || !obj.getClass().getName().startsWith("com.cobblemon")) continue;
            for (Class<?> k = obj.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(obj);
                        if (v != null) queue.add(new Object[]{v, path + "." + f.getName(), depth + 1});
                    } catch (Throwable ignored) {
                        // skip
                    }
                }
            }
        }
        return best;
    }

    /** Sends Cobblemon's own "send out Pokémon" packet for a party slot (what pressing R does). Returns false if that didn't work. */
    private static boolean trySendOutPacket(int slot) {
        try {
            Class<?> c = Class.forName("com.cobblemon.mod.common.net.messages.server.SendOutPokemonPacket");
            Object packet = c.getConstructor(int.class).newInstance(slot);
            if (!(packet instanceof CustomPayload payload)) return false;
            ClientPlayNetworking.send(payload);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The Pokémon's current state as Cobblemon names it: roughly Inactive (in the party), Active (out) or Shouldered. */
    private static String pokemonState(Pokemon p) {
        try {
            Object state = invoke(p, "getState");
            return state == null ? "?" : state.getClass().getSimpleName();
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String describePokemon(Pokemon p) {
        return p.getSpecies().getName() + " | form=" + p.getForm().getName() + " | aspects=" + p.getAspects()
            + " | shiny=" + p.getShiny() + " | lvl " + p.getLevel() + " | state=" + pokemonState(p);
    }

    private static boolean isNormalHoopa(Pokemon p) {
        if (!p.getSpecies().getName().equalsIgnoreCase(HOOPA_SPECIES)) return false;
        if (!NORMAL_HOOPA_FORMS.contains(p.getForm().getName().toLowerCase(Locale.ROOT))) return false;
        for (String aspect : p.getAspects()) {
            if (!NORMAL_HOOPA_ASPECTS.contains(aspect.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    private void showParty(MinecraftClient client) {
        if (client.player == null) return;
        try {
            List<Pokemon> party = readParty();
            say(client, "Your party (read from " + partySource + "):");
            for (int i = 0; i < party.size(); i++) {
                Pokemon p = party.get(i);
                String line = " " + (i + 1) + ". " + (p == null ? "(empty)"
                    : describePokemon(p) + (isNormalHoopa(p) ? "   <- normal Hoopa" : ""));
                client.player.sendMessage(Text.literal(line), false);
                autoLog("PARTY" + line);
            }
        } catch (Throwable t) {
            say(client, "Couldn't read your party: " + t);
            autoLog("PARTY failed: " + t);
            logPartyApi();
        }
    }

    /** When reading the party fails, write down what Cobblemon's client classes really look like, so it can be fixed. */
    private void logPartyApi() {
        try {
            Class<?> c = Class.forName("com.cobblemon.mod.common.client.CobblemonClient");
            StringBuilder sb = new StringBuilder("API CobblemonClient methods/fields:");
            for (java.lang.reflect.Method m : c.getMethods()) sb.append(' ').append(m.getName());
            for (Field f : c.getFields()) sb.append(" field:").append(f.getName());
            autoLog(sb.toString());
            Object storage = partyStorage();
            StringBuilder sb2 = new StringBuilder("API storage " + storage.getClass().getName() + " methods:");
            for (java.lang.reflect.Method m : storage.getClass().getMethods()) sb2.append(' ').append(m.getName());
            autoLog(sb2.toString());
            Object party = invoke(storage, "getMyParty");
            StringBuilder sb3 = new StringBuilder("API party " + party.getClass().getName() + " methods:");
            for (java.lang.reflect.Method m : party.getClass().getMethods()) sb3.append(' ').append(m.getName());
            autoLog(sb3.toString());
        } catch (Throwable t) {
            autoLog("API listing failed: " + t);
        }
    }

    // ============================== Inventory clean-up ==============================

    private static int freeSlots(ClientPlayerEntity player) {
        int free = 0;
        for (int i = 0; i < 36; i++) {
            if (player.getInventory().getStack(i).isEmpty()) free++;
        }
        return free;
    }

    private static String itemIdOf(ItemStack stack) {
        return Registries.ITEM.getId(stack.getItem()).toString();
    }

    private static String itemNameOf(ItemStack stack) {
        return stack.getName().getString().trim();
    }

    private static boolean isJunk(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String name = itemNameOf(stack).toLowerCase(Locale.ROOT);
        if (JUNK_NAME_EXCEPTIONS.contains(name)) return false;
        if (JUNK_ITEM_IDS.contains(itemIdOf(stack))) return true;
        if (JUNK_EXACT_NAMES.contains(name)) return true;
        String id = itemIdOf(stack);
        for (Pattern pattern : JUNK_ID_PATTERNS) {
            if (pattern.matcher(id).find()) return true;
        }
        for (Pattern pattern : JUNK_NAME_PATTERNS) {
            if (pattern.matcher(name).find()) return true;
        }
        return false;
    }

    /** Everything that would be dropped right now: junk stacks whole, and the excess of the "keep at most" items. */
    private static List<DropAction> buildDropActions(ClientPlayerEntity player) {
        List<DropAction> actions = new ArrayList<>();
        Map<String, List<int[]>> limited = new HashMap<>(); // id -> list of {slot, count}
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            String id = itemIdOf(s);
            if (KEEP_AT_MOST.containsKey(id)) {
                limited.computeIfAbsent(id, k -> new ArrayList<>()).add(new int[]{i, s.getCount()});
            } else if (isJunk(s)) {
                actions.add(new DropAction(i, true, id, itemNameOf(s)));
            }
        }
        for (Map.Entry<String, List<int[]>> e : limited.entrySet()) {
            int total = 0;
            for (int[] st : e.getValue()) total += st[1];
            int excess = total - KEEP_AT_MOST.get(e.getKey());
            if (excess <= 0) continue;
            e.getValue().sort(Comparator.<int[]>comparingInt(st -> st[1])); // smallest stacks go first
            for (int[] st : e.getValue()) {
                if (excess <= 0) break;
                String name = itemNameOf(player.getInventory().getStack(st[0]));
                if (st[1] <= excess) {
                    actions.add(new DropAction(st[0], true, e.getKey(), name));
                    excess -= st[1];
                } else {
                    for (int k = 0; k < excess; k++) actions.add(new DropAction(st[0], false, e.getKey(), name));
                    excess = 0;
                }
            }
        }
        return actions;
    }

    /** /radiantalert items: every inventory stack with its id, name and whether it would be dropped. */
    private void dumpItems(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        Set<Integer> dropSlots = new HashSet<>();
        for (DropAction a : buildDropActions(player)) dropSlots.add(a.slot());

        appendToFile("radiantalert-items.txt", "---- inventory " + new Date() + " ----");
        int stacks = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            stacks++;
            String comps = String.valueOf(s.getComponents());
            if (comps.length() > 300) comps = comps.substring(0, 300) + "...";
            appendToFile("radiantalert-items.txt", String.format("slot %2d | %s | \"%s\" | x%d | %s | %s",
                i, itemIdOf(s), itemNameOf(s), s.getCount(), dropSlots.contains(i) ? "WOULD DROP" : "keep", comps));
        }
        say(client, "Saved " + stacks + " stacks (" + freeSlots(player) + " free slots) to radiantalert-items.txt in your Minecraft folder. "
            + "Send it to me if the drop list needs fixing.");
    }

    /** /radiantalert clean (dry run): shows what would be dropped without doing anything. */
    private void showCleanPlan(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        List<DropAction> actions = buildDropActions(player);
        say(client, "Free slots: " + freeSlots(player) + " (clean-up starts at " + INVENTORY_FREE_THRESHOLD
            + " or fewer). DRY RUN - nothing is dropped.");
        if (actions.isEmpty()) {
            say(client, "Nothing in your inventory matches the drop list.");
            return;
        }
        Map<String, int[]> summary = new TreeMap<>();
        for (DropAction a : actions) {
            ItemStack s = player.getInventory().getStack(a.slot());
            String label = a.name() + " (" + a.itemId() + ")";
            summary.computeIfAbsent(label, k -> new int[]{0})[0] += a.wholeStack() ? s.getCount() : 1;
        }
        for (Map.Entry<String, int[]> e : summary.entrySet()) {
            player.sendMessage(Text.literal(" - " + e.getKey() + " x" + e.getValue()[0]), false);
        }
        say(client, "Run /radiantalert clean go to do it now, or /radiantalert autoclean to do it automatically.");
    }

    private void startClean(MinecraftClient client, boolean auto) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        if (task != Task.IDLE) { say(client, "Busy with something else right now."); return; }
        List<DropAction> actions = buildDropActions(player);
        if (actions.isEmpty()) {
            cleanCooldownUntil = System.currentTimeMillis() + CLEAN_COOLDOWN_MS;
            say(client, "Inventory is nearly full (" + freeSlots(player) + " free) but nothing matches the drop list - skipping.");
            return;
        }
        task = Task.CLEAN;
        cStage = CStage.SEND_DEPOSIT;
        cTicks = 0;
        cArrivedAt = -1;
        dropsDone = 0;
        dropDelay = 0;
        dropQueue.clear();
        autoLog("CLEAN start (" + (auto ? "auto" : "manual") + ") free=" + freeSlots(player) + " actions=" + actions.size());
        say(client, "Inventory nearly full (" + freeSlots(player) + " free): going to /" + DEPOSIT_COMMAND
            + " to drop " + actions.size() + " item action(s). Open chat and run /radiantalert stop to cancel.");
    }

    private void cleanTick(MinecraftClient client, ClientPlayerEntity player) {
        cTicks++;
        switch (cStage) {
            case SEND_DEPOSIT -> {
                cStartPos = player.getPos();
                player.networkHandler.sendChatCommand(DEPOSIT_COMMAND);
                autoLog("SENT /" + DEPOSIT_COMMAND);
                cStage = CStage.WAIT_ARRIVE;
                cTicks = 0;
                cArrivedAt = -1;
            }
            case WAIT_ARRIVE -> {
                // arrival = a server switch (onServerHop) or being moved more than 5 blocks
                if (cArrivedAt < 0 && player.getPos().squaredDistanceTo(cStartPos) > 25.0) {
                    cArrivedAt = cTicks;
                    autoLog("CLEAN moved to the drop-off");
                }
                boolean timedOut = cTicks > 20 * 20;
                if ((cArrivedAt >= 0 && cTicks - cArrivedAt >= 40) || timedOut) {
                    if (timedOut) say(client, "Didn't notice the teleport - dropping here.");
                    dropQueue.clear();
                    dropQueue.addAll(buildDropActions(player));
                    autoLog("CLEAN dropping " + dropQueue.size() + " action(s)");
                    cStage = CStage.DROPPING;
                    cTicks = 0;
                    dropDelay = 0;
                    dropsDone = 0;
                }
            }
            case DROPPING -> {
                if (dropDelay > 0) { dropDelay--; return; }
                DropAction a = dropQueue.poll();
                if (a == null) {
                    cStage = CStage.WAITING;
                    cTicks = 0;
                    say(client, "Dropped everything - waiting " + (DEPOSIT_WAIT_TICKS / 20) + " seconds for the hoppers to catch up.");
                    return;
                }
                if (client.interactionManager == null) return;
                ItemStack s = player.getInventory().getStack(a.slot());
                // skip anything that changed since it was planned
                if (s.isEmpty() || !itemIdOf(s).equals(a.itemId()) || !itemNameOf(s).equals(a.name())) return;
                int screenSlot = a.slot() < 9 ? 36 + a.slot() : a.slot();
                client.interactionManager.clickSlot(player.playerScreenHandler.syncId, screenSlot,
                    a.wholeStack() ? 1 : 0, SlotActionType.THROW, player);
                dropsDone++;
                dropDelay = DROP_DELAY_TICKS;
            }
            case WAITING -> {
                if (cTicks >= DEPOSIT_WAIT_TICKS) finishClean(client);
            }
        }
    }

    private void finishClean(MinecraftClient client) {
        int n = dropsDone;
        cleanCooldownUntil = System.currentTimeMillis() + CLEAN_COOLDOWN_MS;
        stopClean(client, "Dropped " + n + " item action(s).");
        if (areaZeroMode) sendWarpCenter(client, "inventory clean-up finished");      // Area Zero: back to the centre warp, not home
        else if (RETURN_HOME_AFTER_CLEAN) sendHome(client);
    }

    private void stopClean(MinecraftClient client, String message) {
        task = Task.IDLE;
        dropQueue.clear();
        autoLog("CLEAN stop: " + message);
        say(client, message);
    }

    // ============================== Hoopa on the shoulder ==============================

    private PokemonEntity findOwnHoopa(MinecraftClient client) {
        if (client.player == null || client.world == null) return null;
        PokemonEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (PokemonEntity pe : client.world.getEntitiesByClass(PokemonEntity.class,
                client.player.getBoundingBox().expand(30),
                x -> client.player.getUuid().equals(x.getOwnerUuid()) && !x.isRemoved()
                    && x.getPokemon().getSpecies().getName().equalsIgnoreCase(shoulderSpecies))) {
            double d = pe.squaredDistanceTo(client.player);
            if (d < bestDist) { bestDist = d; best = pe; }
        }
        return best;
    }

    private void startHoopa(MinecraftClient client, boolean manual) {
        startShoulder(client, manual, HOOPA_SPECIES, true, false);
    }

    /**
     * Sends a Pokémon from the party out and puts it on your shoulder. normalOnly: for Hoopa, only a normal one.
     * returnToWormhole: started from inside a wormhole run, which carries on afterwards. Returns true if it started.
     */
    private boolean startShoulder(MinecraftClient client, boolean manual, String species, boolean normalOnly, boolean returnToWormhole) {
        ClientPlayerEntity player = client.player;
        if (player == null) return false;
        if (task != Task.IDLE && !(returnToWormhole && task == Task.WORMHOLE) && !(task == Task.DOWSE && areaZeroMode)) {
            shoulderResult = SR_BUSY;
            if (manual) say(client, "Busy with something else right now.");
            return false;
        }
        String label = species.substring(0, 1).toUpperCase(Locale.ROOT) + species.substring(1);

        List<Pokemon> party;
        try {
            party = readParty();
        } catch (Throwable t) {
            say(client, "Couldn't read your party: " + t);
            autoLog("SHOULDER party read failed: " + t);
            logPartyApi();
            shoulderResult = SR_PARTY_UNREADABLE;
            return false;
        }
        int slot = -1;
        for (int i = 0; i < party.size(); i++) {
            Pokemon p = party.get(i);
            if (p == null) continue;
            boolean match = normalOnly ? isNormalHoopa(p) : p.getSpecies().getName().equalsIgnoreCase(species);
            if (match) { slot = i; break; }
        }
        if (slot < 0) {
            shoulderResult = SR_NOT_IN_PARTY;
            if (manual) say(client, "No " + (normalOnly ? "normal " : "") + label + " in your party.");
            return false;
        }
        if (!returnToWormhole) hoopaCooldownUntil = System.currentTimeMillis() + 60000;

        String state = pokemonState(party.get(slot));
        if (state.toLowerCase(Locale.ROOT).contains("shoulder")) {
            autoLog("SHOULDER " + label + " already on the shoulder (state=" + state + ")");
            shoulderResult = SR_ALREADY;
            if (manual) say(client, "Your " + label + " is already on your shoulder.");
            return false;
        }

        shoulderSpecies = species;
        shoulderLabel = label;
        hoopaReturn = returnToWormhole;
        hSlot = slot;
        hAttempts = 0;
        hTicks = 0;
        hPrevSlot = -1;
        hGuiTicks = 0;
        hWheelClicked = false;
        hEntity = findOwnHoopa(client);
        resetRoute(client);
        shoulderResult = SR_STARTED;
        task = Task.HOOPA;
        hStage = hEntity != null ? HStage.APPROACH : HStage.SELECT;
        autoLog("HOOPA start " + label + " slot=" + (slot + 1) + " state=" + state + " alreadyOut=" + (hEntity != null)
            + " fromWormhole=" + returnToWormhole);
        if (!(areaZeroMode && ZYGARDE_SPECIES.equalsIgnoreCase(species))) {
            say(client, hEntity != null
                ? "Your " + label + " is already out - putting it on your shoulder."
                : "Sending out your " + label + " (party slot " + (slot + 1) + ").");
        }
        return true;
    }

    private void hoopaTick(MinecraftClient client, ClientPlayerEntity player) {
        if (stowCube(client, player)) return;                        // never holding the Zygarde Cube for the shoulder or the ride
        hTicks++;
        switch (hStage) {
            case SELECT -> {
                if (rideMode && rideRecallFirst) {                 // it is out somewhere we cannot see: bring it in first, then out again here
                    if (hTicks == 1) {
                        trySendOutPacket(hSlot);
                        autoLog("RIDE recalling the Ursaluna that is out of sight, then throwing it out here");
                    }
                    if (hTicks < 40) return;
                    rideRecallFirst = false;
                    hTicks = 0;
                }
                // the clean way: send the same packet that pressing R sends for that party slot
                if (trySendOutPacket(hSlot)) {
                    autoLog("HOOPA sent out via packet, slot " + (hSlot + 1));
                    hStage = HStage.WAIT_OUT;
                    hTicks = 0;
                    return;
                }
                // otherwise: select the slot, then press R
                if (!trySelectPartySlot(hSlot)) {
                    autoLog("HOOPA could not send out or select the party slot");
                    logPartyApi();
                    stopHoopa(client, "Couldn't send out or select that party slot. Details are in radiantalert-auto.txt.");
                    return;
                }
                hStage = HStage.PRESS;
                hTicks = 0;
            }
            case PRESS -> {
                if (hTicks >= 5) {
                    pressSendOutKey();
                    hStage = HStage.WAIT_OUT;
                    hTicks = 0;
                }
            }
            case WAIT_OUT -> {
                hEntity = findOwnHoopa(client);
                if (hEntity != null) {
                    hStage = HStage.APPROACH;
                    hTicks = 0;
                } else if (hTicks > 100) {
                    if (rideMode && !rideRetriedSend) {            // it may have gone in instead of out: once more
                        rideRetriedSend = true;
                        trySendOutPacket(hSlot);
                        autoLog("RIDE it did not come out - sending the message once more");
                        hTicks = 0;
                        return;
                    }
                    stopHoopa(client, shoulderLabel + " didn't come out.");
                }
            }
            case APPROACH -> {
                // wait for the send-out animation, and get within reach (about 3 blocks) of it
                if (hEntity == null || hEntity.isRemoved()) hEntity = findOwnHoopa(client);
                if (hEntity == null) { stopHoopa(client, "Lost track of " + shoulderLabel + "."); return; }
                boolean tooFar = Math.hypot(hEntity.getX() - player.getX(), hEntity.getZ() - player.getZ()) > 2.2;
                if (tooFar && hTicks < 240) {
                    // walk there with the route planner (around walls, up stairs, out of holes)
                    followPath(client, player, hEntity.getPos(), hEntity.getEyeY(), false);
                } else if (hTicks >= 20) {
                    releaseKeys(client);
                    // use an empty hand for the right-click if there is a free hotbar slot
                    hPrevSlot = player.getInventory().selectedSlot;
                    for (int i = 0; i < 9; i++) {
                        if (player.getInventory().getStack(i).isEmpty()) {
                            player.getInventory().selectedSlot = i;
                            break;
                        }
                    }
                    hStage = HStage.SHOULDER;
                    hTicks = 0;
                }
            }
            case SHOULDER -> {
                if (hEntity == null) { stopHoopa(client, "Lost track of " + shoulderLabel + "."); return; }

                // Attempts 1 and 2: send the message the wheel's "shoulder" button sends (first with the
                // entity's id, then with the Pokémon's id). No crouching, right-clicking or wheel needed.
                if (hAttempts <= 1) {
                    if (hTicks == 1 && !hEntity.isRemoved()) {
                        UUID id = hAttempts == 0 ? hEntity.getUuid() : hEntity.getPokemon().getUuid();
                        boolean sent = trySendShoulderPacket(id);
                        autoLog("HOOPA shoulder packet attempt " + (hAttempts + 1) + " ("
                            + (hAttempts == 0 ? "entity" : "pokemon") + " id) sent=" + sent);
                        if (!sent) {                         // can't send it: use the wheel instead
                            hAttempts = 2;
                            hTicks = 0;
                            return;
                        }
                    }
                    if (hTicks > 1 && hEntity.isRemoved()) {
                        hoopaMountedAt = System.currentTimeMillis();
                        stopHoopa(client, shoulderLabel + " is on your shoulder.");
                        return;
                    }
                    if (hTicks >= 16) {
                        hAttempts++;
                        hTicks = 0;
                    }
                    return;
                }

                // Attempt 3: crouch + right-click opens Cobblemon's interaction wheel; hoopaScreen() clicks "shoulder" there
                if (hTicks == 1) {
                    client.options.sneakKey.setPressed(true);
                    sneakHeld = true;
                }
                if (hTicks == 3 && !hEntity.isRemoved() && player.distanceTo(hEntity) > 2.9f) {
                    // it wandered off while we crouched: go back to it
                    client.options.sneakKey.setPressed(false);
                    sneakHeld = false;
                    hStage = HStage.APPROACH;
                    hTicks = 0;
                    return;
                }
                if (hTicks == 4 && !hEntity.isRemoved() && client.interactionManager != null) {
                    ActionResult result = client.interactionManager.interactEntity(player, hEntity, Hand.MAIN_HAND);
                    autoLog(String.format("HOOPA crouch + right-click: distance=%.1f sneaking=%s result=%s",
                        (double) player.distanceTo(hEntity), player.isSneaking(), result));
                }
                if (hTicks > 4 && (rideMode ? player.hasVehicle() : hEntity.isRemoved())) {
                    if (!rideMode) hoopaMountedAt = System.currentTimeMillis();
                    stopHoopa(client, rideMode ? "Riding " + shoulderLabel + "." : shoulderLabel + " is on your shoulder.");
                    return;
                }
                if (hTicks >= 60) {
                    stopHoopa(client, rideMode
                        ? "Couldn't get on " + shoulderLabel + ". See radiantalert-auto.txt (lines starting with HOOPA and DUMP)."
                        : "Couldn't put " + shoulderLabel + " on your shoulder. See radiantalert-auto.txt (lines starting with HOOPA and DUMP).");
                }
            }
        }
    }

    // ---- the shoulder message and Cobblemon's interaction wheel ----

    private static Class<?> interactPacketClass = null;
    private static boolean interactPacketSearched = false;

    /** Finds Cobblemon's "interact with Pokémon" packet (the one built from a UUID and a true/false) by looking inside its jar. */
    private Class<?> findInteractPacketClass() {
        if (interactPacketSearched) return interactPacketClass;
        interactPacketSearched = true;

        List<String> candidates = new ArrayList<>();
        try {
            Optional<ModContainer> container = FabricLoader.getInstance().getModContainer("cobblemon");
            if (container.isPresent()) {
                for (Path root : container.get().getRootPaths()) {
                    try (Stream<Path> walk = Files.walk(root)) {
                        walk.forEach(path -> {
                            Path fileName = path.getFileName();
                            if (fileName == null) return;
                            String n = fileName.toString();
                            if (n.endsWith(".class") && n.contains("Interact") && n.contains("Packet") && !n.contains("$")) {
                                String rel = root.relativize(path).toString().replace('\\', '/');
                                candidates.add(rel.substring(0, rel.length() - ".class".length()).replace('/', '.'));
                            }
                        });
                    }
                }
            }
        } catch (Throwable t) {
            autoLog("HOOPA could not search the Cobblemon jar: " + t);
        }

        Class<?> best = null;
        for (String name : candidates) {
            try {
                Class<?> c = Class.forName(name);
                StringBuilder sb = new StringBuilder("HOOPA packet candidate " + name + " constructors:");
                boolean fits = false;
                for (Constructor<?> k : c.getConstructors()) {
                    Class<?>[] types = k.getParameterTypes();
                    sb.append(' ').append(Arrays.toString(types));
                    if (types.length == 2 && types[0] == UUID.class && types[1] == boolean.class) fits = true;
                }
                autoLog(sb.toString());
                if (fits && (best == null || c.getSimpleName().contains("Pokemon"))) best = c;
            } catch (Throwable t) {
                autoLog("HOOPA could not load " + name + ": " + t);
            }
        }
        interactPacketClass = best;
        autoLog("HOOPA interact packet class: " + (best == null ? "NOT FOUND (" + candidates.size() + " candidates)" : best.getName()));
        return best;
    }

    private boolean trySendShoulderPacket(UUID pokemonId) {
        try {
            Class<?> c = findInteractPacketClass();
            if (c == null) return false;
            for (Constructor<?> k : c.getConstructors()) {
                Class<?>[] types = k.getParameterTypes();
                if (types.length == 2 && types[0] == UUID.class && types[1] == boolean.class) {
                    Object packet = k.newInstance(pokemonId, true);
                    if (packet instanceof CustomPayload payload) {
                        ClientPlayNetworking.send(payload);
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            autoLog("HOOPA shoulder packet failed: " + t);
        }
        return false;
    }

    private static boolean isCobblemonInteractScreen(Screen screen) {
        String name = screen.getClass().getName();
        return name.startsWith("com.cobblemon") && name.toLowerCase(Locale.ROOT).contains("interact");
    }

    /** Runs while Cobblemon's interaction wheel is open: write down what it contains, click "shoulder", then close it. */
    private void hoopaScreen(MinecraftClient client) {
        hGuiTicks++;
        Screen screen = client.currentScreen;
        if (screen == null) { hGuiTicks = 0; return; }
        if (rideMode && sneakHeld && hGuiTicks == 1) {   // the wheel is open: let go of crouch, or getting on would dismount us again
            client.options.sneakKey.setPressed(false);
            sneakHeld = false;
        }
        if (hGuiTicks == 1) {
            dumpObject("WHEEL", screen, 0, Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()), new int[]{0});
        }
        // the wheel builds its buttons a moment after opening, so keep trying for a few ticks
        if (!hWheelClicked && (hGuiTicks == 3 || hGuiTicks == 6 || hGuiTicks == 9)) {
            hWheelClicked = tryClickShoulderOption(screen);
            autoLog("HOOPA wheel: " + (rideMode ? "ride" : "shoulder") + " button pressed=" + hWheelClicked + " (tick " + hGuiTicks + ")");
        }
        if (hGuiTicks >= 16) {                 // still open: close it so we are not stuck behind it
            hGuiTicks = 0;
            hWheelClicked = false;
            client.setScreen(null);
        }
    }

    /** Writes an object's fields (and the Cobblemon objects inside it) to the action log, so the wheel's structure can be read. */
    private void dumpObject(String label, Object obj, int depth, Set<Object> seen, int[] lines) {
        if (obj == null || depth > 2 || lines[0] > 150 || !seen.add(obj)) return;
        autoLog("DUMP " + label + " : " + obj.getClass().getName());
        lines[0]++;
        for (Class<?> k = obj.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            if (k.getName().startsWith("net.minecraft")) break; // skip the game's own base classes
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    String text = String.valueOf(v);
                    if (text.length() > 100) text = text.substring(0, 100) + "...";
                    autoLog("DUMP   " + label + "." + f.getName() + " (" + f.getType().getSimpleName() + ") = " + text);
                    lines[0]++;
                    Iterable<?> elems = v instanceof Multimap<?, ?> mm ? mm.values()
                        : v instanceof Map<?, ?> map ? map.values()
                        : v instanceof Iterable<?> it ? it : null;
                    if (elems != null) {
                        int n = 0;
                        for (Object o : elems) {
                            if (n++ >= 12) break;
                            dumpObject(label + "." + f.getName() + "[" + (n - 1) + "]", o, depth + 1, seen, lines);
                        }
                    } else if (v != null && v.getClass().getName().startsWith("com.cobblemon")) {
                        dumpObject(label + "." + f.getName(), v, depth + 1, seen, lines);
                    }
                } catch (Throwable ignored) {
                    // skip fields we can't read
                }
            }
        }
    }

    private boolean tryClickShoulderOption(Screen screen) {
        try {
            List<Object> reachable = reachableObjects(screen, 4);
            autoLog("HOOPA wheel: " + reachable.size() + " Cobblemon objects reachable from the screen");
            for (Object o : reachable) {
                if (o == screen) continue;
                String label = optionLabel(o);
                if (!(rideMode ? (label.contains("interact.ride") || label.contains("icon_ride")) && !label.contains("shoulder") : label.contains("shoulder"))) continue;
                autoLog("HOOPA wheel: candidate " + o.getClass().getName() + " (" + label.trim() + ")");
                if (invokeOptionAction(o)) return true;
            }
        } catch (Throwable t) {
            autoLog("HOOPA wheel click failed: " + t);
        }
        return false;
    }

    /** The Cobblemon objects reachable from the screen through fields, lists, maps and multimaps, a few levels deep. */
    private static List<Object> reachableObjects(Object root, int maxDepth) {
        List<Object> result = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        Deque<Object[]> queue = new ArrayDeque<>(); // {object, depth}
        queue.add(new Object[]{root, 0});
        int budget = 2000;
        while (!queue.isEmpty() && budget-- > 0) {
            Object[] item = queue.poll();
            Object obj = item[0];
            int depth = (Integer) item[1];
            if (obj == null || !seen.add(obj)) continue;

            Iterable<?> elements = null;
            if (obj instanceof Multimap<?, ?> multimap) elements = multimap.values();
            else if (obj instanceof Map<?, ?> map) elements = map.values();
            else if (obj instanceof Iterable<?> iterable) elements = iterable;
            else if (obj instanceof Object[] array) elements = Arrays.asList(array);
            if (elements != null) {
                if (depth < maxDepth) {
                    for (Object o : elements) {
                        if (o != null) queue.add(new Object[]{o, depth + 1});
                    }
                }
                continue;
            }

            if (obj instanceof Pokemon) continue;
            if (!obj.getClass().getName().startsWith("com.cobblemon")) continue;
            result.add(obj);
            if (depth >= maxDepth) continue;
            for (Class<?> k = obj.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                if (k.getName().startsWith("net.minecraft")) break;
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(obj);
                        if (v != null) queue.add(new Object[]{v, depth + 1});
                    } catch (Throwable ignored) {
                        // skip
                    }
                }
            }
        }
        return result;
    }

    /** All the text-like values on an option (names, ids, enum names), lowercased, to tell which one is "shoulder". */
    private static String optionLabel(Object option) {
        StringBuilder sb = new StringBuilder();
        for (Class<?> k = option.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(option);
                    if (v instanceof Text text) sb.append(text.getString()).append(' ');
                    else if (v instanceof String || v instanceof Identifier || v instanceof Enum<?>) sb.append(v).append(' ');
                } catch (Throwable ignored) {
                    // skip
                }
            }
        }
        sb.append(option.getClass().getSimpleName());
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** Runs the option's click action: a Runnable or a Kotlin lambda stored on it (fields named press/click/action first). */
    private boolean invokeOptionAction(Object option) {
        List<Object> actions = new ArrayList<>();
        for (Class<?> k = option.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(option);
                    if (v == null) continue;
                    String n = f.getName().toLowerCase(Locale.ROOT);
                    boolean named = n.contains("press") || n.contains("click") || n.contains("action")
                        || n.contains("callback") || n.contains("handler");
                    if (named) actions.add(0, v); else actions.add(v);
                } catch (Throwable ignored) {
                    // skip
                }
            }
        }
        for (Object action : actions) {
            try {
                if (action instanceof Runnable runnable) {
                    runnable.run();
                    return true;
                }
                java.lang.reflect.Method invoke = action.getClass().getMethod("invoke");
                invoke.setAccessible(true);
                invoke.invoke(action);
                return true;
            } catch (NoSuchMethodException ignored) {
                // not a function: try the next one
            } catch (Throwable t) {
                autoLog("HOOPA wheel action failed: " + t);
            }
        }
        return false;
    }

    private void stopHoopa(MinecraftClient client, String message) {
        if (areaZeroMode && ZYGARDE_SPECIES.equalsIgnoreCase(shoulderSpecies) && !message.contains("is on your shoulder")) dZygardeTries = 2;   // it did not work: do not try again
        boolean quietHunt = areaZeroMode && (rideMode || ZYGARDE_SPECIES.equalsIgnoreCase(shoulderSpecies));   // Area Zero: only in the log
        boolean backToWormhole = hoopaReturn;
        hoopaReturn = false;
        rideMode = false;
        task = Task.IDLE;
        hEntity = null;
        releaseKeys(client);
        if (sneakHeld) {
            client.options.sneakKey.setPressed(false);
            sneakHeld = false;
        }
        if (hPrevSlot >= 0 && client.player != null) {
            client.player.getInventory().selectedSlot = hPrevSlot;
            hPrevSlot = -1;
        }
        autoLog("HOOPA stop: " + message);
        if (!quietHunt) say(client, message);
        if (backToWormhole) {            // carry on with the wormhole run
            task = Task.WORMHOLE;
            wStage = WStage.ARRIVED;
            wTicks = Math.max(wTicks, 40);
        }
    }

    // ============================== Listener (/radiantalert listen) ==============================

    /**
     * Records a timeline to radiantalert-listen.txt: every teleport signal (join, world change,
     * Delta's server-name message), every custom packet, chat message, screen that opens, nearby
     * entity that appears, and everything this mod does. It keeps running when you switch servers.
     */
    private void toggleListen(MinecraftClient client) {
        if (client.player == null) return;
        if (listening) {
            listenLog("STOP");
            listening = false;
            say(client, "Listener stopped. Results are in radiantalert-listen.txt in your Minecraft folder.");
            return;
        }
        listenStart = System.currentTimeMillis();
        listenLines = 0;
        lastListenText = null;
        listenRepeats = 0;
        lastScreenName = screenName(client);
        appendToFile("radiantalert-listen.txt", "---- new listen session " + new Date() + " ----");
        listening = true;
        listenLog("START " + contextString(client));
        say(client, "Listening. Switch servers and do whatever you want recorded, then run /radiantalert listen again to stop. "
            + "Everything is saved to radiantalert-listen.txt in your Minecraft folder.");
    }

    private void listenLog(String text) {
        if (!listening) return;
        if (text.equals(lastListenText)) { listenRepeats++; return; } // collapse identical lines
        if (listenRepeats > 0) {
            appendToFile("radiantalert-listen.txt", "          (the line above repeated " + listenRepeats + " more times)");
            listenRepeats = 0;
        }
        lastListenText = text;
        if (listenLines++ > LISTEN_MAX_LINES) return;
        double secs = (System.currentTimeMillis() - listenStart) / 1000.0;
        appendToFile("radiantalert-listen.txt", String.format("[+%.2fs] %s", secs, text));
    }

    private static boolean isListenNoise(String packetId) {
        for (String prefix : LISTEN_IGNORED_PACKET_PREFIXES) {
            if (packetId.startsWith(prefix)) return true;
        }
        return false;
    }

    private static String screenName(MinecraftClient client) {
        if (client.currentScreen == null) return "none";
        return client.currentScreen.getClass().getSimpleName() + " \"" + client.currentScreen.getTitle().getString() + "\"";
    }

    private String contextString(MinecraftClient client) {
        String dim = client.world == null ? "none" : client.world.getRegistryKey().getValue().toString();
        String pos = client.player == null ? "?"
            : String.format("%.0f,%.0f,%.0f", client.player.getX(), client.player.getY(), client.player.getZ());
        return "dim=" + dim + " server=" + lastServerName + " pos=" + pos + " screen=" + screenName(client);
    }

    private void logEntityLoad(Entity entity) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || entity == client.player) return;
        String id = entityId(entity);
        if (id.equals("minecraft:item") || id.equals("minecraft:experience_orb")) return;
        if (LISTEN_IGNORED_ENTITIES.contains(id) || id.startsWith("xercapaint:")) return;
        if (entity.squaredDistanceTo(client.player) > 40 * 40) return;
        String extra = entity instanceof PokemonEntity pe ? " (" + pe.getPokemon().getSpecies().getName() + ")" : "";
        listenLog(String.format("LOAD %s%s at %.1f, %.1f, %.1f", id, extra, entity.getX(), entity.getY(), entity.getZ()));
    }

    // ============================== Logging and helpers ==============================

    /** Short action log (catches, plans, hops, commands) saved to radiantalert-auto.txt. */
    private void autoLog(String text) {
        listenLog("[bot] " + text);
        if (text.startsWith("DOWSE") || text.startsWith("RIDE") || text.startsWith("REWARD") || text.startsWith("HOOPA") || text.startsWith("PARADOX")
                || text.startsWith("VITALS") || text.startsWith("SPOT")) {
            trackAdd("EVENT " + new SimpleDateFormat("HH:mm:ss.SSS").format(new Date()) + " " + text);
        }
        if (autoLogLines++ > AUTO_LOG_MAX_LINES) return;
        String time = new SimpleDateFormat("HH:mm:ss.SSS").format(new Date());
        appendToFile("radiantalert-auto.txt", "[" + time + "] " + text);
    }

    private static void appendToFile(String name, String line) {
        LOG_IO.execute(() -> {
            try {
                Path file = FabricLoader.getInstance().getGameDir().resolve(name);
                if (Files.exists(file) && Files.size(file) > 5_000_000L) {
                    Files.move(file, file.resolveSibling(name + ".old"), StandardCopyOption.REPLACE_EXISTING);
                }
                Files.writeString(file, line + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                LOG.warn("RadiantAlert: could not write " + name, e);
            }
        });
    }

    private static void say(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[RadiantAlert] " + text).formatted(Formatting.GRAY), false);
        }
    }

    private static <T> T findField(Object owner, Class<T> type) {
        for (Class<?> k = owner.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !type.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(owner);
                    if (type.isInstance(v)) return type.cast(v);
                } catch (Throwable ignored) {
                    // try the next field
                }
            }
        }
        return null;
    }

    // ============================== Debug commands ==============================

    private void debugNearest(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        PokemonEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (PokemonEntity pe : client.world.getEntitiesByClass(
                PokemonEntity.class, client.player.getBoundingBox().expand(48), x -> true)) {
            double d = pe.squaredDistanceTo(client.player);
            if (d < best) { best = d; nearest = pe; }
        }
        if (nearest == null) {
            say(client, "No Pokémon within 48 blocks.");
            return;
        }
        Pokemon p = nearest.getPokemon();
        say(client, p.getSpecies().getName() + " | shiny=" + p.getShiny() + " | aspects=" + p.getAspects()
            + " | radiant=" + isRadiant(p));
    }

    /** Lists every entity type within 64 blocks (except players, items and XP orbs), with counts and the nearest one's coordinates. */
    private void listEntities(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        Map<String, int[]> found = new TreeMap<>(); // id -> {count, nearest dist, x, y, z of nearest}
        for (Entity e : client.world.getEntities()) {
            int d = (int) Math.round(Math.sqrt(e.squaredDistanceTo(client.player)));
            if (d > 64) continue;
            String id = entityId(e);
            if (id.equals("minecraft:player") || id.equals("minecraft:item") || id.equals("minecraft:experience_orb")) continue;
            int[] v = found.computeIfAbsent(id, k -> new int[]{0, Integer.MAX_VALUE, 0, 0, 0});
            v[0]++;
            if (d < v[1]) { v[1] = d; v[2] = e.getBlockX(); v[3] = e.getBlockY(); v[4] = e.getBlockZ(); }
        }
        if (found.isEmpty()) {
            say(client, "No entities (other than players and items) within 64 blocks.");
            return;
        }
        say(client, "Entities within 64 blocks:");
        for (Map.Entry<String, int[]> en : found.entrySet()) {
            int[] v = en.getValue();
            client.player.sendMessage(Text.literal(String.format(" - %s x%d (nearest %d blocks, at %d, %d, %d)",
                en.getKey(), v[0], v[1], v[2], v[3], v[4])), false);
        }
    }
}
