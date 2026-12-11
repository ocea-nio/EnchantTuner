package io.github.oceanio.enchanttuner.feature.tuning;


import io.github.oceanio.enchanttuner.core.YamlManager;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

public class EnchantPool {
    // ===== 起動時例外の堅牢化（2026-12-10） =====
    // YAML と jar のバージョン不整合（未知のトリガー／type／対象カテゴリ等）で
    // プラグイン全体を落とさない。問題のある定義は警告ログを出してスキップし、
    // 残りの定義で起動を継続する。
    private static final Set<String> KNOWN_TARGETS = Set.of(
            "sword", "pickaxe", "shovel", "axe", "hoe", "trident", "fishing_rod",
            "shears", "spear", "bow", "crossbow", "mace", "helmet", "chestplate",
            "leggings", "boots", "shield", "leather_helmet", "staff");

    private final Logger logger;
    private final Set<String> knownEffectIds;
    private final Map<String, EnchantDefinition> definitions = new HashMap<>();
    private final List<EnchantPoolEntry> entries = new ArrayList<>();

    public EnchantPool(YamlManager enchants, YamlManager enchantPool) {
        this(enchants, enchantPool, null);
    }

    public EnchantPool(YamlManager enchants, YamlManager enchantPool, JavaPlugin plugin) {
        this(enchants, enchantPool, plugin, Set.of());
    }

    public EnchantPool(YamlManager enchants, YamlManager enchantPool, JavaPlugin plugin,
                       Set<String> knownEffectIds) {
        this.knownEffectIds = knownEffectIds == null ? Set.of() : Set.copyOf(knownEffectIds);
        this.logger = plugin != null ? plugin.getLogger() : Bukkit.getLogger();
        // サーバー側 YAML が jar より古い場合でも、新規追加された定義・プール登録が
        // 欠落して候補が枯渇しないよう、まず jar 同梱の既定値を読み込む。
        // その後にサーバー側 YAML を重ねるため、既存のカスタマイズ（無効化・
        // weight 変更・weight 0 による除外）はサーバー側が優先される。
        if (plugin != null) {
            yamlLoadBundledDefinitions(plugin);
        }
        yamlLoadDefinitions(enchants, true);
        if (plugin != null) yamlLoadDefinitionFiles(plugin);
        if (plugin != null) {
            yamlLoadBundledEntries(plugin);
        }
        yamlLoadEntries(enchantPool, true);
        // 実機切り分け用：jar 同梱既定値の補完が効いているか件数で確認できるようにする。
        // 特殊系34種（チェーン系の弓・杖10種を含む）が補完されていれば定義・プールとも77件になる。
        logger.info("エンチャント定義 " + definitions.size() + " 件・プール登録 "
                + entries.size() + " 件を読み込みました");
        // 実機切り分け用：特殊武器の候補になり得るカスタム定義が
        // カテゴリごとに何件生きているか（weight>0 かつ有効）を出す。
        for (String category : List.of("sword", "bow", "staff")) {
            long count = entries.stream()
                    .filter(entry -> entry.getWeight() > 0)
                    .map(entry -> definitions.get(entry.getEnchantId()))
                    .filter(def -> def != null && def.isEnabled()
                            && def.getType() == EnchantDefinition.EnchantType.CUSTOM
                            && def.getTargets().contains(category))
                    .count();
            logger.info("[EnchantTuner] カスタム候補（" + category + "）: " + count + " 件");
        }
    }

    /**
     *yamlManagerでenchantsの名前を引数に入れたら
     * enchantsという項目があり、enchantsも中にある
     * 一層目の項目をMapに入れる
     */
    private void yamlLoadBundledDefinitions(JavaPlugin plugin) {
        YamlConfiguration bundled = loadBundledYaml(plugin, "enchants.yml");
        if (bundled != null) {
            yamlLoadDefinitions(bundled, false);
        }
    }

    private void yamlLoadDefinitions(YamlManager config, boolean overlay) {
        yamlLoadDefinitions(config.getConfig(), overlay);
    }

