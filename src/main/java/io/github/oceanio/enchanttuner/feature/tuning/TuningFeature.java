package io.github.oceanio.enchanttuner.feature.tuning;

import io.github.oceanio.enchanttuner.core.Feature;
import io.github.oceanio.enchanttuner.core.YamlManager;
import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.CustomEnchant;
import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.delicate.DelicateListener; // <== リポジトリ修復(dea9f48): 宣言パッケージと食い違っていた参照を修正
import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.durability.DurabilityService; // <== リポジトリ修復(dea9f48): 宣言パッケージと食い違っていた参照を修正
import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.fluidHeal.FluidHealListener; // <== リポジトリ修復(dea9f48): 宣言パッケージと食い違っていた参照を修正
// ===== 特殊武器エンチャント（2026-12-10追加） =====
import io.github.oceanio.enchanttuner.feature.tuning.special.BowEffectHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.EffectArrowService;
import io.github.oceanio.enchanttuner.feature.tuning.special.EffectAttribution;
import io.github.oceanio.enchanttuner.feature.tuning.special.ExtendOthersHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.GuardAuraHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.InflictAmplifyHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.InflictPierceHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.KnockbackBonusHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.RenkeiHookHandler; // チェーン系エンチャント（2026-12-10追加、2026-12-11に連携から改名）
import io.github.oceanio.enchanttuner.feature.tuning.special.ResonateOthersHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.StaffHookHandler;
import io.github.oceanio.enchanttuner.feature.tuning.special.SustainOthersHandler;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import java.util.Map;

public class TuningFeature implements Feature {
    // ===== 確定のエンチャントストーン対応（2026-12-10追加） =====
    // EnchantStoneFeature から TuningService を参照するための静的アクセサ。
    // FeatureManager の有効化順に依存しないよう、利用側は都度 getService() で取得すること。
    private static TuningService serviceInstance;

    public static TuningService getService() {
        return serviceInstance;
    }
    // ===== 確定のエンチャントストーン対応ここまで =====

    private TuningService service;
    private TuningListener listener;
    private EffectDispatcher effectDispatcher;
    private EnchantLoreRefreshListener loreRefreshListener;

    //Enchant
    private DelicateListener delicate;
    private DurabilityService durability;
    private FluidHealListener fluidHeal;

    // ===== 特殊武器エンチャント（2026-12-10追加） =====
    private EffectAttribution effectAttribution;
    private EffectArrowService effectArrowService;
    private BukkitTask passiveTickTask;
    private YamlManager targets;

    //Yaml
    private YamlManager enchantPool;
    private YamlManager enchants;
    private YamlManager banEnchant;



    @Override
    public String getName() {
        return "Tuning";
    }

