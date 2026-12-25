package dev.zeroboss.zeroevent.config;

import com.google.gson.Gson;
import dev.zeroboss.zeroevent.ZeroBossEvent;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Полная конфигурация ивента в формате Java .properties.
 * Всё, что влияет на поведение мода, лежит здесь: таймеры, проценты, радиусы,
 * частицы, звуки и сообщения MiniMessage.
 *
 * <p>У любого текстового сообщения пустое значение означает «не отправлять».
 * Отсутствующий ключ (или отсутствующий файл) — значение по умолчанию.</p>
 */
public final class ModConfig {
	/**
	 * Конфиг разделён на три файла в папке {@code config/zerobossevent/}:
	 * settings.properties (общие настройки, босс, мерзлота, граница),
	 * cutscene.properties (кат-сцена) и messages.properties (все тексты и сообщения).
	 */
	private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("zerobossevent");
	private static final Path SETTINGS_PATH = CONFIG_DIR.resolve("settings.properties");
	private static final Path CUTSCENE_PATH = CONFIG_DIR.resolve("cutscene.properties");
	private static final Path MESSAGES_PATH = CONFIG_DIR.resolve("messages.properties");
	/** Старый единый конфиг: при первом запуске автоматически переносится в три новых файла. */
	private static final Path LEGACY_PATH = FabricLoader.getInstance().getConfigDir().resolve("zerobossevent.properties");
	private static final Path LEGACY_JSON = FabricLoader.getInstance().getConfigDir().resolve("zerobossevent.json");
	/** Версия формата/значений по умолчанию. Файлы без этого ключа один раз мягко мигрируются. */
	private static final String VERSION_KEY = "config.version";
	private static final int CONFIG_VERSION = 17;

	public static int configVersion() {
		return CONFIG_VERSION;
	}
	/** Кадры по умолчанию из версии 2 — нужны, чтобы мягко обновить их до новых. */
	private static final String LEGACY_V2_SHOTS = "-21.0,90.0,34.0,-132.0,24.9,0.0,18.0,0.0,0.0,27.1,130;-691.0,151.0,-284.0,0.0,48.0,0.0,16.0,0.0,0.0,20.0,110;-485.0,140.0,273.0,0.0,50.0,0.0,16.0,0.0,0.0,20.0,110;-8.0,83.0,-613.0,32.1,24.6,8.47,0.0,5.31,0.0,0.0,120;91.0,62.0,-770.0,-0.1,2.4,-0.02,0.0,-12.0,0.0,0.0,130,fill,91.0,63.0,-763.0,28.0;-78.0,158.0,-830.0,-42.6,38.6,-7.36,0.0,6.77,0.0,0.0,120;-3133.0,140.0,-14571.0,90.9,36.6,10.0,12.0,0.16,0.0,0.0,130;154.0,130.0,12857.0,-112.3,25.8,-9.25,0.0,3.79,0.0,0.0,140";
	/** Кадры версии 3: последний кадр ещё с радиусом 160, подземная камера смещалась. */
	private static final String LEGACY_V3_SHOTS = "-21.0,90.0,34.0,-132.0,24.9,0.0,18.0,0.0,0.0,27.1,200;-691.0,151.0,-284.0,0.0,48.0,0.0,16.0,0.0,0.0,20.0,200;-485.0,140.0,273.0,0.0,50.0,0.0,16.0,0.0,0.0,20.0,200;-8.0,83.0,-613.0,32.1,24.6,8.47,0.0,5.31,0.0,0.0,200;91.977,62.253,-765.134,0.5,-0.3,0.105,0.0,-12.0,0.0,0.0,200,fill,91.0,63.0,-763.0,28.0;-78.0,158.0,-830.0,-42.6,38.6,-7.36,0.0,6.77,0.0,0.0,200;154.0,130.0,12857.0,-112.3,25.8,-9.25,0.0,3.79,0.0,0.0,200;-3133.0,140.0,-14571.0,90.9,36.6,10.0,12.0,0.16,0.0,0.0,200,surface,-3133.0,140.0,-14571.0,160.0";
	/** Кадры версии 4: подземная камера на высоте 62 стояла на месте, последним был кадр с радиусом 1600. */
	private static final String LEGACY_V4_SHOTS = "-21.0,90.0,34.0,-132.0,24.9,0.0,18.0,0.0,0.0,27.1,200;-691.0,151.0,-284.0,0.0,48.0,0.0,16.0,0.0,0.0,20.0,200;-485.0,140.0,273.0,0.0,50.0,0.0,16.0,0.0,0.0,20.0,200;-8.0,83.0,-613.0,32.1,24.6,8.47,0.0,5.31,0.0,0.0,200;91.977,62.253,-765.134,0.5,-0.3,0.0,0.0,0.0,0.0,0.0,200,fill,91.0,63.0,-763.0,28.0;-78.0,158.0,-830.0,-42.6,38.6,-7.36,0.0,6.77,0.0,0.0,200;-3133.0,140.0,-14571.0,90.9,36.6,10.0,12.0,0.16,0.0,0.0,200,surface,-3133.0,140.0,-14571.0,160.0;154.0,130.0,12857.0,-112.3,25.8,-9.25,0.0,3.79,0.0,0.0,200,surface,154.0,130.0,12857.0,1600.0";
	/** Кадры версии 5: предпоследний кадр у 12857 был с радиусом 1600, последний у -14571 — со 160. */
	private static final String LEGACY_V5_SHOTS = "-21.0,90.0,34.0,-132.0,24.9,0.0,18.0,0.0,0.0,27.1,200;-691.0,151.0,-284.0,0.0,48.0,0.0,16.0,0.0,0.0,20.0,200;-485.0,140.0,273.0,0.0,50.0,0.0,16.0,0.0,0.0,20.0,200;-8.0,83.0,-613.0,32.1,24.6,8.47,0.0,5.31,0.0,0.0,200;91.977,62.253,-765.134,0.5,-0.3,0.105,0.0,-12.0,0.0,0.0,200,fill,91.0,63.0,-763.0,28.0;-78.0,158.0,-830.0,-42.6,38.6,-7.36,0.0,6.77,0.0,0.0,200;154.0,130.0,12857.0,-112.3,25.8,-9.25,0.0,3.79,0.0,0.0,200,surface,154.0,130.0,12857.0,1600.0;-3133.0,140.0,-14571.0,90.9,36.6,10.0,12.0,0.16,0.0,0.0,200,surface,-3133.0,140.0,-14571.0,160.0";

	private static ModConfig current = new ModConfig();

	public General general = new General();
	public Boss boss = new Boss();
	public Frost frost = new Frost();
	public LightOrbs lightOrbs = new LightOrbs();
	public Border border = new Border();
	public Cutscene cutscene = new Cutscene();
	public Messages messages = new Messages();

	public static final class General {
		/** Полностью выключить ивент (команды отвечают, что мод отключён). */
		public boolean enabled = true;
		/** Право на /zeroevent * (fabric-permissions-api). */
		public String startPermission = "zeroevent.start";
		/** Уровень оператора, если провайдера прав нет. */
		public int startPermissionLevel = 2;
		public boolean skipCreative = true;
		public boolean skipSpectator = true;
		/** Добавлять ли в ивент игроков, зашедших после старта. */
		public boolean includeJoiningPlayers = false;
		public int tickIntervalTicks = 1;
		public int actionBarIntervalTicks = 10;
		/** Вернуть границу мира к исходным значениям после ивента / stop. */
		public boolean restoreWorldBorder = true;
		/** Вернуть исходный игровой режим участникам после /zeroevent stop. */
		public boolean restoreGameModeOnStop = true;
		public boolean broadcastStart = true;
		/** Включать ли грозу (thunder) на всё время ивента и возвращать предыдущую погоду после завершения. */
		public boolean thunderWeather = true;
	}

	public static final class Boss {
		public String name = "<gradient:#d7f6ff:#7ecbff>Снеговик</gradient>";
		public String barTitle = "<gradient:#d7f6ff:#7ecbff>Снеговик</gradient>";
		public String barColor = "BLUE";
		public boolean showBar = true;
		/** Атмосфера боя: затемнение неба и туман, как у Иссушителя. */
		public boolean barDarkenScreen = true;
		public boolean barWorldFog = true;
		/** Полоса босса во 2-й и 3-й фазах (пустой title — остаётся barTitle). */
		public String barTitlePhase2 = "<gradient:#e0c8ff:#9b7bff><bold>Снеговик — Ледяная буря</bold></gradient>";
		public String barTitlePhase3 = "<gradient:#ffc4c4:#ff4d4d><bold>Снеговик — Абсолютный ноль</bold></gradient>";
		public String phase2BarColor = "PURPLE";
		public String phase3BarColor = "RED";
		/** Тыквенная голова — классический грозный облик снеговика. */
		public boolean pumpkinHead = true;
		public String spawnMessage = "<aqua>Месяц назад он уже приходил и проиграл. Теперь он вернулся за вами.</aqua>";
		public String spawnParticle = "minecraft:snowflake";
		public int spawnParticleCount = 120;
		public String spawnSound = "minecraft:entity.glass.break";
		public float spawnSoundVolume = 1.6f;
		public float spawnSoundPitch = 0.7f;

		/** Кат-сцена появления: знамение, спуск с неба, удар при приземлении. */
		public long spawnIntroTicks = 100L;
		/** Высота, до которой босс опускается за интро (относительно точки старта). */
		public double spawnHoverHeight = 4.0;
		public String spawnTitle = "<gradient:#d7f6ff:#7ecbff><bold>ОН ВЕРНУЛСЯ</bold></gradient>";
		public String spawnSubtitle = "<aqua>Холод не забыл прошлую зиму</aqua>";
		public int spawnTitleDelayTicks = 10;
		public int spawnTitleFadeIn = 10;
		public int spawnTitleStay = 55;
		public int spawnTitleFadeOut = 15;
		public String spawnLandingMessage = "<aqua>Снеговик коснулся земли. Бежать больше некуда.</aqua>";
		/** Визуальные молнии (без урона и огня) во время появления и при ударе. */
		public boolean spawnLightning = true;
		public int spawnLightningCount = 6;
		/** Отбрасывание игроков в момент приземления (0 — выключено). */
		public double spawnKnockback = 1.2;

		/** Спавн над исполнителем команды. */
		public double spawnHeight = 14.0;
		public double scale = 1.6;
		/** 850 HP — босс крепкий, но всё ещё убиваемый. */
		public double health = 850.0;
		/** Скорость: 0.2 — как у игрока, 0.35 — быстро, 0.45 — очень быстро. */
		public double movementSpeed = 0.38;
		public double aggroRadius = 48.0;
		/** Дистанция, которую босс держит, пока игрок в зоне обстрела. Меньше — подпускает ближе. */
		public double preferredRange = 13.0;
		/** Босс отступает, если игрок ближе этого расстояния (0 — никогда). */
		public double retreatDistance = 6.5;

		/** Постоянная ледяная аура вокруг босса. */
		public String auraParticle = "minecraft:snowflake";
		public int auraParticleCount = 10;
		public int auraIntervalTicks = 3;

		/** Автоматическая ударная волна через N тиков. 0 — только по команде /zeroevent shock. */
		public long autoShockDelayTicks = 0L;
		/** Волна запускается сама, когда у босса остаётся этот процент здоровья. 0 — выключено. */
		public double autoShockHealthPercent = 10.0;
		/** Раз в сколько тиков босс бросает снежки (16 ≈ 1 раз в 0.8 секунды). */
		public int attackIntervalTicks = 16;
		/** Замах перед броском: снег стягивается к боссу. 0 — без замаха. */
		public int attackWindupTicks = 8;
		/** Урон одного снежка до снижения бронёй. 9 HP = 4.5 сердца без брони. */
		public float attackDamage = 9.0f;
		/** Скорость снежка в блоках за тик. У ванильного снеговика — 1.6. */
		public double snowballSpeed = 3.7;
		/** Разброс снежка. 0.15 — точный бросок; у ванильного снеговика — 4.0. */
		public float snowballInaccuracy = 0.15f;
		/** Подруливание снежка к цели каждый тик: 0 — выключено, 1 — мгновенно. */
		public double snowballHoming = 0.55;
		/** Множитель отбрасывания от попадания снежка: 1 — как в ваниле, 0 — без отбрасывания. */
		public double snowballKnockback = 0.25;
		/** Снежок разбивает щит блокирующего игрока, отправляя щит на перезарядку. */
		public boolean snowballBreaksShield = true;
		/** Перезарядка щита после того, как его разбил снежок (тики, 100 = 5 секунд). */
		public int snowballShieldBreakTicks = 100;
		/** Во сколько раз сильнее снежок босса изнашивает броню (1.0 — как обычный урон, 0 — не ломает). */
		public double armorBreakStrength = 1.0;
		/** Дальность, с которой босс бросает снежки. */
		public double attackRadius = 28.0;
		public String attackParticle = "minecraft:snowflake";
		public int attackParticleCount = 10;
		public String attackWindupParticle = "minecraft:snowflake";
		public int attackWindupParticleCount = 24;
		public String attackSound = "minecraft:entity.snow_golem.hurt";
		public float attackSoundVolume = 1.0f;
		public float attackSoundPitch = 1.0f;

		/** Ударная волна. */
		public double shockRadius = 24.0;
		public double shockKnockback = 2.5;
		/** Сколько тиков игрок летит от волны, прежде чем замирает. */
		public long shockFreezeDelayTicks = 10L;
		public String shockParticle = "minecraft:snowflake";
		public int shockParticleCount = 60;
		public String shockSound = "minecraft:entity.generic.explode";
		public float shockSoundVolume = 1.5f;
		public float shockSoundPitch = 0.7f;
		/** Через сколько тиков после волны показать title (1.5 сек). */
		public long shockTitleDelayTicks = 30L;
		/** Через сколько тиков после волны босс исчезает (4 сек). */
		public long shockVanishDelayTicks = 80L;

		public String title = "<gradient:#9ad7ff:#ffffff><bold>Холод уже не остановить</bold></gradient>";
		public String subtitle = "<aqua>Он снова победил</aqua>";
		public int titleFadeIn = 15;
		public int titleStay = 80;
		public int titleFadeOut = 25;

		/** Исчезновение. */
		public String vanishParticle = "minecraft:cloud";
		public int vanishParticleCount = 120;
		public String vanishSound = "minecraft:entity.snow_golem.death";
		public float vanishSoundVolume = 2.0f;
		public float vanishSoundPitch = 0.6f;
		public String shockFreezeMessage = "<dark_aqua>❄ Волна холода сковала тебя. Ты можешь только смотреть.</dark_aqua>";
		public String shockVanishMessage = "<aqua>Снеговик исчез. Метель осталась.</aqua>";
		/** Сообщение в момент, когда игроки добили босса. */
		public String defeatMessage = "<aqua>Снеговик рассыпался. Но холод не ушёл — он только начал расползаться.</aqua>";
		/** Сообщение перед автоматической волной на низком здоровье босса. */
		public String lowHealthShockMessage = "<dark_aqua>Снеговик больше не сдерживается. Волна холода накрывает всё вокруг.</dark_aqua>";

		// --- Фазы боя ---

		/** Здоровье (%), при котором начинается 2-я фаза — «Ледяная буря». */
		public double phase2HealthPercent = 65.0;
		/** Здоровье (%), при котором начинается 3-я фаза — «Абсолютный ноль». */
		public double phase3HealthPercent = 35.0;
		/** Длительность перехода фазы: рёв, удар, неуязвимость. */
		public int phaseTransitionTicks = 28;
		/** Подсветка контура в 3-й фазе и во время переходов. */
		public boolean enrageGlow = true;
		public String phase2Message = "<light_purple>Снеговик взывает к бурану. Воздух становится ледяным.</light_purple>";
		public String phase3Message = "<red>Снеговик впадает в ярость. Абсолютный ноль близко.</red>";
		public String phase2Title = "<gradient:#d9c7ff:#8f7bff><bold>ЛЕДЯНАЯ БУРЯ</bold></gradient>";
		public String phase2Subtitle = "<light_purple>Он больше не сдерживается</light_purple>";
		public String phase3Title = "<gradient:#ffd0d0:#ff3b3b><bold>АБСОЛЮТНЫЙ НОЛЬ</bold></gradient>";
		public String phase3Subtitle = "<red>Последний шанс сломать его</red>";
		public double phase2SpeedMultiplier = 1.25;
		public double phase3SpeedMultiplier = 1.55;
		/** Доп. снежки веером на каждого игрока во 2-й / 3-й фазе. */
		public int phase2VolleyExtra = 3;
		public int phase3VolleyExtra = 6;
		/** Шаг веера снежков в радианах (0.11 ≈ 6.3°). */
		public double volleySpreadRadians = 0.11;
		/** Множитель интервала между залпами во 2-й / 3-й фазе. */
		public double phase2AttackIntervalMultiplier = 0.75;
		public double phase3AttackIntervalMultiplier = 0.55;
		/** Молнии вокруг босса в 3-й фазе (только визуал). */
		public boolean phase3Lightning = true;
		/** Замедление от попадания снежка (0 — без замедления). */
		public int attackSlowTicks = 50;

		// --- Спецприёмы ---

		public boolean specialEnabled = true;
		public int specialCooldownPhase1 = 120;
		public int specialCooldownPhase2 = 80;
		public int specialCooldownPhase3 = 55;

		/** «Ледопад»: метки на земле, затем удар ледяных осколков с неба. */
		public boolean frostfallEnabled = true;
		/** Базовое число зон (+2 за каждую фазу после первой). */
		public int frostfallZones = 4;
		public double frostfallRadius = 2.8;
		public float frostfallDamage = 11.0f;
		public int frostfallTelegraphTicks = 28;
		public int frostfallSlowTicks = 60;

		/** «Стужа»: кольцо холода вокруг босса с отбрасыванием и замедлением. */
		public boolean novaEnabled = true;
		public double novaRadius = 10.0;
		public float novaDamage = 10.0f;
		public int novaTelegraphTicks = 22;
		public int novaSlowTicks = 75;

		/** «Ледяной рывок»: телеграф полосы, затем стремительный проход сквозь игроков. */
		public boolean dashEnabled = true;
		public int dashTelegraphTicks = 16;
		/** Блоков за тик во время рывка. */
		public double dashSpeed = 1.8;
		public double dashMaxDistance = 22.0;
		public float dashDamage = 14.0f;
		public int dashSlowTicks = 55;

		/** «Снежный шаг»: когда игрок подходит близко, босс растворяется в метели и появляется поодаль. */
		public boolean blinkEnabled = true;
		public double blinkDistance = 13.0;
		public int blinkCooldownTicks = 110;
		public double blinkTriggerDistance = 6.0;

		/** «Сбивающий порыв»: анти-элитра и анти-булава — сбивает игроков в воздухе вниз. */
		public boolean antiAirEnabled = true;
		/** Радиус действия порыва вокруг босса (блоки). */
		public double antiAirRadius = 32.0;
		/** Длительность телеграфа перед порывом (тики). */
		public int antiAirTelegraphTicks = 24;
		/** Сколько тиков держится анти-воздушная зона после срабатывания. */
		public int antiAirDurationTicks = 80;
		/** Урон при сбивании (0 — без урона). */
		public float antiAirDamage = 8.0f;
		/** Сила притягивания вниз при сбивании. */
		public double antiAirKnockdown = 2.2;
		/** Длительность замедления после сбивания (тики). */
		public int antiAirSlowTicks = 60;
		/** Сообщение при срабатывании; {name} — имя сбитого игрока. */
		public String antiAirMessage = "<aqua>Снеговик сбивает {name} ледяным порывом!</aqua>";
		/** Процент снижения входящего урона боссу от булавы (35.0 = на 35% меньше урона). */
		public double maceDamageReductionPercent = 35.0;
		/** Максимальный урон по боссу от одного удара булавой после всех модификаторов (0 — без потолка). */
		public double maceMaxDamage = 75.0;
		/** Мгновенно гасить подброс от «Порыва ветра» и прижимать игрока к земле после серии ударов булавой. */
		public boolean antiAirReactOnMaceHit = true;
		/** Сколько ударов булавой подряд разрешено в окне комбо до срабатывания контр-сбивания. */
		public int antiAirMaceMaxComboHits = 2;
		/** Окно времени для подсчёта серии ударов булавой (тики; 100 = 5 сек). */
		public int antiAirMaceComboWindowTicks = 100;
		/** Перезарядка контр-сбивания после удара булавой (тики; 180 = 9 сек). */
		public int antiAirMaceHitCooldownTicks = 180;
		/** Короткий телеграф при реактивном перехвате воздушной угрозы (тики; 0 — мгновенно). */
		public int antiAirReactTelegraphTicks = 22;
		/** Перезарядка реактивного «Сбивающего порыва» (тики; 200 = 10 сек). */
		public int antiAirReactCooldownTicks = 200;
		/** Сколько тиков прижимать игрока к земле после срабатывания защиты (16 = 0.8 сек). */
		public int antiAirMacePinTicks = 16;

		// --- Периодическая блокировка оружия (булава, трезубец, копья) ---
		/** Включена ли периодическая блокировка булавы/трезубца/копий боссом во время фазы боя. */
		public boolean weaponLockEnabled = true;
		/** Раз во сколько секунд свободного боя босс сковывает оружие (120 = 2 минуты). */
		public int weaponLockIntervalSeconds = 120;
		/** На сколько секунд блокируется оружие (60 = 1 минута; 0 — до /zeroevent unlockweapons). */
		public int weaponLockDurationSeconds = 60;
		/** Список ID предметов через запятую, которые блокируются в фазе боя и командами lockweapons/unlockweapons. */
		public List<String> weaponLockItems = new ArrayList<>(List.of(
				"minecraft:mace",
				"minecraft:trident",
				"minecraft:wooden_spear",
				"minecraft:stone_spear",
				"minecraft:copper_spear",
				"minecraft:iron_spear",
				"minecraft:golden_spear",
				"minecraft:diamond_spear",
				"minecraft:netherite_spear"
		));
		/** Звук срабатывания блокировки оружия. */
		public String weaponLockSound = "minecraft:block.respawn_anchor.deplete";
		public float weaponLockSoundVolume = 2.0f;
		public float weaponLockSoundPitch = 0.6f;
		/** Частицы вокруг игроков при блокировке оружия. */
		public String weaponLockParticle = "minecraft:snowflake";
		public int weaponLockParticleCount = 35;
	}

	public static final class Frost {
		public double start = 0.0;
		public double min = 0.0;
		public double max = 100.0;
		/** 20 минут (24000 тиков) до 100% без смертей. */
		public long durationTicks = 24000L;
		/** Смерть игрока снимает столько процентов холода у выживших. */
		public double deathReductionPercent = 75.0;
		/** Когда остался один игрок — холод растёт в столько раз быстрее. */
		public double lastPlayerMultiplier = 10.0;
		/** 10 секунд стазиса, затем смерть. */
		public long frozenDeathDelayTicks = 200L;
		public boolean frozenInvulnerable = true;
		public String frozenParticle = "minecraft:snowflake";
		public int frozenParticleCount = 4;
		public int frozenParticleIntervalTicks = 10;
		public String deathParticle = "minecraft:white_ash";
		public int deathParticleCount = 120;
		public String deathSound = "minecraft:entity.snow_golem.death";
		public float deathSoundVolume = 2.0f;
		public float deathSoundPitch = 0.5f;
		public boolean showActionBar = true;
		/** {percent} — текущий процент, {name} — имя игрока. Пусто — actionbar не показывается. */
		public String actionBarFormat = "<gradient:#9ad7ff:#ffffff>Мерзлота: <bold>{percent}%</bold></gradient>";
		public String freezeMessage = "<dark_aqua>Холод сковал тебя. Осталось несколько секунд.</dark_aqua>";
		public String frozenDeathMessage = "<aqua>{name} замёрз. Последнее тепло досталось выжившим.</aqua>";
		public String spectatorMessage = "<gray>Холод забрал тебя. Теперь ты смотришь, как умирает мир.</gray>";
		/** {percent} — сколько процентов мерзлоты сняла смерть. */
		public String deathReductionMessage = "<aqua>Смерть дала выжившим немного тепла: мерзлота −{percent}%.</aqua>";
		/** {multiplier} — во сколько раз ускоряется мерзлота. */
		public String lastPlayerMessage = "<dark_red>Остался один. Холод больше не ждёт — мерзлота ускоряется в {multiplier} раз.</dark_red>";
		public String frostStartMessage = "<gradient:#9ad7ff:#ffffff><bold>Мир начал замерзать. Холод идёт за каждым из вас.</bold></gradient>";
		/** Кулдаун на заряд ветра (minecraft:wind_charge) в секундах во время фазы FROST (0 — без кулдауна). */
		public double windChargeCooldownSeconds = 5.0;
		/** Кулдаун на фейерверки (minecraft:firework_rocket) в секундах во время фазы FROST (0 — без кулдауна). */
		public double fireworkCooldownSeconds = 5.0;
	}