    private void yamlLoadDefinitions(ConfigurationSection config, boolean overlay) {
        ConfigurationSection section = config.getConfigurationSection("enchants"); //enchants.ymlのenchants部分を読み込み
        if (section == null){
            return;
        }

        for (String id : section.getKeys(false)){
            ConfigurationSection enchant = section.getConfigurationSection(id);
            if (enchant == null){
                continue;
            }
            EnchantDefinition definition = createDefinitionSafely(id, enchant);
            if (definition == null) continue;
            EnchantDefinition bundled = definitions.get(id);
            if (overlay && bundled != null) {
                definition = mergeDefinition(bundled, definition, enchant);
            }
            definitions.put(id, definition);
        }
    }


    /**
     * サーバー側定義で同梱既定値を上書きするときの項目単位マージ。
     * サーバー側 YAML に項目が欠けている／空の場合は同梱値で補完する。
     * （2026-12-10 実機: 定義67・プール67でも特殊系が候補に出ず
     *   水流の加護だけ付与できる状態。サーバー側の古い・不完全な定義が
     *   同梱定義を丸ごと置き換え、effects 空・type 欠落（=vanilla扱い）・
     *   target 空などで候補フィルタを満たせなくなっていた。
     *   明示された値（enable: false 等）はサーバー側を優先する。）
     */
    private EnchantDefinition mergeDefinition(EnchantDefinition bundled,
                                              EnchantDefinition server,
                                              ConfigurationSection section) {
        // サーバー側の古い定義が同梱定義を「候補に出ない形」に壊す上書きは採用しない。
        // （2026-12-11 実機: 定義67・プール67でも水流の加護しか候補に出ない。
        //   effects のIDが現行ハンドラと不一致／target が未知カテゴリのみ／
        //   type が vanilla に落ちている、のいずれかでも候補フィルタで全滅する。
        //   enable: false や max-level・表示名など意図的な変更はサーバー側優先のまま。）
        EnchantDefinition.EnchantType type = section.contains("type") ? server.getType() : bundled.getType();
        if (bundled.getType() == EnchantDefinition.EnchantType.CUSTOM
                && type == EnchantDefinition.EnchantType.VANILLA) {
            logger.warning("Enchant '" + server.getId() + "' の type がサーバー側YAMLで vanilla に"
                    + "なっていますが、同梱定義は custom のため custom として読み込みます");
            type = bundled.getType();
        }
        NamespacedKey key = section.contains("key") ? server.getKey() : bundled.getKey();
        if (!"minecraft".equals(bundled.getKey().getNamespace())
                && "minecraft".equals(key.getNamespace())) {
            logger.warning("Enchant '" + server.getId() + "' の key がサーバー側YAMLで "
                    + key + " になっていますが、同梱定義の " + bundled.getKey() + " を使います");
            key = bundled.getKey();
        }
        List<String> targets = server.getTargets().isEmpty() ? bundled.getTargets() : server.getTargets();
        if (!bundled.getTargets().isEmpty()
                && targets.stream().noneMatch(KNOWN_TARGETS::contains)) {
            logger.warning("Enchant '" + server.getId() + "' の target " + targets
                    + " は未知カテゴリのみのため、同梱定義の " + bundled.getTargets() + " を使います");
            targets = bundled.getTargets();
        }
        List<EffectDefinition> effects = server.getEffects().isEmpty()
                ? bundled.getEffects() : server.getEffects();
        if (!knownEffectIds.isEmpty() && !bundled.getEffects().isEmpty()
                && effects.stream().anyMatch(effect -> !knownEffectIds.contains(effect.id()))) {
            logger.warning("Enchant '" + server.getId() + "' の effects に未登録のID "
                    + effects.stream().map(EffectDefinition::id).toList()
                    + " が含まれるため、同梱定義の effects を使います"
                    + "（サーバー側 enchants.yml が古い可能性があります）");
            effects = bundled.getEffects();
        }
        return new EnchantDefinition(
                server.getId(),
                type,
                key,
                (section.contains("enabled") || section.contains("enable"))
                        ? server.isEnabled() : bundled.isEnabled(),
                section.contains("max-level") ? server.getMaxLevel() : bundled.getMaxLevel(),
                targets,
                section.contains("conflicts") ? server.getConflicts() : bundled.getConflicts(),
                server.getDisplayName() == null || server.getDisplayName().isBlank()
                        ? bundled.getDisplayName() : server.getDisplayName(),
                effects);
    }

