package io.github.oceanio.enchanttuner.feature.tuning.special;

// ===== チェーン系エンチャント（2026-12-10追加、2026-12-11に連携から改名） =====

import io.github.oceanio.enchanttuner.feature.tuning.customEnchant.CustomEnchant;
import org.bukkit.inventory.ItemStack;

/**
 * チェーン系エンチャント（剣5種／弓5種／杖5種）の登録プレースホルダ。
 * クラス名は旧「連携」時代のまま（内部名のみで、定義ID・PDCキーには影響しない）。
 *
 * 効果IDは武器種をまたいで共通の6種：
 * chain_gain（獲得量+1/Lv）／chain_decay（減衰間隔×2）／
 * chain_hit_gain（命中・的中時さらに+1）／chain_just_guard（剣・反撃の刃）／
 * chain_counter（弓・杖、被弾時+2）／chain_release（消費時CT短縮）。
 *
 * チェーン（通常攻撃で溜まり、特殊武器の左効果・スキルで消費して
 * 累乗倍率になる仕組み）は SpecialWeapon 側のシステムであり、二重適用を
 * 防ぐため EnchantTuner 側では汎用効果として代用実装しない。
 * 杖の対スキル系（StaffHookHandler）と同じ扱いで、ET 側の責務はここまで：
 * - エンチャントの定義（対象・最大レベル・数値args）を enchants.yml で用意する
 * - 付与時にレベルをアイテムの PDC へ保存する
 *   （キー: enchanttuner:&lt;定義ID&gt;、型: INTEGER。TuningService.markAsApplied が記録）
 *
 * チェーンへの反映は SpecialWeapon 側がこの PDC を読んで実装する。
 * 各エンチャントの PDCキー・レベル範囲・意味の一覧は納品 README を参照。
 */
public final class RenkeiHookHandler implements CustomEnchant {

    @Override
    public void apply(ItemStack item, int level) {
        // レベルは TuningService.markAsApplied が定義キーで記録する
    }

    @Override
    public boolean hasTuning(ItemStack item) {
        return false;
    }
}