	/** Сферы огня/света в фазе мерзлоты: разбиваются ударами и создают тёплые зоны. */
	public static final class LightOrbs {
		public boolean enabled = true;
		/** Раз во сколько тиков пытаться создать новую сферу (300 = 15 секунд). */
		public int spawnIntervalTicks = 300;
		/** Максимум одновременно существующих сфер. */
		public int maxOrbs = 3;
		/** Сколько ударов игрока нужно, чтобы разбить сферу. */
		public int hitsRequired = 3;
		/** Через сколько тиков неразбитая сфера исчезает сама (6000 = 5 минут). */
		public int lifetimeTicks = 6000;
		/** Блок основы BlockDisplay (minecraft:air — невидимая основа под кастомный визуал). */
		public String block = "minecraft:air";
		/** UUID профиля головы-визуала сферы (player_head). */
		public String headProfileId = "8060d9f1-fd9c-3934-cf84-9e64b2383600";
		/** Base64-значение свойства textures профиля головы-визуала сферы. */
		public String headTexture = "ewogICJ0aW1lc3RhbXAiIDogMTczOTc4MTMxODIxNiwKICAicHJvZmlsZUlkIiA6ICI5MGQ1NDY0OGEzNWE0YmExYTI2Yjg1YTg4NTU4OGJlOSIsCiAgInByb2ZpbGVOYW1lIiA6ICJFdW4wbWlhIiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewogICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzJiOWFlOWQyNTRmNDBiNWE0N2VlYjFkOWI4ZDVmMWM3NTBhYjk1ZTQ0YWQ5MzUwYzU2N2Q3MDM4YWQ2YjQ1OWUiCiAgICB9CiAgfQp9";
		/** Масштаб визуала головы-сферы (1.0 = матрица из примера 2 / 1.9 / 2). */
		public double displayScale = 1.0;
		/** Ширина хитбокса Interaction (блоки). */
		public double hitboxWidth = 2.0;
		/** Высота хитбокса Interaction (блоки). */
		public double hitboxHeight = 2.0;
		/** Радиус случайного спавна вокруг выбранного живого игрока (блоки). */
		public double spawnRadius = 50.0;
		/** Минимальное расстояние от игрока до новой сферы (блоки). */
		public double minSpawnDistance = 12.0;
		/** Радиус тёплой зоны после разбития сферы (блоки). */
		public double warmRadius = 8.0;
		/** Сколько тиков существует тёплая зона (200 = 10 секунд). */
		public int warmDurationTicks = 200;
		/** Раз во сколько тиков тёплая зона снижает мерзлоту (40 = 2 секунды). */
		public int warmIntervalTicks = 40;
		/** На сколько процентов от frost.max снижается мерзлота за один импульс зоны. */
		public double frostReductionPercent = 10.0;
		/** Частица тёплой зоны и разбития сферы. */
		public String warmParticle = "minecraft:flame";
		/** Количество частиц тёплой зоны за импульс. */
		public int warmParticleCount = 20;
		/** Звук разбития сферы. */
		public String breakSound = "minecraft:block.glass.break";
	}

	public static final class Border {
		public boolean enabled = true;
		public double initialSize = 300.0;
		public double finalSize = 100.0;
		/** 60 минут (72000 тиков). */
		public long durationTicks = 72000L;
		/** Центр границы — там, где был исполнитель команды. */
		public boolean centerOnSender = true;
		public double centerX = 0.0;
		public double centerZ = 0.0;
		public double damagePerBlock = 0.2;
		public int warningBlocks = 5;
		public int warningTime = 15;
	}

	public static final class Cutscene {
		public boolean enabled = true;
		/** Длительность в режиме waypoints (30 секунд). Если заданы shots — длительность равна сумме их ticks. */
		public long durationTicks = 600L;
		public String startMessage = "<gradient:#7ecbff:#9ad7ff><bold>Последний игрок замёрз. Мир затихает.</bold></gradient>";
		/** Необязательный грустный трек (ID SoundEvent). Пусто — музыка не играет. */
		public String musicSound = "";
		public float musicVolume = 1.0f;
		public float musicPitch = 1.0f;
		/** Музыка через мод AudioPlayer (henkelmax) + Simple Voice Chat. Если мод не установлен — используется musicSound. */
		public boolean audioPlayerEnabled = true;
		/** Имя mp3-файла в папке audioplayer_uploads (рядом с папкой world) или UUID уже загруженного трека. */
		public String audioTrack = "";
		/** Слышимость трека AudioPlayer в блоках (все наблюдатели кат-сцены находятся у камеры). */
		public double audioDistance = 128.0;
		/** Запускать трек AudioPlayer от позиции игрока (а не от спавна), чтобы звук стартовал рядом с наблюдателем. */
		public boolean audioPlayerFollowOrigin = true;
		/** Перезапускать трек при дальнем прыжке кадра (> 256 блоков). false — музыка играет непрерывно без сброса. */
		public boolean audioPlayerRestartOnFarJump = false;
		/** Категория громкости AudioPlayer: music_discs, note_blocks, goat_horns или пусто. */
		public String audioCategory = "music_discs";

		/** Мёртвые игроки (spectator) сами двигаются по кадрам (shots) или по waypoints. */
		public boolean moveSpectators = true;
		/**
		 * true (по умолчанию, рекомендуется) — плавная камера через Display.BlockDisplay
		 * + ClientboundSetCameraPacket с клиентской интерполяцией (60–240 FPS без дёрганий).
		 * false — прямое позиционирование спектаторов (20 Гц, возможна ступенчатость).
		 */
		public boolean useCameraEntity = true;
		/** Сколько тиков клиент плавно интерполирует движение и поворот камеры (1..20; 2 — плавно и отзывчиво). */
		public int cameraInterpolationTicks = 2;
		/**
		 * Кадры финала с абсолютными координатами (приоритетнее waypoints; пустой список —
		 * используется старый режим waypoints вокруг точки старта). Каждый кадр — отдельный
		 * план: x,y,z — точка камеры, yaw,pitch — взгляд, dx,dy,dz — куда и на сколько
		 * смещается камера за кадр, dyaw,dpitch — на сколько поворачивается, ticks — длительность.
		 * Необязательный хвост: freezeMode (surface / fill / none), freezeX, freezeY, freezeZ,
		 * freezeRadius — где и как замораживать мир во время кадра (fill заполняет все
		 * воздушные блоки в сфере — для подземных баз; surface кладёт лёд/снег на поверхность).
		 */
		public List<Shot> shots = new ArrayList<>(List.of(
				new Shot(-21.0, 90.0, 34.0, -132.0, 24.9, 0.0, 18.0, 0.0, 0.0, 27.1, 200),
				new Shot(-691.0, 151.0, -284.0, 0.0, 48.0, 0.0, 16.0, 0.0, 0.0, 20.0, 200),
				new Shot(-485.0, 140.0, 273.0, 0.0, 50.0, 0.0, 16.0, 0.0, 0.0, 20.0, 200),
				new Shot(-8.0, 83.0, -613.0, 32.1, 24.6, 8.47, 0.0, 5.31, 0.0, 0.0, 200),
				// Подземный кадр (высота 62): камера медленно отъезжает назад вдоль взгляда (yaw 0.5° -> назад это -Z).
				new Shot(91.977, 62.253, -765.134, 0.5, -0.3, 0.105, 0.0, -12.0, 0.0, 0.0, 200)
						.withFreeze("fill", 91.0, 63.0, -763.0, 28.0),
				new Shot(-78.0, 158.0, -830.0, -42.6, 38.6, -7.36, 0.0, 6.77, 0.0, 0.0, 200),
				// Предпоследний кадр у 12857 — обычная surface-заморозка вокруг камеры (радиус 96 по умолчанию).
				new Shot(154.0, 130.0, 12857.0, -112.3, 25.8, -9.25, 0.0, 3.79, 0.0, 0.0, 200),
				// Финальный кадр — отход назад у координаты -14571 с заморозкой радиусом 420.
				new Shot(-3133.0, 140.0, -14571.0, 90.9, 36.6, 10.0, 12.0, 0.16, 0.0, 0.0, 200)
						.withFreeze("surface", -3133.0, 140.0, -14571.0, 420.0)
		));
		/** Координаты — смещения относительно точки старта (x,y,z,ticks через ;). Используется, если shots пуст. */
		public List<Waypoint> waypoints = new ArrayList<>(List.of(
				new Waypoint(0.0, 12.0, 0.0, 120),
				new Waypoint(40.0, 16.0, 0.0, 120),
				new Waypoint(40.0, 16.0, 40.0, 120),
				new Waypoint(0.0, 12.0, 40.0, 120),
				new Waypoint(0.0, 32.0, 0.0, 120)
		));

		/** Замораживать мир: в режиме кадров — по зонам кадров (freezeMode), в режиме waypoints — круг вокруг старта. */
		public boolean freezeWorld = true;
		public int freezeIntervalTicks = 5;
		/** Сколько колонок замораживать за один вызов в старом режиме waypoints. */
		public int blocksPerTick = 128;
		public double freezeRadius = 96.0;
		/** Центрировать расходящийся круг заморозки на игроке/наблюдателе (иначе — на координатах кадра freezeX/Y/Z). */
		public boolean freezeCenterOnPlayer = true;
		/** Бесшумно и без дропа предметов очищать хрупкий покров (используется, если freezeAnyNonAir=false). */
		public boolean freezeRemoveFragileCover = true;
		/** Замораживать любой верхний не-воздушный блок (листва, цветы, трава, вода, стекло и др.; сундуки/BlockEntity и бедрок защищены). */
		public boolean freezeAnyNonAir = true;
		/** Сколько слоёв вглубь замораживать в режиме surface (1..5; по умолчанию 3). На больших кадрах (> freezeSingleLayerRadiusThreshold) всегда 1 слой. */
		public int freezeDepthLayers = 3;
		/** Замораживать нижние слои (2..N) только если у блока есть воздух (air) хотя бы с одной из 6 сторон. */
		public boolean freezeRequireAirNeighbor = true;
		/** Порог радиуса кадра: если freezeRadius больше этого значения (например, 420 на финальном кадре), замораживается только 1 верхний слой с мягким лимитом. */
		public double freezeSingleLayerRadiusThreshold = 160.0;
		/** Менять биом чанков вокруг пролетающих игроков на snowy_plains, чтобы вместо дождя рисовался снег. */
		public boolean snowBiomeEnabled = true;
		/** Радиус (в чанках) вокруг каждого зрителя, переводимый в snowy_plains (1..8). */
		public int snowBiomeRadiusChunks = 4;
		/** Жёсткий бюджет времени на заморозку мира за один серверный тик (в миллисекундах, 0.5–10.0). */
		public double freezeBudgetMs = 3.0;
		/** Максимум блоков/колонок, которые замораживаются за один серверный тик (защита от зависаний). */
		public int freezeBlocksPerTick = 2048;
		/** Радиус (в чанках) предзагрузки вокруг старта/финиша камеры, середины траектории и зоны заморозки. 0 — не добавлять заявки на чанки. */
		public int preloadRadius = 5;
		/** Сколько заявок на предзагрузку чанков добавляется за один серверный тик (12 — агрессивная прогрузка). */
		public int preloadTicketsPerTick = 12;
		/** Сколько кадров вперёд держать в предзагрузке (прошедшие кадры автоматически выгружаются). */
		public int preloadKeepAheadShots = 8;
		/** Список блоков через запятую. */
		public List<String> freezeBlocks = new ArrayList<>(List.of(
				"minecraft:ice", "minecraft:snow_block", "minecraft:packed_ice"
		));
		public String freezeParticle = "minecraft:snowflake";
		public int freezeParticleCount = 12;

		// --- Драматургия кат-сцены ---

		/** Титры, колокол, вихри снега и дрожь камеры во время финала. */
		public boolean dramatic = true;
		/** Показывать титры-главы (в начале, на трети, ближе к концу и в финале). */
		public boolean showChapterTitles = true;
		/** В режиме waypoints камера смотрит на место гибели последнего игрока, а не вдоль маршрута (в shots взгляд задаётся кадром). */
		public boolean lookAtLastPlayer = true;
		/** Момент показа главы — доля длительности кат-сцены (0..1). */
		public double chapter1At = 0.06;
		public String chapter1Title = "<gradient:#9ad7ff:#e8f7ff><bold>ТИШИНА</bold></gradient>";
		public String chapter1Subtitle = "<gray>Последнее тепло угасло. Ветер стих.</gray>";
		public double chapter2At = 0.32;
		public String chapter2Title = "<gradient:#7ecbff:#3d6bff><bold>ПОСЛЕДНИЙ ГЕРОЙ ПАЛ</bold></gradient>";
		public String chapter2Subtitle = "<aqua>Но холод не пощадил никого.</aqua>";
		public double chapter3At = 0.62;
		public String chapter3Title = "<gradient:#d7f6ff:#7ecbff><bold>МИР СТАЛ ЛЬДОМ</bold></gradient>";
		public String chapter3Subtitle = "<gray>И только снеговик смотрит, как гаснет сезон.</gray>";
		public double finalAt = 0.88;
		public String finalTitle = "<gradient:#ffffff:#9ad7ff><bold>КОНЕЦ ЗИМЫ</bold></gradient>";
		public String finalSubtitle = "<aqua>Сезон окончен. Мир погребён под снегом.</aqua>";

		/** Кик всех по окончании. */
		public boolean kickAll = true;
		/** Банить игроков по окончании ивента (кроме списка banExemptPlayers). */
		public boolean banPlayers = true;
		/** Ники через запятую, которых НЕ банит по окончании ивента. */
		public List<String> banExemptPlayers = new ArrayList<>();
		/** Причина бана (MiniMessage; для бана используется обычный текст). */
		public String banReason = "Сезон окончен. Мир погребён под снегом.";
		public String kickMessage = "<gradient:#9ad7ff:#ffffff>Сезон окончен. Мир погребён под снегом.</gradient>";
	}

	public static final class Messages {
		public String disabled = "<red>Ивент отключён в конфиге.</red>";
		public String alreadyRunning = "<red>Снеговик уже здесь. Сначала останови ивент.</red>";
		public String notRunning = "<red>Ивент не активен.</red>";
		public String startReply = "<green>Снеговик вернулся. Ивент начат.</green>";
		public String stopReply = "<green>Ивент остановлен. Холод отступил.</green>";
		public String shockReply = "<red>Снеговик выпускает волну холода.</red>";
		public String shockNotBoss = "<red>Волна доступна только пока снеговик на поле.</red>";
		public String reloadReply = "<green>Конфиг zerobossevent перезагружен.</green>";
		public String noPlayers = "<red>Некому противостоять холоду — нет игроков.</red>";
		public String spawnFailed = "<red>Снеговик не смог вернуться.</red>";
		public String consoleStartNote = "Ивент начат из консоли — снеговик появится на world spawn.";
		/** Ответ на /zeroevent cutscene. */
		public String cutsceneReply = "<green>Кат-сцена запущена.</green>";
		/** Сообщение при активации блокировки булавы/копий ({seconds} — длительность в секундах). */
		public String weaponLockMessage = "<dark_aqua><bold>Снеговик сковывает льдом булавы и копья на {seconds} сек.!</bold></dark_aqua>";
		/** Сообщение при снятии блокировки оружия. */
		public String weaponUnlockMessage = "<green>Оружие снова свободно от ледяных оков.</green>";
		/** Actionbar игроку, который держит/пытается использовать заблокированное оружие ({seconds} — остаток). */
		public String weaponLockedActionBar = "<red>Оружие сковано льдом! Осталось: {seconds}с</red>";
		/** Ответ на /zeroevent lockweapons. */
		public String lockWeaponsReply = "<aqua>Булава и копья заблокированы для всех игроков.</aqua>";
		/** Ответ на /zeroevent unlockweapons. */
		public String unlockWeaponsReply = "<green>Блокировка оружия снята со всех игроков.</green>";
	}

	/** Один кадр (план) финальной кат-сцены. */
	public static final class Shot {
		public static final double DEFAULT_FREEZE_RADIUS = 96.0;

		public double x;
		public double y;
		public double z;
		public double yaw;
		public double pitch;
		public double dx;
		public double dy;
		public double dz;
		public double dyaw;
		public double dpitch;
		public int ticks = 100;
		/** surface — лёд/снег на поверхности вокруг freezeX/freezeZ; fill — заполнить все воздушные блоки сферы; none — не замораживать. */
		public String freezeMode = "surface";
		public double freezeX;
		public double freezeY;
		public double freezeZ;
		public double freezeRadius = DEFAULT_FREEZE_RADIUS;

		public Shot() {
		}

		public Shot(double x, double y, double z, double yaw, double pitch,
					double dx, double dy, double dz, double dyaw, double dpitch, int ticks) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.dx = dx;
			this.dy = dy;
			this.dz = dz;
			this.dyaw = dyaw;
			this.dpitch = dpitch;
			this.ticks = ticks;
			this.freezeX = x;
			this.freezeY = y;
			this.freezeZ = z;
		}