    /** 定義1件の読み込み失敗で全体を落とさず、警告してスキップする。 */
    private EnchantDefinition createDefinitionSafely(String id, ConfigurationSection section) {
        try {
            return createDefinition(id, section);
        } catch (RuntimeException exception) {
            logger.warning("Enchant '" + id + "' の定義読み込みに失敗したためスキップします: "
                    + exception.getMessage());
            return null;
        }
    }

    /** Load optional one-enchant-per-file definitions from plugins/EnchantTuner/enchants/. */
    private void yamlLoadDefinitionFiles(JavaPlugin plugin) {
        Path directory = plugin.getDataFolder().toPath().resolve("enchants");
        try {
            Files.createDirectories(directory);
            try (var files = Files.list(directory)) {
                files.filter(path -> path.getFileName().toString().endsWith(".yml"))
                        .sorted()
                        .forEach(path -> loadDefinitionFile(path));
            }
        } catch (IOException | RuntimeException exception) {
            logger.warning("Could not load enchant definition folder: " + directory
                    + " (" + exception.getMessage() + ") — フォルダ内の定義をスキップして継続します");
        }
    }

    private void loadDefinitionFile(Path file) {
        String fileName = file.getFileName().toString();
        String id = fileName.substring(0, fileName.length() - ".yml".length());
        if (definitions.containsKey(id)) {
            logger.warning("Duplicate enchant definition id '" + id + "' in " + file + " — スキップします");
            return;
        }
        ConfigurationSection section = YamlConfiguration.loadConfiguration(file.toFile());
        EnchantDefinition definition = createDefinitionSafely(id, section);
        if (definition == null) return;
        definitions.put(id, definition);
        ConfigurationSection pool = section.getConfigurationSection("pool");
        if (pool != null && pool.getBoolean("enabled", true)) {
            int weight = pool.getInt("weight", 1);
            if (weight > 0) entries.add(new EnchantPoolEntry(id, weight));
        }
    }


    /**
     *entriesListに項目をforで追加。扱う場合は(id,weight)
     */
    private void yamlLoadBundledEntries(JavaPlugin plugin) {
        YamlConfiguration bundled = loadBundledYaml(plugin, "EnchantPool.yml");
        if (bundled != null) {
            yamlLoadEntries(bundled, false);
        }
    }

    private void yamlLoadEntries(YamlManager config, boolean overlay) {
        yamlLoadEntries(config.getConfig(), overlay);
    }

    private void yamlLoadEntries(ConfigurationSection config, boolean overlay) {
        ConfigurationSection pool = config.getConfigurationSection("enchant-pool"); //第一層
        ConfigurationSection section = pool == null ? null : pool.getConfigurationSection("entries"); //第二層
        if (section == null){
            return;
        }

        for (String id : section.getKeys(false)){
            // weight 項目自体が無いサーバー側エントリは、同梱既定値を消さない。
            // （getInt の既定値 0 で上書きされると候補から静かに消えてしまう。
            //   明示的な weight: 0 による除外は従来どおり有効。）
            if (overlay && !section.contains(id + ".weight")) {
                continue;
            }
            int weight = section.getInt(id + ".weight");
            // 同梱既定値より後にサーバー側を読むため、同IDはサーバー側で上書きする。
            // weight 0 を明示した場合は候補除外としてそのまま保持される。
            entries.removeIf(entry -> entry.getEnchantId().equals(id));
            entries.add(new EnchantPoolEntry(id, weight));
        }
    }