    @Override
    public void enable(JavaPlugin plugin) {
        //pdc
        TuningKeys.init(plugin);
        //yaml
        this.enchantPool = new YamlManager(plugin, "EnchantPool");
        this.enchants = new YamlManager(plugin, "enchants");
        // EnchantPool の生成は effectHandlers 登録後（下記）に行う。
        // サーバー側YAMLの effects が現行ハンドラIDと一致するか判定に使うため。

        //==+==Enchant Register==+==
        this.delicate = new DelicateListener();
        this.durability = new DurabilityService();
        this.fluidHeal = new FluidHealListener(plugin);
        Map<NamespacedKey, CustomEnchant> customEnchants = Map.ofEntries(
                Map.entry(new NamespacedKey(plugin, "delicate"), delicate),
                Map.entry(new NamespacedKey(plugin, "durability"), durability),
                Map.entry(new NamespacedKey(plugin, "fluid_heal"), fluidHeal)
        );
        // ===== 特殊武器エンチャント（2026-12-10追加）: ハンドラ登録 =====
        BowEffectHandler bowEffectHandler = new BowEffectHandler();
        StaffHookHandler staffHookHandler = new StaffHookHandler();
        RenkeiHookHandler chainHookHandler = new RenkeiHookHandler(); // チェーン系エンチャント（2026-12-10追加、2026-12-11に連携から改名）
        Map<String, CustomEnchant> effectHandlers = Map.ofEntries(
                Map.entry("delicate_unripe_block", delicate),
                Map.entry("fluid_heal_attack", fluidHeal),
                Map.entry("fluid_heal_kill", fluidHeal),
                Map.entry("durability_bonus", durability),
                // 剣
                Map.entry("knockback_bonus", new KnockbackBonusHandler(plugin)),
                Map.entry("inflict_amplify", new InflictAmplifyHandler()),
                Map.entry("inflict_pierce", new InflictPierceHandler()),
                Map.entry("extend_others", new ExtendOthersHandler()),
                Map.entry("resonate_others", new ResonateOthersHandler()),
                Map.entry("sustain_others", new SustainOthersHandler()),
                // チェーン系（剣・弓・杖。メタデータ＋PDCのみ。チェーンへの反映は
                // SpecialWeapon 側が PDC を読んで実装。旧 renkei_* 効果IDは廃止し、
                // 古いサーバー側YAMLの effects は同梱定義へフォールバックする）
                Map.entry("chain_gain", chainHookHandler),
                Map.entry("chain_decay", chainHookHandler),
                Map.entry("chain_hit_gain", chainHookHandler),
                Map.entry("chain_just_guard", chainHookHandler),
                Map.entry("chain_counter", chainHookHandler),
                Map.entry("chain_release", chainHookHandler),
                // 弓（実処理は EffectArrowService）
                Map.entry("effect_arrow", bowEffectHandler),
                Map.entry("extend_applied", bowEffectHandler),
                Map.entry("spread_effect", bowEffectHandler),
                Map.entry("chain_effect", bowEffectHandler),
                Map.entry("dual_effect", bowEffectHandler),
                Map.entry("mark_target", bowEffectHandler),
                // 杖（対スキル系はメタデータ＋PDCのみ。性能反映は SpecialWeapon 側が PDC を読んで実装）
                Map.entry("skill_power", staffHookHandler),
                Map.entry("cooldown_reduce", staffHookHandler),
                Map.entry("cooldown_refund", staffHookHandler),
                Map.entry("heal_power", staffHookHandler),
                Map.entry("guard_aura", new GuardAuraHandler()),
                Map.entry("resonance", staffHookHandler),
                Map.entry("skill_inflict_amplify", staffHookHandler)
        );
        //enchantPool（ハンドラID集合を渡し、古いサーバー側 effects の上書きを防ぐ）
        EnchantPool pool = new EnchantPool(this.enchants, this.enchantPool, plugin,
                effectHandlers.keySet());

        // 未知の effect ID（YAML だけ先に更新され jar が旧版、等の組み合わせ）で
        // プラグイン全体を落とさない。該当エンチャントは候補から自動で外れ
        // （TuningService の候補フィルタ）、dispatch も null 安全なため、
        // 警告を出して継続する（2026-12-10：GUIが開けなくなる事故への対応）。
        for (EnchantDefinition definition : pool.getDefinitions()) {
            // effects が空のカスタム定義は候補フィルタを通らず、静かに候補から消える。
            // サーバー側 YAML の不完全な定義で起きるため、起動時に警告する。
            if (definition.getType() == EnchantDefinition.EnchantType.CUSTOM
                    && definition.getEffects().isEmpty()
                    && !customEnchants.containsKey(definition.getKey())) {
                plugin.getLogger().warning("Enchant '" + definition.getId()
                        + "' has no effects — このエンチャントは候補に出ません"
                        + "（サーバー側 enchants.yml の定義が不完全な可能性があります）");
            }
            for (EffectDefinition effect : definition.getEffects()) {
                if (!effectHandlers.containsKey(effect.id())) {
                    plugin.getLogger().warning("Unknown effect id '" + effect.id()
                            + "' in enchant '" + definition.getId()
                            + "' — このエンチャントは無効化されます（jar が YAML より古い可能性があります）");
                }
            }
        }

        // ===== 特殊武器エンチャント（2026-12-10追加）: 杖カテゴリの対象素材（targets.yml） =====
        this.targets = new YamlManager(plugin, "targets");
        Set<Material> staffMaterials = EnumSet.noneOf(Material.class);
        for (String name : this.targets.getConfig().getStringList("staff-materials")) {
            try {
                staffMaterials.add(Material.valueOf(name.trim().toUpperCase()));
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Unknown material in targets.yml staff-materials: " + name);
            }
        }
        TargetMatcher.setStaffMaterials(staffMaterials);

        //service
        this.service = new TuningService(pool,plugin, customEnchants, effectHandlers);
        serviceInstance = this.service; // 確定のエンチャントストーン対応（2026-12-10追加）
        this.listener = new TuningListener(plugin, service, customEnchants, effectHandlers);
        this.effectDispatcher = new EffectDispatcher(service);

        //register
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        plugin.getServer().getPluginManager().registerEvents(effectDispatcher, plugin);
        // 特殊エンチャント lore 表示の復旧（ログイン・持ったとき・拾ったとき）
        this.loreRefreshListener = new EnchantLoreRefreshListener(service);
        plugin.getServer().getPluginManager().registerEvents(loreRefreshListener, plugin);

        // ===== 特殊武器エンチャント（2026-12-10追加）: 帰属レジストリ／弓サービス／定期tick =====
        this.effectAttribution = new EffectAttribution();
        this.effectArrowService = new EffectArrowService(plugin, service);
        plugin.getServer().getPluginManager().registerEvents(effectAttribution, plugin);
        plugin.getServer().getPluginManager().registerEvents(effectArrowService, plugin);
        // 守護（guard_aura）用の定期tick。2秒ごとにメインハンドのアイテムへ PASSIVE_TICK を発火する。
        this.passiveTickTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand != null && !hand.getType().isAir()) {
                    service.dispatchEffects(hand, EffectTrigger.PASSIVE_TICK, new PassiveTickEvent(player));
                }
            }
        }, 40L, 40L);
    }

    @Override
    public void disable() {
        serviceInstance = null; // 確定のエンチャントストーン対応（2026-12-10追加）
        if (listener != null) {
            HandlerList.unregisterAll(listener);
        }
        if (effectDispatcher != null) {
            HandlerList.unregisterAll(effectDispatcher);
        }
        if (loreRefreshListener != null) {
            HandlerList.unregisterAll(loreRefreshListener);
        }
        // ===== 特殊武器エンチャント（2026-12-10追加） =====
        if (effectAttribution != null) {
            HandlerList.unregisterAll(effectAttribution);
        }
        if (effectArrowService != null) {
            HandlerList.unregisterAll(effectArrowService);
        }
        if (passiveTickTask != null) {
            passiveTickTask.cancel();
            passiveTickTask = null;
        }
    }
}