		public Shot withFreeze(String mode, double freezeX, double freezeY, double freezeZ, double freezeRadius) {
			this.freezeMode = mode;
			this.freezeX = freezeX;
			this.freezeY = freezeY;
			this.freezeZ = freezeZ;
			this.freezeRadius = freezeRadius;
			return this;
		}
	}

	public static final class Waypoint {
		public double x = 0.0;
		public double y = 12.0;
		public double z = 0.0;
		/** Тики на переход к этой точке от предыдущей. */
		public int ticks = 100;

		public Waypoint() {
		}

		public Waypoint(double x, double y, double z, int ticks) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.ticks = ticks;
		}
	}

	public static ModConfig get() {
		return current;
	}

	public static ModConfig load() {
		try {
			Files.createDirectories(CONFIG_DIR);
			boolean splitExists = Files.exists(SETTINGS_PATH) || Files.exists(CUTSCENE_PATH) || Files.exists(MESSAGES_PATH);
			if (!splitExists) {
				// Первый запуск новой версии: переносим старый единый config/zerobossevent.properties
				// (или ещё более старый zerobossevent.json) в три новых файла.
				if (Files.exists(LEGACY_PATH)) {
					Properties legacy = readProperties(LEGACY_PATH);
					ModConfig parsed = fromProperties(legacy);
					applyMigrations(parsed, parseVersion(legacy.getProperty(VERSION_KEY)));
					current = sanitize(parsed);
					save(current);
					archiveLegacyConfig();
					ZeroBossEvent.LOGGER.info("Конфиг zerobossevent.properties разделён на папку zerobossevent/ (settings, cutscene, messages)");
					return current;
				}
				if (Files.exists(LEGACY_JSON)) {
					ModConfig converted = loadLegacyJson();
					if (converted != null) {
						current = converted;
						save(current);
						ZeroBossEvent.LOGGER.info("Конфиг zerobossevent.json преобразован в папку zerobossevent/ (settings, cutscene, messages)");
						return current;
					}
				}
				current = new ModConfig();
				save(current);
				return current;
			}

			// Читаем все три файла в один набор свойств: ключи у них не пересекаются.
			Properties properties = new Properties();
			readInto(SETTINGS_PATH, properties);
			readInto(CUTSCENE_PATH, properties);
			readInto(MESSAGES_PATH, properties);
			ModConfig parsed = fromProperties(properties);
			int version = parseVersion(properties.getProperty(VERSION_KEY));
			boolean migrated = false;
			if (version < CONFIG_VERSION) {
				// Файлы созданы прошлой версией мода: обновляем только совпадающие со старыми
				// значениями по умолчанию, ручные правки остаются нетронутыми.
				applyMigrations(parsed, version);
				migrated = true;
			}
			current = sanitize(parsed);
			if (migrated || Files.notExists(SETTINGS_PATH) || Files.notExists(CUTSCENE_PATH) || Files.notExists(MESSAGES_PATH)) {
				save(current);
			}
			return current;
		} catch (IOException | IllegalArgumentException exception) {
			ZeroBossEvent.LOGGER.error("Не удалось прочитать конфиг zerobossevent/ — используются значения по умолчанию", exception);
			current = new ModConfig();
			return current;
		}
	}

	/** Мягкие миграции старых значений по умолчанию; ручные правки не затрагиваются. */
	private static void applyMigrations(ModConfig parsed, int version) {
		ModConfig defaults = new ModConfig();
		if (version < 4) {
			migrateLegacyDefaults(parsed, defaults);
			migrateV2Defaults(parsed, defaults);
		}
		if (version < 5) {
			migrateV4Defaults(parsed, defaults);
		}
		if (version < 6) {
			migrateV5Defaults(parsed, defaults);
		}
		if (version < 7 && parsed.cutscene.preloadRadius == 2) {
			// Старый дефолт (2 чанка) заменяем на новый (3), ручные значения не трогаем.
			parsed.cutscene.preloadRadius = defaults.cutscene.preloadRadius;
		}
		if (version < 8) {
			// Радиус заморозки по умолчанию увеличен до 96, ускорена заливка зоны за 10 секунд.
			if (same(parsed.cutscene.freezeRadius, 160.0)) {
				parsed.cutscene.freezeRadius = defaults.cutscene.freezeRadius;
			}
			if (parsed.cutscene.freezeBlocksPerTick == 1024) {
				parsed.cutscene.freezeBlocksPerTick = defaults.cutscene.freezeBlocksPerTick;
			}
		}
		if (version < 9) {
			// Визуал сферы переведён на player_head-дисплей из примера; старые дефолты заменяем.
			if (same(parsed.lightOrbs.displayScale, 1.25)) {
				parsed.lightOrbs.displayScale = defaults.lightOrbs.displayScale;
			}
			if ("minecraft:shroomlight".equals(parsed.lightOrbs.block)) {
				parsed.lightOrbs.block = defaults.lightOrbs.block;
			}
		}
		if (version < 10 && same(parsed.lightOrbs.spawnRadius, 64.0)) {
			// Новый радиус спавна сферы вокруг случайного игрока — 50 блоков.
			parsed.lightOrbs.spawnRadius = defaults.lightOrbs.spawnRadius;
		}
		if (version < 13 && !parsed.cutscene.useCameraEntity) {
			// Переводим камеру на плавный режим Display.BlockDisplay с интерполяцией без дёрганий.
			parsed.cutscene.useCameraEntity = defaults.cutscene.useCameraEntity;
		}
		if (version < 14) {
			// Облегчаем анти-булава защиту и делаем интерполяцию камеры более отзывчивой.
			if (parsed.boss.antiAirReactTelegraphTicks == 8) {
				parsed.boss.antiAirReactTelegraphTicks = defaults.boss.antiAirReactTelegraphTicks;
			}
			if (parsed.boss.antiAirReactCooldownTicks == 60) {
				parsed.boss.antiAirReactCooldownTicks = defaults.boss.antiAirReactCooldownTicks;
			}
			if (parsed.boss.antiAirMacePinTicks == 25) {
				parsed.boss.antiAirMacePinTicks = defaults.boss.antiAirMacePinTicks;
			}
			if (parsed.cutscene.cameraInterpolationTicks == 3) {
				parsed.cutscene.cameraInterpolationTicks = defaults.cutscene.cameraInterpolationTicks;
			}
		}
		if (version < 16) {
			// Усиливаем предзагрузку чанков кат-сцены: старые дефолты обновляем до новых.
			if (parsed.cutscene.preloadRadius == 3) {
				parsed.cutscene.preloadRadius = defaults.cutscene.preloadRadius;
			}
			if (parsed.cutscene.preloadTicketsPerTick == 1) {
				parsed.cutscene.preloadTicketsPerTick = defaults.cutscene.preloadTicketsPerTick;
			}
			if (parsed.cutscene.preloadKeepAheadShots == 2) {
				parsed.cutscene.preloadKeepAheadShots = defaults.cutscene.preloadKeepAheadShots;
			}
		}
	}

	private static Properties readProperties(Path path) throws IOException {
		Properties properties = new Properties();
		readInto(path, properties);
		return properties;
	}

	private static void readInto(Path path, Properties properties) throws IOException {
		if (Files.notExists(path)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
	}

	private static void archiveLegacyConfig() {
		try {
			Path backup = LEGACY_PATH.resolveSibling(LEGACY_PATH.getFileName() + ".bak");
			if (Files.exists(backup)) {
				Files.delete(backup);
			}
			Files.move(LEGACY_PATH, backup);
		} catch (IOException exception) {
			ZeroBossEvent.LOGGER.warn("Не удалось переименовать старый zerobossevent.properties в .bak", exception);
		}
	}

	private static ModConfig loadLegacyJson() {
		try (Reader reader = Files.newBufferedReader(LEGACY_JSON, StandardCharsets.UTF_8)) {
			ModConfig parsed = new Gson().fromJson(reader, ModConfig.class);
			ModConfig converted = parsed == null ? new ModConfig() : parsed;
			applyMigrations(converted, 0);
			return sanitize(converted);
		} catch (IOException | RuntimeException exception) {
			ZeroBossEvent.LOGGER.error("Не удалось прочитать старый config/zerobossevent.json", exception);
			return null;
		}
	}

	public static void save(ModConfig c) {
		try {
			Files.createDirectories(CONFIG_DIR);
			writeSettings(c);
			writeCutscene(c);
			writeMessages(c);
		} catch (IOException exception) {
			ZeroBossEvent.LOGGER.error("Не удалось записать конфиг zerobossevent/", exception);
		}
	}

	// ------------------------------------------------------------------
	// settings.properties — общие настройки, босс, мерзлота, сферы огня/света, граница
	// ------------------------------------------------------------------

	private static void writeSettings(ModConfig c) throws IOException {
		try (Writer w = Files.newBufferedWriter(SETTINGS_PATH, StandardCharsets.UTF_8)) {
			comment(w, "========================================================================");
			comment(w, " ZeroBossEvent — НАСТРОЙКИ ИВЕНТА (общие, босс, мерзлота, сферы огня/света, граница)");
			comment(w, "========================================================================");
			comment(w, "Формат: key=value. Комментарии начинаются с #. После правки: /zeroevent reload");
			comment(w, "Этот файл отвечает за поведение ивента. Все тексты и сообщения вынесены в messages.properties,");
			comment(w, "а кат-сцена и её кадры — в cutscene.properties.");
			comment(w, "Тики Minecraft: 20 тиков = 1 секунда. Дробные числа пишутся через точку (0.5, а не 0,5).");
			comment(w, "Пустое значение у текстового сообщения означает «не отправлять» (см. messages.properties).");
			write(w, VERSION_KEY, CONFIG_VERSION);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " GENERAL — общие настройки ивента");
			comment(w, "========================================================================");
			comment(w, "general.enabled — главный выключатель мода/ивента. false — команды отвечают, что ивент отключён.");
			write(w, "general.enabled", c.general.enabled);
			comment(w, "general.startPermission — право fabric-permissions-api на команды /zeroevent start|shock|stop|reload.");
			write(w, "general.startPermission", c.general.startPermission);
			comment(w, "general.startPermissionLevel — уровень оператора (0..4), если провайдера прав нет. 2 = обычный оператор.");
			write(w, "general.startPermissionLevel", c.general.startPermissionLevel);
			comment(w, "general.skipCreative — не включать игроков в режиме creative в ивент.");
			write(w, "general.skipCreative", c.general.skipCreative);
			comment(w, "general.skipSpectator — не включать наблюдателей (spectator) в ивент.");
			write(w, "general.skipSpectator", c.general.skipSpectator);
			comment(w, "general.includeJoiningPlayers — добавлять ли в ивент игроков, зашедших на сервер после старта.");
			write(w, "general.includeJoiningPlayers", c.general.includeJoiningPlayers);
			comment(w, "general.tickIntervalTicks — раз во сколько тиков выполнять тяжёлую логику ивента (1 — каждый тик; 2+ — экономия CPU).");
			comment(w, "Камера, заморозка игроков и респавн всё равно обновляются каждый тик, таймеры учитывают интервал.");
			write(w, "general.tickIntervalTicks", c.general.tickIntervalTicks);
			comment(w, "general.actionBarIntervalTicks — раз во сколько тиков обновлять actionbar с процентов мерзлоты.");
			write(w, "general.actionBarIntervalTicks", c.general.actionBarIntervalTicks);
			comment(w, "general.restoreWorldBorder — вернуть исходную границу мира после /zeroevent stop или окончания ивента.");
			write(w, "general.restoreWorldBorder", c.general.restoreWorldBorder);
			comment(w, "general.restoreGameModeOnStop — вернуть исходный игровой режим участникам после /zeroevent stop.");
			write(w, "general.restoreGameModeOnStop", c.general.restoreGameModeOnStop);
			comment(w, "general.broadcastStart — объявлять старт ивента всем игрокам (false — только тому, кто вызвал команду).");
			write(w, "general.broadcastStart", c.general.broadcastStart);
			comment(w, "general.thunderWeather — включать ли грозу (thunder) при /zeroevent start и держать до конца ивента (с восстановлением погоды после).");
			write(w, "general.thunderWeather", c.general.thunderWeather);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " BOSS — босс-снеговик: полоса здоровья, облик, появление, параметры боя");
			comment(w, "========================================================================");
			comment(w, "boss.barColor — цвет полосы босса в 1-й фазе: PINK, BLUE, RED, GREEN, YELLOW, PURPLE, WHITE.");
			write(w, "boss.barColor", c.boss.barColor);
			comment(w, "boss.showBar — показывать ли полосу здоровья босса вверху экрана.");
			write(w, "boss.showBar", c.boss.showBar);
			comment(w, "boss.barDarkenScreen — затемнять небо при боссе (как у Иссушителя).");
			write(w, "boss.barDarkenScreen", c.boss.barDarkenScreen);
			comment(w, "boss.barWorldFog — включать туман босса (как у Иссушителя).");
			write(w, "boss.barWorldFog", c.boss.barWorldFog);
			comment(w, "boss.phase2BarColor — цвет полосы босса во 2-й фазе (названия полосы — в messages.properties).");
			write(w, "boss.phase2BarColor", c.boss.phase2BarColor);
			comment(w, "boss.phase3BarColor — цвет полосы босса в 3-й фазе.");
			write(w, "boss.phase3BarColor", c.boss.phase3BarColor);
			comment(w, "boss.pumpkinHead — надевать ли тыквенную голову на снеговика.");
			write(w, "boss.pumpkinHead", c.boss.pumpkinHead);

			w.write('\n');
			comment(w, "-- Появление босса (интро-спавн: знамение, спуск с неба, удар при приземлении) --");
			comment(w, "boss.spawnParticle — ID частицы для эффектов появления (например, minecraft:snowflake).");
			write(w, "boss.spawnParticle", c.boss.spawnParticle);
			comment(w, "boss.spawnParticleCount — количество частиц в момент появления.");
			write(w, "boss.spawnParticleCount", c.boss.spawnParticleCount);
			comment(w, "boss.spawnSound — ID звука появления (например, minecraft:entity.glass.break).");
			write(w, "boss.spawnSound", c.boss.spawnSound);
			comment(w, "boss.spawnSoundVolume — громкость звука появления (1.0 — обычная).");
			write(w, "boss.spawnSoundVolume", c.boss.spawnSoundVolume);
			comment(w, "boss.spawnSoundPitch — высота тона звука появления (0.5 — ниже, 1.0 — обычная).");
			write(w, "boss.spawnSoundPitch", c.boss.spawnSoundPitch);
			comment(w, "boss.spawnIntroTicks — длительность интро-появления в тиках (100 = 5 сек; 0 — без интро).");
			write(w, "boss.spawnIntroTicks", c.boss.spawnIntroTicks);
			comment(w, "boss.spawnHoverHeight — высота, на которой босс «зависает» в конце интро (относительно точки старта).");
			write(w, "boss.spawnHoverHeight", c.boss.spawnHoverHeight);
			comment(w, "boss.spawnTitleDelayTicks — через сколько тиков от старта интро показать титр появления.");
			write(w, "boss.spawnTitleDelayTicks", c.boss.spawnTitleDelayTicks);
			comment(w, "boss.spawnTitleFadeIn — сколько тиков титр появления плавно появляется.");
			write(w, "boss.spawnTitleFadeIn", c.boss.spawnTitleFadeIn);
			comment(w, "boss.spawnTitleStay — сколько тиков титр появления держится на экране.");
			write(w, "boss.spawnTitleStay", c.boss.spawnTitleStay);
			comment(w, "boss.spawnTitleFadeOut — сколько тиков титр появления плавно исчезает.");
			write(w, "boss.spawnTitleFadeOut", c.boss.spawnTitleFadeOut);
			comment(w, "boss.spawnLightning — бить ли визуальными молниями (без урона и пожара) во время появления и приземления.");
			write(w, "boss.spawnLightning", c.boss.spawnLightning);
			comment(w, "boss.spawnLightningCount — сколько визуальных молний вокруг арены во время интро (0..20).");
			write(w, "boss.spawnLightningCount", c.boss.spawnLightningCount);
			comment(w, "boss.spawnKnockback — сила отбрасывания игроков в момент приземления (0 — выключено).");
			write(w, "boss.spawnKnockback", c.boss.spawnKnockback);

			w.write('\n');
			comment(w, "-- Основные характеристики босса --");
			comment(w, "boss.spawnHeight — на какой высоте над точкой старта появляется босс (в блоках).");
			write(w, "boss.spawnHeight", c.boss.spawnHeight);
			comment(w, "boss.scale — размер босса (1.0 — обычный снеговик, 1.6 — крупный).");
			write(w, "boss.scale", c.boss.scale);
			comment(w, "boss.health — максимальное здоровье босса (850 = 425 сердец).");
			write(w, "boss.health", c.boss.health);
			comment(w, "boss.movementSpeed — скорость босса: ~0.2 как у игрока, 0.35 быстро, 0.45 очень быстро.");
			write(w, "boss.movementSpeed", c.boss.movementSpeed);
			comment(w, "boss.aggroRadius — радиус, в котором босс замечает игрока и идёт к нему.");
			write(w, "boss.aggroRadius", c.boss.aggroRadius);
			comment(w, "boss.preferredRange — дистанция, которую босс старается держать до игрока.");
			write(w, "boss.preferredRange", c.boss.preferredRange);
			comment(w, "boss.retreatDistance — если игрок ближе этого расстояния, босс отступает (0 — никогда).");
			write(w, "boss.retreatDistance", c.boss.retreatDistance);

			w.write('\n');
			comment(w, "-- Аура вокруг босса --");
			comment(w, "boss.auraParticle — ID частицы постоянной ауры вокруг босса.");
			write(w, "boss.auraParticle", c.boss.auraParticle);
			comment(w, "boss.auraParticleCount — количество частиц ауры за одно срабатывание.");
			write(w, "boss.auraParticleCount", c.boss.auraParticleCount);
			comment(w, "boss.auraIntervalTicks — раз во сколько тиков рисовать ауру (3 = примерно 7 раз в секунду).");
			write(w, "boss.auraIntervalTicks", c.boss.auraIntervalTicks);

			w.write('\n');
			comment(w, "-- Атака снежками и автоматическая ударная волна --");
			comment(w, "boss.autoShockDelayTicks — через сколько тиков после начала боя босс сам выпустит волну (0 — только по команде).");
			write(w, "boss.autoShockDelayTicks", c.boss.autoShockDelayTicks);
			comment(w, "boss.autoShockHealthPercent — при каком % здоровья босс сам выпустит волну (0 — выключено).");
			write(w, "boss.autoShockHealthPercent", c.boss.autoShockHealthPercent);
			comment(w, "boss.attackIntervalTicks — интервал между залпами снежков в тиках (16 ≈ раз в 0.8 сек).");
			write(w, "boss.attackIntervalTicks", c.boss.attackIntervalTicks);
			comment(w, "boss.attackWindupTicks — замах перед броском снежка (снег стягивается к боссу); 0 — без замаха.");
			write(w, "boss.attackWindupTicks", c.boss.attackWindupTicks);
			comment(w, "boss.attackDamage — урон одного снежка до снижения бронёй (9 HP = 4.5 сердца без брони).");
			write(w, "boss.attackDamage", c.boss.attackDamage);
			comment(w, "boss.snowballSpeed — скорость снежка в блоках за тик (3.7 — очень быстро).");
			write(w, "boss.snowballSpeed", c.boss.snowballSpeed);
			comment(w, "boss.snowballInaccuracy — разброс снежка (0.15 — точный, 4.0 — как у ванильного снеговика).");
			write(w, "boss.snowballInaccuracy", c.boss.snowballInaccuracy);
			comment(w, "boss.snowballHoming — подруливание снежка к цели каждый тик (0 — выключено, 1 — максимальное).");
			write(w, "boss.snowballHoming", c.boss.snowballHoming);
			comment(w, "boss.snowballKnockback — множитель отбрасывания от попадания (1 — как в ваниле, 0 — без отбрасывания).");
			write(w, "boss.snowballKnockback", c.boss.snowballKnockback);
			comment(w, "boss.snowballBreaksShield — разбивает ли снежок поднятый щит игрока.");
			write(w, "boss.snowballBreaksShield", c.boss.snowballBreaksShield);
			comment(w, "boss.snowballShieldBreakTicks — перезарядка разбитого щита в тиках (100 = 5 секунд).");
			write(w, "boss.snowballShieldBreakTicks", c.boss.snowballShieldBreakTicks);
			comment(w, "boss.armorBreakStrength — во сколько раз сильнее снежок изнашивает броню (1.0 — как обычный урон, 0 — не ломает).");
			write(w, "boss.armorBreakStrength", c.boss.armorBreakStrength);
			comment(w, "boss.attackRadius — с какого расстояния босс бросает снежки (в блоках).");
			write(w, "boss.attackRadius", c.boss.attackRadius);
			comment(w, "boss.attackParticle — ID частицы при попадании снежка.");
			write(w, "boss.attackParticle", c.boss.attackParticle);
			comment(w, "boss.attackParticleCount — количество частиц при попадании снежка.");
			write(w, "boss.attackParticleCount", c.boss.attackParticleCount);
			comment(w, "boss.attackWindupParticle — ID частицы замаха перед броском.");
			write(w, "boss.attackWindupParticle", c.boss.attackWindupParticle);
			comment(w, "boss.attackWindupParticleCount — количество частиц замаха.");
			write(w, "boss.attackWindupParticleCount", c.boss.attackWindupParticleCount);
			comment(w, "boss.attackSound — ID звука попадания снежка.");
			write(w, "boss.attackSound", c.boss.attackSound);
			comment(w, "boss.attackSoundVolume — громкость звука попадания.");
			write(w, "boss.attackSoundVolume", c.boss.attackSoundVolume);
			comment(w, "boss.attackSoundPitch — тон звука попадания.");
			write(w, "boss.attackSoundPitch", c.boss.attackSoundPitch);
			comment(w, "boss.attackSlowTicks — длительность замедления от попадания снежка в тиках (0 — без замедления).");
			write(w, "boss.attackSlowTicks", c.boss.attackSlowTicks);

			w.write('\n');
			comment(w, "-- Ударная волна (отбрасывание, заморозка, исчезновение босса) --");
			comment(w, "boss.shockRadius — радиус ударной волны в блоках.");
			write(w, "boss.shockRadius", c.boss.shockRadius);
			comment(w, "boss.shockKnockback — сила отбрасывания игроков волной.");
			write(w, "boss.shockKnockback", c.boss.shockKnockback);
			comment(w, "boss.shockFreezeDelayTicks — через сколько тиков после волны игроки фиксируются на месте.");
			write(w, "boss.shockFreezeDelayTicks", c.boss.shockFreezeDelayTicks);
			comment(w, "boss.shockParticle — ID частицы ударной волны.");
			write(w, "boss.shockParticle", c.boss.shockParticle);
			comment(w, "boss.shockParticleCount — количество частиц волны.");
			write(w, "boss.shockParticleCount", c.boss.shockParticleCount);
			comment(w, "boss.shockSound — ID звука волны.");
			write(w, "boss.shockSound", c.boss.shockSound);
			comment(w, "boss.shockSoundVolume — громкость звука волны.");
			write(w, "boss.shockSoundVolume", c.boss.shockSoundVolume);
			comment(w, "boss.shockSoundPitch — тон звука волны.");
			write(w, "boss.shockSoundPitch", c.boss.shockSoundPitch);
			comment(w, "boss.shockTitleDelayTicks — через сколько тиков после волны показать титр (30 = 1.5 сек).");
			write(w, "boss.shockTitleDelayTicks", c.boss.shockTitleDelayTicks);
			comment(w, "boss.shockVanishDelayTicks — через сколько тиков после волны босс исчезает и начинается мерзлота (80 = 4 сек).");
			write(w, "boss.shockVanishDelayTicks", c.boss.shockVanishDelayTicks);
			comment(w, "boss.titleFadeIn — сколько тиков титр волны появляется.");
			write(w, "boss.titleFadeIn", c.boss.titleFadeIn);
			comment(w, "boss.titleStay — сколько тиков титр волны держится.");
			write(w, "boss.titleStay", c.boss.titleStay);
			comment(w, "boss.titleFadeOut — сколько тиков титр волны исчезает.");
			write(w, "boss.titleFadeOut", c.boss.titleFadeOut);
			comment(w, "boss.vanishParticle — ID частицы исчезновения босса.");
			write(w, "boss.vanishParticle", c.boss.vanishParticle);
			comment(w, "boss.vanishParticleCount — количество частиц исчезновения.");
			write(w, "boss.vanishParticleCount", c.boss.vanishParticleCount);
			comment(w, "boss.vanishSound — ID звука исчезновения.");
			write(w, "boss.vanishSound", c.boss.vanishSound);
			comment(w, "boss.vanishSoundVolume — громкость звука исчезновения.");
			write(w, "boss.vanishSoundVolume", c.boss.vanishSoundVolume);
			comment(w, "boss.vanishSoundPitch — тон звука исчезновения.");
			write(w, "boss.vanishSoundPitch", c.boss.vanishSoundPitch);

			w.write('\n');
			comment(w, "-- Фазы боя --");
			comment(w, "boss.phase2HealthPercent — при каком % здоровья начинается 2-я фаза «Ледяная буря».");
			write(w, "boss.phase2HealthPercent", c.boss.phase2HealthPercent);
			comment(w, "boss.phase3HealthPercent — при каком % здоровья начинается 3-я фаза «Абсолютный ноль» (должен быть меньше phase2HealthPercent).");
			write(w, "boss.phase3HealthPercent", c.boss.phase3HealthPercent);
			comment(w, "boss.phaseTransitionTicks — длительность перехода между фазами (рёв, волна, неуязвимость).");
			write(w, "boss.phaseTransitionTicks", c.boss.phaseTransitionTicks);
			comment(w, "boss.enrageGlow — подсвечивать контур босса в 3-й фазе и во время переходов.");
			write(w, "boss.enrageGlow", c.boss.enrageGlow);
			comment(w, "boss.phase2SpeedMultiplier — множитель скорости босса во 2-й фазе.");
			write(w, "boss.phase2SpeedMultiplier", c.boss.phase2SpeedMultiplier);
			comment(w, "boss.phase3SpeedMultiplier — множитель скорости босса в 3-й фазе.");
			write(w, "boss.phase3SpeedMultiplier", c.boss.phase3SpeedMultiplier);
			comment(w, "boss.phase2VolleyExtra — сколько дополнительных снежков веером добавляется во 2-й фазе.");
			write(w, "boss.phase2VolleyExtra", c.boss.phase2VolleyExtra);
			comment(w, "boss.phase3VolleyExtra — сколько дополнительных снежков веером добавляется в 3-й фазе.");
			write(w, "boss.phase3VolleyExtra", c.boss.phase3VolleyExtra);
			comment(w, "boss.volleySpreadRadians — шаг веера снежков в радианах (0.11 ≈ 6.3°).");
			write(w, "boss.volleySpreadRadians", c.boss.volleySpreadRadians);
			comment(w, "boss.phase2AttackIntervalMultiplier — множитель интервала атаки во 2-й фазе (0.75 — на 25% чаще).");
			write(w, "boss.phase2AttackIntervalMultiplier", c.boss.phase2AttackIntervalMultiplier);
			comment(w, "boss.phase3AttackIntervalMultiplier — множитель интервала атаки в 3-й фазе (0.55 — почти вдвое чаще).");
			write(w, "boss.phase3AttackIntervalMultiplier", c.boss.phase3AttackIntervalMultiplier);
			comment(w, "boss.phase3Lightning — бить ли визуальными молниями вокруг босса в 3-й фазе.");
			write(w, "boss.phase3Lightning", c.boss.phase3Lightning);

			w.write('\n');
			comment(w, "-- Спецприёмы босса (Ледопад, Стужа, Ледяной рывок, Снежный шаг) --");
			comment(w, "boss.specialEnabled — включён ли выбор спецприёмов вообще.");
			write(w, "boss.specialEnabled", c.boss.specialEnabled);
			comment(w, "boss.specialCooldownPhase1 — пауза между спецприёмами в 1-й фазе (тики).");
			write(w, "boss.specialCooldownPhase1", c.boss.specialCooldownPhase1);
			comment(w, "boss.specialCooldownPhase2 — пауза между спецприёмами во 2-й фазе (тики).");
			write(w, "boss.specialCooldownPhase2", c.boss.specialCooldownPhase2);
			comment(w, "boss.specialCooldownPhase3 — пауза между спецприёмами в 3-й фазе (тики).");
			write(w, "boss.specialCooldownPhase3", c.boss.specialCooldownPhase3);
			comment(w, "Ледопад: метки на земле, затем удар ледяных осколков с неба.");
			comment(w, "boss.frostfallEnabled — включён ли приём «Ледопад».");
			write(w, "boss.frostfallEnabled", c.boss.frostfallEnabled);
			comment(w, "boss.frostfallZones — базовое число зон (+2 за каждую фазу после первой, максимум 10).");
			write(w, "boss.frostfallZones", c.boss.frostfallZones);
			comment(w, "boss.frostfallRadius — радиус одной зоны поражения (блоки).");
			write(w, "boss.frostfallRadius", c.boss.frostfallRadius);
			comment(w, "boss.frostfallDamage — урон при попадании под удар (магический, броня не режет).");
			write(w, "boss.frostfallDamage", c.boss.frostfallDamage);
			comment(w, "boss.frostfallTelegraphTicks — сколько тиков видна метка до удара.");
			write(w, "boss.frostfallTelegraphTicks", c.boss.frostfallTelegraphTicks);
			comment(w, "boss.frostfallSlowTicks — длительность замедления после удара (тики).");
			write(w, "boss.frostfallSlowTicks", c.boss.frostfallSlowTicks);
			comment(w, "Стужа: кольцо холода вокруг босса с уроном, замедлением и отбрасыванием.");
			comment(w, "boss.novaEnabled — включён ли приём «Стужа».");
			write(w, "boss.novaEnabled", c.boss.novaEnabled);
			comment(w, "boss.novaRadius — радиус поражения «Стужи» (блоки).");
			write(w, "boss.novaRadius", c.boss.novaRadius);
			comment(w, "boss.novaDamage — урон «Стужи» (магический).");
			write(w, "boss.novaDamage", c.boss.novaDamage);
			comment(w, "boss.novaTelegraphTicks — сколько тиков сжимается кольцо-телеграф до взрыва.");
			write(w, "boss.novaTelegraphTicks", c.boss.novaTelegraphTicks);
			comment(w, "boss.novaSlowTicks — длительность замедления от «Стужи» (тики).");
			write(w, "boss.novaSlowTicks", c.boss.novaSlowTicks);
			comment(w, "Ледяной рывок: телеграф полосы, затем стремительный проход сквозь игроков.");
			comment(w, "boss.dashEnabled — включён ли приём «Ледяной рывок».");
			write(w, "boss.dashEnabled", c.boss.dashEnabled);
			comment(w, "boss.dashTelegraphTicks — длительность телеграфа полосы рывка (тики).");
			write(w, "boss.dashTelegraphTicks", c.boss.dashTelegraphTicks);
			comment(w, "boss.dashSpeed — скорость рывка в блоках за тик.");
			write(w, "boss.dashSpeed", c.boss.dashSpeed);
			comment(w, "boss.dashMaxDistance — максимальная дальность рывка (блоки).");
			write(w, "boss.dashMaxDistance", c.boss.dashMaxDistance);
			comment(w, "boss.dashDamage — урон рывка.");
			write(w, "boss.dashDamage", c.boss.dashDamage);
			comment(w, "boss.dashSlowTicks — длительность замедления от рывка (тики).");
			write(w, "boss.dashSlowTicks", c.boss.dashSlowTicks);
			comment(w, "Снежный шаг: если игрок подошёл близко, босс растворяется в метели и появляется поодаль.");
			comment(w, "boss.blinkEnabled — включён ли приём «Снежный шаг».");
			write(w, "boss.blinkEnabled", c.boss.blinkEnabled);
			comment(w, "boss.blinkDistance — на какое расстояние босс телепортируется (блоки).");
			write(w, "boss.blinkDistance", c.boss.blinkDistance);
			comment(w, "boss.blinkCooldownTicks — перезарядка «Снежного шага» (тики).");
			write(w, "boss.blinkCooldownTicks", c.boss.blinkCooldownTicks);
			comment(w, "boss.blinkTriggerDistance — если игрок ближе этого расстояния, босс применяет «Снежный шаг».");
			write(w, "boss.blinkTriggerDistance", c.boss.blinkTriggerDistance);
			comment(w, "Сбивающий порыв: анти-элитра и анти-булава — сбивает игроков в воздухе вниз.");
			comment(w, "boss.antiAirEnabled — включён ли приём «Сбивающий порыв».");
			write(w, "boss.antiAirEnabled", c.boss.antiAirEnabled);
			comment(w, "boss.antiAirRadius — радиус действия порыва вокруг босса (блоки).");
			write(w, "boss.antiAirRadius", c.boss.antiAirRadius);
			comment(w, "boss.antiAirTelegraphTicks — длительность телеграфа перед порывом (тики).");
			write(w, "boss.antiAirTelegraphTicks", c.boss.antiAirTelegraphTicks);
			comment(w, "boss.antiAirDurationTicks — сколько тиков держится анти-воздушная зона после срабатывания.");
			write(w, "boss.antiAirDurationTicks", c.boss.antiAirDurationTicks);
			comment(w, "boss.antiAirDamage — урон при сбивании (0 — без урона).");
			write(w, "boss.antiAirDamage", c.boss.antiAirDamage);
			comment(w, "boss.antiAirKnockdown — сила притягивания вниз при сбивании.");
			write(w, "boss.antiAirKnockdown", c.boss.antiAirKnockdown);
			comment(w, "boss.antiAirSlowTicks — длительность замедления после сбивания (тики).");
			write(w, "boss.antiAirSlowTicks", c.boss.antiAirSlowTicks);
			comment(w, "boss.antiAirMessage — сообщение при срабатывании; {name} — имя сбитого игрока.");
			write(w, "boss.antiAirMessage", c.boss.antiAirMessage);
			comment(w, "boss.maceDamageReductionPercent — на сколько процентов снижать урон боссу от булавы (35.0 = на 35% меньше, 0..95).");
			write(w, "boss.maceDamageReductionPercent", c.boss.maceDamageReductionPercent);
			comment(w, "boss.maceMaxDamage — потолок урона по боссу от одного удара булавой после снижения (75.0 по умолчанию; 0 — без ограничения).");
			write(w, "boss.maceMaxDamage", c.boss.maceMaxDamage);
			comment(w, "boss.antiAirReactOnMaceHit — true: срывать подброс от «Порыва ветра» после серии ударов булавой.");
			write(w, "boss.antiAirReactOnMaceHit", c.boss.antiAirReactOnMaceHit);
			comment(w, "boss.antiAirMaceMaxComboHits — сколько ударов булавой подряд допускается в окне комбо до контр-сбивания (2 по умолчанию).");
			write(w, "boss.antiAirMaceMaxComboHits", c.boss.antiAirMaceMaxComboHits);
			comment(w, "boss.antiAirMaceComboWindowTicks — длительность окна серии ударов булавой (тики; 100 = 5 сек).");
			write(w, "boss.antiAirMaceComboWindowTicks", c.boss.antiAirMaceComboWindowTicks);
			comment(w, "boss.antiAirMaceHitCooldownTicks — перезарядка контр-сбивания после удара булавой (тики; 180 = 9 сек).");
			write(w, "boss.antiAirMaceHitCooldownTicks", c.boss.antiAirMaceHitCooldownTicks);
			comment(w, "boss.antiAirReactTelegraphTicks — короткий телеграф при реактивном сбивании воздушной угрозы (тики; 0 — мгновенно).");
			write(w, "boss.antiAirReactTelegraphTicks", c.boss.antiAirReactTelegraphTicks);
			comment(w, "boss.antiAirReactCooldownTicks — перезарядка реактивного перехвата воздушных целей (тики; 200 = 10 сек).");
			write(w, "boss.antiAirReactCooldownTicks", c.boss.antiAirReactCooldownTicks);
			comment(w, "boss.antiAirMacePinTicks — сколько тиков прижимать игрока к земле после контр-сбивания (16 = 0.8 сек).");
			write(w, "boss.antiAirMacePinTicks", c.boss.antiAirMacePinTicks);
			comment(w, "-- Периодическая блокировка оружия в фазе боя (Phase.BOSS) --");
			comment(w, "boss.weaponLockEnabled — включать ли периодическую блокировку булавы/трезубца/копий боссом.");
			write(w, "boss.weaponLockEnabled", c.boss.weaponLockEnabled);
			comment(w, "boss.weaponLockIntervalSeconds — через сколько секунд свободного боя после старта (или после окончания прошлой блокировки) босс снова сковывает оружие.");
			write(w, "boss.weaponLockIntervalSeconds", c.boss.weaponLockIntervalSeconds);
			comment(w, "boss.weaponLockDurationSeconds — на сколько секунд блокируется оружие (0 — до ручной команды /zeroevent unlockweapons).");
			write(w, "boss.weaponLockDurationSeconds", c.boss.weaponLockDurationSeconds);
			comment(w, "boss.weaponLockItems — список ID предметов через запятую для блокировки (пусто — ничего не блокировать).");
			write(w, "boss.weaponLockItems", String.join(", ", c.boss.weaponLockItems));
			comment(w, "boss.weaponLockSound — ID звука при активации блокировки оружия.");
			write(w, "boss.weaponLockSound", c.boss.weaponLockSound);
			comment(w, "boss.weaponLockSoundVolume — громкость звука блокировки.");
			write(w, "boss.weaponLockSoundVolume", c.boss.weaponLockSoundVolume);
			comment(w, "boss.weaponLockSoundPitch — тон звука блокировки.");
			write(w, "boss.weaponLockSoundPitch", c.boss.weaponLockSoundPitch);
			comment(w, "boss.weaponLockParticle — ID частиц вокруг игроков при блокировке оружия.");
			write(w, "boss.weaponLockParticle", c.boss.weaponLockParticle);
			comment(w, "boss.weaponLockParticleCount — количество частиц при блокировке оружия.");
			write(w, "boss.weaponLockParticleCount", c.boss.weaponLockParticleCount);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " FROST — мерзлота и заморозка игроков");
			comment(w, "========================================================================");
			comment(w, "frost.start — стартовое значение мерзлоты у каждого участника (0 — чистый старт).");
			write(w, "frost.start", c.frost.start);
			comment(w, "frost.min — минимальное значение мерзлоты (ниже не опускается даже после смертей).");
			write(w, "frost.min", c.frost.min);
			comment(w, "frost.max — значение, при котором игрок замерзает насмерть (100 = 100%).");
			write(w, "frost.max", c.frost.max);
			comment(w, "frost.durationTicks — за сколько тиков мерзлота растёт от start до max без смертей (24000 = 20 минут).");
			write(w, "frost.durationTicks", c.frost.durationTicks);
			comment(w, "frost.deathReductionPercent — сколько процентов мерзлоты снимает смерть одного игрока у выживших.");
			write(w, "frost.deathReductionPercent", c.frost.deathReductionPercent);
			comment(w, "frost.lastPlayerMultiplier — во сколько раз быстрее растёт мерзлота, когда остался один игрок.");
			write(w, "frost.lastPlayerMultiplier", c.frost.lastPlayerMultiplier);
			comment(w, "frost.frozenDeathDelayTicks — сколько тиков длится ледяной стазис до рассыпания (200 = 10 секунд).");
			write(w, "frost.frozenDeathDelayTicks", c.frost.frozenDeathDelayTicks);
			comment(w, "frost.frozenInvulnerable — неуязвим ли игрок в ледяном стазисе.");
			write(w, "frost.frozenInvulnerable", c.frost.frozenInvulnerable);
			comment(w, "frost.frozenParticle — ID частицы вокруг замороженного игрока.");
			write(w, "frost.frozenParticle", c.frost.frozenParticle);
			comment(w, "frost.frozenParticleCount — количество частиц вокруг замороженного игрока.");
			write(w, "frost.frozenParticleCount", c.frost.frozenParticleCount);
			comment(w, "frost.frozenParticleIntervalTicks — раз во сколько тиков рисовать частицы вокруг замороженного.");
			write(w, "frost.frozenParticleIntervalTicks", c.frost.frozenParticleIntervalTicks);
			comment(w, "frost.deathParticle — ID частицы рассыпания при смерти от холода.");
			write(w, "frost.deathParticle", c.frost.deathParticle);
			comment(w, "frost.deathParticleCount — количество частиц рассыпания.");
			write(w, "frost.deathParticleCount", c.frost.deathParticleCount);
			comment(w, "frost.deathSound — ID звука рассыпания.");
			write(w, "frost.deathSound", c.frost.deathSound);
			comment(w, "frost.deathSoundVolume — громкость звука рассыпания.");
			write(w, "frost.deathSoundVolume", c.frost.deathSoundVolume);
			comment(w, "frost.deathSoundPitch — тон звука рассыпания.");
			write(w, "frost.deathSoundPitch", c.frost.deathSoundPitch);
			comment(w, "frost.showActionBar — показывать ли процент мерзлоты над хотбаром.");
			write(w, "frost.showActionBar", c.frost.showActionBar);
			comment(w, "frost.windChargeCooldownSeconds — кулдаун на заряд ветра (wind_charge) в секундах ТОЛЬКО в фазе FROST (0 — выключено).");
			write(w, "frost.windChargeCooldownSeconds", c.frost.windChargeCooldownSeconds);
			comment(w, "frost.fireworkCooldownSeconds — кулдаун на фейерверк (firework_rocket) в секундах ТОЛЬКО в фазе FROST (0 — выключено).");
			write(w, "frost.fireworkCooldownSeconds", c.frost.fireworkCooldownSeconds);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " LIGHT ORBS — сферы огня/света в фазе мерзлоты");
			comment(w, "========================================================================");
			comment(w, "lightOrbs.enabled — включена ли механика сфер огня/света в фазе FROST.");
			write(w, "lightOrbs.enabled", c.lightOrbs.enabled);
			comment(w, "lightOrbs.spawnIntervalTicks — раз во сколько тиков пытаться создать новую сферу (300 = 15 секунд).");
			write(w, "lightOrbs.spawnIntervalTicks", c.lightOrbs.spawnIntervalTicks);
			comment(w, "lightOrbs.maxOrbs — максимум одновременно существующих сфер (лимит).");
			write(w, "lightOrbs.maxOrbs", c.lightOrbs.maxOrbs);
			comment(w, "lightOrbs.hitsRequired — сколько ударов игрока нужно, чтобы разбить сферу.");
			write(w, "lightOrbs.hitsRequired", c.lightOrbs.hitsRequired);
			comment(w, "lightOrbs.lifetimeTicks — через сколько тиков неразбитая сфера исчезает сама (6000 = 5 минут).");
			write(w, "lightOrbs.lifetimeTicks", c.lightOrbs.lifetimeTicks);
			comment(w, "lightOrbs.block — блок основы BlockDisplay (minecraft:air — невидимая основа под голову-визуал).");
			write(w, "lightOrbs.block", c.lightOrbs.block);
			comment(w, "lightOrbs.headProfileId — UUID профиля головы-визуала сферы (item_display player_head).");
			write(w, "lightOrbs.headProfileId", c.lightOrbs.headProfileId);
			comment(w, "lightOrbs.headTexture — base64-значение свойства textures для головы-визуала сферы.");
			write(w, "lightOrbs.headTexture", c.lightOrbs.headTexture);
			comment(w, "lightOrbs.displayScale — масштаб визуала головы-сферы (1.0 = матрица из примера).");
			write(w, "lightOrbs.displayScale", c.lightOrbs.displayScale);
			comment(w, "lightOrbs.hitboxWidth — ширина хитбокса Interaction (блоки).");
			write(w, "lightOrbs.hitboxWidth", c.lightOrbs.hitboxWidth);
			comment(w, "lightOrbs.hitboxHeight — высота хитбокса Interaction (блоки).");
			write(w, "lightOrbs.hitboxHeight", c.lightOrbs.hitboxHeight);
			comment(w, "lightOrbs.spawnRadius — радиус случайного спавна вокруг выбранного живого игрока (блоки, по умолчанию 50).");
			write(w, "lightOrbs.spawnRadius", c.lightOrbs.spawnRadius);
			comment(w, "lightOrbs.minSpawnDistance — минимальное расстояние от игрока до новой сферы (блоки).");
			write(w, "lightOrbs.minSpawnDistance", c.lightOrbs.minSpawnDistance);
			comment(w, "lightOrbs.warmRadius — радиус тёплой зоны после разбития сферы (блоки).");
			write(w, "lightOrbs.warmRadius", c.lightOrbs.warmRadius);
			comment(w, "lightOrbs.warmDurationTicks — сколько тиков существует тёплая зона (200 = 10 секунд).");
			write(w, "lightOrbs.warmDurationTicks", c.lightOrbs.warmDurationTicks);
			comment(w, "lightOrbs.warmIntervalTicks — раз во сколько тиков тёплая зона снижает мерзлоту (40 = 2 секунды).");
			write(w, "lightOrbs.warmIntervalTicks", c.lightOrbs.warmIntervalTicks);
			comment(w, "lightOrbs.frostReductionPercent — на сколько процентов от frost.max снижается мерзлота за импульс зоны.");
			write(w, "lightOrbs.frostReductionPercent", c.lightOrbs.frostReductionPercent);
			comment(w, "lightOrbs.warmParticle — ID частицы тёплой зоны и разбития сферы.");
			write(w, "lightOrbs.warmParticle", c.lightOrbs.warmParticle);
			comment(w, "lightOrbs.warmParticleCount — количество частиц тёплой зоны за импульс.");
			write(w, "lightOrbs.warmParticleCount", c.lightOrbs.warmParticleCount);
			comment(w, "lightOrbs.breakSound — ID звука разбития сферы.");
			write(w, "lightOrbs.breakSound", c.lightOrbs.breakSound);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " BORDER — граница мира во время мерзлоты");
			comment(w, "========================================================================");
			comment(w, "border.enabled — сжимать ли границу мира после ударной волны.");
			write(w, "border.enabled", c.border.enabled);
			comment(w, "border.initialSize — начальный размер границы (блоки).");
			write(w, "border.initialSize", c.border.initialSize);
			comment(w, "border.finalSize — конечный размер границы (блоки).");
			write(w, "border.finalSize", c.border.finalSize);
			comment(w, "border.durationTicks — за сколько тиков граница сжимается от initialSize до finalSize (72000 = 60 минут).");
			write(w, "border.durationTicks", c.border.durationTicks);
			comment(w, "border.centerOnSender — центрировать границу на точке старта ивента; false — на centerX/centerZ.");
			write(w, "border.centerOnSender", c.border.centerOnSender);
			comment(w, "border.centerX — координата X центра границы, если centerOnSender = false.");
			write(w, "border.centerX", c.border.centerX);
			comment(w, "border.centerZ — координата Z центра границы, если centerOnSender = false.");
			write(w, "border.centerZ", c.border.centerZ);
			comment(w, "border.damagePerBlock — урон за каждый блок вне границы.");
			write(w, "border.damagePerBlock", c.border.damagePerBlock);
			comment(w, "border.warningBlocks — за сколько блоков до границы включается красное предупреждение.");
			write(w, "border.warningBlocks", c.border.warningBlocks);
			comment(w, "border.warningTime — за сколько секунд до сжатия предупреждать игроков.");
			write(w, "border.warningTime", c.border.warningTime);
		}
	}

	// ------------------------------------------------------------------
	// cutscene.properties — финальная кат-сцена, кадры, заморозка, драматургия
	// ------------------------------------------------------------------

	private static void writeCutscene(ModConfig c) throws IOException {
		try (Writer w = Files.newBufferedWriter(CUTSCENE_PATH, StandardCharsets.UTF_8)) {
			comment(w, "========================================================================");
			comment(w, " ZeroBossEvent — КАТ-СЦЕНА (кадры камеры, заморозка мира, драматургия, финал)");
			comment(w, "========================================================================");
			comment(w, "Тексты титров и сообщений находятся в messages.properties. После правки: /zeroevent reload");
			comment(w, "Тики: 20 тиков = 1 секунда. Дробные числа пишутся через точку.");

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " ОСНОВНЫЕ НАСТРОЙКИ КАТ-СЦЕНЫ");
			comment(w, "========================================================================");
			comment(w, "cutscene.enabled — включена ли финальная кат-сцена (false — по концу мерзлоты сразу финал/бан/кик).");
			write(w, "cutscene.enabled", c.cutscene.enabled);
			comment(w, "cutscene.durationTicks — длительность сцены в тиках ТОЛЬКО для старого режима waypoints (600 = 30 сек).");
			comment(w, "Если заданы shots (кадры), длительность сцены = сумма ticks всех кадров, это значение не используется.");
			write(w, "cutscene.durationTicks", c.cutscene.durationTicks);
			comment(w, "cutscene.musicSound — ID ванильного SoundEvent для запасной музыки (пусто — не играет).");
			write(w, "cutscene.musicSound", c.cutscene.musicSound);
			comment(w, "cutscene.musicVolume — громкость запасной музыки (musicSound).");
			write(w, "cutscene.musicVolume", c.cutscene.musicVolume);
			comment(w, "cutscene.musicPitch — тон запасной музыки (musicSound).");
			write(w, "cutscene.musicPitch", c.cutscene.musicPitch);
			comment(w, "cutscene.audioPlayerEnabled — проигрывать музыку через мод AudioPlayer + Simple Voice Chat.");
			comment(w, "Нужны моды audioplayer и voicechat на сервере и клиентах; если их нет — сработает musicSound.");
			write(w, "cutscene.audioPlayerEnabled", c.cutscene.audioPlayerEnabled);
			comment(w, "cutscene.audioTrack — имя mp3-файла в папке audioplayer_uploads (рядом с папкой world) или UUID уже загруженного трека.");
			write(w, "cutscene.audioTrack", c.cutscene.audioTrack);
			comment(w, "cutscene.audioDistance — радиус слышимости трека AudioPlayer (в блоках, по умолчанию 128; также пробуются 256, дефолт и 999999).");
			write(w, "cutscene.audioDistance", c.cutscene.audioDistance);
			comment(w, "cutscene.audioPlayerFollowOrigin — true: запускать трек от текущей позиции игрока, а не от точки спавна.");
			write(w, "cutscene.audioPlayerFollowOrigin", c.cutscene.audioPlayerFollowOrigin);
			comment(w, "cutscene.audioPlayerRestartOnFarJump — true: перезапускать трек при переходе к дальнему кадру (>256 блоков). false — не сбрасывать трек на начало.");
			write(w, "cutscene.audioPlayerRestartOnFarJump", c.cutscene.audioPlayerRestartOnFarJump);
			comment(w, "cutscene.audioCategory — оставлено для совместимости: категория громкости AudioPlayer.");
			write(w, "cutscene.audioCategory", c.cutscene.audioCategory);
			comment(w, "cutscene.moveSpectators — двигать ли наблюдателей (spectator) вместе с камерой по кадрам/waypoints.");
			comment(w, "false — наблюдатели остаются на месте, а камера всё равно обновляется для эффектов.");
			write(w, "cutscene.moveSpectators", c.cutscene.moveSpectators);
			comment(w, "cutscene.useCameraEntity — true (по умолчанию): плавная камера через Display.BlockDisplay + ClientboundSetCameraPacket;");
			comment(w, "false: прямое позиционирование спектаторов (20 Гц, возможны микрофризы/ступенчатость).");
			write(w, "cutscene.useCameraEntity", c.cutscene.useCameraEntity);
			comment(w, "cutscene.cameraInterpolationTicks — длительность клиентской интерполяции позиции/поворота камеры в тиках (1..20; 2 — плавно и отзывчиво).");
			write(w, "cutscene.cameraInterpolationTicks", c.cutscene.cameraInterpolationTicks);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " КАДРЫ КАТ-СЦЕНЫ (cutscene.shots) — основной режим");
			comment(w, "========================================================================");
			comment(w, "Формат одного кадра: x,y,z,yaw,pitch,dx,dy,dz,dyaw,dpitch,ticks[,freezeMode,freezeX,freezeY,freezeZ,freezeRadius]");
			comment(w, "Кадры перечисляются через ; (точку с запятой). Внутри кадра камера движется плавно (smootherstep).");
			comment(w, "  x,y,z — начальная точка камеры (абсолютные координаты мира);");
			comment(w, "  yaw,pitch — начальный взгляд в градусах (yaw 0 = +Z/юг, 90 = -X/запад; pitch -90 = вверх, 90 = вниз);");
			comment(w, "  dx,dy,dz — смещение камеры за весь кадр (к конечной точке);");
			comment(w, "  dyaw,dpitch — доворот камеры за весь кадр в градусах;");
			comment(w, "  ticks — длительность кадра в тиках (200 = 10 секунд);");
			comment(w, "  freezeMode — как замораживать мир в этом кадре: surface, fill или none;");
			comment(w, "  freezeX,freezeY,freezeZ — центр зоны заморозки; freezeRadius — её радиус в блоках.");
			comment(w, "surface — лёд/снег (freezeBlocks) расползается по поверхности волной от центра к краю;");
			comment(w, "fill — все воздушные блоки сферы заполняются изнутри наружу (для подземных баз), коридор камеры не трогается;");
			comment(w, "none — кадр не замораживает мир. Без хвоста заморозки — surface вокруг x,z с радиусом 96.");
			comment(w, "Пустое значение cutscene.shots = переключение на старый режим waypoints.");
			comment(w, "Порядок по умолчанию: 1) подъём над ареной; 2-3) высокие виды вниз; 4) проход влево; 5) подземный кадр на высоте 62");
			comment(w, "с отъездом назад; 6) проход вправо; 7) кадр у 12857 (обычная заморозка radius 96); 8) финальный отход у -14571 (radius 420).");
			write(w, "cutscene.shots", shotsToString(c.cutscene.shots));
			comment(w, "Старый режим камеры вокруг точки старта (работает, только если cutscene.shots пуст): смещения x,y,z,ticks через ;.");
			write(w, "cutscene.waypoints", waypointsToString(c.cutscene.waypoints));

			w.write('\n');
			comment(w, "-- Заморозка мира --");
			comment(w, "cutscene.freezeWorld — мастер-выключатель заморозки мира в кат-сцене (в режиме кадров режим берётся из freezeMode кадра).");
			write(w, "cutscene.freezeWorld", c.cutscene.freezeWorld);
			comment(w, "cutscene.freezeIntervalTicks — раз во сколько тиков выполнять шаг заморозки (в режиме waypoints; в кадрах — с учётом tickIntervalTicks).");
			write(w, "cutscene.freezeIntervalTicks", c.cutscene.freezeIntervalTicks);
			comment(w, "cutscene.blocksPerTick — сколько колонок замораживать за один шаг в старом режиме waypoints.");
			write(w, "cutscene.blocksPerTick", c.cutscene.blocksPerTick);
			comment(w, "cutscene.freezeRadius — радиус круга заморозки в старом режиме waypoints (в кадрах радиус задаётся у кадра).");
			write(w, "cutscene.freezeRadius", c.cutscene.freezeRadius);
			comment(w, "cutscene.freezeCenterOnPlayer — true: круг заморозки расходится от игрока/наблюдателя; false: от freezeX/freezeY/freezeZ кадра.");
			write(w, "cutscene.freezeCenterOnPlayer", c.cutscene.freezeCenterOnPlayer);
			comment(w, "cutscene.freezeRemoveFragileCover — true: бесшумно убирать хрупкий покров (используется при freezeAnyNonAir=false).");
			write(w, "cutscene.freezeRemoveFragileCover", c.cutscene.freezeRemoveFragileCover);
			comment(w, "cutscene.freezeAnyNonAir — true: замораживать любой верхний не-воздушный блок (WORLD_SURFACE: листва, вода, цветы, трава, стекло, камни и др.); сундуки/BlockEntity и бедрок защищены.");
			write(w, "cutscene.freezeAnyNonAir", c.cutscene.freezeAnyNonAir);
			comment(w, "cutscene.freezeDepthLayers — сколько слоёв вглубь замораживать в режиме surface (1..5; по умолчанию 3). На больших кадрах автоматически используется 1 слой.");
			write(w, "cutscene.freezeDepthLayers", c.cutscene.freezeDepthLayers);
			comment(w, "cutscene.freezeRequireAirNeighbor — true: нижние слои (2..N) замораживаются только если рядом с одной из 6 сторон есть воздух (склоны, обрывы, кроны деревьев, навесы).");
			comment(w, "false: замораживать 2..N слоёв сплошняком вглубь (даже под ровной землёй).");
			write(w, "cutscene.freezeRequireAirNeighbor", c.cutscene.freezeRequireAirNeighbor);
			comment(w, "cutscene.freezeSingleLayerRadiusThreshold — порог радиуса (16..4096): если freezeRadius кадра больше (напр. 420 в финале), замораживается только верхний слой с пониженной нагрузкой.");
			write(w, "cutscene.freezeSingleLayerRadiusThreshold", c.cutscene.freezeSingleLayerRadiusThreshold);
			comment(w, "cutscene.snowBiomeEnabled — true: менять биом чанков вокруг пролетающих игроков на minecraft:snowy_plains, чтобы вместо дождя рисовался снег.");
			write(w, "cutscene.snowBiomeEnabled", c.cutscene.snowBiomeEnabled);
			comment(w, "cutscene.snowBiomeRadiusChunks — радиус в чанках вокруг каждого игрока для замены биома на snowy_plains (1..8).");
			write(w, "cutscene.snowBiomeRadiusChunks", c.cutscene.snowBiomeRadiusChunks);
			comment(w, "cutscene.freezeBudgetMs — жёсткий лимит времени заморозки на один серверный тик в миллисекундах (по умолчанию 3.0 мс).");
			write(w, "cutscene.freezeBudgetMs", c.cutscene.freezeBudgetMs);
			comment(w, "cutscene.freezeBlocksPerTick — максимум блоков/колонок заморозки за один тик в режиме кадров.");
			comment(w, "Дополнительно действует бюджет времени freezeBudgetMs: зона радиусом 96 заполняется без просадок TPS.");
			comment(w, "Большие круги (например radius 420 у финального кадра) расходятся кольцами от центра без лагов.");
			write(w, "cutscene.freezeBlocksPerTick", c.cutscene.freezeBlocksPerTick);
			comment(w, "cutscene.preloadRadius — радиус в чанках вокруг старта/финиша камеры, середины траектории и зоны заморозки.");
			comment(w, "5 = область 11x11 чанков вокруг каждой точки (агрессивная прогрузка). 0 — не добавлять заявки на чанки.");
			comment(w, "Чанки прогреваются ещё с начала ивента (фазы боя и мерзлоты), а не только в кат-сцене.");
			write(w, "cutscene.preloadRadius", c.cutscene.preloadRadius);
			comment(w, "cutscene.preloadTicketsPerTick — сколько одиночных чанков предзагрузки добавляется за тик (12 — быстро прогружает кадры).");
			comment(w, "Заявки идут по кадрам в порядке показа и от центра к краю: ближайшие кадры готовы первыми.");
			write(w, "cutscene.preloadTicketsPerTick", c.cutscene.preloadTicketsPerTick);
			comment(w, "cutscene.preloadKeepAheadShots — сколько кадров вперёд держать в предзагрузке (прошедшие кадры выгружаются).");
			write(w, "cutscene.preloadKeepAheadShots", c.cutscene.preloadKeepAheadShots);
			comment(w, "cutscene.freezeBlocks — список блоков для заморозки через запятую (выбираются случайно для каждой колонки).");
			write(w, "cutscene.freezeBlocks", String.join(", ", c.cutscene.freezeBlocks));
			comment(w, "cutscene.freezeParticle — ID частицы, которая появляется в местах заморозки.");
			write(w, "cutscene.freezeParticle", c.cutscene.freezeParticle);
			comment(w, "cutscene.freezeParticleCount — количество частиц заморозки за одно срабатывание.");
			write(w, "cutscene.freezeParticleCount", c.cutscene.freezeParticleCount);

			w.write('\n');
			comment(w, "-- Драматургия кат-сцены --");
			comment(w, "cutscene.dramatic — включены ли вихрь снега, волны мерзлоты, сердцебиение, тряска камеры и звуковые акценты глав.");
			write(w, "cutscene.dramatic", c.cutscene.dramatic);
			comment(w, "cutscene.showChapterTitles — показывать ли титры-главы (тексты в messages.properties).");
			write(w, "cutscene.showChapterTitles", c.cutscene.showChapterTitles);
			comment(w, "cutscene.lookAtLastPlayer — в режиме waypoints камера смотрит на место гибели последнего игрока (в shots взгляд задаёт кадр).");
			write(w, "cutscene.lookAtLastPlayer", c.cutscene.lookAtLastPlayer);
			comment(w, "cutscene.chapter1At — момент показа 1-й главы как доля длительности сцены (0..1).");
			write(w, "cutscene.chapter1At", c.cutscene.chapter1At);
			comment(w, "cutscene.chapter2At — момент показа 2-й главы как доля длительности сцены (0..1).");
			write(w, "cutscene.chapter2At", c.cutscene.chapter2At);
			comment(w, "cutscene.chapter3At — момент показа 3-й главы как доля длительности сцены (0..1).");
			write(w, "cutscene.chapter3At", c.cutscene.chapter3At);
			comment(w, "cutscene.finalAt — момент показа финальной главы как доля длительности сцены (0..1).");
			write(w, "cutscene.finalAt", c.cutscene.finalAt);

			w.write('\n');
			comment(w, "-- Окончание ивента --");
			comment(w, "cutscene.kickAll — кикнуть всех игроков по окончании кат-сцены (с текстом cutscene.kickMessage из messages.properties).");
			write(w, "cutscene.kickAll", c.cutscene.kickAll);
			comment(w, "cutscene.banPlayers — забанить участников по окончании ивента (кроме списка banExemptPlayers).");
			write(w, "cutscene.banPlayers", c.cutscene.banPlayers);
			comment(w, "cutscene.banExemptPlayers — ники через запятую, которых НЕ банит по окончании ивента (регистр не важен).");
			write(w, "cutscene.banExemptPlayers", String.join(", ", c.cutscene.banExemptPlayers));
		}
	}

	// ------------------------------------------------------------------
	// messages.properties — все тексты и сообщения (MiniMessage / &-коды)
	// ------------------------------------------------------------------

	private static void writeMessages(ModConfig c) throws IOException {
		try (Writer w = Files.newBufferedWriter(MESSAGES_PATH, StandardCharsets.UTF_8)) {
			comment(w, "========================================================================");
			comment(w, " ZeroBossEvent — СООБЩЕНИЯ И ТЕКСТЫ (MiniMessage / &-коды)");
			comment(w, "========================================================================");
			comment(w, "Формат: key=value. Комментарии начинаются с #. После правки: /zeroevent reload");
			comment(w, "Цвета и стиль: MiniMessage (<gradient>, <bold>, <aqua>) или &-коды (&a, &l).");
			comment(w, "Плейсхолдеры в фигурных скобках заменяются модом: {name}, {percent}, {multiplier}.");
			comment(w, "ПУСТОЕ значение (key=) означает «сообщение не отправляется».");
			comment(w, "Отсутствующий ключ — берётся значение по умолчанию.");
			comment(w, "Telegram-титры (title/subtitle) показываются по центру экрана; fadeIn/stay/fadeOut в тиках — в settings/cutscene.");

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " БОСС — имя, полоса здоровья, появление, фазы, волна, поражение");
			comment(w, "========================================================================");
			comment(w, "boss.name — имя босса над головой (пусто — без имени).");
			write(w, "boss.name", c.boss.name);
			comment(w, "boss.barTitle — название полосы здоровья босса в 1-й фазе.");
			write(w, "boss.barTitle", c.boss.barTitle);
			comment(w, "boss.barTitlePhase2 — название полосы во 2-й фазе (пусто — остаётся barTitle).");
			write(w, "boss.barTitlePhase2", c.boss.barTitlePhase2);
			comment(w, "boss.barTitlePhase3 — название полосы в 3-й фазе (пусто — остаётся barTitle).");
			write(w, "boss.barTitlePhase3", c.boss.barTitlePhase3);
			comment(w, "boss.spawnMessage — сообщение в чат при старте ивента/появлении босса.");
			write(w, "boss.spawnMessage", c.boss.spawnMessage);
			comment(w, "boss.spawnTitle — большой титр при появлении босса (пусто — не показывать).");
			write(w, "boss.spawnTitle", c.boss.spawnTitle);
			comment(w, "boss.spawnSubtitle — подзаголовок титра появления.");
			write(w, "boss.spawnSubtitle", c.boss.spawnSubtitle);
			comment(w, "boss.spawnLandingMessage — сообщение в чат в момент приземления босса.");
			write(w, "boss.spawnLandingMessage", c.boss.spawnLandingMessage);
			comment(w, "boss.title — титр после ударной волны.");
			write(w, "boss.title", c.boss.title);
			comment(w, "boss.subtitle — подзаголовок после ударной волны.");
			write(w, "boss.subtitle", c.boss.subtitle);
			comment(w, "boss.shockFreezeMessage — actionbar-сообщение игроку, которого сковала ударная волна.");
			write(w, "boss.shockFreezeMessage", c.boss.shockFreezeMessage);
			comment(w, "boss.shockVanishMessage — сообщение в чат, когда босс исчез после волны.");
			write(w, "boss.shockVanishMessage", c.boss.shockVanishMessage);
			comment(w, "boss.defeatMessage — сообщение в чат, когда игроки убили босса.");
			write(w, "boss.defeatMessage", c.boss.defeatMessage);
			comment(w, "boss.lowHealthShockMessage — сообщение перед автоматической волной на низком здоровье босса.");
			write(w, "boss.lowHealthShockMessage", c.boss.lowHealthShockMessage);
			comment(w, "boss.phase2Message — сообщение в чат при переходе во 2-ю фазу.");
			write(w, "boss.phase2Message", c.boss.phase2Message);
			comment(w, "boss.phase3Message — сообщение в чат при переходе в 3-ю фазу.");
			write(w, "boss.phase3Message", c.boss.phase3Message);
			comment(w, "boss.phase2Title — титр перехода во 2-ю фазу.");
			write(w, "boss.phase2Title", c.boss.phase2Title);
			comment(w, "boss.phase2Subtitle — подзаголовок перехода во 2-ю фазу.");
			write(w, "boss.phase2Subtitle", c.boss.phase2Subtitle);
			comment(w, "boss.phase3Title — титр перехода в 3-ю фазу.");
			write(w, "boss.phase3Title", c.boss.phase3Title);
			comment(w, "boss.phase3Subtitle — подзаголовок перехода в 3-ю фазу.");
			write(w, "boss.phase3Subtitle", c.boss.phase3Subtitle);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " МЕРЗЛОТА — actionbar и сообщения о заморозке/смерти");
			comment(w, "========================================================================");
			comment(w, "frost.actionBarFormat — текст над хотбаром. {percent} — процент мерзлоты, {name} — ник игрока. Пусто — не показывать.");
			write(w, "frost.actionBarFormat", c.frost.actionBarFormat);
			comment(w, "frost.freezeMessage — сообщение игроку в момент, когда он замёрз (начался стазис).");
			write(w, "frost.freezeMessage", c.frost.freezeMessage);
			comment(w, "frost.frozenDeathMessage — сообщение в чат всем, когда игрок замёрз насмерть. {name} — ник погибшего.");
			write(w, "frost.frozenDeathMessage", c.frost.frozenDeathMessage);
			comment(w, "frost.spectatorMessage — сообщение игроку, который стал наблюдателем после заморозки.");
			write(w, "frost.spectatorMessage", c.frost.spectatorMessage);
			comment(w, "frost.deathReductionMessage — сообщение о снижении мерзлоты у выживших. {percent} — на сколько процентов.");
			write(w, "frost.deathReductionMessage", c.frost.deathReductionMessage);
			comment(w, "frost.lastPlayerMessage — сообщение, когда остался последний живой игрок. {multiplier} — ускорение мерзлоты.");
			write(w, "frost.lastPlayerMessage", c.frost.lastPlayerMessage);
			comment(w, "frost.frostStartMessage — сообщение в чат в начале фазы мерзлоты.");
			write(w, "frost.frostStartMessage", c.frost.frostStartMessage);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " КАТ-СЦЕНА — старт, главы, финальные бан/кик");
			comment(w, "========================================================================");
			comment(w, "cutscene.startMessage — сообщение в чат в начале финальной кат-сцены.");
			write(w, "cutscene.startMessage", c.cutscene.startMessage);
			comment(w, "cutscene.chapter1Title — титр 1-й главы («ТИШИНА»).");
			write(w, "cutscene.chapter1Title", c.cutscene.chapter1Title);
			comment(w, "cutscene.chapter1Subtitle — подзаголовок 1-й главы.");
			write(w, "cutscene.chapter1Subtitle", c.cutscene.chapter1Subtitle);
			comment(w, "cutscene.chapter2Title — титр 2-й главы («ПОСЛЕДНИЙ ГЕРОЙ ПАЛ»).");
			write(w, "cutscene.chapter2Title", c.cutscene.chapter2Title);
			comment(w, "cutscene.chapter2Subtitle — подзаголовок 2-й главы.");
			write(w, "cutscene.chapter2Subtitle", c.cutscene.chapter2Subtitle);
			comment(w, "cutscene.chapter3Title — титр 3-й главы («МИР СТАЛ ЛЬДОМ»).");
			write(w, "cutscene.chapter3Title", c.cutscene.chapter3Title);
			comment(w, "cutscene.chapter3Subtitle — подзаголовок 3-й главы.");
			write(w, "cutscene.chapter3Subtitle", c.cutscene.chapter3Subtitle);
			comment(w, "cutscene.finalTitle — титр финальной главы («КОНЕЦ ЗИМЫ»).");
			write(w, "cutscene.finalTitle", c.cutscene.finalTitle);
			comment(w, "cutscene.finalSubtitle — подзаголовок финальной главы.");
			write(w, "cutscene.finalSubtitle", c.cutscene.finalSubtitle);
			comment(w, "cutscene.banReason — причина бана игроков по окончании ивента (MiniMessage, при бане берётся обычный текст).");
			write(w, "cutscene.banReason", c.cutscene.banReason);
			comment(w, "cutscene.kickMessage — сообщение при кике всех игроков по окончании ивента.");
			write(w, "cutscene.kickMessage", c.cutscene.kickMessage);

			w.write('\n');
			comment(w, "========================================================================");
			comment(w, " КОМАНДЫ — ответы на /zeroevent start|shock|cutscene|stop|reload и служебные тексты");
			comment(w, "========================================================================");
			comment(w, "messages.disabled — ответ, если general.enabled = false.");
			write(w, "messages.disabled", c.messages.disabled);
			comment(w, "messages.alreadyRunning — ответ на start, если ивент уже идёт.");
			write(w, "messages.alreadyRunning", c.messages.alreadyRunning);
			comment(w, "messages.notRunning — ответ на stop/shock, если ивент не активен.");
			write(w, "messages.notRunning", c.messages.notRunning);
			comment(w, "messages.startReply — ответ исполнителю команды start при успешном старте.");
			write(w, "messages.startReply", c.messages.startReply);
			comment(w, "messages.stopReply — сообщение при остановке ивента командой stop.");
			write(w, "messages.stopReply", c.messages.stopReply);
			comment(w, "messages.shockReply — ответ на команду shock.");
			write(w, "messages.shockReply", c.messages.shockReply);
			comment(w, "messages.shockNotBoss — ответ на shock, если босс сейчас не на поле (волна недоступна).");
			write(w, "messages.shockNotBoss", c.messages.shockNotBoss);
			comment(w, "messages.reloadReply — ответ на /zeroevent reload.");
			write(w, "messages.reloadReply", c.messages.reloadReply);
			comment(w, "messages.noPlayers — ответ на start, если нет подходящих игроков (все creative/spectator или никого нет).");
			write(w, "messages.noPlayers", c.messages.noPlayers);
			comment(w, "messages.spawnFailed — ответ, если босса не удалось заспавнить.");
			write(w, "messages.spawnFailed", c.messages.spawnFailed);
			comment(w, "messages.consoleStartNote — служебное сообщение при старте ивента из консоли.");
			write(w, "messages.consoleStartNote", c.messages.consoleStartNote);
			comment(w, "messages.cutsceneReply — ответ на команду /zeroevent cutscene.");
			write(w, "messages.cutsceneReply", c.messages.cutsceneReply);
			comment(w, "messages.weaponLockMessage — сообщение всем при блокировке булавы/копий ({seconds} — длительность в секундах).");
			write(w, "messages.weaponLockMessage", c.messages.weaponLockMessage);
			comment(w, "messages.weaponUnlockMessage — сообщение всем при снятии блокировки оружия.");
			write(w, "messages.weaponUnlockMessage", c.messages.weaponUnlockMessage);
			comment(w, "messages.weaponLockedActionBar — текст actionbar при попытке использовать заблокированное оружие ({seconds} — остаток).");
			write(w, "messages.weaponLockedActionBar", c.messages.weaponLockedActionBar);
			comment(w, "messages.lockWeaponsReply — ответ на /zeroevent lockweapons.");
			write(w, "messages.lockWeaponsReply", c.messages.lockWeaponsReply);
			comment(w, "messages.unlockWeaponsReply — ответ на /zeroevent unlockweapons.");
			write(w, "messages.unlockWeaponsReply", c.messages.unlockWeaponsReply);
		}
	}

	private static void comment(Writer w, String text) throws IOException {
		w.write("# " + text);
		w.write('\n');
	}

	private static void write(Writer w, String key, Object value) throws IOException {
		String text = String.valueOf(value);
		text = text.replace("\\", "\\\\")
				.replace("\r", "\\r")
				.replace("\n", "\\n")
				.replace("\t", "\\t");
		if (!text.isEmpty() && text.charAt(0) == ' ') {
			text = "\\" + text;
		}
		w.write(key);
		w.write('=');
		w.write(text);
		w.write('\n');
	}

	private static String waypointsToString(List<Waypoint> waypoints) {
		if (waypoints == null || waypoints.isEmpty()) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		for (Waypoint point : waypoints) {
			if (point == null) {
				continue;
			}
			if (!out.isEmpty()) {
				out.append(';');
			}
			out.append(point.x).append(',').append(point.y).append(',')
					.append(point.z).append(',').append(point.ticks);
		}
		return out.toString();
	}

	private static String shotsToString(List<Shot> shots) {
		if (shots == null || shots.isEmpty()) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		for (Shot shot : shots) {
			if (shot == null) {
				continue;
			}
			if (!out.isEmpty()) {
				out.append(';');
			}
			out.append(shot.x).append(',').append(shot.y).append(',').append(shot.z).append(',')
					.append(shot.yaw).append(',').append(shot.pitch).append(',')
					.append(shot.dx).append(',').append(shot.dy).append(',').append(shot.dz).append(',')
					.append(shot.dyaw).append(',').append(shot.dpitch).append(',')
					.append(shot.ticks);
			boolean customFreeze = !"surface".equals(shot.freezeMode)
					|| Math.abs(shot.freezeX - shot.x) > 1.0E-6
					|| Math.abs(shot.freezeY - shot.y) > 1.0E-6
					|| Math.abs(shot.freezeZ - shot.z) > 1.0E-6
					|| Math.abs(shot.freezeRadius - Shot.DEFAULT_FREEZE_RADIUS) > 1.0E-6;
			if (customFreeze) {
				out.append(',').append(shot.freezeMode).append(',')
						.append(shot.freezeX).append(',').append(shot.freezeY).append(',')
						.append(shot.freezeZ).append(',').append(shot.freezeRadius);
			}
		}
		return out.toString();
	}

	private static ModConfig fromProperties(Properties p) {
		ModConfig c = new ModConfig();

		General g = c.general;
		g.enabled = flag(p, "general.enabled", g.enabled);
		g.startPermission = ident(p, "general.startPermission", g.startPermission);
		g.startPermissionLevel = integer(p, "general.startPermissionLevel", g.startPermissionLevel);
		g.skipCreative = flag(p, "general.skipCreative", g.skipCreative);
		g.skipSpectator = flag(p, "general.skipSpectator", g.skipSpectator);
		g.includeJoiningPlayers = flag(p, "general.includeJoiningPlayers", g.includeJoiningPlayers);
		g.tickIntervalTicks = integer(p, "general.tickIntervalTicks", g.tickIntervalTicks);
		g.actionBarIntervalTicks = integer(p, "general.actionBarIntervalTicks", g.actionBarIntervalTicks);
		g.restoreWorldBorder = flag(p, "general.restoreWorldBorder", g.restoreWorldBorder);
		g.restoreGameModeOnStop = flag(p, "general.restoreGameModeOnStop", g.restoreGameModeOnStop);
		g.broadcastStart = flag(p, "general.broadcastStart", g.broadcastStart);
		g.thunderWeather = flag(p, "general.thunderWeather", g.thunderWeather);

		Boss b = c.boss;
		b.name = msg(p, "boss.name", b.name);
		b.barTitle = msg(p, "boss.barTitle", b.barTitle);
		b.barColor = ident(p, "boss.barColor", b.barColor);
		b.showBar = flag(p, "boss.showBar", b.showBar);
		b.barDarkenScreen = flag(p, "boss.barDarkenScreen", b.barDarkenScreen);
		b.barWorldFog = flag(p, "boss.barWorldFog", b.barWorldFog);
		b.barTitlePhase2 = msg(p, "boss.barTitlePhase2", b.barTitlePhase2);
		b.barTitlePhase3 = msg(p, "boss.barTitlePhase3", b.barTitlePhase3);
		b.phase2BarColor = ident(p, "boss.phase2BarColor", b.phase2BarColor);
		b.phase3BarColor = ident(p, "boss.phase3BarColor", b.phase3BarColor);
		b.pumpkinHead = flag(p, "boss.pumpkinHead", b.pumpkinHead);
		b.spawnMessage = msg(p, "boss.spawnMessage", b.spawnMessage);
		b.spawnParticle = ident(p, "boss.spawnParticle", b.spawnParticle);
		b.spawnParticleCount = integer(p, "boss.spawnParticleCount", b.spawnParticleCount);
		b.spawnSound = ident(p, "boss.spawnSound", b.spawnSound);
		b.spawnSoundVolume = decimal(p, "boss.spawnSoundVolume", b.spawnSoundVolume);
		b.spawnSoundPitch = decimal(p, "boss.spawnSoundPitch", b.spawnSoundPitch);
		b.spawnIntroTicks = whole(p, "boss.spawnIntroTicks", b.spawnIntroTicks);
		b.spawnHoverHeight = number(p, "boss.spawnHoverHeight", b.spawnHoverHeight);
		b.spawnTitle = msg(p, "boss.spawnTitle", b.spawnTitle);
		b.spawnSubtitle = msg(p, "boss.spawnSubtitle", b.spawnSubtitle);
		b.spawnTitleDelayTicks = integer(p, "boss.spawnTitleDelayTicks", b.spawnTitleDelayTicks);
		b.spawnTitleFadeIn = integer(p, "boss.spawnTitleFadeIn", b.spawnTitleFadeIn);
		b.spawnTitleStay = integer(p, "boss.spawnTitleStay", b.spawnTitleStay);
		b.spawnTitleFadeOut = integer(p, "boss.spawnTitleFadeOut", b.spawnTitleFadeOut);
		b.spawnLandingMessage = msg(p, "boss.spawnLandingMessage", b.spawnLandingMessage);
		b.spawnLightning = flag(p, "boss.spawnLightning", b.spawnLightning);
		b.spawnLightningCount = integer(p, "boss.spawnLightningCount", b.spawnLightningCount);
		b.spawnKnockback = number(p, "boss.spawnKnockback", b.spawnKnockback);
		b.spawnHeight = number(p, "boss.spawnHeight", b.spawnHeight);
		b.scale = number(p, "boss.scale", b.scale);
		b.health = number(p, "boss.health", b.health);
		b.movementSpeed = number(p, "boss.movementSpeed", b.movementSpeed);
		b.aggroRadius = number(p, "boss.aggroRadius", b.aggroRadius);
		b.preferredRange = number(p, "boss.preferredRange", b.preferredRange);
		b.retreatDistance = number(p, "boss.retreatDistance", b.retreatDistance);
		b.auraParticle = ident(p, "boss.auraParticle", b.auraParticle);
		b.auraParticleCount = integer(p, "boss.auraParticleCount", b.auraParticleCount);
		b.auraIntervalTicks = integer(p, "boss.auraIntervalTicks", b.auraIntervalTicks);
		b.autoShockDelayTicks = whole(p, "boss.autoShockDelayTicks", b.autoShockDelayTicks);
		b.autoShockHealthPercent = number(p, "boss.autoShockHealthPercent", b.autoShockHealthPercent);
		b.attackIntervalTicks = integer(p, "boss.attackIntervalTicks", b.attackIntervalTicks);
		b.attackWindupTicks = integer(p, "boss.attackWindupTicks", b.attackWindupTicks);
		b.attackDamage = decimal(p, "boss.attackDamage", b.attackDamage);
		b.snowballSpeed = number(p, "boss.snowballSpeed", b.snowballSpeed);
		b.snowballInaccuracy = decimal(p, "boss.snowballInaccuracy", b.snowballInaccuracy);
		b.snowballHoming = number(p, "boss.snowballHoming", b.snowballHoming);
		b.snowballKnockback = number(p, "boss.snowballKnockback", b.snowballKnockback);
		b.snowballBreaksShield = flag(p, "boss.snowballBreaksShield", b.snowballBreaksShield);
		b.snowballShieldBreakTicks = integer(p, "boss.snowballShieldBreakTicks", b.snowballShieldBreakTicks);
		b.armorBreakStrength = number(p, "boss.armorBreakStrength", b.armorBreakStrength);
		b.attackRadius = number(p, "boss.attackRadius", b.attackRadius);
		b.attackParticle = ident(p, "boss.attackParticle", b.attackParticle);
		b.attackParticleCount = integer(p, "boss.attackParticleCount", b.attackParticleCount);
		b.attackWindupParticle = ident(p, "boss.attackWindupParticle", b.attackWindupParticle);
		b.attackWindupParticleCount = integer(p, "boss.attackWindupParticleCount", b.attackWindupParticleCount);
		b.attackSound = ident(p, "boss.attackSound", b.attackSound);
		b.attackSoundVolume = decimal(p, "boss.attackSoundVolume", b.attackSoundVolume);
		b.attackSoundPitch = decimal(p, "boss.attackSoundPitch", b.attackSoundPitch);
		b.shockRadius = number(p, "boss.shockRadius", b.shockRadius);
		b.shockKnockback = number(p, "boss.shockKnockback", b.shockKnockback);
		b.shockFreezeDelayTicks = whole(p, "boss.shockFreezeDelayTicks", b.shockFreezeDelayTicks);
		b.shockParticle = ident(p, "boss.shockParticle", b.shockParticle);
		b.shockParticleCount = integer(p, "boss.shockParticleCount", b.shockParticleCount);
		b.shockSound = ident(p, "boss.shockSound", b.shockSound);
		b.shockSoundVolume = decimal(p, "boss.shockSoundVolume", b.shockSoundVolume);
		b.shockSoundPitch = decimal(p, "boss.shockSoundPitch", b.shockSoundPitch);
		b.shockTitleDelayTicks = whole(p, "boss.shockTitleDelayTicks", b.shockTitleDelayTicks);
		b.shockVanishDelayTicks = whole(p, "boss.shockVanishDelayTicks", b.shockVanishDelayTicks);
		b.title = msg(p, "boss.title", b.title);
		b.subtitle = msg(p, "boss.subtitle", b.subtitle);
		b.titleFadeIn = integer(p, "boss.titleFadeIn", b.titleFadeIn);
		b.titleStay = integer(p, "boss.titleStay", b.titleStay);
		b.titleFadeOut = integer(p, "boss.titleFadeOut", b.titleFadeOut);
		b.vanishParticle = ident(p, "boss.vanishParticle", b.vanishParticle);
		b.vanishParticleCount = integer(p, "boss.vanishParticleCount", b.vanishParticleCount);
		b.vanishSound = ident(p, "boss.vanishSound", b.vanishSound);
		b.vanishSoundVolume = decimal(p, "boss.vanishSoundVolume", b.vanishSoundVolume);
		b.vanishSoundPitch = decimal(p, "boss.vanishSoundPitch", b.vanishSoundPitch);
		b.shockFreezeMessage = msg(p, "boss.shockFreezeMessage", b.shockFreezeMessage);
		b.shockVanishMessage = msg(p, "boss.shockVanishMessage", b.shockVanishMessage);
		b.defeatMessage = msg(p, "boss.defeatMessage", b.defeatMessage);
		b.lowHealthShockMessage = msg(p, "boss.lowHealthShockMessage", b.lowHealthShockMessage);

		b.phase2HealthPercent = number(p, "boss.phase2HealthPercent", b.phase2HealthPercent);
		b.phase3HealthPercent = number(p, "boss.phase3HealthPercent", b.phase3HealthPercent);
		b.phaseTransitionTicks = integer(p, "boss.phaseTransitionTicks", b.phaseTransitionTicks);
		b.enrageGlow = flag(p, "boss.enrageGlow", b.enrageGlow);
		b.phase2Message = msg(p, "boss.phase2Message", b.phase2Message);
		b.phase3Message = msg(p, "boss.phase3Message", b.phase3Message);
		b.phase2Title = msg(p, "boss.phase2Title", b.phase2Title);
		b.phase2Subtitle = msg(p, "boss.phase2Subtitle", b.phase2Subtitle);
		b.phase3Title = msg(p, "boss.phase3Title", b.phase3Title);
		b.phase3Subtitle = msg(p, "boss.phase3Subtitle", b.phase3Subtitle);
		b.phase2SpeedMultiplier = number(p, "boss.phase2SpeedMultiplier", b.phase2SpeedMultiplier);
		b.phase3SpeedMultiplier = number(p, "boss.phase3SpeedMultiplier", b.phase3SpeedMultiplier);
		b.phase2VolleyExtra = integer(p, "boss.phase2VolleyExtra", b.phase2VolleyExtra);
		b.phase3VolleyExtra = integer(p, "boss.phase3VolleyExtra", b.phase3VolleyExtra);
		b.volleySpreadRadians = number(p, "boss.volleySpreadRadians", b.volleySpreadRadians);
		b.phase2AttackIntervalMultiplier = number(p, "boss.phase2AttackIntervalMultiplier", b.phase2AttackIntervalMultiplier);
		b.phase3AttackIntervalMultiplier = number(p, "boss.phase3AttackIntervalMultiplier", b.phase3AttackIntervalMultiplier);
		b.phase3Lightning = flag(p, "boss.phase3Lightning", b.phase3Lightning);
		b.attackSlowTicks = integer(p, "boss.attackSlowTicks", b.attackSlowTicks);

		b.specialEnabled = flag(p, "boss.specialEnabled", b.specialEnabled);
		b.specialCooldownPhase1 = integer(p, "boss.specialCooldownPhase1", b.specialCooldownPhase1);
		b.specialCooldownPhase2 = integer(p, "boss.specialCooldownPhase2", b.specialCooldownPhase2);
		b.specialCooldownPhase3 = integer(p, "boss.specialCooldownPhase3", b.specialCooldownPhase3);
		b.frostfallEnabled = flag(p, "boss.frostfallEnabled", b.frostfallEnabled);
		b.frostfallZones = integer(p, "boss.frostfallZones", b.frostfallZones);
		b.frostfallRadius = number(p, "boss.frostfallRadius", b.frostfallRadius);
		b.frostfallDamage = decimal(p, "boss.frostfallDamage", b.frostfallDamage);
		b.frostfallTelegraphTicks = integer(p, "boss.frostfallTelegraphTicks", b.frostfallTelegraphTicks);
		b.frostfallSlowTicks = integer(p, "boss.frostfallSlowTicks", b.frostfallSlowTicks);
		b.novaEnabled = flag(p, "boss.novaEnabled", b.novaEnabled);
		b.novaRadius = number(p, "boss.novaRadius", b.novaRadius);
		b.novaDamage = decimal(p, "boss.novaDamage", b.novaDamage);
		b.novaTelegraphTicks = integer(p, "boss.novaTelegraphTicks", b.novaTelegraphTicks);
		b.novaSlowTicks = integer(p, "boss.novaSlowTicks", b.novaSlowTicks);
		b.dashEnabled = flag(p, "boss.dashEnabled", b.dashEnabled);
		b.dashTelegraphTicks = integer(p, "boss.dashTelegraphTicks", b.dashTelegraphTicks);
		b.dashSpeed = number(p, "boss.dashSpeed", b.dashSpeed);
		b.dashMaxDistance = number(p, "boss.dashMaxDistance", b.dashMaxDistance);
		b.dashDamage = decimal(p, "boss.dashDamage", b.dashDamage);
		b.dashSlowTicks = integer(p, "boss.dashSlowTicks", b.dashSlowTicks);
		b.blinkEnabled = flag(p, "boss.blinkEnabled", b.blinkEnabled);
		b.blinkDistance = number(p, "boss.blinkDistance", b.blinkDistance);
		b.blinkCooldownTicks = integer(p, "boss.blinkCooldownTicks", b.blinkCooldownTicks);
		b.blinkTriggerDistance = number(p, "boss.blinkTriggerDistance", b.blinkTriggerDistance);
		b.antiAirEnabled = flag(p, "boss.antiAirEnabled", b.antiAirEnabled);
		b.antiAirRadius = number(p, "boss.antiAirRadius", b.antiAirRadius);
		b.antiAirTelegraphTicks = integer(p, "boss.antiAirTelegraphTicks", b.antiAirTelegraphTicks);
		b.antiAirDurationTicks = integer(p, "boss.antiAirDurationTicks", b.antiAirDurationTicks);
		b.antiAirDamage = decimal(p, "boss.antiAirDamage", b.antiAirDamage);
		b.antiAirKnockdown = number(p, "boss.antiAirKnockdown", b.antiAirKnockdown);
		b.antiAirSlowTicks = integer(p, "boss.antiAirSlowTicks", b.antiAirSlowTicks);
		b.antiAirMessage = msg(p, "boss.antiAirMessage", b.antiAirMessage);
		b.maceDamageReductionPercent = number(p, "boss.maceDamageReductionPercent", b.maceDamageReductionPercent);
		b.maceMaxDamage = number(p, "boss.maceMaxDamage", b.maceMaxDamage);
		b.antiAirReactOnMaceHit = flag(p, "boss.antiAirReactOnMaceHit", b.antiAirReactOnMaceHit);
		b.antiAirMaceMaxComboHits = integer(p, "boss.antiAirMaceMaxComboHits", b.antiAirMaceMaxComboHits);
		b.antiAirMaceComboWindowTicks = integer(p, "boss.antiAirMaceComboWindowTicks", b.antiAirMaceComboWindowTicks);
		b.antiAirMaceHitCooldownTicks = integer(p, "boss.antiAirMaceHitCooldownTicks", b.antiAirMaceHitCooldownTicks);
		b.antiAirReactTelegraphTicks = integer(p, "boss.antiAirReactTelegraphTicks", b.antiAirReactTelegraphTicks);
		b.antiAirReactCooldownTicks = integer(p, "boss.antiAirReactCooldownTicks", b.antiAirReactCooldownTicks);
		b.antiAirMacePinTicks = integer(p, "boss.antiAirMacePinTicks", b.antiAirMacePinTicks);
		b.weaponLockEnabled = flag(p, "boss.weaponLockEnabled", b.weaponLockEnabled);
		b.weaponLockIntervalSeconds = integer(p, "boss.weaponLockIntervalSeconds", b.weaponLockIntervalSeconds);
		b.weaponLockDurationSeconds = integer(p, "boss.weaponLockDurationSeconds", b.weaponLockDurationSeconds);
		b.weaponLockItems = parseItemList(p.getProperty("boss.weaponLockItems"), b.weaponLockItems);
		b.weaponLockSound = ident(p, "boss.weaponLockSound", b.weaponLockSound);
		b.weaponLockSoundVolume = decimal(p, "boss.weaponLockSoundVolume", b.weaponLockSoundVolume);
		b.weaponLockSoundPitch = decimal(p, "boss.weaponLockSoundPitch", b.weaponLockSoundPitch);
		b.weaponLockParticle = ident(p, "boss.weaponLockParticle", b.weaponLockParticle);
		b.weaponLockParticleCount = integer(p, "boss.weaponLockParticleCount", b.weaponLockParticleCount);

		Frost f = c.frost;
		f.start = number(p, "frost.start", f.start);
		f.min = number(p, "frost.min", f.min);
		f.max = number(p, "frost.max", f.max);
		f.durationTicks = whole(p, "frost.durationTicks", f.durationTicks);
		f.deathReductionPercent = number(p, "frost.deathReductionPercent", f.deathReductionPercent);
		f.lastPlayerMultiplier = number(p, "frost.lastPlayerMultiplier", f.lastPlayerMultiplier);
		f.frozenDeathDelayTicks = whole(p, "frost.frozenDeathDelayTicks", f.frozenDeathDelayTicks);
		f.frozenInvulnerable = flag(p, "frost.frozenInvulnerable", f.frozenInvulnerable);
		f.frozenParticle = ident(p, "frost.frozenParticle", f.frozenParticle);
		f.frozenParticleCount = integer(p, "frost.frozenParticleCount", f.frozenParticleCount);
		f.frozenParticleIntervalTicks = integer(p, "frost.frozenParticleIntervalTicks", f.frozenParticleIntervalTicks);
		f.deathParticle = ident(p, "frost.deathParticle", f.deathParticle);
		f.deathParticleCount = integer(p, "frost.deathParticleCount", f.deathParticleCount);
		f.deathSound = ident(p, "frost.deathSound", f.deathSound);
		f.deathSoundVolume = decimal(p, "frost.deathSoundVolume", f.deathSoundVolume);
		f.deathSoundPitch = decimal(p, "frost.deathSoundPitch", f.deathSoundPitch);
		f.showActionBar = flag(p, "frost.showActionBar", f.showActionBar);
		f.actionBarFormat = msg(p, "frost.actionBarFormat", f.actionBarFormat);
		f.freezeMessage = msg(p, "frost.freezeMessage", f.freezeMessage);
		f.frozenDeathMessage = msg(p, "frost.frozenDeathMessage", f.frozenDeathMessage);
		f.spectatorMessage = msg(p, "frost.spectatorMessage", f.spectatorMessage);
		f.deathReductionMessage = msg(p, "frost.deathReductionMessage", f.deathReductionMessage);
		f.lastPlayerMessage = msg(p, "frost.lastPlayerMessage", f.lastPlayerMessage);
		f.frostStartMessage = msg(p, "frost.frostStartMessage", f.frostStartMessage);
		f.windChargeCooldownSeconds = number(p, "frost.windChargeCooldownSeconds", f.windChargeCooldownSeconds);
		f.fireworkCooldownSeconds = number(p, "frost.fireworkCooldownSeconds", f.fireworkCooldownSeconds);

		Border br = c.border;
		LightOrbs lo = c.lightOrbs;
		lo.enabled = flag(p, "lightOrbs.enabled", lo.enabled);
		lo.spawnIntervalTicks = integer(p, "lightOrbs.spawnIntervalTicks", lo.spawnIntervalTicks);
		lo.maxOrbs = integer(p, "lightOrbs.maxOrbs", lo.maxOrbs);
		lo.hitsRequired = integer(p, "lightOrbs.hitsRequired", lo.hitsRequired);
		lo.lifetimeTicks = integer(p, "lightOrbs.lifetimeTicks", lo.lifetimeTicks);
		lo.block = ident(p, "lightOrbs.block", lo.block);
		lo.headProfileId = ident(p, "lightOrbs.headProfileId", lo.headProfileId);
		lo.headTexture = ident(p, "lightOrbs.headTexture", lo.headTexture);
		lo.displayScale = number(p, "lightOrbs.displayScale", lo.displayScale);
		lo.hitboxWidth = number(p, "lightOrbs.hitboxWidth", lo.hitboxWidth);
		lo.hitboxHeight = number(p, "lightOrbs.hitboxHeight", lo.hitboxHeight);
		lo.spawnRadius = number(p, "lightOrbs.spawnRadius", lo.spawnRadius);
		lo.minSpawnDistance = number(p, "lightOrbs.minSpawnDistance", lo.minSpawnDistance);
		lo.warmRadius = number(p, "lightOrbs.warmRadius", lo.warmRadius);
		lo.warmDurationTicks = integer(p, "lightOrbs.warmDurationTicks", lo.warmDurationTicks);
		lo.warmIntervalTicks = integer(p, "lightOrbs.warmIntervalTicks", lo.warmIntervalTicks);
		lo.frostReductionPercent = number(p, "lightOrbs.frostReductionPercent", lo.frostReductionPercent);
		lo.warmParticle = ident(p, "lightOrbs.warmParticle", lo.warmParticle);
		lo.warmParticleCount = integer(p, "lightOrbs.warmParticleCount", lo.warmParticleCount);
		lo.breakSound = ident(p, "lightOrbs.breakSound", lo.breakSound);

		br.enabled = flag(p, "border.enabled", br.enabled);
		br.initialSize = number(p, "border.initialSize", br.initialSize);
		br.finalSize = number(p, "border.finalSize", br.finalSize);
		br.durationTicks = whole(p, "border.durationTicks", br.durationTicks);
		br.centerOnSender = flag(p, "border.centerOnSender", br.centerOnSender);
		br.centerX = number(p, "border.centerX", br.centerX);
		br.centerZ = number(p, "border.centerZ", br.centerZ);
		br.damagePerBlock = number(p, "border.damagePerBlock", br.damagePerBlock);
		br.warningBlocks = integer(p, "border.warningBlocks", br.warningBlocks);
		br.warningTime = integer(p, "border.warningTime", br.warningTime);

		Cutscene cu = c.cutscene;
		cu.enabled = flag(p, "cutscene.enabled", cu.enabled);
		cu.durationTicks = whole(p, "cutscene.durationTicks", cu.durationTicks);
		cu.startMessage = msg(p, "cutscene.startMessage", cu.startMessage);
		cu.musicSound = optional(p, "cutscene.musicSound", cu.musicSound);
		cu.musicVolume = decimal(p, "cutscene.musicVolume", cu.musicVolume);
		cu.musicPitch = decimal(p, "cutscene.musicPitch", cu.musicPitch);
		cu.audioPlayerEnabled = flag(p, "cutscene.audioPlayerEnabled", cu.audioPlayerEnabled);
		cu.audioTrack = optional(p, "cutscene.audioTrack", cu.audioTrack);
		cu.audioDistance = number(p, "cutscene.audioDistance", cu.audioDistance);
		cu.audioPlayerFollowOrigin = flag(p, "cutscene.audioPlayerFollowOrigin", cu.audioPlayerFollowOrigin);
		cu.audioPlayerRestartOnFarJump = flag(p, "cutscene.audioPlayerRestartOnFarJump", cu.audioPlayerRestartOnFarJump);
		cu.audioCategory = optional(p, "cutscene.audioCategory", cu.audioCategory);
		cu.moveSpectators = flag(p, "cutscene.moveSpectators", cu.moveSpectators);
		cu.useCameraEntity = flag(p, "cutscene.useCameraEntity", cu.useCameraEntity);
		cu.cameraInterpolationTicks = integer(p, "cutscene.cameraInterpolationTicks", cu.cameraInterpolationTicks);
		cu.shots = parseShots(p.getProperty("cutscene.shots"), cu.shots);
		cu.waypoints = parseWaypoints(p.getProperty("cutscene.waypoints"), cu.waypoints);
		cu.freezeWorld = flag(p, "cutscene.freezeWorld", cu.freezeWorld);
		cu.freezeIntervalTicks = integer(p, "cutscene.freezeIntervalTicks", cu.freezeIntervalTicks);
		cu.blocksPerTick = integer(p, "cutscene.blocksPerTick", cu.blocksPerTick);
		cu.freezeRadius = number(p, "cutscene.freezeRadius", cu.freezeRadius);
		cu.freezeCenterOnPlayer = flag(p, "cutscene.freezeCenterOnPlayer", cu.freezeCenterOnPlayer);
		cu.freezeRemoveFragileCover = flag(p, "cutscene.freezeRemoveFragileCover", cu.freezeRemoveFragileCover);
		cu.freezeAnyNonAir = flag(p, "cutscene.freezeAnyNonAir", cu.freezeAnyNonAir);
		cu.freezeDepthLayers = integer(p, "cutscene.freezeDepthLayers", cu.freezeDepthLayers);
		cu.freezeRequireAirNeighbor = flag(p, "cutscene.freezeRequireAirNeighbor", cu.freezeRequireAirNeighbor);
		cu.freezeSingleLayerRadiusThreshold = number(p, "cutscene.freezeSingleLayerRadiusThreshold", cu.freezeSingleLayerRadiusThreshold);
		cu.snowBiomeEnabled = flag(p, "cutscene.snowBiomeEnabled", cu.snowBiomeEnabled);
		cu.snowBiomeRadiusChunks = integer(p, "cutscene.snowBiomeRadiusChunks", cu.snowBiomeRadiusChunks);
		cu.freezeBudgetMs = number(p, "cutscene.freezeBudgetMs", cu.freezeBudgetMs);
		cu.freezeBlocksPerTick = integer(p, "cutscene.freezeBlocksPerTick", cu.freezeBlocksPerTick);
		cu.preloadRadius = integer(p, "cutscene.preloadRadius", cu.preloadRadius);
		cu.preloadTicketsPerTick = integer(p, "cutscene.preloadTicketsPerTick", cu.preloadTicketsPerTick);
		cu.preloadKeepAheadShots = integer(p, "cutscene.preloadKeepAheadShots", cu.preloadKeepAheadShots);
		cu.freezeBlocks = parseBlocks(p.getProperty("cutscene.freezeBlocks"), cu.freezeBlocks);
		cu.freezeParticle = ident(p, "cutscene.freezeParticle", cu.freezeParticle);
		cu.freezeParticleCount = integer(p, "cutscene.freezeParticleCount", cu.freezeParticleCount);
		cu.dramatic = flag(p, "cutscene.dramatic", cu.dramatic);
		cu.showChapterTitles = flag(p, "cutscene.showChapterTitles", cu.showChapterTitles);
		cu.lookAtLastPlayer = flag(p, "cutscene.lookAtLastPlayer", cu.lookAtLastPlayer);
		cu.chapter1At = number(p, "cutscene.chapter1At", cu.chapter1At);
		cu.chapter1Title = msg(p, "cutscene.chapter1Title", cu.chapter1Title);
		cu.chapter1Subtitle = msg(p, "cutscene.chapter1Subtitle", cu.chapter1Subtitle);
		cu.chapter2At = number(p, "cutscene.chapter2At", cu.chapter2At);
		cu.chapter2Title = msg(p, "cutscene.chapter2Title", cu.chapter2Title);
		cu.chapter2Subtitle = msg(p, "cutscene.chapter2Subtitle", cu.chapter2Subtitle);
		cu.chapter3At = number(p, "cutscene.chapter3At", cu.chapter3At);
		cu.chapter3Title = msg(p, "cutscene.chapter3Title", cu.chapter3Title);
		cu.chapter3Subtitle = msg(p, "cutscene.chapter3Subtitle", cu.chapter3Subtitle);
		cu.finalAt = number(p, "cutscene.finalAt", cu.finalAt);
		cu.finalTitle = msg(p, "cutscene.finalTitle", cu.finalTitle);
		cu.finalSubtitle = msg(p, "cutscene.finalSubtitle", cu.finalSubtitle);
		cu.kickAll = flag(p, "cutscene.kickAll", cu.kickAll);
		cu.banPlayers = flag(p, "cutscene.banPlayers", cu.banPlayers);
		cu.banExemptPlayers = parseBlocks(p.getProperty("cutscene.banExemptPlayers"), cu.banExemptPlayers);
		cu.banReason = msg(p, "cutscene.banReason", cu.banReason);
		cu.kickMessage = msg(p, "cutscene.kickMessage", cu.kickMessage);

		Messages m = c.messages;
		m.disabled = msg(p, "messages.disabled", m.disabled);
		m.alreadyRunning = msg(p, "messages.alreadyRunning", m.alreadyRunning);
		m.notRunning = msg(p, "messages.notRunning", m.notRunning);
		m.startReply = msg(p, "messages.startReply", m.startReply);
		m.stopReply = msg(p, "messages.stopReply", m.stopReply);
		m.shockReply = msg(p, "messages.shockReply", m.shockReply);
		m.shockNotBoss = msg(p, "messages.shockNotBoss", m.shockNotBoss);
		m.reloadReply = msg(p, "messages.reloadReply", m.reloadReply);
		m.noPlayers = msg(p, "messages.noPlayers", m.noPlayers);
		m.spawnFailed = msg(p, "messages.spawnFailed", m.spawnFailed);
		m.consoleStartNote = msg(p, "messages.consoleStartNote", m.consoleStartNote);
		m.cutsceneReply = msg(p, "messages.cutsceneReply", m.cutsceneReply);
		m.weaponLockMessage = msg(p, "messages.weaponLockMessage", m.weaponLockMessage);
		m.weaponUnlockMessage = msg(p, "messages.weaponUnlockMessage", m.weaponUnlockMessage);
		m.weaponLockedActionBar = msg(p, "messages.weaponLockedActionBar", m.weaponLockedActionBar);
		m.lockWeaponsReply = msg(p, "messages.lockWeaponsReply", m.lockWeaponsReply);
		m.unlockWeaponsReply = msg(p, "messages.unlockWeaponsReply", m.unlockWeaponsReply);

		return c;
	}

	private static List<Waypoint> parseWaypoints(String raw, List<Waypoint> fallback) {
		if (raw == null || raw.isBlank()) {
			return new ArrayList<>(fallback);
		}
		List<Waypoint> list = new ArrayList<>();
		for (String entry : raw.split(";")) {
			String value = entry.trim();
			if (value.isEmpty()) {
				continue;
			}
			String[] parts = value.split("\\s*,\\s*");
			if (parts.length != 4) {
				continue;
			}
			try {
				list.add(new Waypoint(
						Double.parseDouble(parts[0].trim()),
						Double.parseDouble(parts[1].trim()),
						Double.parseDouble(parts[2].trim()),
						Integer.parseInt(parts[3].trim())));
			} catch (NumberFormatException ignored) {
			}
		}
		return list.isEmpty() ? new ArrayList<>(fallback) : list;
	}

	/**
	 * Разбор списка кадров. Ключ отсутствует (null) — значения по умолчанию;
	 * ключ пустой — режим waypoints (пустой список). Ошибка в записи — откат к значениям по умолчанию.
	 */
	private static List<Shot> parseShots(String raw, List<Shot> fallback) {
		if (raw == null) {
			return new ArrayList<>(fallback);
		}
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) {
			return new ArrayList<>();
		}
		List<Shot> list = new ArrayList<>();
		for (String entry : trimmed.split(";")) {
			String value = entry.trim();
			if (value.isEmpty()) {
				continue;
			}
			String[] parts = value.split("\\s*,\\s*");
			if (parts.length != 11 && parts.length != 16) {
				return new ArrayList<>(fallback);
			}
			try {
				Shot shot = new Shot(
						Double.parseDouble(parts[0].trim()),
						Double.parseDouble(parts[1].trim()),
						Double.parseDouble(parts[2].trim()),
						Double.parseDouble(parts[3].trim()),
						Double.parseDouble(parts[4].trim()),
						Double.parseDouble(parts[5].trim()),
						Double.parseDouble(parts[6].trim()),
						Double.parseDouble(parts[7].trim()),
						Double.parseDouble(parts[8].trim()),
						Double.parseDouble(parts[9].trim()),
						Integer.parseInt(parts[10].trim()));
				if (parts.length == 16) {
					shot.freezeMode = parts[11].trim().toLowerCase(Locale.ROOT);
					shot.freezeX = Double.parseDouble(parts[12].trim());
					shot.freezeY = Double.parseDouble(parts[13].trim());
					shot.freezeZ = Double.parseDouble(parts[14].trim());
					shot.freezeRadius = Double.parseDouble(parts[15].trim());
				}
				list.add(shot);
			} catch (NumberFormatException ignored) {
				return new ArrayList<>(fallback);
			}
		}
		return list.isEmpty() ? new ArrayList<>(fallback) : list;
	}

	private static List<String> parseBlocks(String raw, List<String> fallback) {
		if (raw == null || raw.isBlank()) {
			return new ArrayList<>(fallback);
		}
		List<String> list = new ArrayList<>();
		for (String entry : raw.split(",")) {
			String value = entry.trim();
			if (!value.isEmpty()) {
				list.add(value);
			}
		}
		return list.isEmpty() ? new ArrayList<>(fallback) : list;
	}

	/** Список ID предметов: явная пустая строка означает «список пуст» (не подменяется fallback). */
	private static List<String> parseItemList(String raw, List<String> fallback) {
		if (raw == null) {
			return new ArrayList<>(fallback);
		}
		if (raw.isBlank()) {
			return new ArrayList<>();
		}
		List<String> list = new ArrayList<>();
		for (String entry : raw.split(",")) {
			String value = entry.trim();
			if (!value.isEmpty()) {
				list.add(value);
			}
		}
		return list;
	}

	private static String msg(Properties p, String key, String fallback) {
		String value = p.getProperty(key);
		return value == null ? fallback : value.trim();
	}

	private static String ident(Properties p, String key, String fallback) {
		String value = p.getProperty(key);
		return value == null || value.isBlank() ? fallback : value.trim();
	}

	private static String optional(Properties p, String key, String fallback) {
		String value = p.getProperty(key);
		return value == null ? fallback : value.trim();
	}

	private static boolean flag(Properties p, String key, boolean fallback) {
		String value = p.getProperty(key);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		String lower = value.trim().toLowerCase(java.util.Locale.ROOT);
		if (lower.equals("true")) {
			return true;
		}
		if (lower.equals("false")) {
			return false;
		}
		return fallback;
	}

	private static int integer(Properties p, String key, int fallback) {
		String value = p.getProperty(key);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static long whole(Properties p, String key, long fallback) {
		String value = p.getProperty(key);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Long.parseLong(value.trim());
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static double number(Properties p, String key, double fallback) {
		String value = p.getProperty(key);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Double.parseDouble(value.trim());
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static float decimal(Properties p, String key, float fallback) {
		String value = p.getProperty(key);
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Float.parseFloat(value.trim());
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static ModConfig sanitize(ModConfig parsed) {
		if (parsed == null) {
			return new ModConfig();
		}
		ModConfig d = new ModConfig();
		if (parsed.general == null) {
			parsed.general = d.general;
		} else {
			parsed.general.startPermission = str(parsed.general.startPermission, d.general.startPermission);
			parsed.general.startPermissionLevel = clamp(parsed.general.startPermissionLevel, 0, 4, d.general.startPermissionLevel);
			parsed.general.tickIntervalTicks = clamp(parsed.general.tickIntervalTicks, 1, 20, d.general.tickIntervalTicks);
			parsed.general.actionBarIntervalTicks = clamp(parsed.general.actionBarIntervalTicks, 1, 200, d.general.actionBarIntervalTicks);
		}
		parsed.boss = sanitizeBoss(parsed.boss, d.boss);
		parsed.frost = sanitizeFrost(parsed.frost, d.frost);
		parsed.lightOrbs = sanitizeLightOrbs(parsed.lightOrbs, d.lightOrbs);
		parsed.border = sanitizeBorder(parsed.border, d.border);
		parsed.cutscene = sanitizeCutscene(parsed.cutscene, d.cutscene);
		parsed.messages = sanitizeMessages(parsed.messages, d.messages);
		return parsed;
	}

	private static Boss sanitizeBoss(Boss b, Boss d) {
		if (b == null) {
			return d;
		}
		b.name = text(b.name, d.name);
		b.barTitle = text(b.barTitle, d.barTitle);
		b.barColor = str(b.barColor, d.barColor);
		b.barTitlePhase2 = text(b.barTitlePhase2, d.barTitlePhase2);
		b.barTitlePhase3 = text(b.barTitlePhase3, d.barTitlePhase3);
		b.phase2BarColor = str(b.phase2BarColor, d.phase2BarColor);
		b.phase3BarColor = str(b.phase3BarColor, d.phase3BarColor);
		b.phase2Message = text(b.phase2Message, d.phase2Message);
		b.phase3Message = text(b.phase3Message, d.phase3Message);
		b.phase2Title = text(b.phase2Title, d.phase2Title);
		b.phase2Subtitle = text(b.phase2Subtitle, d.phase2Subtitle);
		b.phase3Title = text(b.phase3Title, d.phase3Title);
		b.phase3Subtitle = text(b.phase3Subtitle, d.phase3Subtitle);
		b.spawnMessage = text(b.spawnMessage, d.spawnMessage);
		b.spawnParticle = str(b.spawnParticle, d.spawnParticle);
		b.spawnSound = str(b.spawnSound, d.spawnSound);
		b.spawnTitle = text(b.spawnTitle, d.spawnTitle);
		b.spawnSubtitle = text(b.spawnSubtitle, d.spawnSubtitle);
		b.spawnLandingMessage = text(b.spawnLandingMessage, d.spawnLandingMessage);
		b.auraParticle = str(b.auraParticle, d.auraParticle);
		b.attackParticle = str(b.attackParticle, d.attackParticle);
		b.attackWindupParticle = str(b.attackWindupParticle, d.attackWindupParticle);
		b.attackSound = str(b.attackSound, d.attackSound);
		b.shockParticle = str(b.shockParticle, d.shockParticle);
		b.shockSound = str(b.shockSound, d.shockSound);
		b.title = text(b.title, d.title);
		b.subtitle = text(b.subtitle, d.subtitle);
		b.vanishParticle = str(b.vanishParticle, d.vanishParticle);
		b.vanishSound = str(b.vanishSound, d.vanishSound);
		b.shockFreezeMessage = text(b.shockFreezeMessage, d.shockFreezeMessage);
		b.shockVanishMessage = text(b.shockVanishMessage, d.shockVanishMessage);
		b.defeatMessage = text(b.defeatMessage, d.defeatMessage);
		b.lowHealthShockMessage = text(b.lowHealthShockMessage, d.lowHealthShockMessage);
		b.spawnHeight = clamp(b.spawnHeight, 1.0, 320.0, d.spawnHeight);
		b.spawnIntroTicks = clamp(b.spawnIntroTicks, 0L, 400L, d.spawnIntroTicks);
		b.spawnHoverHeight = clamp(b.spawnHoverHeight, 0.0, b.spawnHeight, d.spawnHoverHeight);
		b.spawnTitleDelayTicks = clamp(b.spawnTitleDelayTicks, 0, 400, d.spawnTitleDelayTicks);
		b.spawnTitleFadeIn = clamp(b.spawnTitleFadeIn, 0, 200, d.spawnTitleFadeIn);
		b.spawnTitleStay = clamp(b.spawnTitleStay, 0, 2000, d.spawnTitleStay);
		b.spawnTitleFadeOut = clamp(b.spawnTitleFadeOut, 0, 200, d.spawnTitleFadeOut);
		b.scale = clamp(b.scale, 0.1, 20.0, d.scale);
		b.health = clamp(b.health, 1.0, 100000.0, d.health);
		b.movementSpeed = clamp(b.movementSpeed, 0.0, 5.0, d.movementSpeed);
		b.aggroRadius = clamp(b.aggroRadius, 4.0, 512.0, d.aggroRadius);
		b.auraParticleCount = clamp(b.auraParticleCount, 0, 64, d.auraParticleCount);
		b.auraIntervalTicks = clamp(b.auraIntervalTicks, 1, 100, d.auraIntervalTicks);
		b.autoShockDelayTicks = clamp(b.autoShockDelayTicks, 0L, 72000L, d.autoShockDelayTicks);
		b.autoShockHealthPercent = clamp(b.autoShockHealthPercent, 0.0, 100.0, d.autoShockHealthPercent);
		b.snowballSpeed = clamp(b.snowballSpeed, 0.5, 6.0, d.snowballSpeed);
		b.snowballInaccuracy = clamp(b.snowballInaccuracy, 0.0f, 10.0f, d.snowballInaccuracy);
		b.snowballHoming = clamp(b.snowballHoming, 0.0, 1.0, d.snowballHoming);
		b.snowballKnockback = clamp(b.snowballKnockback, 0.0, 1.0, d.snowballKnockback);
		b.snowballShieldBreakTicks = clamp(b.snowballShieldBreakTicks, 20, 600, d.snowballShieldBreakTicks);
		b.armorBreakStrength = clamp(b.armorBreakStrength, 0.0, 100.0, d.armorBreakStrength);
		b.spawnParticleCount = clamp(b.spawnParticleCount, 0, 2000, d.spawnParticleCount);
		b.spawnSoundVolume = clamp(b.spawnSoundVolume, 0.0f, 10.0f, d.spawnSoundVolume);
		b.spawnSoundPitch = clamp(b.spawnSoundPitch, 0.1f, 4.0f, d.spawnSoundPitch);
		b.attackIntervalTicks = clamp(b.attackIntervalTicks, 1, 200, d.attackIntervalTicks);
		b.attackWindupTicks = clamp(b.attackWindupTicks, 0, b.attackIntervalTicks, d.attackWindupTicks);
		b.attackDamage = clamp(b.attackDamage, 0.0f, 1000.0f, d.attackDamage);
		b.attackRadius = clamp(b.attackRadius, 1.0, 512.0, d.attackRadius);
		b.preferredRange = clamp(b.preferredRange, 2.0, b.attackRadius, d.preferredRange);
		b.retreatDistance = clamp(b.retreatDistance, 0.0, 8.0, d.retreatDistance);
		b.attackParticleCount = clamp(b.attackParticleCount, 0, 1000, d.attackParticleCount);
		b.attackWindupParticleCount = clamp(b.attackWindupParticleCount, 0, 128, d.attackWindupParticleCount);
		b.attackSoundVolume = clamp(b.attackSoundVolume, 0.0f, 10.0f, d.attackSoundVolume);
		b.attackSoundPitch = clamp(b.attackSoundPitch, 0.1f, 4.0f, d.attackSoundPitch);
		b.shockRadius = clamp(b.shockRadius, 1.0, 512.0, d.shockRadius);
		b.shockKnockback = clamp(b.shockKnockback, 0.0, 20.0, d.shockKnockback);
		b.shockFreezeDelayTicks = clamp(b.shockFreezeDelayTicks, 0L, 100L, d.shockFreezeDelayTicks);
		b.shockParticleCount = clamp(b.shockParticleCount, 0, 1000, d.shockParticleCount);
		b.shockSoundVolume = clamp(b.shockSoundVolume, 0.0f, 10.0f, d.shockSoundVolume);
		b.shockSoundPitch = clamp(b.shockSoundPitch, 0.1f, 4.0f, d.shockSoundPitch);
		b.shockTitleDelayTicks = clamp(b.shockTitleDelayTicks, 0L, 200L, d.shockTitleDelayTicks);
		b.shockVanishDelayTicks = clamp(b.shockVanishDelayTicks, 1L, 400L, d.shockVanishDelayTicks);
		if (b.shockVanishDelayTicks < b.shockTitleDelayTicks + 1) {
			b.shockVanishDelayTicks = b.shockTitleDelayTicks + 1;
		}
		if (b.shockVanishDelayTicks < b.shockFreezeDelayTicks + 1) {
			b.shockVanishDelayTicks = b.shockFreezeDelayTicks + 1;
		}
		b.titleFadeIn = clamp(b.titleFadeIn, 0, 200, d.titleFadeIn);
		b.titleStay = clamp(b.titleStay, 0, 2000, d.titleStay);
		b.titleFadeOut = clamp(b.titleFadeOut, 0, 200, d.titleFadeOut);
		b.vanishParticleCount = clamp(b.vanishParticleCount, 0, 2000, d.vanishParticleCount);
		b.vanishSoundVolume = clamp(b.vanishSoundVolume, 0.0f, 10.0f, d.vanishSoundVolume);
		b.vanishSoundPitch = clamp(b.vanishSoundPitch, 0.1f, 4.0f, d.vanishSoundPitch);

		b.spawnLightningCount = clamp(b.spawnLightningCount, 0, 20, d.spawnLightningCount);
		b.spawnKnockback = clamp(b.spawnKnockback, 0.0, 10.0, d.spawnKnockback);
		b.phase2HealthPercent = clamp(b.phase2HealthPercent, 5.0, 99.0, d.phase2HealthPercent);
		b.phase3HealthPercent = clamp(b.phase3HealthPercent, 1.0, 98.0, d.phase3HealthPercent);
		if (b.phase3HealthPercent >= b.phase2HealthPercent) {
			b.phase2HealthPercent = d.phase2HealthPercent;
			b.phase3HealthPercent = d.phase3HealthPercent;
		}
		b.phaseTransitionTicks = clamp(b.phaseTransitionTicks, 5, 200, d.phaseTransitionTicks);
		b.phase2SpeedMultiplier = clamp(b.phase2SpeedMultiplier, 1.0, 3.0, d.phase2SpeedMultiplier);
		b.phase3SpeedMultiplier = clamp(b.phase3SpeedMultiplier, 1.0, 3.0, d.phase3SpeedMultiplier);
		b.phase2VolleyExtra = clamp(b.phase2VolleyExtra, 0, 12, d.phase2VolleyExtra);
		b.phase3VolleyExtra = clamp(b.phase3VolleyExtra, 0, 12, d.phase3VolleyExtra);
		b.volleySpreadRadians = clamp(b.volleySpreadRadians, 0.0, 0.6, d.volleySpreadRadians);
		b.phase2AttackIntervalMultiplier = clamp(b.phase2AttackIntervalMultiplier, 0.2, 1.0, d.phase2AttackIntervalMultiplier);
		b.phase3AttackIntervalMultiplier = clamp(b.phase3AttackIntervalMultiplier, 0.2, 1.0, d.phase3AttackIntervalMultiplier);
		b.attackSlowTicks = clamp(b.attackSlowTicks, 0, 200, d.attackSlowTicks);
		b.specialCooldownPhase1 = clamp(b.specialCooldownPhase1, 20, 2000, d.specialCooldownPhase1);
		b.specialCooldownPhase2 = clamp(b.specialCooldownPhase2, 20, 2000, d.specialCooldownPhase2);
		b.specialCooldownPhase3 = clamp(b.specialCooldownPhase3, 20, 2000, d.specialCooldownPhase3);
		b.frostfallZones = clamp(b.frostfallZones, 1, 10, d.frostfallZones);
		b.frostfallRadius = clamp(b.frostfallRadius, 1.0, 8.0, d.frostfallRadius);
		b.frostfallDamage = clamp(b.frostfallDamage, 0.0f, 200.0f, d.frostfallDamage);
		b.frostfallTelegraphTicks = clamp(b.frostfallTelegraphTicks, 10, 120, d.frostfallTelegraphTicks);
		b.frostfallSlowTicks = clamp(b.frostfallSlowTicks, 0, 600, d.frostfallSlowTicks);
		b.novaRadius = clamp(b.novaRadius, 2.0, 24.0, d.novaRadius);
		b.novaDamage = clamp(b.novaDamage, 0.0f, 200.0f, d.novaDamage);
		b.novaTelegraphTicks = clamp(b.novaTelegraphTicks, 10, 120, d.novaTelegraphTicks);
		b.novaSlowTicks = clamp(b.novaSlowTicks, 0, 600, d.novaSlowTicks);
		b.dashTelegraphTicks = clamp(b.dashTelegraphTicks, 5, 100, d.dashTelegraphTicks);
		b.dashSpeed = clamp(b.dashSpeed, 0.2, 3.0, d.dashSpeed);
		b.dashMaxDistance = clamp(b.dashMaxDistance, 4.0, 48.0, d.dashMaxDistance);
		b.dashDamage = clamp(b.dashDamage, 0.0f, 200.0f, d.dashDamage);
		b.dashSlowTicks = clamp(b.dashSlowTicks, 0, 600, d.dashSlowTicks);
		b.blinkDistance = clamp(b.blinkDistance, 4.0, 32.0, d.blinkDistance);
		b.blinkCooldownTicks = clamp(b.blinkCooldownTicks, 10, 1200, d.blinkCooldownTicks);
		b.blinkTriggerDistance = clamp(b.blinkTriggerDistance, 1.5, 8.0, d.blinkTriggerDistance);
		if (b.blinkDistance <= b.blinkTriggerDistance + 1.0) {
			b.blinkDistance = b.blinkTriggerDistance + 4.0;
		}
		b.antiAirRadius = clamp(b.antiAirRadius, 4.0, 96.0, d.antiAirRadius);
		b.antiAirTelegraphTicks = clamp(b.antiAirTelegraphTicks, 5, 120, d.antiAirTelegraphTicks);
		b.antiAirDurationTicks = clamp(b.antiAirDurationTicks, 10, 600, d.antiAirDurationTicks);
		b.antiAirDamage = clamp(b.antiAirDamage, 0.0f, 200.0f, d.antiAirDamage);
		b.antiAirKnockdown = clamp(b.antiAirKnockdown, 0.2, 6.0, d.antiAirKnockdown);
		b.antiAirSlowTicks = clamp(b.antiAirSlowTicks, 0, 1200, d.antiAirSlowTicks);
		b.antiAirMessage = text(b.antiAirMessage, d.antiAirMessage);
		b.maceDamageReductionPercent = clamp(b.maceDamageReductionPercent, 0.0, 95.0, d.maceDamageReductionPercent);
		b.maceMaxDamage = clamp(b.maceMaxDamage, 0.0, 10000.0, d.maceMaxDamage);
		b.antiAirMaceMaxComboHits = clamp(b.antiAirMaceMaxComboHits, 1, 10, d.antiAirMaceMaxComboHits);
		b.antiAirMaceComboWindowTicks = clamp(b.antiAirMaceComboWindowTicks, 20, 1200, d.antiAirMaceComboWindowTicks);
		b.antiAirMaceHitCooldownTicks = clamp(b.antiAirMaceHitCooldownTicks, 0, 2400, d.antiAirMaceHitCooldownTicks);
		b.antiAirReactTelegraphTicks = clamp(b.antiAirReactTelegraphTicks, 0, 60, d.antiAirReactTelegraphTicks);
		b.antiAirReactCooldownTicks = clamp(b.antiAirReactCooldownTicks, 10, 600, d.antiAirReactCooldownTicks);
		b.antiAirMacePinTicks = clamp(b.antiAirMacePinTicks, 0, 120, d.antiAirMacePinTicks);
		b.weaponLockIntervalSeconds = clamp(b.weaponLockIntervalSeconds, 10, 3600, d.weaponLockIntervalSeconds);
		b.weaponLockDurationSeconds = clamp(b.weaponLockDurationSeconds, 0, 1800, d.weaponLockDurationSeconds);
		if (b.weaponLockItems == null) {
			b.weaponLockItems = new ArrayList<>(d.weaponLockItems);
		} else {
			List<String> cleanItems = new ArrayList<>();
			for (String item : b.weaponLockItems) {
				if (item != null && !item.isBlank()) {
					cleanItems.add(item.trim());
				}
			}
			b.weaponLockItems = cleanItems;
		}
		b.weaponLockSound = str(b.weaponLockSound, d.weaponLockSound);
		b.weaponLockSoundVolume = clamp(b.weaponLockSoundVolume, 0.0f, 10.0f, d.weaponLockSoundVolume);
		b.weaponLockSoundPitch = clamp(b.weaponLockSoundPitch, 0.1f, 4.0f, d.weaponLockSoundPitch);
		b.weaponLockParticle = str(b.weaponLockParticle, d.weaponLockParticle);
		b.weaponLockParticleCount = clamp(b.weaponLockParticleCount, 0, 500, d.weaponLockParticleCount);
		return b;
	}

	private static Frost sanitizeFrost(Frost f, Frost d) {
		if (f == null) {
			return d;
		}
		f.frozenParticle = str(f.frozenParticle, d.frozenParticle);
		f.deathParticle = str(f.deathParticle, d.deathParticle);
		f.deathSound = str(f.deathSound, d.deathSound);
		f.actionBarFormat = text(f.actionBarFormat, d.actionBarFormat);
		f.freezeMessage = text(f.freezeMessage, d.freezeMessage);
		f.frozenDeathMessage = text(f.frozenDeathMessage, d.frozenDeathMessage);
		f.spectatorMessage = text(f.spectatorMessage, d.spectatorMessage);
		f.deathReductionMessage = text(f.deathReductionMessage, d.deathReductionMessage);
		f.lastPlayerMessage = text(f.lastPlayerMessage, d.lastPlayerMessage);
		f.frostStartMessage = text(f.frostStartMessage, d.frostStartMessage);
		f.max = clamp(f.max, 1.0, 100000.0, d.max);
		f.min = clamp(f.min, -100000.0, f.max - 1.0, d.min);
		f.start = clamp(f.start, f.min, f.max, d.start);
		f.durationTicks = clamp(f.durationTicks, 20L, 20L * 60L * 24L * 30L, d.durationTicks);
		f.deathReductionPercent = clamp(f.deathReductionPercent, 0.0, f.max, d.deathReductionPercent);
		f.lastPlayerMultiplier = clamp(f.lastPlayerMultiplier, 1.0, 100.0, d.lastPlayerMultiplier);
		f.frozenDeathDelayTicks = clamp(f.frozenDeathDelayTicks, 1L, 20000L, d.frozenDeathDelayTicks);
		f.frozenParticleCount = clamp(f.frozenParticleCount, 0, 1000, d.frozenParticleCount);
		f.frozenParticleIntervalTicks = clamp(f.frozenParticleIntervalTicks, 1, 200, d.frozenParticleIntervalTicks);
		f.deathParticleCount = clamp(f.deathParticleCount, 0, 2000, d.deathParticleCount);
		f.deathSoundVolume = clamp(f.deathSoundVolume, 0.0f, 10.0f, d.deathSoundVolume);
		f.deathSoundPitch = clamp(f.deathSoundPitch, 0.1f, 4.0f, d.deathSoundPitch);
		f.windChargeCooldownSeconds = clamp(f.windChargeCooldownSeconds, 0.0, 600.0, d.windChargeCooldownSeconds);
		f.fireworkCooldownSeconds = clamp(f.fireworkCooldownSeconds, 0.0, 600.0, d.fireworkCooldownSeconds);
		return f;
	}

	private static LightOrbs sanitizeLightOrbs(LightOrbs o, LightOrbs d) {
		if (o == null) {
			return d;
		}
		o.spawnIntervalTicks = clamp(o.spawnIntervalTicks, 20, 20 * 60 * 60, d.spawnIntervalTicks);
		o.maxOrbs = clamp(o.maxOrbs, 1, 32, d.maxOrbs);
		o.hitsRequired = clamp(o.hitsRequired, 1, 100, d.hitsRequired);
		o.lifetimeTicks = clamp(o.lifetimeTicks, 20, 20 * 60 * 60 * 24, d.lifetimeTicks);
		o.block = str(o.block, d.block);
		o.headProfileId = str(o.headProfileId, d.headProfileId);
		o.headTexture = str(o.headTexture, d.headTexture);
		o.displayScale = clamp(o.displayScale, 0.1, 8.0, d.displayScale);
		o.hitboxWidth = clamp(o.hitboxWidth, 0.5, 16.0, d.hitboxWidth);
		o.hitboxHeight = clamp(o.hitboxHeight, 0.5, 16.0, d.hitboxHeight);
		o.spawnRadius = clamp(o.spawnRadius, 8.0, 512.0, d.spawnRadius);
		o.minSpawnDistance = clamp(o.minSpawnDistance, 1.0, o.spawnRadius, d.minSpawnDistance);
		o.warmRadius = clamp(o.warmRadius, 1.0, 128.0, d.warmRadius);
		o.warmDurationTicks = clamp(o.warmDurationTicks, 20, 20 * 60 * 10, d.warmDurationTicks);
		o.warmIntervalTicks = clamp(o.warmIntervalTicks, 1, o.warmDurationTicks, d.warmIntervalTicks);
		o.frostReductionPercent = clamp(o.frostReductionPercent, 0.0, 100.0, d.frostReductionPercent);
		o.warmParticle = str(o.warmParticle, d.warmParticle);
		o.warmParticleCount = clamp(o.warmParticleCount, 0, 1000, d.warmParticleCount);
		o.breakSound = str(o.breakSound, d.breakSound);
		return o;
	}

	private static Border sanitizeBorder(Border b, Border d) {
		if (b == null) {
			return d;
		}
		b.initialSize = clamp(b.initialSize, 1.0, WorldBorderMaxSize(), d.initialSize);
		b.finalSize = clamp(b.finalSize, 1.0, b.initialSize, d.finalSize);
		b.durationTicks = clamp(b.durationTicks, 20L, 20L * 60L * 24L * 30L, d.durationTicks);
		b.centerX = clamp(b.centerX, -29999984.0, 29999984.0, d.centerX);
		b.centerZ = clamp(b.centerZ, -29999984.0, 29999984.0, d.centerZ);
		b.damagePerBlock = clamp(b.damagePerBlock, 0.0, 100.0, d.damagePerBlock);
		b.warningBlocks = clamp(b.warningBlocks, 0, 1000, d.warningBlocks);
		b.warningTime = clamp(b.warningTime, 0, 1000, d.warningTime);
		return b;
	}

	private static double WorldBorderMaxSize() {
		return 59999968.0;
	}

	private static Cutscene sanitizeCutscene(Cutscene c, Cutscene d) {
		if (c == null) {
			return d;
		}
		c.startMessage = text(c.startMessage, d.startMessage);
		c.kickMessage = text(c.kickMessage, d.kickMessage);
		c.musicSound = c.musicSound == null ? "" : c.musicSound.trim();
		c.musicVolume = clamp(c.musicVolume, 0.0f, 10.0f, d.musicVolume);
		c.musicPitch = clamp(c.musicPitch, 0.1f, 4.0f, d.musicPitch);
		c.audioTrack = c.audioTrack == null ? "" : c.audioTrack.trim();
		c.audioDistance = clamp(c.audioDistance, 1.0, 100000.0, d.audioDistance);
		c.audioCategory = c.audioCategory == null ? "" : c.audioCategory.trim();
		c.banReason = text(c.banReason, d.banReason);
		if (c.banExemptPlayers == null) {
			c.banExemptPlayers = new ArrayList<>();
		} else {
			List<String> clean = new ArrayList<>();
			for (String name : c.banExemptPlayers) {
				if (name != null && !name.isBlank()) {
					clean.add(name.trim());
				}
			}
			c.banExemptPlayers = clean;
		}
		c.freezeParticle = str(c.freezeParticle, d.freezeParticle);
		c.shots = sanitizeShots(c.shots, d.shots);
		if (c.waypoints == null || c.waypoints.isEmpty()) {
			c.waypoints = d.waypoints;
		} else {
			for (Waypoint w : c.waypoints) {
				if (w == null) {
					continue;
				}
				w.x = clamp(w.x, -30000000.0, 30000000.0, 0.0);
				w.y = clamp(w.y, -2048.0, 4096.0, 12.0);
				w.z = clamp(w.z, -30000000.0, 30000000.0, 0.0);
				w.ticks = clamp(w.ticks, 1, 20000, 100);
			}
		}
		if (c.freezeBlocks == null || c.freezeBlocks.isEmpty()) {
			c.freezeBlocks = d.freezeBlocks;
		}
		c.durationTicks = clamp(c.durationTicks, 20L, 20L * 60L * 60L, d.durationTicks);
		c.freezeIntervalTicks = clamp(c.freezeIntervalTicks, 1, 200, d.freezeIntervalTicks);
		c.blocksPerTick = clamp(c.blocksPerTick, 0, 2000, d.blocksPerTick);
		c.freezeRadius = clamp(c.freezeRadius, 8.0, 4096.0, d.freezeRadius);
		c.freezeBudgetMs = clamp(c.freezeBudgetMs, 0.5, 10.0, d.freezeBudgetMs);
		c.freezeBlocksPerTick = clamp(c.freezeBlocksPerTick, 64, 8192, d.freezeBlocksPerTick);
		c.freezeDepthLayers = clamp(c.freezeDepthLayers, 1, 5, d.freezeDepthLayers);
		c.freezeSingleLayerRadiusThreshold = clamp(c.freezeSingleLayerRadiusThreshold, 16.0, 4096.0, d.freezeSingleLayerRadiusThreshold);
		c.snowBiomeRadiusChunks = clamp(c.snowBiomeRadiusChunks, 1, 8, d.snowBiomeRadiusChunks);
		c.cameraInterpolationTicks = clamp(c.cameraInterpolationTicks, 1, 20, d.cameraInterpolationTicks);
		c.preloadRadius = clamp(c.preloadRadius, 0, 10, d.preloadRadius);
		c.preloadTicketsPerTick = clamp(c.preloadTicketsPerTick, 1, 64, d.preloadTicketsPerTick);
		c.preloadKeepAheadShots = clamp(c.preloadKeepAheadShots, 0, 32, d.preloadKeepAheadShots);
		c.freezeParticleCount = clamp(c.freezeParticleCount, 0, 1000, d.freezeParticleCount);
		c.chapter1Title = text(c.chapter1Title, d.chapter1Title);
		c.chapter1Subtitle = text(c.chapter1Subtitle, d.chapter1Subtitle);
		c.chapter1At = clamp(c.chapter1At, 0.0, 1.0, d.chapter1At);
		c.chapter2Title = text(c.chapter2Title, d.chapter2Title);
		c.chapter2Subtitle = text(c.chapter2Subtitle, d.chapter2Subtitle);
		c.chapter2At = clamp(c.chapter2At, 0.0, 1.0, d.chapter2At);
		c.chapter3Title = text(c.chapter3Title, d.chapter3Title);
		c.chapter3Subtitle = text(c.chapter3Subtitle, d.chapter3Subtitle);
		c.chapter3At = clamp(c.chapter3At, 0.0, 1.0, d.chapter3At);
		c.finalTitle = text(c.finalTitle, d.finalTitle);
		c.finalSubtitle = text(c.finalSubtitle, d.finalSubtitle);
		c.finalAt = clamp(c.finalAt, 0.0, 1.0, d.finalAt);
		return c;
	}

	/** Пустой список кадров — валидный режим waypoints; null — значения по умолчанию. */
	private static List<Shot> sanitizeShots(List<Shot> shots, List<Shot> defaults) {
		if (shots == null) {
			return new ArrayList<>(defaults);
		}
		List<Shot> clean = new ArrayList<>();
		for (Shot shot : shots) {
			if (shot == null) {
				continue;
			}
			shot.x = clamp(shot.x, -30000000.0, 30000000.0, 0.0);
			shot.y = clamp(shot.y, -2048.0, 4096.0, 80.0);
			shot.z = clamp(shot.z, -30000000.0, 30000000.0, 0.0);
			shot.yaw = clamp(shot.yaw, -360.0, 360.0, 0.0);
			shot.pitch = clamp(shot.pitch, -90.0, 90.0, 0.0);
			shot.dx = clamp(shot.dx, -512.0, 512.0, 0.0);
			shot.dy = clamp(shot.dy, -512.0, 512.0, 0.0);
			shot.dz = clamp(shot.dz, -512.0, 512.0, 0.0);
			shot.dyaw = clamp(shot.dyaw, -720.0, 720.0, 0.0);
			shot.dpitch = clamp(shot.dpitch, -180.0, 180.0, 0.0);
			shot.ticks = clamp(shot.ticks, 5, 2400, 100);
			String mode = shot.freezeMode == null ? "surface" : shot.freezeMode.trim().toLowerCase(Locale.ROOT);
			shot.freezeMode = switch (mode) {
				case "fill", "none" -> mode;
				default -> "surface";
			};
			shot.freezeX = clamp(shot.freezeX, -30000000.0, 30000000.0, shot.x);
			shot.freezeY = clamp(shot.freezeY, -2048.0, 4096.0, shot.y);
			shot.freezeZ = clamp(shot.freezeZ, -30000000.0, 30000000.0, shot.z);
			shot.freezeRadius = "fill".equals(shot.freezeMode)
					? clamp(shot.freezeRadius, 2.0, 64.0, 24.0)
					: clamp(shot.freezeRadius, 4.0, 4096.0, Shot.DEFAULT_FREEZE_RADIUS);
			clean.add(shot);
		}
		return clean;
	}

	private static Messages sanitizeMessages(Messages m, Messages d) {
		if (m == null) {
			return d;
		}
		m.disabled = text(m.disabled, d.disabled);
		m.alreadyRunning = text(m.alreadyRunning, d.alreadyRunning);
		m.notRunning = text(m.notRunning, d.notRunning);
		m.startReply = text(m.startReply, d.startReply);
		m.stopReply = text(m.stopReply, d.stopReply);
		m.shockReply = text(m.shockReply, d.shockReply);
		m.shockNotBoss = text(m.shockNotBoss, d.shockNotBoss);
		m.reloadReply = text(m.reloadReply, d.reloadReply);
		m.noPlayers = text(m.noPlayers, d.noPlayers);
		m.spawnFailed = text(m.spawnFailed, d.spawnFailed);
		m.consoleStartNote = text(m.consoleStartNote, d.consoleStartNote);
		m.cutsceneReply = text(m.cutsceneReply, d.cutsceneReply);
		m.weaponLockMessage = text(m.weaponLockMessage, d.weaponLockMessage);
		m.weaponUnlockMessage = text(m.weaponUnlockMessage, d.weaponUnlockMessage);
		m.weaponLockedActionBar = text(m.weaponLockedActionBar, d.weaponLockedActionBar);
		m.lockWeaponsReply = text(m.lockWeaponsReply, d.lockWeaponsReply);
		m.unlockWeaponsReply = text(m.unlockWeaponsReply, d.unlockWeaponsReply);
		return m;
	}

	/**
	 * Мягкая миграция старого JSON-конфига: меняем только те значения,
	 * которые совпадают с прежними значениями по умолчанию. Ручные правки не трогаем.
	 */
	private static void migrateLegacyDefaults(ModConfig c, ModConfig d) {
		if (same(c.boss.movementSpeed, 0.34) || same(c.boss.movementSpeed, 0.35)
				|| same(c.boss.movementSpeed, 0.45) || same(c.boss.movementSpeed, 0.55)
				|| same(c.boss.movementSpeed, 0.65)) {
			c.boss.movementSpeed = d.boss.movementSpeed;
		}
		if (c.boss.snowballSpeed == 2.2) {
			c.boss.snowballSpeed = d.boss.snowballSpeed;
		}
		if (c.boss.snowballInaccuracy == 0.6f || c.boss.snowballInaccuracy == 0.0f) {
			c.boss.snowballInaccuracy = d.boss.snowballInaccuracy;
		}
		if (c.boss.attackDamage == 4.0f) {
			c.boss.attackDamage = d.boss.attackDamage;
		}
		// Настройка боя: чуть больше HP, босс подпускает ближе, снежок слабее отталкивает.
		if (c.boss.health == 500.0) {
			c.boss.health = d.boss.health;
		}
		if (c.boss.attackIntervalTicks == 20) {
			c.boss.attackIntervalTicks = d.boss.attackIntervalTicks;
		}
		if (c.boss.snowballHoming == 0.4) {
			c.boss.snowballHoming = d.boss.snowballHoming;
		}
		if (c.boss.attackSlowTicks == 30) {
			c.boss.attackSlowTicks = d.boss.attackSlowTicks;
		}
		if (c.boss.blinkDistance == 11.0) {
			c.boss.blinkDistance = d.boss.blinkDistance;
		}
		if (c.boss.blinkCooldownTicks == 90) {
			c.boss.blinkCooldownTicks = d.boss.blinkCooldownTicks;
		}
		if (c.boss.blinkTriggerDistance == 4.5) {
			c.boss.blinkTriggerDistance = d.boss.blinkTriggerDistance;
		}

		c.boss.spawnMessage = migrateText(c.boss.spawnMessage,
				"<aqua>Небо треснуло от холода. <bold>Снеговик</bold> пробудился.</aqua>",
				d.boss.spawnMessage);
		c.boss.spawnTitle = migrateText(c.boss.spawnTitle,
				"<gradient:#d7f6ff:#7ecbff><bold>СНЕГОВИК</bold></gradient>",
				d.boss.spawnTitle);
		c.boss.spawnSubtitle = migrateText(c.boss.spawnSubtitle,
				"<aqua>Хранитель мерзлоты пробудился</aqua>",
				d.boss.spawnSubtitle);
		c.boss.spawnLandingMessage = migrateText(c.boss.spawnLandingMessage,
				"<aqua>Снеговик коснулся земли. Бой начался.</aqua>",
				d.boss.spawnLandingMessage);
		c.boss.title = migrateText(c.boss.title,
				"<gradient:#9ad7ff:#ffffff><bold>Вы ничтожества, ваш мир будет заморожен</bold></gradient>",
				d.boss.title);
		c.boss.subtitle = migrateText(c.boss.subtitle,
				"<aqua>Мерзлота уже в пути</aqua>",
				d.boss.subtitle);
		c.boss.shockFreezeMessage = migrateText(c.boss.shockFreezeMessage,
				"<dark_aqua>❄ Ты скован льдом. Двигаться нельзя — только осматриваться.</dark_aqua>",
				d.boss.shockFreezeMessage);
		c.boss.shockVanishMessage = migrateText(c.boss.shockVanishMessage,
				"<aqua>Снеговик растворился в метели…</aqua>",
				d.boss.shockVanishMessage);
		c.boss.defeatMessage = migrateText(c.boss.defeatMessage,
				"<aqua>Снеговик рассыпался! Но его смерть породила ударную волну.</aqua>",
				d.boss.defeatMessage);

		c.frost.freezeMessage = migrateText(c.frost.freezeMessage,
				"<dark_aqua>Ты заморожен. Через 10 секунд ты умрёшь.</dark_aqua>",
				d.frost.freezeMessage);
		c.frost.frozenDeathMessage = migrateText(c.frost.frozenDeathMessage,
				"<aqua>{name} замёрз и рассыпался.</aqua>",
				d.frost.frozenDeathMessage);
		c.frost.spectatorMessage = migrateText(c.frost.spectatorMessage,
				"<gray>Ты замёрз и наблюдаешь за концом света.</gray>",
				d.frost.spectatorMessage);
		c.frost.deathReductionMessage = migrateText(c.frost.deathReductionMessage,
				"<aqua>Чья-то смерть снизила мерзлоту на 75%.</aqua>",
				d.frost.deathReductionMessage);
		c.frost.lastPlayerMessage = migrateText(c.frost.lastPlayerMessage,
				"<dark_red>Остался последний игрок. Мерзлота ускоряется в 10 раз!</dark_red>",
				d.frost.lastPlayerMessage);
		c.frost.frostStartMessage = migrateText(c.frost.frostStartMessage,
				"<gradient:#9ad7ff:#ffffff><bold>Мир начинает замерзать. Мерзлота растёт.</bold></gradient>",
				d.frost.frostStartMessage);

		c.cutscene.startMessage = migrateText(c.cutscene.startMessage,
				"<gradient:#7ecbff:#9ad7ff><bold>Последний игрок пал. Мир замирает…</bold></gradient>",
				d.cutscene.startMessage);
		c.cutscene.kickMessage = migrateText(c.cutscene.kickMessage,
				"<gradient:#9ad7ff:#ffffff>Мир заморожен. Ивент завершён.</gradient>",
				d.cutscene.kickMessage);

		c.messages.disabled = migrateText(c.messages.disabled,
				"<red>Мод отключён в конфиге.</red>", d.messages.disabled);
		c.messages.alreadyRunning = migrateText(c.messages.alreadyRunning,
				"<red>Ивент уже идёт. Сначала /zeroevent stop.</red>", d.messages.alreadyRunning);
		c.messages.startReply = migrateText(c.messages.startReply,
				"<green>Ивент начат. Снеговик появился над тобой.</green>", d.messages.startReply);
		c.messages.stopReply = migrateText(c.messages.stopReply,
				"<green>Ивент остановлен.</green>", d.messages.stopReply);
		c.messages.shockReply = migrateText(c.messages.shockReply,
				"<red>Ударная волна!</red>", d.messages.shockReply);
		c.messages.shockNotBoss = migrateText(c.messages.shockNotBoss,
				"<red>Ударную волну можно применять только пока босс на поле.</red>", d.messages.shockNotBoss);
		c.messages.noPlayers = migrateText(c.messages.noPlayers,
				"<red>Нет игроков для ивента.</red>", d.messages.noPlayers);
		c.messages.spawnFailed = migrateText(c.messages.spawnFailed,
				"<red>Не удалось заспавнить босса.</red>", d.messages.spawnFailed);
		c.messages.consoleStartNote = migrateText(c.messages.consoleStartNote,
				"Ивент начат из консоли — босс появится на world spawn.", d.messages.consoleStartNote);
	}

	private static int parseVersion(String raw) {
		if (raw == null || raw.isBlank()) {
			return 0;
		}
		try {
			return Integer.parseInt(raw.trim());
		} catch (NumberFormatException exception) {
			return 0;
		}
	}

	/**
	 * Мягкая миграция версии 2 → 3: босс стал сильнее, кадры финала — по 10 секунд,
	 * поменяны местами дальние кадры, поправлена камера подземной базы, у последнего
	 * кадра большая и быстрая заморозка. Меняем только значения, совпадающие со
	 * старыми значениями по умолчанию; ручные правки не трогаем.
	 */
	private static void migrateV2Defaults(ModConfig c, ModConfig d) {
		if (same(c.boss.health, 600.0)) {
			c.boss.health = d.boss.health;
		}
		if (same(c.boss.movementSpeed, 0.25) || same(c.boss.movementSpeed, 0.34)) {
			c.boss.movementSpeed = d.boss.movementSpeed;
		}
		if (same(c.boss.preferredRange, 7.0) || same(c.boss.preferredRange, 10.0)) {
			c.boss.preferredRange = d.boss.preferredRange;
		}
		if (same(c.boss.retreatDistance, 1.8) || same(c.boss.retreatDistance, 4.5)) {
			c.boss.retreatDistance = d.boss.retreatDistance;
		}
		if (c.boss.attackIntervalTicks == 24) {
			c.boss.attackIntervalTicks = d.boss.attackIntervalTicks;
		}
		if (c.boss.attackWindupTicks == 10) {
			c.boss.attackWindupTicks = d.boss.attackWindupTicks;
		}
		if (same(c.boss.attackDamage, 6.0)) {
			c.boss.attackDamage = d.boss.attackDamage;
		}
		if (same(c.boss.snowballSpeed, 3.2)) {
			c.boss.snowballSpeed = d.boss.snowballSpeed;
		}
		if (same(c.boss.snowballInaccuracy, 0.25)) {
			c.boss.snowballInaccuracy = d.boss.snowballInaccuracy;
		}
		if (same(c.boss.snowballHoming, 0.32)) {
			c.boss.snowballHoming = d.boss.snowballHoming;
		}
		if (same(c.boss.attackRadius, 24.0)) {
			c.boss.attackRadius = d.boss.attackRadius;
		}
		if (same(c.boss.attackSlowTicks, 20)) {
			c.boss.attackSlowTicks = d.boss.attackSlowTicks;
		}
		if (same(c.boss.phase2SpeedMultiplier, 1.2)) {
			c.boss.phase2SpeedMultiplier = d.boss.phase2SpeedMultiplier;
		}
		if (same(c.boss.phase3SpeedMultiplier, 1.45)) {
			c.boss.phase3SpeedMultiplier = d.boss.phase3SpeedMultiplier;
		}
		if (c.boss.phase2VolleyExtra == 2) {
			c.boss.phase2VolleyExtra = d.boss.phase2VolleyExtra;
		}
		if (c.boss.phase3VolleyExtra == 4) {
			c.boss.phase3VolleyExtra = d.boss.phase3VolleyExtra;
		}
		if (same(c.boss.phase2AttackIntervalMultiplier, 0.85)) {
			c.boss.phase2AttackIntervalMultiplier = d.boss.phase2AttackIntervalMultiplier;
		}
		if (same(c.boss.phase3AttackIntervalMultiplier, 0.7)) {
			c.boss.phase3AttackIntervalMultiplier = d.boss.phase3AttackIntervalMultiplier;
		}
		if (c.boss.specialCooldownPhase1 == 170) {
			c.boss.specialCooldownPhase1 = d.boss.specialCooldownPhase1;
		}
		if (c.boss.specialCooldownPhase2 == 115) {
			c.boss.specialCooldownPhase2 = d.boss.specialCooldownPhase2;
		}
		if (c.boss.specialCooldownPhase3 == 80) {
			c.boss.specialCooldownPhase3 = d.boss.specialCooldownPhase3;
		}
		if (c.boss.frostfallZones == 3) {
			c.boss.frostfallZones = d.boss.frostfallZones;
		}
		if (same(c.boss.frostfallRadius, 2.4)) {
			c.boss.frostfallRadius = d.boss.frostfallRadius;
		}
		if (same(c.boss.frostfallDamage, 8.0)) {
			c.boss.frostfallDamage = d.boss.frostfallDamage;
		}
		if (c.boss.frostfallTelegraphTicks == 36) {
			c.boss.frostfallTelegraphTicks = d.boss.frostfallTelegraphTicks;
		}
		if (c.boss.frostfallSlowTicks == 50) {
			c.boss.frostfallSlowTicks = d.boss.frostfallSlowTicks;
		}
		if (same(c.boss.novaRadius, 8.0)) {
			c.boss.novaRadius = d.boss.novaRadius;
		}
		if (same(c.boss.novaDamage, 6.0)) {
			c.boss.novaDamage = d.boss.novaDamage;
		}
		if (c.boss.novaTelegraphTicks == 28) {
			c.boss.novaTelegraphTicks = d.boss.novaTelegraphTicks;
		}
		if (c.boss.novaSlowTicks == 60) {
			c.boss.novaSlowTicks = d.boss.novaSlowTicks;
		}
		if (c.boss.dashTelegraphTicks == 22) {
			c.boss.dashTelegraphTicks = d.boss.dashTelegraphTicks;
		}
		if (same(c.boss.dashSpeed, 1.4)) {
			c.boss.dashSpeed = d.boss.dashSpeed;
		}
		if (same(c.boss.dashMaxDistance, 16.0)) {
			c.boss.dashMaxDistance = d.boss.dashMaxDistance;
		}
		if (same(c.boss.dashDamage, 10.0)) {
			c.boss.dashDamage = d.boss.dashDamage;
		}
		if (c.boss.dashSlowTicks == 40) {
			c.boss.dashSlowTicks = d.boss.dashSlowTicks;
		}
		if (same(c.boss.blinkDistance, 8.0)) {
			c.boss.blinkDistance = d.boss.blinkDistance;
		}
		if (c.boss.blinkCooldownTicks == 260) {
			c.boss.blinkCooldownTicks = d.boss.blinkCooldownTicks;
		}
		if (same(c.boss.blinkTriggerDistance, 1.8) || same(c.boss.blinkTriggerDistance, 4.5)) {
			c.boss.blinkTriggerDistance = d.boss.blinkTriggerDistance;
		}
		if (LEGACY_V2_SHOTS.equals(shotsToString(c.cutscene.shots))
				|| LEGACY_V3_SHOTS.equals(shotsToString(c.cutscene.shots))) {
			c.cutscene.shots = new ArrayList<>(d.cutscene.shots);
		}
	}

	/**
	 * Мягкая миграция версии 4 → 5: подземный кадр на высоте 62 получил отъезд назад,
	 * а последний и предпоследний кадры поменялись местами (тяжёлая заморозка radius 1600
	 * больше не финальная). Меняем только точное совпадение со старыми значениями по умолчанию.
	 */
	private static void migrateV4Defaults(ModConfig c, ModConfig d) {
		if (LEGACY_V4_SHOTS.equals(shotsToString(c.cutscene.shots))) {
			c.cutscene.shots = new ArrayList<>(d.cutscene.shots);
		}
	}

	/**
	 * Мягкая миграция версии 5 → 6: предпоследний кадр у 12857 снова замораживает
	 * территорию как обычно (surface, радиус 64), а финальный кадр у -14571 — радиус 420.
	 */
	private static void migrateV5Defaults(ModConfig c, ModConfig d) {
		if (LEGACY_V5_SHOTS.equals(shotsToString(c.cutscene.shots))
				|| LEGACY_V4_SHOTS.equals(shotsToString(c.cutscene.shots))) {
			c.cutscene.shots = new ArrayList<>(d.cutscene.shots);
		}
	}

	private static boolean same(double a, double b) {
		return Math.abs(a - b) < 1.0E-9;
	}

	private static String migrateText(String current, String oldDefault, String newDefault) {
		return oldDefault.equals(current) ? newDefault : current;
	}

	/** Строка-идентификатор: пустое значение заменяется значением по умолчанию. */
	private static String str(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.trim();
	}

	/** Текст сообщения: пустая строка сохраняется и означает «не отправлять». */
	private static String text(String value, String fallback) {
		return value == null ? fallback : value.trim();
	}

	private static int clamp(int value, int min, int max, int fallback) {
		return value < min || value > max ? fallback : value;
	}

	private static long clamp(long value, long min, long max, long fallback) {
		return value < min || value > max ? fallback : value;
	}

	private static double clamp(double value, double min, double max, double fallback) {
		return value < min || value > max || Double.isNaN(value) ? fallback : value;
	}

	private static float clamp(float value, float min, float max, float fallback) {
		return value < min || value > max || Float.isNaN(value) ? fallback : value;
	}

	private ModConfig() {
	}
}