    private YamlConfiguration loadBundledYaml(JavaPlugin plugin, String fileName) {
        try (InputStream input = plugin.getResource(fileName)) {
            if (input == null) {
                logger.warning("jar 同梱の " + fileName + " が見つかりません"
                        + "（resources が jar に入っていない可能性があります）— 既定値補完なしで継続します");
                return null;
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException exception) {
            logger.warning("jar 同梱の " + fileName + " を読み込めませんでした: "
                    + exception.getMessage());
            return null;
        }
    }

    /** 不正な定義は null を返す（呼び出し側が警告してスキップする）。 */
    private EnchantDefinition createDefinition(String id, ConfigurationSection section){
        String rawType = section.getString("type", "vanilla");
        EnchantDefinition.EnchantType type;
        try {
            type = EnchantDefinition.EnchantType.valueOf(
                    (rawType == null ? "vanilla" : rawType).trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            logger.warning("Enchant '" + id + "' has an unknown type '" + rawType
                    + "' — この定義をスキップします（jar が YAML より古い可能性があります）");
            return null;
        }

        NamespacedKey key =
                NamespacedKey.fromString(
                        section.getString("key")
                );
        if (key == null) {
            logger.warning("Enchant '" + id + "' has an invalid or missing key — この定義をスキップします");
            return null;
        }

        boolean enabled = section.getBoolean("enabled", section.getBoolean("enable", true));

        int maxLevel =
                section.getInt("max-level", 1);

        List<String> targets =
                section.getStringList("target");
        for (String target : targets) {
            if (!KNOWN_TARGETS.contains(target)) {
                // TargetMatcher は未知カテゴリでは false を返すだけなので定義自体は残す。
                logger.warning("Enchant '" + id + "' has an unknown target category '" + target
                        + "' — そのカテゴリでは付与できません（jar が YAML より古い可能性があります）");
            }
        }

        List<NamespacedKey> conflicts =
                section.getStringList("conflicts")
                        .stream()
                        .map(NamespacedKey::fromString)
                        .filter(Objects::nonNull)
                        .toList();

        String displayName = section.getString("display-name","");
        List<EffectDefinition> effects = new ArrayList<>();
        for (Map<?, ?> effect : section.getMapList("effects")) {
            Object rawId = effect.get("id");
            if (!(rawId instanceof String effectId) || effectId.isBlank()) {
                logger.warning("Enchant '" + id + "' has an effect without an id — この定義をスキップします");
                return null;
            }
            Map<String, Object> args = new HashMap<>();
            Object rawArgs = effect.get("args");
            if (rawArgs instanceof Map<?, ?> values) {
                values.forEach((arg, value) -> args.put(String.valueOf(arg), value));
            }
            List<EffectTrigger> triggers = new ArrayList<>();
            Object rawTriggers = effect.get("triggers");
            if (rawTriggers instanceof List<?> values) {
                for (Object value : values) {
                    if (value instanceof String trigger) {
                        EffectTrigger parsed = EffectTrigger.fromConfig(trigger);
                        if (parsed == null) {
                            logger.warning("Enchant '" + id + "' has an unknown trigger '" + trigger
                                    + "' — この定義をスキップします（jar が YAML より古い可能性があります）");
                            return null;
                        }
                        triggers.add(parsed);
                    }
                }
            }
            effects.add(new EffectDefinition(effectId, args, triggers));
        }
        // Existing server-side enchants.yml files predate configurable effects.
        // Preserve the built-in custom enchant behavior when that field is absent.
        if (!section.contains("effects") && type == EnchantDefinition.EnchantType.CUSTOM) {
            effects.addAll(legacyEffects(id));
        }
        return new EnchantDefinition(id, type, key, enabled, maxLevel, targets, conflicts, displayName, effects);
    }

    private List<EffectDefinition> legacyEffects(String id) {
        return switch (id) {
            case "delicate" -> List.of(new EffectDefinition("delicate_unripe_block", Map.of("cancel-unripe", true), List.of(EffectTrigger.BLOCK_BREAK)));
            case "fluid_heal" -> List.of(
                    new EffectDefinition("fluid_heal_attack", Map.of(), List.of(EffectTrigger.MELEE_ATTACK)),
                    new EffectDefinition("fluid_heal_kill", Map.of("duration-seconds", 5, "amplifier", "%level% - 1"), List.of(EffectTrigger.ENTITY_KILL))
            );
            case "durability" -> List.of(new EffectDefinition("durability_bonus", Map.of("bonus-per-level", 50), List.of()));
            default -> List.of();
        };
    }

    public EnchantDefinition getDefinition(String id) {
        return definitions.get(id);
    }

    public Collection<EnchantDefinition> getDefinitions() {
        return List.copyOf(definitions.values());
    }

    public List<EnchantPoolEntry> getEntries() {
        return entries;
    }
}
