package io.github.oceanio.enchanttuner.feature.tuning.special;

// ===== 特殊武器エンチャント（2026-12-10追加） =====

import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.CustomEnchant;
import org.bukkit.inventory.ItemStack;

/**
 * 対スキル系の杖エンチャント（魔力増幅 skill_power／詠唱短縮 cooldown_reduce／
 * 還流 cooldown_refund／癒力 heal_power／共鳴 resonance／
 * スキル効果アップ skill_inflict_amplify）の登録プレースホルダ。
 *
 * これらは SpecialWeapon のスキル処理（ダメージ・クールダウン・回復・スタック）に
 * 効くものであり、二重適用を防ぐため EnchantTuner 側では汎用効果として
 * 代用実装しない。ET 側の責務はここまで：
 * - エンチャントの定義（対象・最大レベル・競合・数値args）を enchants.yml で用意する
 * - 付与時にレベルをアイテムの PDC へ保存する
 *   （キー: enchanttuner:&lt;定義ID&gt;、型: INTEGER。TuningService.markAsApplied が記録）
 *
 * スキル性能への反映は SpecialWeapon 側がこの PDC を読んで実装する。
 * 各エンチャントの PDCキー・レベル範囲・意味の一覧は納品 README を参照。
 */
public final class StaffHookHandler implements CustomEnchant {

    @Override
    public void apply(ItemStack item, int level) {
        // レベルは TuningService.markAsApplied が定義キーで記録する
    }

    @Override
    public boolean hasTuning(ItemStack item) {
        return false;
    }
}
